package com.softwaremchaves.entraesai.ui.business

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.accountToBrl
import com.softwaremchaves.entraesai.domain.brlToAccount
import com.softwaremchaves.entraesai.domain.calculateBusinessMonth
import com.softwaremchaves.entraesai.domain.carriedCash
import com.softwaremchaves.entraesai.domain.effectiveRate
import com.softwaremchaves.entraesai.domain.isUnusualRate
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.parseRate
import com.softwaremchaves.entraesai.ui.money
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

/** Lançar da PJ: retiradas (distribuição de lucros) do mês selecionado, aberto ou fechado. */
class WithdrawalViewModel(private val repository: BusinessRepository, selectedMonth: Flow<YearMonth>) : ViewModel() {

    /** [rate]: cotação da conversão; nula em conta em real. */
    data class Row(val id: String, val name: String, val amount: Long, val brlAmount: Long, val rate: Long?, val date: LocalDate)

    data class Content(
        val currency: BusinessCurrency,
        val plannedRate: Long,
        /** Cotação vigente, para conferir a digitada; 0 se o mês é de outra moeda ou a conta é em real. */
        val currentRate: Long,
        /** Ainda dá para distribuir do mês (nunca negativo). */
        val fromMonth: Long,
        /** Do mês mais o caixa; nulo se o caixa não é conhecido. */
        val withCash: Long?,
        /** Retiradas do mês, mais recentes primeiro. */
        val withdrawals: List<Row>,
    )

    /** [content] nulo: a PJ não tem o mês selecionado. */
    data class UiState(val month: YearMonth, val content: Content?)

    /** Os dois lados da conversão: o que sai da conta e o que chega em real. */
    data class Conversion(val amount: Long, val brlAmount: Long)

    data class Flash(val text: String, val error: Boolean = false, val warn: Boolean = false)

    val state: StateFlow<UiState?> = combine(repository.books, selectedMonth) { books, month ->
        val m = books?.month(month)
        val content = if (books == null || m == null) {
            null
        } else {
            val r = calculateBusinessMonth(m)
            val foreign = m.plan.isForeign
            Content(
                currency = m.plan.currency,
                plannedRate = m.plan.plannedRate,
                currentRate = books.rate?.rate?.takeIf { m.plan.currency == books.open.plan.currency } ?: 0,
                fromMonth = r.remaining.coerceAtLeast(0),
                withCash = carriedCash(books, month)?.plus(r.remaining),
                withdrawals = m.data.withdrawals.sortedByDescending { it.date }.map {
                    val rate = if (foreign) effectiveRate(it.brlAmount, it.amount) else null
                    Row(it.id, it.name, it.amount, it.brlAmount, rate, it.date)
                },
            )
        }
        UiState(month, content)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _flash = MutableStateFlow<Flash?>(null)
    val flash: StateFlow<Flash?> = _flash.asStateFlow()

    fun clearFlash() { _flash.value = null }

    /**
     * O valor digitado fica exato e o outro sai da cotação; em conta em real os dois são iguais.
     * Nulo se o valor ou a cotação não valem.
     */
    fun convert(amountText: String, rateText: String, typedInBrl: Boolean, currency: BusinessCurrency): Conversion? {
        val typed = parseMoney(amountText)
        if (typed <= 0) return null
        if (currency == BusinessCurrency.BRL) return Conversion(typed, typed)
        val rate = parseRate(rateText)
        if (rate <= 0) return null
        val conversion = if (typedInBrl) {
            Conversion(brlToAccount(typed, rate), typed)
        } else {
            Conversion(typed, accountToBrl(typed, rate))
        }
        return conversion.takeIf { it.amount > 0 && it.brlAmount > 0 }
    }

    /** A cotação digitada, se for muito diferente da vigente; senão, nula. */
    fun unusualRate(rateText: String, current: Long): Long? = parseRate(rateText).takeIf { isUnusualRate(it, current) }

    /** Devolve true se os dados são válidos (a tela limpa o formulário). */
    fun save(amountText: String, rateText: String, typedInBrl: Boolean, name: String, date: LocalDate): Boolean {
        val current = state.value ?: return false
        val currency = current.content?.currency ?: return false
        val conversion = convert(amountText, rateText, typedInBrl, currency)
        if (conversion == null) {
            val text = if (currency == BusinessCurrency.BRL) "Digite um valor maior que zero." else "Digite o valor e a cotação."
            _flash.value = Flash(text, error = true)
            return false
        }
        val withdrawal = BusinessWithdrawal(
            UUID.randomUUID().toString(),
            name.trim().ifEmpty { "Distribuição de lucros" },
            conversion.amount,
            conversion.brlAmount,
            date,
        )
        _flash.value = null
        viewModelScope.launch {
            guarded {
                repository.saveWithdrawal(current.month, withdrawal)
                _flash.value = savedMessage(current.month)
            }
        }
        return true
    }

    /** Relê o que foi salvo e diz como ficaram o mês e o caixa. */
    private suspend fun savedMessage(month: YearMonth): Flash? {
        val books = repository.books.first() ?: return null
        val m = books.month(month) ?: return null
        val r = calculateBusinessMonth(m)
        val cash = carriedCash(books, month)?.plus(r.remaining)
        val currency = m.plan.currency
        val estimate = if (r.incomeConfirmed) "" else " É uma estimativa: a receita do mês ainda não está completa."
        return when {
            cash != null && cash < 0 -> Flash("Salvo, mas faltam ${money(-cash, currency)} no caixa.$estimate", error = true)
            r.remaining < 0 -> Flash("Salvo. Este mês usa ${money(-r.remaining, currency)} do caixa.$estimate", warn = true)
            else -> Flash("Salvo. Do mês, ainda dá para distribuir ${money(r.remaining, currency)}.$estimate")
        }
    }

    fun delete(id: String) {
        clearFlash()
        viewModelScope.launch { guarded { repository.deleteWithdrawal(id) } }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: NotEditableException) {
            _flash.value = Flash(e.message ?: "Mês fechado.", error = true)
        }
    }
}
