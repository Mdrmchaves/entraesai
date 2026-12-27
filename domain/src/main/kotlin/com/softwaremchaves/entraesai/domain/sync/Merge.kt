package com.softwaremchaves.entraesai.domain.sync

/*
 * Mesclagem por registro (decisão 8): vence a versão mais recente (HLC); excluir conta como edição.
 * A ordem é total, então o resultado não depende da ordem em que as versões chegam, e mesclar de novo a
 * mesma versão não muda nada. Com HLC igual (só acontece entre baselines), desempata pelo conteúdo.
 */

private val VERSION_ORDER = compareBy<SyncRecord>({ it.hlc }, { it.deleted }, { it.payload ?: "" })

/** Verdadeiro se [this] vence [other] na mesclagem. */
fun SyncRecord.beats(other: SyncRecord): Boolean = VERSION_ORDER.compare(this, other) > 0

/** Conflito resolvido: duas versões feitas sem que uma tenha visto a outra. */
data class Conflict(val winner: SyncRecord, val loser: SyncRecord) {
    init {
        require(winner.key == loser.key) { "conflito entre registros diferentes" }
    }

    val recordKey: String get() = winner.key
    val kind: RecordKind get() = winner.kind

    /** Chave determinística do aviso: detectar o mesmo conflito em dois aparelhos não duplica. */
    val noticeKey: String get() = conflictNoticeKey(recordKey, loser.hlc)
}

fun conflictNoticeKey(recordKey: String, loserHlc: Hlc): String = "conflict/$recordKey/${loserHlc.encode()}"

/**
 * Resultado de receber [remote] tendo [local] (a versão atual neste aparelho, nula se não existe).
 * @param apply versão a gravar localmente, ou nula se a local continua valendo.
 * @param conflict conflito a avisar, se houve.
 */
data class MergeResult(val apply: SyncRecord?, val conflict: Conflict?)

fun merge(local: SyncRecord?, remote: SyncRecord): MergeResult {
    if (local == null) return MergeResult(remote, null)
    require(local.key == remote.key) { "mesclagem entre registros diferentes" }
    if (local == remote) return MergeResult(null, null)
    return if (remote.beats(local)) {
        MergeResult(remote, conflictOrNull(winner = remote, loser = local))
    } else {
        MergeResult(null, conflictOrNull(winner = local, loser = remote))
    }
}

/**
 * Mesclagem num aparelho com papel [role]. Igual a [merge], com uma exceção: um baseline local de um tipo
 * que este aparelho não pode enviar (ex.: o snapshot de mês fechado que o celular do membro criou sozinho
 * na virada) é provisório e cede a qualquer baseline remoto. Sem isso, o membro poderia ficar para sempre
 * com o snapshot dele, que nunca chega ao servidor, enquanto os outros usam o do dono.
 */
fun mergeAs(role: DeviceRole, local: SyncRecord?, remote: SyncRecord): MergeResult {
    if (local != null && local != remote && local.hlc.isBaseline && remote.hlc.isBaseline && !role.canWrite(local.kind)) {
        return MergeResult(remote, null)
    }
    return merge(local, remote)
}

/**
 * Há conflito quando o vencedor não partiu da versão perdedora nem de algo mais novo que ela.
 * Não avisa quando o perdedor é baseline (seed/fechamento automático), quando os dois apagaram ou quando o
 * conteúdo é igual: nada se perdeu.
 */
private fun conflictOrNull(winner: SyncRecord, loser: SyncRecord): Conflict? {
    if (loser.hlc.isBaseline) return null
    if (winner.sameContentAs(loser)) return null
    val winnerSawLoser = winner.baseHlc != null && winner.baseHlc >= loser.hlc
    return if (winnerSawLoser) null else Conflict(winner, loser)
}

/** Aplica uma lista de versões recebidas, na ordem dada, sobre o estado local. Útil para testes e para o sync. */
fun mergeAll(
    local: Map<String, SyncRecord>,
    incoming: List<SyncRecord>,
    role: DeviceRole = DeviceRole.OWNER,
): MergeBatch {
    val state = local.toMutableMap()
    val applied = linkedMapOf<String, SyncRecord>()
    val conflicts = linkedMapOf<String, Conflict>()
    for (remote in incoming) {
        val result = mergeAs(role, state[remote.key], remote)
        result.apply?.let {
            state[it.key] = it
            applied[it.key] = it
        }
        result.conflict?.let { conflicts[it.noticeKey] = it }
    }
    return MergeBatch(state, applied.values.toList(), conflicts.values.toList())
}

/** @param state estado final; @param applied registros que mudaram; @param conflicts avisos a gravar (sem repetição). */
data class MergeBatch(val state: Map<String, SyncRecord>, val applied: List<SyncRecord>, val conflicts: List<Conflict>)

/** Desfazer só vale se a versão vencedora ainda é a atual (ninguém editou depois) e se o aparelho pode gravar o tipo. */
fun Conflict.canUndo(current: SyncRecord?, role: DeviceRole): Boolean =
    current != null && current == winner && role.canWrite(kind)

/**
 * Desfaz o conflito: grava a versão perdedora como uma nova edição a partir da atual.
 * Nulo se não pode mais desfazer (ver [canUndo]).
 */
fun Conflict.undo(current: SyncRecord?, role: DeviceRole, hlc: Hlc): SyncRecord? {
    if (!canUndo(current, role)) return null
    require(hlc > current!!.hlc) { "o HLC de desfazer deve ser posterior ao atual" }
    return SyncRecord(recordKey, kind, hlc, baseHlc = current.hlc, deleted = loser.deleted, payload = loser.payload)
}
