package com.softwaremchaves.entraesai.ui.business

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.CurrentRate
import com.softwaremchaves.entraesai.domain.INSS_ID
import com.softwaremchaves.entraesai.domain.TAX_ID
import com.softwaremchaves.entraesai.domain.calculateBusinessMonth
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.parsePercentBasisPoints
import com.softwaremchaves.entraesai.domain.parseRate
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Edição do plano da PJ no mês selecionado. Mês aberto: o plano atual; fechado: o snapshot do mês. */
class BusinessPlanViewModel(private val repository: BusinessRepository, selectedMonth: Flow<YearMonth>) : ViewModel() {

    data class Content(
        val isOpen: Boolean,
        val plan: BusinessPlan,
        val openingCash: Long,
        /** Imposto e INSS do mês, em real. */
        val taxBrl: Long,
        val inssBrl: Long,
        /** Dízimo calculado, na moeda da conta. 0 com o dízimo desligado. */
        val tithe: Long,
        /** Cotação vigente e de onde veio; nula no mês fechado e em conta em real. */
        val rate: CurrentRate?,
    )

    /** [content] nulo: a PJ não tem o mês selecionado. */
    data class UiState(val month: YearMonth, val content: Content?)

    val state: StateFlow<UiState?> = combine(repository.books, selectedMonth) { books, month ->
        val m = books?.month(month)
        val content = if (books == null || m == null) {
            null
        } else {
            val r = calculateBusinessMonth(m)
            fun inBrl(id: String) = r.operational.first { it.id == id }.let { it.brlAmount ?: it.amount }
            Content(m.isOpen, m.plan, books.openingCash, inBrl(TAX_ID), inBrl(INSS_ID), r.tithe?.amount ?: 0, books.rate.takeIf { m.isOpen })
        }
        UiState(month, content)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Aviso depois de trocar a moeda. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** Membro: a edição não muda o plano, vira proposta para o dono (decisão 8). */
    val isMember: StateFlow<Boolean> = repository.syncRole.map { it == DeviceRole.MEMBER }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _proposalSent = MutableStateFlow(false)
    val proposalSent: StateFlow<Boolean> = _proposalSent.asStateFlow()

    private fun write(block: suspend () -> Unit) {
        _error.value = null
        _notice.value = null
        _proposalSent.value = false
        viewModelScope.launch {
            try {
                block()
            } catch (e: NotEditableException) {
                _error.value = e.message
            }
        }
    }

    private fun update(change: (BusinessPlan) -> BusinessPlan) {
        val month = state.value?.month ?: return
        write { _proposalSent.value = repository.updatePlan(month, change) > 0 }
    }

    private fun amountOf(text: String) = parseMoney(text).coerceAtLeast(0)
    private fun percentOf(text: String) = parsePercentBasisPoints(text).coerceAtMost(10_000)

    fun changeCurrency(new: BusinessCurrency) {
        if (state.value?.content?.plan?.currency == new) return
        write {
            repository.changeCurrency(new)
            _notice.value = "Moeda trocada. Revise a receita prevista, a cotação, o caixa inicial e os custos."
        }
    }

    fun setPlannedIncome(text: String) = update { it.copy(plannedIncome = amountOf(text)) }
    fun setPlannedRate(text: String) {
        val month = state.value?.month ?: return
        val rate = parseRate(text)
        write { _proposalSent.value = repository.setPlannedRate(month, rate) > 0 }
    }
    fun setOpeningCash(text: String) {
        val amount = amountOf(text)
        write { _proposalSent.value = repository.setOpeningCash(amount) > 0 }
    }

    fun setTaxPercent(text: String) = update { it.copy(taxBasisPointsOfNotes = percentOf(text)) }
    fun setProLabore(text: String) = update { it.copy(grossProLabore = amountOf(text)) }
    fun setInssPercent(text: String) = update { it.copy(inssBasisPointsOfProLabore = percentOf(text)) }
    fun setTithe(enabled: Boolean) = update { it.copy(titheEnabled = enabled) }

    // ---- Custos (operacionais ou eletivos) ----
    private fun editList(elective: Boolean, change: (List<BusinessCost>) -> List<BusinessCost>) = update {
        if (elective) it.copy(electiveCosts = change(it.electiveCosts)) else it.copy(operationalCosts = change(it.operationalCosts))
    }

    private fun editCost(elective: Boolean, id: String, change: (BusinessCost) -> BusinessCost) =
        editList(elective) { list -> list.map { if (it.id == id) change(it) else it } }

    fun renameCost(elective: Boolean, id: String, name: String) = editCost(elective, id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    fun setCostAmount(elective: Boolean, id: String, text: String) = editCost(elective, id) { it.copy(amount = amountOf(text)) }
    fun setCostDay(elective: Boolean, id: String, text: String) =
        editCost(elective, id) { it.copy(day = text.trim().toIntOrNull()?.takeIf { d -> d in 1..31 }) }

    /** Troca a moeda do custo sem converter o número. */
    fun toggleCostCurrency(elective: Boolean, id: String) = editCost(elective, id) { it.copy(inBrl = !it.inBrl) }

    fun removeCost(elective: Boolean, id: String) = editList(elective) { list -> list.filterNot { it.id == id } }
    fun addCost(elective: Boolean) {
        val cost = BusinessCost(UUID.randomUUID().toString(), "Novo custo", 0, inBrl = true)
        editList(elective) { it + cost }
    }

    /** Membro: o custo novo só existe como proposta, então vai completo. */
    fun addCost(elective: Boolean, name: String, amountText: String, inBrl: Boolean) {
        val cost = BusinessCost(UUID.randomUUID().toString(), name.trim().ifEmpty { "Novo custo" }, amountOf(amountText), inBrl)
        editList(elective) { it + cost }
    }
}
