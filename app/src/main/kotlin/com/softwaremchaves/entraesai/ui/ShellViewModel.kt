package com.softwaremchaves.entraesai.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Perfil (PF ou PJ) e mês selecionados no cabeçalho, compartilhados pelas abas.
 * Cada perfil lembra o próprio mês; sem escolha explícita, acompanha o mês aberto dele.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModel(
    repository: BudgetRepository,
    private val businessRepository: BusinessRepository,
    private val prefs: UiPrefs,
) : ViewModel() {

    data class Header(
        val month: YearMonth,
        val period: MonthPeriod,
        val isOpen: Boolean,
        val hasPrevious: Boolean,
        val hasNext: Boolean,
    )

    /** Navegação de um perfil: lista de meses, o mês aberto e a escolha atual.
     * No PF o aberto pode não ser o último da lista: o outro aparelho pode ter virado o mês antes (sync). */
    private inner class MonthNavigator(monthList: Flow<List<YearMonth>>, openMonth: Flow<YearMonth?>) {
        private val chosen = MutableStateFlow<YearMonth?>(null)
        val months: StateFlow<List<YearMonth>> = monthList.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        private val open: StateFlow<YearMonth?> = openMonth.stateIn(viewModelScope, SharingStarted.Eagerly, null)
        val selected: StateFlow<YearMonth?> = combine(chosen, open, months) { chosen, open, list ->
            chosen?.takeIf { it in list } ?: open
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        fun step(delta: Int) {
            val list = months.value
            val i = list.indexOf(selected.value)
            if (i < 0) return
            list.getOrNull(i + delta)?.let { chosen.value = if (it == open.value) null else it }
        }
    }

    private val personal = MonthNavigator(repository.monthList, repository.openMonth)
    private val business = MonthNavigator(
        businessRepository.books.map { books -> books?.months?.map { it.month }.orEmpty() },
        businessRepository.books.map { it?.open?.month },
    )

    /** Ponto na aba Plano: o dono tem propostas esperando. */
    val planBadge: StateFlow<Boolean> = combine(repository.syncRole, repository.pendingProposalCount) { role, n ->
        role == DeviceRole.OWNER && n > 0
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val personalMonth: StateFlow<YearMonth?> get() = personal.selected
    val businessMonth: StateFlow<YearMonth?> get() = business.selected

    val businessEnabled: StateFlow<Boolean> = businessRepository.enabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val businessSelected = MutableStateFlow(prefs.businessSelected)

    /** Verdadeiro quando as abas mostram a PJ. */
    val showBusiness: StateFlow<Boolean> = combine(businessEnabled, businessSelected) { enabled, selected -> enabled && selected }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Conflitos resolvidos pelo sync e ainda não vistos, para o banner do Mês da PJ (a lista é a mesma do PF). */
    val conflictCount: StateFlow<Int> = repository.unresolvedConflictCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val header: StateFlow<Header?> = showBusiness.flatMapLatest { business ->
        if (business) businessHeader else personalHeader(repository)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun personalHeader(repository: BudgetRepository): Flow<Header?> = personal.selected.filterNotNull()
        .flatMapLatest { month -> repository.monthState(month).filterNotNull() }
        .combine(personal.months) { state, list -> headerOf(state.month, state.period, state.isOpen, list) }

    private val businessHeader: Flow<Header?>
        get() = combine(business.selected.filterNotNull(), business.months) { month, list ->
            headerOf(month, MonthPeriod.calendar(month), month == list.lastOrNull(), list)
        }

    private fun headerOf(month: YearMonth, period: MonthPeriod, isOpen: Boolean, list: List<YearMonth>): Header {
        val i = list.indexOf(month)
        return Header(month, period, isOpen, hasPrevious = i > 0, hasNext = i in 0 until list.lastIndex)
    }

    fun previous() = current().step(-1)
    fun next() = current().step(+1)
    private fun current() = if (showBusiness.value) business else personal

    fun selectBusiness(selected: Boolean) {
        businessSelected.value = selected
        prefs.businessSelected = selected
    }

    /** Ligar já leva para a PJ; desligar volta para a PF sem apagar nada. */
    fun setBusinessEnabled(enabled: Boolean) {
        viewModelScope.launch {
            businessRepository.setEnabled(enabled, LocalDate.now())
            selectBusiness(enabled)
        }
    }
}
