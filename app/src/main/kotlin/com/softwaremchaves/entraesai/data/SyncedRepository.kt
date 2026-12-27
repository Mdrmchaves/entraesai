package com.softwaremchaves.entraesai.data

import androidx.room.withTransaction
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.BankFixedCostEntity
import com.softwaremchaves.entraesai.data.db.BusinessCostEntity
import com.softwaremchaves.entraesai.data.db.CardFixedCostEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.VariableCategoryEntity
import com.softwaremchaves.entraesai.data.sync.RowAccess
import com.softwaremchaves.entraesai.data.sync.SyncClock
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.Proposal
import com.softwaremchaves.entraesai.domain.sync.proposeDelete
import com.softwaremchaves.entraesai.domain.sync.proposeEdit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Como uma linha é gravada (decisão 8): [put] devolve a linha a gravar (ou nulo se nada muda) e
 * [drop] a lápide de uma linha que saiu (ou nulo se não deve sumir).
 */
interface WritePolicy {
    suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E?
    suspend fun <E : SyncedRow<E>> drop(existing: E): E?
}

/**
 * Gravação comum aos repositórios do PF e da PJ (decisão 8). Toda linha tem metadados de sync: editar grava hlc novo,
 * baseHlc = versão anterior e dirty = 1; excluir grava uma lápide; gravar o mesmo conteúdo não grava nada.
 */
abstract class SyncedRepository(
    protected val db: AppDatabase,
    /** Avisa o agendador do sync depois de cada escrita local (default: nada; o app não pareado não muda). */
    private val onLocalChange: () -> Unit,
) {
    private val budgetDao = db.budgetDao()
    protected val clock = SyncClock(budgetDao)

    /** Papel deste aparelho no orçamento compartilhado; nulo se não está pareado. */
    val syncRole: Flow<DeviceRole?> = budgetDao.observeSyncRole().distinctUntilChanged()

    protected suspend fun isMember(): Boolean = budgetDao.syncAccount()?.role == DeviceRole.MEMBER

    /** Transação de escrita; só depois do commit avisa que há o que sincronizar. */
    protected suspend fun <T> write(block: suspend () -> T): T = db.withTransaction { block() }.also { onLocalChange() }

    // ---------- Política de gravação ----------

    /** Edição do usuário (ou importação de backup): hlc novo, suja, sem regravar o que não mudou. */
    protected val edit: WritePolicy = object : WritePolicy {
        override suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E? {
            if (existing != null && !existing.sync.deleted && existing.withSync(SyncMeta.NONE) == content.withSync(SyncMeta.NONE)) return null
            return content.withSync(SyncMeta(clock.tick(), existing?.sync?.hlc, deleted = false, dirty = true))
        }

        override suspend fun <E : SyncedRow<E>> drop(existing: E): E? =
            if (existing.sync.deleted) null
            else existing.withSync(SyncMeta(clock.tick(), existing.sync.hlc, deleted = true, dirty = true))
    }

    /**
     * Seed (dirty = false) e fechamento automático de mês (dirty = true): hlc mínimo, para nunca vencerem uma edição
     * real, e só se a linha ainda não existe (a versão do servidor pode ter chegado antes; apagada, não ressuscita).
     */
    protected fun insertOnly(dirty: Boolean): WritePolicy = object : WritePolicy {
        override suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E? =
            if (existing != null) null else content.withSync(SyncMeta(Hlc.MIN, baseHlc = null, deleted = false, dirty = dirty))

        override suspend fun <E : SyncedRow<E>> drop(existing: E): E? = null
    }

    /**
     * Membro (decisão 8): o plano não é gravado, vira proposta. Para cada linha que o diff mudaria grava (ou substitui) a
     * proposta do aparelho para aquele item, como edição local. Itens iguais ao plano oficial não geram nada.
     */
    protected inner class ProposePolicy(val deviceId: String, val deviceName: String) : WritePolicy {
        var created = 0

        override suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E? {
            if (existing != null && !existing.sync.deleted && comparable(existing) == comparable(content)) return null
            val proposed = RowAccess.recordOf(content.withSync(SyncMeta.NONE))
            val current = existing?.let { RowAccess.recordOf(it) }
            save(proposeEdit(proposed.key, current, deviceId, proposed.payload!!))
            return null
        }

        override suspend fun <E : SyncedRow<E>> drop(existing: E): E? {
            if (!existing.sync.deleted) save(proposeDelete(RowAccess.recordOf(existing), deviceId))
            return null
        }

        private suspend fun save(p: Proposal) {
            val old = budgetDao.proposalRow(p.key)
            val content = ProposalEntity(p.key, p.targetKey, p.proposerDeviceId, deviceName, p.baseHlc, p.deleted, p.payload, p.status, SyncMeta.NONE)
            if (old != null && !old.sync.deleted && old.withSync(SyncMeta.NONE) == content) return
            budgetDao.upsertProposals(listOf(content.withSync(SyncMeta(clock.tick(), old?.sync?.hlc, deleted = false, dirty = true))))
            created++
        }
    }

    /** Conteúdo sem metadados e sem posição: remover um item reordena os de baixo, e isso não é uma proposta. */
    @Suppress("UNCHECKED_CAST")
    private fun <E : SyncedRow<E>> comparable(row: E): E = when (row) {
        is BankFixedCostEntity -> row.copy(position = 0)
        is CardFixedCostEntity -> row.copy(position = 0)
        is VariableCategoryEntity -> row.copy(position = 0)
        is BusinessCostEntity -> row.copy(position = 0)
        else -> row
    }.withSync(SyncMeta.NONE) as E

    /** Política do plano: a de edição, ou propostas se este aparelho é membro. */
    protected suspend fun planPolicy(policy: WritePolicy): WritePolicy {
        val account = budgetDao.syncAccount()
        if (policy !== edit || account?.role != DeviceRole.MEMBER) return policy
        return ProposePolicy(clock.deviceId(), account.deviceName)
    }

    protected suspend fun <E : SyncedRow<E>> put(policy: WritePolicy, existing: E?, content: E, upsert: suspend (List<E>) -> Unit) {
        policy.put(existing, content)?.let { upsert(listOf(it)) }
    }

    protected suspend fun <E : SyncedRow<E>> drop(policy: WritePolicy, existing: E?, upsert: suspend (List<E>) -> Unit) {
        if (existing != null) policy.drop(existing)?.let { upsert(listOf(it)) }
    }

    /** Diff item a item: novo ou mudado grava, sumido vira lápide, igual não faz nada. */
    protected suspend fun <E : SyncedRow<E>> putList(
        policy: WritePolicy,
        existing: List<E>,
        wanted: List<E>,
        id: (E) -> String,
        upsert: suspend (List<E>) -> Unit,
    ) {
        val byId = existing.associateBy(id)
        val wantedIds = wanted.mapTo(HashSet(), id)
        val out = ArrayList<E>()
        wanted.forEach { policy.put(byId[id(it)], it)?.let(out::add) }
        existing.filter { id(it) !in wantedIds }.forEach { policy.drop(it)?.let(out::add) }
        if (out.isNotEmpty()) upsert(out)
    }
}
