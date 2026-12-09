package com.softwaremchaves.entraesai.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.LEISURE_CATEGORY_ID
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.calculateMonth
import com.softwaremchaves.entraesai.domain.cardUsage
import com.softwaremchaves.entraesai.domain.newInstallment
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.remainingCommitment
import com.softwaremchaves.entraesai.ui.InstallmentRow
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.installmentRows
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.percentOneDecimal
import com.softwaremchaves.entraesai.ui.shortMonth
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Nome exibido de uma categoria; Desfrute é especial e não está no plano. */
fun categoryName(plan: Plan, id: String): String =
    if (id == LEISURE_CATEGORY_ID) "Desfrute" else plan.variableCategories.firstOrNull { it.id == id }?.name ?: "Sem categoria"

/** Lançar no mês selecionado. Compra parcelada em mês fechado também vale para os seguintes e o plano atual. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddViewModel(private val repository: BudgetRepository, selectedMonth: Flow<YearMonth>) : ViewModel() {

    data class UiState(
        val month: YearMonth,
        val period: MonthPeriod,
        val isOpen: Boolean,
        val plan: Plan,
        /** Lançamentos do mês, mais recentes primeiro. */
        val expenses: List<Expense>,
        val knownNames: List<String>,
        val installments: List<InstallmentRow>,
        val commitment: Long,
    )

    data class Flash(val text: String, val error: Boolean = false)

    val state: StateFlow<UiState?> = selectedMonth
        .flatMapLatest { repository.monthState(it).filterNotNull() }
        .combine(repository.expenseNames) { open, names ->
        UiState(
            month = open.month,
            period = open.period,
            isOpen = open.isOpen,
            plan = open.plan,
            expenses = open.data.monthExpenses.sortedWith(compareByDescending<Expense> { it.date }),
            knownNames = names,
            installments = installmentRows(open.plan, open.data.month),
            commitment = remainingCommitment(open.plan.installments, open.data.month),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _flash = MutableStateFlow<Flash?>(null)
    val flash: StateFlow<Flash?> = _flash.asStateFlow()

    fun clearFlash() { _flash.value = null }

    suspend fun suggestedCategory(name: String): String? = repository.suggestedCategoryFor(name)

    /**
     * Lança um gasto novo ou, com [editingId], altera o existente (mesmo id).
     * Devolve true se os dados são válidos (a tela limpa o formulário).
     */
    fun saveExpense(
        amountText: String,
        name: String,
        categoryId: String,
        method: PaymentMethod,
        date: LocalDate,
        editingId: String? = null,
    ): Boolean {
        val amount = parseMoney(amountText)
        if (amount <= 0) {
            _flash.value = Flash("Digite um valor maior que zero.", error = true)
            return false
        }
        viewModelScope.launch {
            val current = state.first { it != null }!!
            val plan = current.plan
            val catName = categoryName(plan, categoryId)
            val id = editingId ?: UUID.randomUUID().toString()
            val expense = Expense(id, name.trim().ifEmpty { catName }, amount, date, categoryId, method)
            val verb = if (editingId != null) "Alterado" else "Lançado"
            guarded {
                repository.saveExpense(current.month, expense)
                val open = repository.monthState(current.month).filterNotNull().first()
                val r = calculateMonth(open.plan, open.data)
                val tail = when {
                    expense.isLeisure -> "Desfrute em ${brl(r.leisureSpent)} de ${brl(open.plan.leisure)}."
                    expense.isReimbursable -> "A cobrar no mês: ${brl(r.reimbursableSpent)} (fora da conta)."
                    method == PaymentMethod.CARD ->
                        "Cartão em ${cardUsage(r).basisPoints?.let(::percentOneDecimal) ?: "∞"}% do teto."
                    else -> "Descontado do capital de giro."
                }
                _flash.value = Flash("$verb: ${expense.name}, ${brl(amount)} em ${catName.lowercase()}. $tail")
            }
        }
        return true
    }

    fun deleteExpense(expense: Expense) = viewModelScope.launch { clearFlash(); guarded { repository.deleteExpense(expense) } }

    fun addInstallment(name: String, amountText: String, totalText: String, currentText: String): Boolean {
        val amount = parseMoney(amountText)
        val total = totalText.trim().toIntOrNull() ?: 0
        val current = currentText.trim().toIntOrNull() ?: -1
        val month = state.value?.month ?: return false
        val installment = try {
            newInstallment(UUID.randomUUID().toString(), name, amount, total, current, month)
        } catch (e: IllegalArgumentException) {
            _flash.value = Flash(e.message ?: "Dados inválidos.", error = true)
            return false
        }
        viewModelScope.launch {
            guarded {
                val changed = repository.addInstallment(month, installment)
                val selected = repository.monthState(month).filterNotNull().first()
                val margin = calculateMonth(selected.plan, selected.data).freeMargin
                val until = installment.lastMonth?.let(::shortMonth) ?: ""
                val tail = if (installment.isActiveIn(month)) "Margem de ${monthTitle(month)} agora em ${brl(margin)}." else "Começa a pesar no mês que vem."
                _flash.value = Flash("Cadastrado: ${installment.name}, ${installment.totalCount}x de ${brl(amount)}, até $until. $tail" + alsoChanged(month, changed))
            }
        }
        return true
    }

    /** Remove deste mês em diante (em mês fechado, também dos seguintes e do plano atual). */
    fun removeInstallment(id: String) = viewModelScope.launch {
        val month = state.value?.month ?: return@launch
        guarded {
            val changed = repository.removeInstallment(month, id)
            if (changed.size > 1) _flash.value = Flash("Parcela removida." + alsoChanged(month, changed))
        }
    }

    /** Aviso de propagação: meses além do selecionado que mudaram junto. */
    private fun alsoChanged(month: YearMonth, changed: List<YearMonth>): String {
        val others = changed.filter { it != month }
        return if (others.isEmpty()) "" else " Também alterou: ${others.joinToString(", ") { shortMonth(it) }}."
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: NotEditableException) {
            _flash.value = Flash(e.message ?: "Mês fechado.", error = true)
        }
    }
}
