package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.db.BudgetDao
import com.softwaremchaves.entraesai.data.db.SyncStateEntity
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.HlcClock
import java.util.UUID

/**
 * Relógio do aparelho sobre a tabela sync_state. Sempre lê e grava o último HLC no banco (não guarda estado
 * em memória), então o repositório e o SyncStore podem ter cada um a sua instância sem gerar HLCs repetidos.
 * Chamar dentro de uma transação: o último HLC é gravado junto com a edição que o usou.
 */
class SyncClock(private val dao: BudgetDao, private val now: () -> Long = System::currentTimeMillis) {

    private suspend fun load(): SyncStateEntity =
        dao.syncState() ?: SyncStateEntity(deviceId = UUID.randomUUID().toString(), lastHlc = Hlc.MIN.encode())

    /** Id deste aparelho (criado na primeira vez que o banco é usado, ou pela migração 3 -> 4). */
    suspend fun deviceId(): String =
        dao.syncState()?.deviceId ?: load().also { dao.upsertSyncState(it) }.deviceId

    /** HLC para uma edição local. */
    suspend fun tick(): Hlc {
        val state = load()
        val clock = HlcClock(state.deviceId, now, Hlc.parse(state.lastHlc))
        val hlc = clock.tick()
        dao.upsertSyncState(state.copy(lastHlc = hlc.encode()))
        return hlc
    }

    /** Registra HLCs vistos de outros aparelhos, para que as próximas edições locais fiquem depois deles. */
    suspend fun observe(remotes: List<Hlc>) {
        val state = load()
        val clock = HlcClock(state.deviceId, now, Hlc.parse(state.lastHlc))
        remotes.forEach(clock::observe)
        dao.upsertSyncState(state.copy(lastHlc = clock.last.encode()))
    }
}
