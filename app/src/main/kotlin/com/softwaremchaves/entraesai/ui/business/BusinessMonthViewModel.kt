package com.softwaremchaves.entraesai.ui.business

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.BusinessBooks
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessItem
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessResult
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.RATE_SCALE
import com.softwaremchaves.entraesai.domain.RateSource
import com.softwaremchaves.entraesai.domain.TITHE_ID
import com.softwaremchaves.entraesai.domain.accountToBrl
import com.softwaremchaves.entraesai.domain.brlToAccount
import com.softwaremchaves.entraesai.domain.calculateBusinessMonth
import com.softwaremchaves.entraesai.domain.carriedCash
import com.softwaremchaves.entraesai.domain.effectiveRate
import com.softwaremchaves.entraesai.domain.isUnusualRate
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.parseRate
import com.softwaremchaves.entraesai.domain.suggestedTaxBasisPoints
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.plainNumber
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Entrada com o valor da nota em real; nulo em conta em real. */
data class BusinessIncomeLine(val entry: BusinessIncomeEntry, val noteBrl: Long?)

/** Retirada com a cotação que saiu; nula em conta em real. */
data class BusinessWithdrawalLine(val withdrawal: BusinessWithdrawal, val rate: Long?)

/** Custo do mês. [paidBrl] e [paidRate]: só em pagamento de conta em real por conta em moeda estrangeira. */
data class BusinessItemLine(val item: BusinessItem, val paidBrl: Long?, val paidRate: Long?)

data class BusinessMonthUiState(
    val month: YearMonth,
    val period: MonthPeriod,
    /** Datas aceitas num pagamento: do início do mês ao fim do 2º mês seguinte. */
    val paymentPeriod: MonthPeriod,
    val isOpen: Boolean,
    val plan: BusinessPlan,
    val result: BusinessResult,
    /** Nulo se o mês é de outra moeda. */
    val carriedCash: Long?,
    /** Caixa no fim do mês; nulo junto com [carriedCash]. */
    val endCash: Long?,
    /** Quanto falta quando nem o caixa cobre o mês; nulo se cobre. */
    val cashShortfall: Long?,
    val distributable: Long,
    /** [distributable] em real na cotação do mês; nulo em conta em real ou sem cotação. */
    val distributableBrl: Long?,
    /** O mês aberto está usando a cotação inicial. */
    val initialRate: Boolean,
    /** Cotação vigente, para conferir a de um pagamento; 0 se o mês é de outra moeda ou a conta é em real. */
    val currentRate: Long,
    /** Disponível do mês, nunca negativo. */
    val monthAvailable: Long,
    val withdrawnFraction: Float,
    /** Frações da barra: operacionais, dízimo, eletivos e disponível. */
    val split: List<Float>,
    val incomeLines: List<BusinessIncomeLine>,
    /** Soma das entradas menos a receita prevista. */
    val incomeDifference: Long,
    val incomeComplete: Boolean,
    val operational: List<BusinessItemLine>,
    val tithe: BusinessItemLine?,
    val elective: List<BusinessItemLine>,
    val withdrawalLines: List<BusinessWithdrawalLine>,
    val suggestedTax: Int?,
)

/** Mensagem de confirmação/erro mostrada dentro de um cartão. */
data class BusinessMonthFlash(val target: Target, val text: String, val error: Boolean = false) {
    enum class Target { INCOME, OPERATIONAL, TITHE, ELECTIVE, WITHDRAWALS }
}

/** Estimativa do que sai da conta para pagar uma conta em real; vazio sem cotação. */
fun estimatedAccountText(brlText: String, rate: Long): String =
    brlToAccount(parseMoney(brlText), rate).let { if (it > 0) plainNumber(it) else "" }

/** Cotação que saiu, a partir dos dois campos do pagamento; nula se faltar um deles. */
fun typedRate(brlText: String, amountText: String): Long? = effectiveRate(parseMoney(brlText), parseMoney(amountText))

/** A cotação de um pagamento, se for muito diferente da vigente; senão, nula. */
fun unusualPaymentRate(brlText: String, amountText: String, current: Long): Long? =
    typedRate(brlText, amountText)?.takeIf { isUnusualRate(it, current) }

/** Tela Mês da PJ sobre o mês selecionado no cabeçalho. */
class BusinessMonthViewModel(
    private val repository: BusinessRepository,
    selectedMonth: Flow<YearMonth>,
) : ViewModel() {

    val state: StateFlow<BusinessMonthUiState?> = combine(repository.books, selectedMonth) { books, month ->
        books?.let { toUiState(it, month) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun toUiState(books: BusinessBooks, month: YearMonth): BusinessMonthUiState? {
        val m = books.month(month) ?: return null
        val plan = m.plan
        val r = calculateBusinessMonth(m)
        val carried = carriedCash(books, month)
        val end = carried?.let { it + r.remaining }
        val distributable = r.remaining.coerceAtLeast(0)
        val available = r.available.coerceAtLeast(0)
        val parts = listOf(r.operationalTotal, r.tithe?.effective ?: 0L, r.electiveTotal, r.available)
            .map { it.coerceAtLeast(0) }
        val cap = maxOf(r.income, parts[0] + parts[1] + parts[2], 1L).toFloat()

        fun line(item: BusinessItem): BusinessItemLine {
            val payment = item.payment
            val brl = if (plan.isForeign) payment?.brlAmount else null
            return BusinessItemLine(item, brl, brl?.let { effectiveRate(it, payment!!.amount) })
        }

        return BusinessMonthUiState(
            month = month,
            period = MonthPeriod.calendar(month),
            paymentPeriod = MonthPeriod(month, month.atDay(1), month.plusMonths(2).atEndOfMonth()),
            isOpen = m.isOpen,
            plan = plan,
            result = r,
            carriedCash = carried,
            endCash = end,
            cashShortfall = end?.takeIf { r.remaining < 0 && it < 0 }?.let { -it },
            distributable = distributable,
            distributableBrl = if (plan.isForeign && plan.plannedRate > 0) accountToBrl(distributable, plan.plannedRate) else null,
            initialRate = m.isOpen && books.rate?.source == RateSource.INITIAL,
            currentRate = books.rate?.rate?.takeIf { plan.currency == books.open.plan.currency } ?: 0,
            monthAvailable = available,
            withdrawnFraction = when {
                available > 0 -> r.withdrawn.toFloat() / available
                r.withdrawn > 0 -> 1f
                else -> 0f
            },
            split = parts.map { it / cap },
            incomeLines = m.data.incomeEntries.sortedBy { it.date }.map {
                BusinessIncomeLine(it, if (plan.isForeign) accountToBrl(it.amount, it.noteRate) else null)
            },
            incomeDifference = m.data.incomeEntries.sumOf { it.amount } - plan.plannedIncome,
            incomeComplete = m.data.incomeComplete,
            operational = r.operational.map(::line),
            tithe = r.tithe?.let(::line),
            elective = r.elective.map(::line),
            withdrawalLines = m.data.withdrawals.sortedBy { it.date }.map {
                BusinessWithdrawalLine(it, if (plan.isForeign) effectiveRate(it.brlAmount, it.amount) else null)
            },
            suggestedTax = suggestedTaxBasisPoints(plan, r),
        )
    }

    private val _flash = MutableStateFlow<BusinessMonthFlash?>(null)
    val flash: StateFlow<BusinessMonthFlash?> = _flash.asStateFlow()

    fun clearFlash() { _flash.value = null }

    private fun fail(target: BusinessMonthFlash.Target, text: String): Boolean {
        _flash.value = BusinessMonthFlash(target, text, error = true)
        return false
    }

    /** Devolve true se a validação local passou (a tela fecha o formulário). */
    fun addIncome(name: String, amountText: String, rateText: String, date: LocalDate): Boolean {
        val s = state.value ?: return false
        val target = BusinessMonthFlash.Target.INCOME
        val amount = parseMoney(amountText)
        if (amount <= 0) return fail(target, "Digite um valor maior que zero.")
        val rate = if (s.plan.isForeign) parseRate(rateText) else RATE_SCALE
        if (rate <= 0) return fail(target, "Digite a cotação da nota.")
        launchSafely(target) {
            repository.saveIncomeEntry(
                s.month,
                BusinessIncomeEntry(UUID.randomUUID().toString(), name.trim().ifEmpty { "Entrada" }, amount, rate, date),
            )
            val hint = if (s.isOpen && !s.incomeComplete) {
                " Quando todas chegarem, marque \"receita completa\"; até lá vale a prevista."
            } else {
                ""
            }
            _flash.value = BusinessMonthFlash(target, "Entrada de ${money(amount, s.plan.currency)} adicionada.$hint")
        }
        return true
    }

    fun deleteIncome(entry: BusinessIncomeEntry) =
        launchSafely(BusinessMonthFlash.Target.INCOME) { repository.deleteIncomeEntry(entry.id) }

    fun setIncomeComplete(complete: Boolean) {
        val month = state.value?.month ?: return
        launchSafely(BusinessMonthFlash.Target.INCOME) { repository.setIncomeComplete(month, complete) }
    }

    /** Conta em real paga por conta em moeda estrangeira usa os dois textos; as demais, só [amountText]. */
    fun pay(item: BusinessItem, brlText: String, amountText: String, date: LocalDate): Boolean {
        val s = state.value ?: return false
        val target = targetOf(item.id)
        val brlAmount = if (item.brlAmount != null) parseMoney(brlText) else null
        if (brlAmount != null && brlAmount <= 0) return fail(target, "Digite o valor da conta em real.")
        val amount = parseMoney(amountText)
        if (amount <= 0) return fail(target, if (brlAmount != null) "Digite quanto saiu da conta." else "Digite o valor pago.")
        launchSafely(target) {
            repository.pay(BusinessPayment(s.month, item.id, amount, brlAmount, date))
            _flash.value = BusinessMonthFlash(target, "${item.name}: pagamento de ${money(amount, s.plan.currency)} registrado.")
        }
        return true
    }

    fun undoPayment(costId: String) {
        val month = state.value?.month ?: return
        launchSafely(targetOf(costId)) { repository.undoPayment(month, costId) }
    }

    /** Dispensa o custo só neste mês (vale zero) ou volta a cobrar. */
    fun setSkipped(item: BusinessItem, skipped: Boolean) {
        val month = state.value?.month ?: return
        val target = targetOf(item.id)
        launchSafely(target) {
            repository.setCostSkipped(month, item.id, skipped)
            // Relê o que foi salvo: o dízimo também muda quando um operacional é dispensado.
            val m = repository.books.first()?.month(month) ?: return@launchSafely
            val available = money(calculateBusinessMonth(m).available, m.plan.currency)
            _flash.value = BusinessMonthFlash(
                target,
                if (skipped) "${item.name}: dispensado em ${monthTitle(month)}. Disponível do mês agora: $available."
                else "${item.name}: volta a contar em ${monthTitle(month)}. Disponível do mês agora: $available.",
            )
        }
    }

    fun deleteWithdrawal(id: String) =
        launchSafely(BusinessMonthFlash.Target.WITHDRAWALS) { repository.deleteWithdrawal(id) }

    /** Leva para o plano do mês na tela a alíquota que o imposto pago representa. */
    fun applySuggestedTax() {
        val s = state.value ?: return
        val basisPoints = s.suggestedTax ?: return
        launchSafely(BusinessMonthFlash.Target.OPERATIONAL) {
            repository.updatePlan(s.month) { it.copy(taxBasisPointsOfNotes = basisPoints) }
        }
    }

    private fun targetOf(costId: String): BusinessMonthFlash.Target {
        val s = state.value
        return when {
            costId == TITHE_ID -> BusinessMonthFlash.Target.TITHE
            s?.elective?.any { it.item.id == costId } == true -> BusinessMonthFlash.Target.ELECTIVE
            else -> BusinessMonthFlash.Target.OPERATIONAL
        }
    }

    private fun launchSafely(target: BusinessMonthFlash.Target, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: NotEditableException) {
                _flash.value = BusinessMonthFlash(target, e.message ?: "Não foi possível salvar.", error = true)
            }
        }
    }
}
