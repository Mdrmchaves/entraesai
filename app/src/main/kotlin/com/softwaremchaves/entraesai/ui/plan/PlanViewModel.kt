package com.softwaremchaves.entraesai.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.NotEditableException
import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.CardFixedCost
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.MAX_CLOSING_DAY
import com.softwaremchaves.entraesai.domain.MonthResult
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.calculateMonth
import com.softwaremchaves.entraesai.domain.parseMoney
import com.softwaremchaves.entraesai.domain.parsePercentBasisPoints
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import com.softwaremchaves.entraesai.domain.useActualAsPlanned
import com.softwaremchaves.entraesai.domain.withRemaining
import com.softwaremchaves.entraesai.ui.sync.describeProposal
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Edição do plano do mês selecionado. Mês aberto: o plano atual (vale também para os próximos).
 * Mês fechado: só o snapshot daquele mês. Cada alteração relê o plano salvo e grava numa transação.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModel(private val repository: BudgetRepository, selectedMonth: Flow<YearMonth>) : ViewModel() {

    data class UiState(val month: YearMonth, val isOpen: Boolean, val plan: Plan, val result: MonthResult)

    val state: StateFlow<UiState?> = selectedMonth.flatMapLatest { repository.monthState(it).filterNotNull() }.map { m ->
        UiState(m.month, m.isOpen, m.plan, calculateMonth(m.plan, m.data))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Edição recusada (dia de fechamento inválido etc.). */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Confirmação de "usar gastos do mês como previsto". */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** "Proposta enviada ao dono": a edição de um membro não muda o plano, vira proposta. */
    private val _proposalSent = MutableStateFlow(false)
    val proposalSent: StateFlow<Boolean> = _proposalSent.asStateFlow()

    /** Item de proposta pronto para a tela. */
    data class ProposalItem(
        val key: String,
        val description: String,
        val proposer: String,
        val stale: Boolean,
        val status: ProposalStatus,
    )

    private val role = repository.syncRole.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val isMember: StateFlow<Boolean> = role.map { it == DeviceRole.MEMBER }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private fun BudgetRepository.ProposalView.toItem() = ProposalItem(
        proposal.key,
        describeProposal(proposal.targetKey, currentPayload, proposal.payload, businessCurrency),
        proposal.proposerName.ifBlank { "outro aparelho" },
        isStale,
        proposal.status,
    )

    /** Dono: propostas esperando decisão. */
    val pendingProposals: StateFlow<List<ProposalItem>> = combine(repository.proposals, role) { views, r ->
        if (r != DeviceRole.OWNER) emptyList() else views.filter { it.proposal.status == ProposalStatus.PENDING }.map { it.toItem() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Membro: as propostas deste aparelho, pendentes e decididas. */
    val myProposals: StateFlow<List<ProposalItem>> = combine(repository.proposals, role) { views, r ->
        if (r != DeviceRole.MEMBER) emptyList() else views.filter { it.mine }.map { it.toItem() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun decide(action: suspend () -> Unit) {
        _error.value = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: NotEditableException) {
                _error.value = e.message
            }
        }
    }

    fun approve(key: String) = decide { repository.approveProposal(key) }
    fun reject(key: String) = decide { repository.rejectProposal(key) }

    /** Membro: "Cancelar" (pendente) e "OK" (decidida) fazem a mesma coisa: apagam a proposta. */
    fun dismiss(key: String) = decide { repository.dismissProposal(key) }

    private fun update(change: (Plan) -> Plan) {
        _error.value = null
        _notice.value = null
        _proposalSent.value = false
        val month = state.value?.month ?: return
        viewModelScope.launch {
            try {
                if (repository.updatePlan(month, change) > 0) _proposalSent.value = true
            } catch (e: NotEditableException) {
                _error.value = e.message
            }
        }
    }

    // ---- Receita e alocações ----
    fun setPlannedIncome(text: String) = update { it.copy(plannedIncome = parseMoney(text).coerceAtLeast(0)) }
    fun setOfferingPercent(text: String) = update { it.copy(offeringBasisPointsOfIncome = parsePercentBasisPoints(text)) }
    fun setSavings(text: String) = update { it.copy(savings = parseMoney(text).coerceAtLeast(0)) }
    fun setLeisure(text: String) = update { it.copy(leisure = parseMoney(text).coerceAtLeast(0)) }
    fun setCashReserve(text: String) = update { it.copy(cashReserve = parseMoney(text).coerceAtLeast(0)) }

    /** Dia de fechamento (1..28); vazio = fim do mês. Só no mês aberto (vale daqui para frente). */
    fun setClosingDay(text: String) {
        val day = text.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
        if (text.isNotBlank() && (day == null || day !in 1..MAX_CLOSING_DAY)) {
            _error.value = "O dia de fechamento vai de 1 a $MAX_CLOSING_DAY (vazio = fim do mês)."
            return
        }
        update { it.copy(closingDay = day) }
    }

    // ---- Fixos no extrato ----
    private fun editBank(id: String, change: (BankFixedCost) -> BankFixedCost) =
        update { p -> p.copy(bankFixedCosts = p.bankFixedCosts.map { if (it.id == id) change(it) else it }) }

    fun renameBank(id: String, name: String) = editBank(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    fun setBankAmount(id: String, text: String) = editBank(id) { it.copy(amount = parseMoney(text).coerceAtLeast(0)) }
    fun setBankDay(id: String, text: String) = editBank(id) { it.copy(day = text.trim().toIntOrNull()?.takeIf { d -> d in 1..31 }) }
    fun removeBank(id: String) = update { p -> p.copy(bankFixedCosts = p.bankFixedCosts.filterNot { it.id == id }) }
    fun addBank() = update { it.copy(bankFixedCosts = it.bankFixedCosts + BankFixedCost(newId(), "Novo fixo", 0)) }

    /** Membro: o item novo só existe como proposta, então o nome e o valor vão juntos. */
    fun addBank(name: String, amountText: String) = update {
        it.copy(bankFixedCosts = it.bankFixedCosts + BankFixedCost(newId(), name.trim().ifEmpty { "Novo fixo" }, parseMoney(amountText).coerceAtLeast(0)))
    }

    // ---- Fixos no cartão ----
    private fun editCard(id: String, change: (CardFixedCost) -> CardFixedCost) =
        update { p -> p.copy(cardFixedCosts = p.cardFixedCosts.map { if (it.id == id) change(it) else it }) }

    fun renameCard(id: String, name: String) = editCard(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    fun setCardAmount(id: String, text: String) = editCard(id) { it.copy(amount = parseMoney(text).coerceAtLeast(0)) }
    fun removeCard(id: String) = update { p -> p.copy(cardFixedCosts = p.cardFixedCosts.filterNot { it.id == id }) }
    fun addCard() = update { it.copy(cardFixedCosts = it.cardFixedCosts + CardFixedCost(newId(), "Novo fixo", 0)) }

    fun addCard(name: String, amountText: String) = update {
        it.copy(cardFixedCosts = it.cardFixedCosts + CardFixedCost(newId(), name.trim().ifEmpty { "Novo fixo" }, parseMoney(amountText).coerceAtLeast(0)))
    }

    // ---- Parcelas ----
    private fun editInstallment(id: String, change: (Installment) -> Installment) =
        update { p -> p.copy(installments = p.installments.map { if (it.id == id) change(it) else it }) }

    fun renameInstallment(id: String, name: String) = editInstallment(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    fun setInstallmentAmount(id: String, text: String) = editInstallment(id) { it.copy(amount = parseMoney(text).coerceAtLeast(0)) }

    /** "Restam": vazio = sem fim. */
    fun setInstallmentRemaining(id: String, text: String) {
        val month = state.value?.month ?: return
        val remaining = text.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()?.coerceAtLeast(0)
        if (text.isNotBlank() && remaining == null) return
        editInstallment(id) { it.withRemaining(month, remaining) }
    }

    fun removeInstallment(id: String) = update { p -> p.copy(installments = p.installments.filterNot { it.id == id }) }
    fun addInstallment() {
        val month = state.value?.month ?: return
        update { it.copy(installments = it.installments + Installment(newId(), "Nova parcela", 0, month, 1)) }
    }

    // ---- Variáveis ----
    fun setPlannedVariable(id: String, text: String) =
        update { p -> p.copy(variableCategories = p.variableCategories.map { if (it.id == id) it.copy(planned = parseMoney(text).coerceAtLeast(0)) else it }) }

    fun useActualAsPlanned() {
        viewModelScope.launch {
            val month = state.value?.month ?: return@launch
            val m = repository.monthState(month).filterNotNull().first()
            _proposalSent.value = false
            if (repository.updatePlan(month) { useActualAsPlanned(it, m.data) } > 0) _proposalSent.value = true
            else _notice.value = "Previsto atualizado com os gastos do mês."
        }
    }

    private fun newId() = UUID.randomUUID().toString()
}
