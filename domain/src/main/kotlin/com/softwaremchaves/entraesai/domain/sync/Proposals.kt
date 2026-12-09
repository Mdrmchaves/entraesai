package com.softwaremchaves.entraesai.domain.sync

/*
 * Propostas de edição do plano (decisão 8, revista em 09/12/2026). O membro não grava registros PLAN:
 * a edição dele vira uma proposta, que só passa a valer quando o dono aprova. Parcelas não passam por aqui.
 * O :app serializa a Proposal como payload de um registro RecordKind.PROPOSAL com chave [proposalKey].
 */

enum class ProposalStatus { PENDING, APPROVED, REJECTED }

/**
 * @param targetKey registro PLAN que o membro quer mudar.
 * @param baseHlc versão do item que o membro via ao propor (nula se é um item novo).
 * @param deleted verdadeiro se a proposta é excluir o item.
 * @param payload conteúdo proposto (nulo quando [deleted]).
 */
data class Proposal(
    val targetKey: String,
    val proposerDeviceId: String,
    val baseHlc: Hlc?,
    val deleted: Boolean,
    val payload: String?,
    val status: ProposalStatus = ProposalStatus.PENDING,
) {
    init {
        require(deleted == (payload == null)) { "proposta de exclusão não tem conteúdo e as outras têm" }
    }

    val key: String get() = proposalKey(targetKey, proposerDeviceId)

    /** O item mudou depois da proposta: o dono é avisado antes de aprovar. */
    fun isStale(current: SyncRecord?): Boolean = current?.hlc != baseHlc
}

/** Uma proposta por (item, aparelho): editar de novo o mesmo item substitui a pendente. */
fun proposalKey(targetKey: String, proposerDeviceId: String): String = "proposal/$targetKey/$proposerDeviceId"

/** Proposta de um membro para o item [current] (nulo se é um item novo). */
fun proposeEdit(targetKey: String, current: SyncRecord?, proposerDeviceId: String, payload: String): Proposal {
    require(current == null || current.kind == RecordKind.PLAN) { "só itens do plano passam por proposta" }
    return Proposal(targetKey, proposerDeviceId, current?.hlc, deleted = false, payload = payload)
}

fun proposeDelete(current: SyncRecord, proposerDeviceId: String): Proposal {
    require(current.kind == RecordKind.PLAN) { "só itens do plano passam por proposta" }
    return Proposal(current.key, proposerDeviceId, current.hlc, deleted = true, payload = null)
}

/**
 * Dono aprova: grava o conteúdo proposto como edição dele, a partir da versão atual.
 * Devolve a nova versão do item e a proposta marcada como aprovada.
 */
fun Proposal.approve(current: SyncRecord?, hlc: Hlc): Pair<SyncRecord, Proposal> {
    check(status == ProposalStatus.PENDING) { "proposta já decidida" }
    require(current == null || hlc > current.hlc) { "o HLC da aprovação deve ser posterior ao atual" }
    val record = SyncRecord(targetKey, RecordKind.PLAN, hlc, baseHlc = current?.hlc, deleted = deleted, payload = payload)
    return record to copy(status = ProposalStatus.APPROVED)
}

fun Proposal.reject(): Proposal {
    check(status == ProposalStatus.PENDING) { "proposta já decidida" }
    return copy(status = ProposalStatus.REJECTED)
}
