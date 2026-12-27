package com.softwaremchaves.entraesai.ui.month

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.MonthState
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.BillsSummary
import com.softwaremchaves.entraesai.domain.CardUsage
import com.softwaremchaves.entraesai.domain.CategorySpending
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.MonthResult
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.calculateMonth
import com.softwaremchaves.entraesai.domain.cardUsage
import com.softwaremchaves.entraesai.domain.monthBills
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.variableSpending
import com.softwaremchaves.entraesai.ui.InstallmentRow
import com.softwaremchaves.entraesai.ui.UiPrefs
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.installmentRows
import com.softwaremchaves.entraesai.ui.monthTitle
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MonthUiState(
    val month: YearMonth,
    val period: MonthPeriod,
    val isOpen: Boolean,
    val plan: Plan,
    val result: MonthResult,
    val usage: CardUsage,
    val bills: BillsSummary,
    val incomeEntries: List<IncomeEntry>,
    val incomeComplete: Boolean,
    val installments: List<InstallmentRow>,
    val categories: List<CategorySpending>,
)

/** Mensagem de confirmação/erro mostrada dentro de um cartão (como o flash do protótipo). */
data class Flash(val target: Target, val text: String, val error: Boolean = false) {
    enum class Target { INCOME, BILLS }
}

/** Tela Mês sobre o mês selecionado no cabeçalho (aberto ou fechado; ambos editáveis). */
@OptIn(ExperimentalCoroutinesApi::class)
class MonthViewModel(
    private val repository: BudgetRepository,
    private val prefs: UiPrefs,
    selectedMonth: Flow<YearMonth>,
) : ViewModel() {

    /** Conflitos resolvidos pelo sync que ainda não foram vistos (banner no topo). */
    val conflictCount: StateFlow<Int> = repository.unresolvedConflictCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val state: StateFlow<MonthUiState?> = selectedMonth
        .flatMapLatest { repository.monthState(it).filterNotNull() }
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun toUiState(m: MonthState): MonthUiState {
        val result = calculateMonth(m.plan, m.data)
        return MonthUiState(
            month = m.month,
            period = m.period,
            isOpen = m.isOpen,
            plan = m.plan,
            result = result,
            usage = cardUsage(result),
            bills = monthBills(m.plan, m.data, LocalDate.now()),
            incomeEntries = m.data.monthIncomeEntries.sortedBy { it.date },
            incomeComplete = m.data.incomeComplete,
            installments = installmentRows(m.plan, m.month),
            categories = variableSpending(m.plan, m.data),
        )
    }

    private val _flash = MutableStateFlow<Flash?>(null)
    val flash: StateFlow<Flash?> = _flash.asStateFlow()

    private val _billsExpanded = MutableStateFlow(prefs.billsExpanded)
    val billsExpanded: StateFlow<Boolean> = _billsExpanded.asStateFlow()

    fun toggleBills() {
        _billsExpanded.value = !_billsExpanded.value
        prefs.billsExpanded = _billsExpanded.value
    }

    fun clearFlash() { _flash.value = null }

    /** Devolve true se a validação local passou (a tela fecha o formulário). */
    fun addIncome(name: String, amountText: String, date: LocalDate): Boolean {
        val amount = parseMoney(amountText)
        if (amount <= 0) {
            _flash.value = Flash(Flash.Target.INCOME, "Digite um valor maior que zero.", error = true)
            return false
        }
        launchSafely(Flash.Target.INCOME) {
            val month = currentState().month
            repository.saveIncomeEntry(month, IncomeEntry(UUID.randomUUID().toString(), name.trim().ifEmpty { "Entrada" }, amount, date))
            val (result, complete) = freshResult(month)
            _flash.value = Flash(
                Flash.Target.INCOME,
                if (complete) {
                    "Entrada de ${brl(amount)} adicionada. Receita do mês em ${brl(result.income)} e teto do cartão em ${brl(result.cardCeiling)}."
                } else {
                    "Entrada de ${brl(amount)} adicionada. Quando todas chegarem, marque \"receita completa\"; até lá vale a prevista."
                },
            )
        }
        return true
    }

    fun deleteIncome(entry: IncomeEntry) = launchSafely(Flash.Target.INCOME) { repository.deleteIncomeEntry(entry) }

    fun setIncomeComplete(complete: Boolean) = launchSafely(Flash.Target.INCOME) {
        repository.setIncomeComplete(currentState().month, complete)
    }

    fun setAllocationPaid(kind: AllocationKind, paid: Boolean) = launchSafely(Flash.Target.BILLS) {
        repository.setAllocationMark(currentState().month, kind, paid)
    }

    fun payBill(fixedCostId: String, amountText: String, date: LocalDate): Boolean {
        val amount = parseMoney(amountText)
        if (amount <= 0) {
            _flash.value = Flash(Flash.Target.BILLS, "Digite o valor pago.", error = true)
            return false
        }
        launchSafely(Flash.Target.BILLS) {
            val before = currentState()
            val cost = before.plan.bankFixedCosts.first { it.id == fixedCostId }
            repository.payBill(BillPayment(before.month, fixedCostId, amount, date))
            val after = freshResult(before.month).first
            val planned = if (amount != cost.amount) " (previsto ${brl(cost.amount)})" else ""
            _flash.value = Flash(Flash.Target.BILLS, "${cost.name} paga: ${brl(amount)}$planned. Teto do cartão em ${brl(after.cardCeiling)}.")
        }
        return true
    }

    fun undoBill(fixedCostId: String) = launchSafely(Flash.Target.BILLS) {
        repository.undoBillPayment(currentState().month, fixedCostId)
    }

    /** Dispensa a conta só neste mês (vale zero; a margem sobe) ou volta a cobrar. */
    fun setBillSkipped(fixedCostId: String, skipped: Boolean) = launchSafely(Flash.Target.BILLS) {
        val before = currentState()
        val cost = before.plan.bankFixedCosts.first { it.id == fixedCostId }
        repository.setBillSkipped(before.month, fixedCostId, skipped)
        val after = freshResult(before.month).first
        _flash.value = Flash(
            Flash.Target.BILLS,
            if (skipped) "${cost.name} dispensada em ${monthTitle(before.month)}. Margem livre agora em ${brl(after.freeMargin)}."
            else "${cost.name} volta a ser cobrada em ${monthTitle(before.month)}. Margem livre agora em ${brl(after.freeMargin)}.",
        )
    }

    private suspend fun currentState(): MonthUiState = state.first { it != null }!!

    /** Lê do banco de novo: depois de uma escrita, o StateFlow pode ainda não ter o valor novo. */
    private suspend fun freshResult(month: YearMonth): Pair<MonthResult, Boolean> =
        repository.monthState(month).filterNotNull().first().let { calculateMonth(it.plan, it.data) to it.data.incomeComplete }

    private fun launchSafely(target: Flash.Target, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: NotEditableException) {
                _flash.value = Flash(target, e.message ?: "Não foi possível salvar.", error = true)
            }
        }
    }
}
