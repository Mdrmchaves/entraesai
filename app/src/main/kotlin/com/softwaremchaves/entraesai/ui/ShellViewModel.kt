package com.softwaremchaves.entraesai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * Mês selecionado no cabeçalho, compartilhado pelas abas Mês, Lançar e Plano.
 * Sem escolha explícita, acompanha o mês aberto (inclusive quando ele vira).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModel(repository: BudgetRepository) : ViewModel() {

    data class Header(
        val month: YearMonth,
        val period: MonthPeriod,
        val isOpen: Boolean,
        val hasPrevious: Boolean,
        val hasNext: Boolean,
    )

    private val chosen = MutableStateFlow<YearMonth?>(null)

    private val months: StateFlow<List<YearMonth>> =
        repository.monthList.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedMonth: StateFlow<YearMonth?> = combine(chosen, repository.openMonth, months) { chosen, open, list ->
        chosen?.takeIf { it in list } ?: open
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Ponto na aba Plano: o dono tem propostas esperando. */
    val planBadge: StateFlow<Boolean> = combine(repository.syncRole, repository.pendingProposalCount) { role, n ->
        role == DeviceRole.OWNER && n > 0
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val header: StateFlow<Header?> = selectedMonth.filterNotNull()
        .flatMapLatest { month -> repository.monthState(month).filterNotNull() }
        .combine(months) { state, list ->
            val i = list.indexOf(state.month)
            Header(state.month, state.period, state.isOpen, hasPrevious = i > 0, hasNext = i in 0 until list.lastIndex)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun previous() = step(-1)
    fun next() = step(+1)

    private fun step(delta: Int) {
        val list = months.value
        val i = list.indexOf(selectedMonth.value)
        list.getOrNull(i + delta)?.let { chosen.value = if (it == list.last()) null else it }
    }
}

