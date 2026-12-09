package com.softwaremchaves.entraesai.data.sync

import androidx.room.withTransaction
import com.softwaremchaves.entraesai.data.db.AllocationMarkEntity
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.BankFixedCostEntity
import com.softwaremchaves.entraesai.data.db.BillPaymentEntity
import com.softwaremchaves.entraesai.data.db.BillSkipEntity
import com.softwaremchaves.entraesai.data.db.CardFixedCostEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.ExpenseEntity
import com.softwaremchaves.entraesai.data.db.IncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.InstallmentEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.PlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.data.db.SCOPE_CURRENT
import com.softwaremchaves.entraesai.data.db.SyncAccountEntity
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.VariableCategoryEntity
import com.softwaremchaves.entraesai.domain.sync.Conflict
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.MergeBatch
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.mergeAll

/**
 * Ponte entre o banco e o motor de sync (usado pela fase 4): exporta as linhas sujas como [SyncRecord],
 * marca como enviadas e aplica o que veio do servidor. Quem decide qual versão vale é o :domain (mergeAll).
 */
class SyncStore(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val sealer: SecretSealer = KeystoreSecretSealer(),
) : LocalSyncStore {
    private val dao = db.budgetDao()
    private val clock = SyncClock(dao, now)

    /** Todas as linhas sujas (inclui lápides), de todas as tabelas sincronizáveis. */
    override suspend fun pending(): List<SyncRecord> = db.withTransaction {
        buildList {
            dao.dirtyPlanSettings().forEach { add(SyncCodec.record(it)) }
            dao.dirtyBankFixedCosts().forEach { add(SyncCodec.record(it)) }
            dao.dirtyCardFixedCosts().forEach { add(SyncCodec.record(it)) }
            dao.dirtyVariableCategories().forEach { add(SyncCodec.record(it)) }
            dao.dirtyInstallments().forEach { add(SyncCodec.record(it)) }
            dao.dirtyClosedMonths().forEach { add(SyncCodec.record(it)) }
            dao.dirtyIncomeEntries().forEach { add(SyncCodec.record(it)) }
            dao.dirtyExpenses().forEach { add(SyncCodec.record(it)) }
            dao.dirtyBillPayments().forEach { add(SyncCodec.record(it)) }
            dao.dirtyBillSkips().forEach { add(SyncCodec.record(it)) }
            dao.dirtyAllocationMarks().forEach { add(SyncCodec.record(it)) }
            dao.dirtyMonthStatuses().forEach { add(SyncCodec.record(it)) }
            dao.dirtyProposals().forEach { add(SyncCodec.record(it)) }
            dao.dirtyConflictNotices().forEach { add(SyncCodec.record(it)) }
        }
    }

    /** dirty = 0 só onde a linha ainda tem aquele mesmo hlc (uma edição feita durante o envio continua na fila). */
    override suspend fun markPushed(records: List<SyncRecord>) = db.withTransaction {
        for (r in records) {
            when (val k = SyncCodec.parseKey(r.key)) {
                is RowKey.PlanSettings -> dao.markPlanSettingsPushed(k.scope, r.hlc)
                is RowKey.Bank -> dao.markBankFixedCostPushed(k.scope, k.id, r.hlc)
                is RowKey.Card -> dao.markCardFixedCostPushed(k.scope, k.id, r.hlc)
                is RowKey.Category -> dao.markVariableCategoryPushed(k.scope, k.id, r.hlc)
                is RowKey.Installment -> dao.markInstallmentPushed(k.scope, k.id, r.hlc)
                is RowKey.ClosedMonth -> dao.markClosedMonthPushed(k.month, r.hlc)
                is RowKey.Income -> dao.markIncomeEntryPushed(k.id, r.hlc)
                is RowKey.Expense -> dao.markExpensePushed(k.id, r.hlc)
                is RowKey.BillPayment -> dao.markBillPaymentPushed(k.month, k.fixedCostId, r.hlc)
                is RowKey.BillSkip -> dao.markBillSkipPushed(k.month, k.fixedCostId, r.hlc)
                is RowKey.AllocationMark -> dao.markAllocationMarkPushed(k.month, k.allocation, r.hlc)
                is RowKey.MonthStatus -> dao.markMonthStatusPushed(k.month, r.hlc)
                is RowKey.Proposal -> dao.markProposalPushed(k.key, r.hlc)
                is RowKey.ConflictNotice -> dao.markConflictNoticePushed(k.key, r.hlc)
                null -> Unit
            }
        }
    }

    /** Versão local de uma chave, incluindo lápide; nulo se não existe (ou a chave é desconhecida). */
    suspend fun localRecord(key: String): SyncRecord? = db.withTransaction { row(key)?.let(::recordOf) }

    /**
     * Aplica versões vindas do servidor numa transação: mescla com o :domain, grava só as que venceram (dirty = 0,
     * com hlc/baseHlc/deleted do remoto), avança o relógio e grava um aviso de conflito (dirty = 1) para cada
     * conflito que ainda não tem aviso. Chaves desconhecidas (versão futura) e payloads ilegíveis são ignorados.
     */
    suspend fun applyRemote(records: List<SyncRecord>, role: DeviceRole): MergeBatch = db.withTransaction {
        val incoming = records.filter { SyncCodec.isApplicable(it) }
        val rows = HashMap<String, SyncedRow<*>>()
        for (key in incoming.map { it.key }.distinct()) row(key)?.let { rows[key] = it }
        val batch = mergeAll(rows.mapValues { recordOf(it.value) }, incoming, role)

        for (applied in batch.applied) SyncCodec.toEntity(applied, rows[applied.key], now())?.let { write(it) }
        clock.observe(incoming.map { it.hlc })
        for (conflict in batch.conflicts) {
            if (dao.conflictNoticeRow(conflict.noticeKey) == null) write(noticeOf(conflict))
        }
        batch
    }

    private suspend fun noticeOf(c: Conflict) = ConflictNoticeEntity(
        key = c.noticeKey, recordKey = c.recordKey, kind = c.kind,
        winnerHlc = c.winner.hlc, winnerDeleted = c.winner.deleted, winnerPayload = c.winner.payload,
        loserHlc = c.loser.hlc, loserDeleted = c.loser.deleted, loserPayload = c.loser.payload,
        resolved = false,
        sync = SyncMeta(clock.tick(), baseHlc = null, deleted = false, dirty = true),
    )

    private suspend fun row(key: String): SyncedRow<*>? = when (val k = SyncCodec.parseKey(key)) {
        is RowKey.PlanSettings -> dao.planSettingsRow(k.scope)
        is RowKey.Bank -> dao.bankFixedCostRow(k.scope, k.id)
        is RowKey.Card -> dao.cardFixedCostRow(k.scope, k.id)
        is RowKey.Category -> dao.variableCategoryRow(k.scope, k.id)
        is RowKey.Installment -> dao.installmentRow(k.scope, k.id)
        is RowKey.ClosedMonth -> dao.closedMonthRow(k.month)
        is RowKey.Income -> dao.incomeEntryRow(k.id)
        is RowKey.Expense -> dao.expenseRow(k.id)
        is RowKey.BillPayment -> dao.billPaymentRow(k.month, k.fixedCostId)
        is RowKey.BillSkip -> dao.billSkipRow(k.month, k.fixedCostId)
        is RowKey.AllocationMark -> dao.allocationMarkRow(k.month, k.allocation)
        is RowKey.MonthStatus -> dao.monthStatusRow(k.month)
        is RowKey.Proposal -> dao.proposalRow(k.key)
        is RowKey.ConflictNotice -> dao.conflictNoticeRow(k.key)
        null -> null
    }

    private fun recordOf(row: SyncedRow<*>): SyncRecord = when (row) {
        is PlanSettingsEntity -> SyncCodec.record(row)
        is BankFixedCostEntity -> SyncCodec.record(row)
        is CardFixedCostEntity -> SyncCodec.record(row)
        is VariableCategoryEntity -> SyncCodec.record(row)
        is InstallmentEntity -> SyncCodec.record(row)
        is ClosedMonthEntity -> SyncCodec.record(row)
        is IncomeEntryEntity -> SyncCodec.record(row)
        is ExpenseEntity -> SyncCodec.record(row)
        is BillPaymentEntity -> SyncCodec.record(row)
        is BillSkipEntity -> SyncCodec.record(row)
        is AllocationMarkEntity -> SyncCodec.record(row)
        is MonthStatusEntity -> SyncCodec.record(row)
        is ProposalEntity -> SyncCodec.record(row)
        is ConflictNoticeEntity -> SyncCodec.record(row)
        else -> error("Linha de tipo desconhecido: ${row::class}")
    }

    private suspend fun write(row: SyncedRow<*>) {
        when (row) {
            is PlanSettingsEntity -> dao.upsertPlanSettings(listOf(row))
            is BankFixedCostEntity -> dao.upsertBankFixedCosts(listOf(row))
            is CardFixedCostEntity -> dao.upsertCardFixedCosts(listOf(row))
            is VariableCategoryEntity -> dao.upsertVariableCategories(listOf(row))
            is InstallmentEntity -> dao.upsertInstallments(listOf(row))
            is ClosedMonthEntity -> dao.upsertClosedMonths(listOf(row))
            is IncomeEntryEntity -> dao.upsertIncomeEntries(listOf(row))
            is ExpenseEntity -> dao.upsertExpenses(listOf(row))
            is BillPaymentEntity -> dao.upsertBillPayments(listOf(row))
            is BillSkipEntity -> dao.upsertBillSkips(listOf(row))
            is AllocationMarkEntity -> dao.upsertAllocationMarks(listOf(row))
            is MonthStatusEntity -> dao.upsertMonthStatuses(listOf(row))
            is ProposalEntity -> dao.upsertProposals(listOf(row))
            is ConflictNoticeEntity -> dao.upsertConflictNotices(listOf(row))
            else -> error("Linha de tipo desconhecido: ${row::class}")
        }
    }

    // ---------- LocalSyncStore (usado pelo SyncEngine) ----------

    override suspend fun applyRemote(records: List<SyncRecord>, role: DeviceRole, lastSeq: Long): MergeBatch = db.withTransaction {
        val batch = applyRemote(records, role)
        dao.setSyncLastSeq(lastSeq)
        batch
    }

    override suspend fun replaceAllWith(records: List<SyncRecord>, account: SyncAccount) = db.withTransaction {
        deleteAllSyncedRows()
        val incoming = records.filter { SyncCodec.isApplicable(it) }
        val batch = mergeAll(emptyMap(), incoming, account.role)
        for (applied in batch.applied) SyncCodec.toEntity(applied, null, now())?.let { write(it) }
        clock.observe(incoming.map { it.hlc })
        if (dao.planSettings(SCOPE_CURRENT) == null) throw EmptyBudgetException() // desfaz tudo
        dao.upsertSyncAccount(entityOf(account))
    }

    override suspend fun account(): SyncAccount? {
        val row = dao.syncAccount() ?: return null
        val token = sealer.open(row.sealedToken)?.toString(Charsets.UTF_8)
        val key = sealer.open(row.sealedKey)
        if (token == null || key == null) {
            dao.setSyncError("Não foi possível ler as credenciais de sincronização deste aparelho. Pareie de novo.")
            return null
        }
        return SyncAccount(
            row.serverUrl, row.budgetId, row.deviceId, row.deviceName, row.role, token, key,
            row.lastSeq, row.lastSyncAtMillis, row.lastError,
        )
    }

    override suspend fun unreadableAccountError(): String? = dao.syncAccount()?.lastError

    override suspend fun saveAccount(account: SyncAccount, markAllDirty: Boolean) = db.withTransaction {
        dao.upsertSyncAccount(entityOf(account))
        if (markAllDirty) dirtyEverything()
    }

    override suspend fun clearAccount() = dao.deleteSyncAccount()

    override suspend fun recordResult(syncedAtMillis: Long?, error: String?) {
        if (syncedAtMillis != null) dao.setSyncResult(syncedAtMillis, error) else dao.setSyncError(error)
    }

    private fun entityOf(a: SyncAccount) = SyncAccountEntity(
        serverUrl = a.serverUrl, budgetId = a.budgetId, deviceId = a.deviceId, deviceName = a.deviceName, role = a.role,
        sealedToken = sealer.seal(a.token.toByteArray(Charsets.UTF_8)), sealedKey = sealer.seal(a.budgetKey),
        lastSeq = a.lastSeq, lastSyncAtMillis = a.lastSyncAtMillis, lastError = a.lastError,
    )

    private suspend fun deleteAllSyncedRows() {
        dao.deleteAllPlanSettings(); dao.deleteAllBankFixedCosts(); dao.deleteAllCardFixedCosts()
        dao.deleteAllInstallments(); dao.deleteAllVariableCategories(); dao.deleteAllIncomeEntries()
        dao.deleteAllExpenses(); dao.deleteAllBillPayments(); dao.deleteAllBillSkips()
        dao.deleteAllAllocationMarks(); dao.deleteAllMonthStatuses(); dao.deleteAllClosedMonths()
        dao.deleteAllProposals(); dao.deleteAllConflictNotices()
    }

    private suspend fun dirtyEverything() {
        dao.dirtyAllPlanSettings(); dao.dirtyAllBankFixedCosts(); dao.dirtyAllCardFixedCosts()
        dao.dirtyAllInstallments(); dao.dirtyAllVariableCategories(); dao.dirtyAllIncomeEntries()
        dao.dirtyAllExpenses(); dao.dirtyAllBillPayments(); dao.dirtyAllBillSkips()
        dao.dirtyAllAllocationMarks(); dao.dirtyAllMonthStatuses(); dao.dirtyAllClosedMonths()
        dao.dirtyAllProposals(); dao.dirtyAllConflictNotices()
    }
}
