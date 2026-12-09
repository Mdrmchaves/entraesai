package com.softwaremchaves.entraesai.data

import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.domain.sync.Conflict
import com.softwaremchaves.entraesai.domain.sync.Proposal
import com.softwaremchaves.entraesai.domain.sync.SyncRecord

/** Proposta do domínio a partir da linha. */
fun ProposalEntity.toProposal() = Proposal(targetKey, proposerDeviceId, proposalBaseHlc, proposalDeleted, payload, status)

/**
 * Conflito do domínio a partir do aviso, para usar [com.softwaremchaves.entraesai.domain.sync.canUndo] e `undo`.
 * O aviso não guarda o baseHlc do vencedor; quando o registro atual ainda é a versão vencedora (mesmo HLC e conteúdo),
 * o vencedor é o próprio registro atual, o que preserva a igualdade exigida por canUndo. Se o registro mudou, o
 * vencedor reconstruído nunca é igual ao atual e o conflito não pode mais ser desfeito.
 */
fun ConflictNoticeEntity.toConflict(current: SyncRecord?): Conflict {
    val rebuilt = SyncRecord(recordKey, kind, winnerHlc, null, winnerDeleted, winnerPayload)
    val winner = current?.takeIf { it.hlc == winnerHlc && it.deleted == winnerDeleted && it.payload == winnerPayload } ?: rebuilt
    return Conflict(winner, SyncRecord(recordKey, kind, loserHlc, null, loserDeleted, loserPayload))
}
