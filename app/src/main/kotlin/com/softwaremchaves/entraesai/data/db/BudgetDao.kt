package com.softwaremchaves.entraesai.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

// Só acesso a dados: nenhuma regra de cálculo aqui. Funções `suspend` rodam fora da thread de UI;
// as que devolvem Flow emitem de novo sempre que a tabela muda.
// Convenções (v4): leituras para a tela filtram `deleted = 0` (lápide some); as funções `...Row`/`...All`
// devolvem também lápides, porque gravar precisa enxergar a versão anterior (baseHlc). `dirty...` e
// `markPushed...` são da fila de envio (SyncStore).
@Dao
interface BudgetDao {

    // ---- Plano (escopo: "current" ou o mês) ----
    @Query("SELECT * FROM plan_settings WHERE scope = :scope AND deleted = 0") fun observePlanSettings(scope: String): Flow<PlanSettingsEntity?>
    @Query("SELECT * FROM bank_fixed_cost WHERE scope = :scope AND deleted = 0 ORDER BY position") fun observeBankFixedCosts(scope: String): Flow<List<BankFixedCostEntity>>
    @Query("SELECT * FROM card_fixed_cost WHERE scope = :scope AND deleted = 0 ORDER BY position") fun observeCardFixedCosts(scope: String): Flow<List<CardFixedCostEntity>>
    @Query("SELECT * FROM installment WHERE scope = :scope AND deleted = 0 ORDER BY position") fun observeInstallments(scope: String): Flow<List<InstallmentEntity>>
    @Query("SELECT * FROM variable_category WHERE scope = :scope AND deleted = 0 ORDER BY position") fun observeVariableCategories(scope: String): Flow<List<VariableCategoryEntity>>

    @Query("SELECT * FROM plan_settings WHERE scope = :scope AND deleted = 0") suspend fun planSettings(scope: String): PlanSettingsEntity?
    @Query("SELECT * FROM bank_fixed_cost WHERE scope = :scope AND deleted = 0 ORDER BY position") suspend fun bankFixedCosts(scope: String): List<BankFixedCostEntity>
    @Query("SELECT * FROM card_fixed_cost WHERE scope = :scope AND deleted = 0 ORDER BY position") suspend fun cardFixedCosts(scope: String): List<CardFixedCostEntity>
    @Query("SELECT * FROM installment WHERE scope = :scope AND deleted = 0 ORDER BY position") suspend fun installments(scope: String): List<InstallmentEntity>
    @Query("SELECT * FROM variable_category WHERE scope = :scope AND deleted = 0 ORDER BY position") suspend fun variableCategories(scope: String): List<VariableCategoryEntity>

    // Com lápides (para o diff do plano e para localizar a versão anterior).
    @Query("SELECT * FROM plan_settings WHERE scope = :scope") suspend fun planSettingsRow(scope: String): PlanSettingsEntity?
    @Query("SELECT * FROM bank_fixed_cost WHERE scope = :scope") suspend fun bankFixedCostsAll(scope: String): List<BankFixedCostEntity>
    @Query("SELECT * FROM card_fixed_cost WHERE scope = :scope") suspend fun cardFixedCostsAll(scope: String): List<CardFixedCostEntity>
    @Query("SELECT * FROM installment WHERE scope = :scope") suspend fun installmentsAll(scope: String): List<InstallmentEntity>
    @Query("SELECT * FROM variable_category WHERE scope = :scope") suspend fun variableCategoriesAll(scope: String): List<VariableCategoryEntity>
    @Query("SELECT * FROM bank_fixed_cost WHERE scope = :scope AND id = :id") suspend fun bankFixedCostRow(scope: String, id: String): BankFixedCostEntity?
    @Query("SELECT * FROM card_fixed_cost WHERE scope = :scope AND id = :id") suspend fun cardFixedCostRow(scope: String, id: String): CardFixedCostEntity?
    @Query("SELECT * FROM installment WHERE scope = :scope AND id = :id") suspend fun installmentRow(scope: String, id: String): InstallmentEntity?
    @Query("SELECT * FROM variable_category WHERE scope = :scope AND id = :id") suspend fun variableCategoryRow(scope: String, id: String): VariableCategoryEntity?

    @Upsert suspend fun upsertPlanSettings(items: List<PlanSettingsEntity>)
    @Upsert suspend fun upsertBankFixedCosts(items: List<BankFixedCostEntity>)
    @Upsert suspend fun upsertCardFixedCosts(items: List<CardFixedCostEntity>)
    @Upsert suspend fun upsertInstallments(items: List<InstallmentEntity>)
    @Upsert suspend fun upsertVariableCategories(items: List<VariableCategoryEntity>)

    // ---- Mês (datas entre o primeiro e o último dia) ----
    @Query("SELECT * FROM income_entry WHERE deleted = 0 AND date BETWEEN :from AND :to ORDER BY date, id")
    fun observeIncomeEntries(from: LocalDate, to: LocalDate): Flow<List<IncomeEntryEntity>>
    @Query("SELECT * FROM expense WHERE deleted = 0 AND date BETWEEN :from AND :to ORDER BY date, id")
    fun observeExpenses(from: LocalDate, to: LocalDate): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM bill_payment WHERE deleted = 0 AND month = :month") fun observeBillPayments(month: YearMonth): Flow<List<BillPaymentEntity>>
    @Query("SELECT * FROM bill_skip WHERE deleted = 0 AND month = :month") fun observeBillSkips(month: YearMonth): Flow<List<BillSkipEntity>>
    @Query("SELECT * FROM allocation_mark WHERE deleted = 0 AND month = :month") fun observeAllocationMarks(month: YearMonth): Flow<List<AllocationMarkEntity>>
    @Query("SELECT * FROM month_status WHERE deleted = 0 AND month = :month") fun observeMonthStatus(month: YearMonth): Flow<MonthStatusEntity?>

    // Com lápides.
    @Query("SELECT * FROM income_entry WHERE id = :id") suspend fun incomeEntryRow(id: String): IncomeEntryEntity?
    @Query("SELECT * FROM expense WHERE id = :id") suspend fun expenseRow(id: String): ExpenseEntity?
    @Query("SELECT * FROM bill_payment WHERE month = :month AND fixedCostId = :fixedCostId")
    suspend fun billPaymentRow(month: YearMonth, fixedCostId: String): BillPaymentEntity?
    @Query("SELECT * FROM bill_skip WHERE month = :month AND fixedCostId = :fixedCostId")
    suspend fun billSkipRow(month: YearMonth, fixedCostId: String): BillSkipEntity?
    @Query("SELECT * FROM allocation_mark WHERE month = :month AND kind = :kind")
    suspend fun allocationMarkRow(month: YearMonth, kind: AllocationKind): AllocationMarkEntity?
    @Query("SELECT * FROM month_status WHERE month = :month") suspend fun monthStatusRow(month: YearMonth): MonthStatusEntity?

    @Upsert suspend fun upsertIncomeEntries(items: List<IncomeEntryEntity>)
    @Upsert suspend fun upsertExpenses(items: List<ExpenseEntity>)
    @Upsert suspend fun upsertBillPayments(items: List<BillPaymentEntity>)
    @Upsert suspend fun upsertBillSkips(items: List<BillSkipEntity>)
    @Upsert suspend fun upsertAllocationMarks(items: List<AllocationMarkEntity>)
    @Upsert suspend fun upsertMonthStatuses(items: List<MonthStatusEntity>)

    @Query("SELECT name FROM expense WHERE deleted = 0 GROUP BY name COLLATE NOCASE ORDER BY MAX(date) DESC")
    fun observeExpenseNames(): Flow<List<String>>

    @Query("SELECT * FROM expense WHERE deleted = 0 AND name = :name COLLATE NOCASE ORDER BY date DESC, rowid DESC LIMIT 1")
    suspend fun lastExpenseNamed(name: String): ExpenseEntity?

    // ---- Meses fechados e estado do app ----
    @Query("SELECT * FROM closed_month WHERE deleted = 0 AND month = :month") fun observeClosedMonth(month: YearMonth): Flow<ClosedMonthEntity?>
    @Query("SELECT month FROM closed_month WHERE deleted = 0 ORDER BY month DESC") fun observeClosedMonthList(): Flow<List<YearMonth>>
    @Query("SELECT * FROM closed_month WHERE deleted = 0 AND month = :month") suspend fun closedMonth(month: YearMonth): ClosedMonthEntity?
    @Query("SELECT * FROM closed_month WHERE month = :month") suspend fun closedMonthRow(month: YearMonth): ClosedMonthEntity?
    @Query("SELECT * FROM closed_month WHERE deleted = 0 ORDER BY month") suspend fun closedMonths(): List<ClosedMonthEntity>
    @Upsert suspend fun upsertClosedMonths(items: List<ClosedMonthEntity>)

    @Query("SELECT * FROM app_state WHERE id = 1") fun observeAppState(): Flow<AppStateEntity?>
    @Query("SELECT * FROM app_state WHERE id = 1") suspend fun appState(): AppStateEntity?
    @Upsert suspend fun upsertAppState(state: AppStateEntity)

    // ---- Backup: tudo de uma vez (só linhas vivas) ----
    @Query("SELECT * FROM income_entry WHERE deleted = 0 ORDER BY date, id") suspend fun allIncomeEntries(): List<IncomeEntryEntity>
    @Query("SELECT * FROM expense WHERE deleted = 0 ORDER BY date, id") suspend fun allExpenses(): List<ExpenseEntity>
    @Query("SELECT * FROM bill_payment WHERE deleted = 0 ORDER BY month, fixedCostId") suspend fun allBillPayments(): List<BillPaymentEntity>
    @Query("SELECT * FROM bill_skip WHERE deleted = 0 ORDER BY month, fixedCostId") suspend fun allBillSkips(): List<BillSkipEntity>
    @Query("SELECT * FROM allocation_mark WHERE deleted = 0 ORDER BY month, kind") suspend fun allAllocationMarks(): List<AllocationMarkEntity>
    @Query("SELECT * FROM month_status WHERE deleted = 0 ORDER BY month") suspend fun allMonthStatuses(): List<MonthStatusEntity>

    // ---- Sync ----
    @Query("SELECT * FROM sync_state WHERE id = 1") suspend fun syncState(): SyncStateEntity?
    @Upsert suspend fun upsertSyncState(state: SyncStateEntity)

    // ---- Conta do aparelho no servidor (local) ----
    @Query("SELECT * FROM sync_account WHERE id = 1") suspend fun syncAccount(): SyncAccountEntity?
    @Upsert suspend fun upsertSyncAccount(account: SyncAccountEntity)
    @Query("DELETE FROM sync_account") suspend fun deleteSyncAccount()
    @Query("UPDATE sync_account SET lastSeq = :seq WHERE id = 1") suspend fun setSyncLastSeq(seq: Long)
    @Query("UPDATE sync_account SET lastSyncAtMillis = :at, lastError = :error WHERE id = 1")
    suspend fun setSyncResult(at: Long?, error: String?)
    @Query("UPDATE sync_account SET lastError = :error WHERE id = 1")
    suspend fun setSyncError(error: String?)

    // Tabelas sincronizáveis inteiras (não mexe em app_state, sync_state nem sync_account).
    @Query("DELETE FROM plan_settings") suspend fun deleteAllPlanSettings()
    @Query("DELETE FROM bank_fixed_cost") suspend fun deleteAllBankFixedCosts()
    @Query("DELETE FROM card_fixed_cost") suspend fun deleteAllCardFixedCosts()
    @Query("DELETE FROM installment") suspend fun deleteAllInstallments()
    @Query("DELETE FROM variable_category") suspend fun deleteAllVariableCategories()
    @Query("DELETE FROM income_entry") suspend fun deleteAllIncomeEntries()
    @Query("DELETE FROM expense") suspend fun deleteAllExpenses()
    @Query("DELETE FROM bill_payment") suspend fun deleteAllBillPayments()
    @Query("DELETE FROM bill_skip") suspend fun deleteAllBillSkips()
    @Query("DELETE FROM allocation_mark") suspend fun deleteAllAllocationMarks()
    @Query("DELETE FROM month_status") suspend fun deleteAllMonthStatuses()
    @Query("DELETE FROM closed_month") suspend fun deleteAllClosedMonths()
    @Query("DELETE FROM proposal") suspend fun deleteAllProposals()
    @Query("DELETE FROM conflict_notice") suspend fun deleteAllConflictNotices()

    // Marca tudo como sujo (inclui seed e lápides): o dono sobe o orçamento inteiro ao criá-lo.
    @Query("UPDATE plan_settings SET dirty = 1") suspend fun dirtyAllPlanSettings()
    @Query("UPDATE bank_fixed_cost SET dirty = 1") suspend fun dirtyAllBankFixedCosts()
    @Query("UPDATE card_fixed_cost SET dirty = 1") suspend fun dirtyAllCardFixedCosts()
    @Query("UPDATE installment SET dirty = 1") suspend fun dirtyAllInstallments()
    @Query("UPDATE variable_category SET dirty = 1") suspend fun dirtyAllVariableCategories()
    @Query("UPDATE income_entry SET dirty = 1") suspend fun dirtyAllIncomeEntries()
    @Query("UPDATE expense SET dirty = 1") suspend fun dirtyAllExpenses()
    @Query("UPDATE bill_payment SET dirty = 1") suspend fun dirtyAllBillPayments()
    @Query("UPDATE bill_skip SET dirty = 1") suspend fun dirtyAllBillSkips()
    @Query("UPDATE allocation_mark SET dirty = 1") suspend fun dirtyAllAllocationMarks()
    @Query("UPDATE month_status SET dirty = 1") suspend fun dirtyAllMonthStatuses()
    @Query("UPDATE closed_month SET dirty = 1") suspend fun dirtyAllClosedMonths()
    @Query("UPDATE proposal SET dirty = 1") suspend fun dirtyAllProposals()
    @Query("UPDATE conflict_notice SET dirty = 1") suspend fun dirtyAllConflictNotices()

    @Query("SELECT * FROM proposal WHERE `key` = :key") suspend fun proposalRow(key: String): ProposalEntity?
    @Query("SELECT * FROM proposal WHERE deleted = 0 ORDER BY `key`") suspend fun proposals(): List<ProposalEntity>
    @Upsert suspend fun upsertProposals(items: List<ProposalEntity>)

    @Query("SELECT * FROM conflict_notice WHERE `key` = :key") suspend fun conflictNoticeRow(key: String): ConflictNoticeEntity?
    @Query("SELECT * FROM conflict_notice WHERE deleted = 0 ORDER BY `key`") suspend fun conflictNotices(): List<ConflictNoticeEntity>
    @Upsert suspend fun upsertConflictNotices(items: List<ConflictNoticeEntity>)
    @Query("SELECT * FROM proposal WHERE deleted = 0 ORDER BY `key`") fun observeProposals(): Flow<List<ProposalEntity>>
    @Query("SELECT COUNT(*) FROM proposal WHERE deleted = 0 AND status = 'PENDING'") fun observePendingProposalCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM conflict_notice WHERE deleted = 0 AND resolved = 0") fun observeUnresolvedConflictCount(): Flow<Int>
    @Query("SELECT * FROM conflict_notice WHERE deleted = 0 AND resolved = 0 ORDER BY `key`") suspend fun unresolvedConflictNotices(): List<ConflictNoticeEntity>
    @Query("SELECT role FROM sync_account WHERE id = 1") fun observeSyncRole(): Flow<DeviceRole?>

    // Fila de envio: linhas sujas (inclui lápides).
    @Query("SELECT * FROM plan_settings WHERE dirty = 1") suspend fun dirtyPlanSettings(): List<PlanSettingsEntity>
    @Query("SELECT * FROM bank_fixed_cost WHERE dirty = 1") suspend fun dirtyBankFixedCosts(): List<BankFixedCostEntity>
    @Query("SELECT * FROM card_fixed_cost WHERE dirty = 1") suspend fun dirtyCardFixedCosts(): List<CardFixedCostEntity>
    @Query("SELECT * FROM installment WHERE dirty = 1") suspend fun dirtyInstallments(): List<InstallmentEntity>
    @Query("SELECT * FROM variable_category WHERE dirty = 1") suspend fun dirtyVariableCategories(): List<VariableCategoryEntity>
    @Query("SELECT * FROM closed_month WHERE dirty = 1") suspend fun dirtyClosedMonths(): List<ClosedMonthEntity>
    @Query("SELECT * FROM income_entry WHERE dirty = 1") suspend fun dirtyIncomeEntries(): List<IncomeEntryEntity>
    @Query("SELECT * FROM expense WHERE dirty = 1") suspend fun dirtyExpenses(): List<ExpenseEntity>
    @Query("SELECT * FROM bill_payment WHERE dirty = 1") suspend fun dirtyBillPayments(): List<BillPaymentEntity>
    @Query("SELECT * FROM bill_skip WHERE dirty = 1") suspend fun dirtyBillSkips(): List<BillSkipEntity>
    @Query("SELECT * FROM allocation_mark WHERE dirty = 1") suspend fun dirtyAllocationMarks(): List<AllocationMarkEntity>
    @Query("SELECT * FROM month_status WHERE dirty = 1") suspend fun dirtyMonthStatuses(): List<MonthStatusEntity>
    @Query("SELECT * FROM proposal WHERE dirty = 1") suspend fun dirtyProposals(): List<ProposalEntity>
    @Query("SELECT * FROM conflict_notice WHERE dirty = 1") suspend fun dirtyConflictNotices(): List<ConflictNoticeEntity>

    // dirty = 0 só onde a linha ainda tem o mesmo hlc enviado (se foi editada nesse meio tempo, continua suja).
    @Query("UPDATE plan_settings SET dirty = 0 WHERE scope = :scope AND hlc = :hlc")
    suspend fun markPlanSettingsPushed(scope: String, hlc: Hlc)
    @Query("UPDATE bank_fixed_cost SET dirty = 0 WHERE scope = :scope AND id = :id AND hlc = :hlc")
    suspend fun markBankFixedCostPushed(scope: String, id: String, hlc: Hlc)
    @Query("UPDATE card_fixed_cost SET dirty = 0 WHERE scope = :scope AND id = :id AND hlc = :hlc")
    suspend fun markCardFixedCostPushed(scope: String, id: String, hlc: Hlc)
    @Query("UPDATE installment SET dirty = 0 WHERE scope = :scope AND id = :id AND hlc = :hlc")
    suspend fun markInstallmentPushed(scope: String, id: String, hlc: Hlc)
    @Query("UPDATE variable_category SET dirty = 0 WHERE scope = :scope AND id = :id AND hlc = :hlc")
    suspend fun markVariableCategoryPushed(scope: String, id: String, hlc: Hlc)
    @Query("UPDATE closed_month SET dirty = 0 WHERE month = :month AND hlc = :hlc")
    suspend fun markClosedMonthPushed(month: YearMonth, hlc: Hlc)
    @Query("UPDATE income_entry SET dirty = 0 WHERE id = :id AND hlc = :hlc")
    suspend fun markIncomeEntryPushed(id: String, hlc: Hlc)
    @Query("UPDATE expense SET dirty = 0 WHERE id = :id AND hlc = :hlc")
    suspend fun markExpensePushed(id: String, hlc: Hlc)
    @Query("UPDATE bill_payment SET dirty = 0 WHERE month = :month AND fixedCostId = :fixedCostId AND hlc = :hlc")
    suspend fun markBillPaymentPushed(month: YearMonth, fixedCostId: String, hlc: Hlc)
    @Query("UPDATE bill_skip SET dirty = 0 WHERE month = :month AND fixedCostId = :fixedCostId AND hlc = :hlc")
    suspend fun markBillSkipPushed(month: YearMonth, fixedCostId: String, hlc: Hlc)
    @Query("UPDATE allocation_mark SET dirty = 0 WHERE month = :month AND kind = :kind AND hlc = :hlc")
    suspend fun markAllocationMarkPushed(month: YearMonth, kind: AllocationKind, hlc: Hlc)
    @Query("UPDATE month_status SET dirty = 0 WHERE month = :month AND hlc = :hlc")
    suspend fun markMonthStatusPushed(month: YearMonth, hlc: Hlc)
    @Query("UPDATE proposal SET dirty = 0 WHERE `key` = :key AND hlc = :hlc")
    suspend fun markProposalPushed(key: String, hlc: Hlc)
    @Query("UPDATE conflict_notice SET dirty = 0 WHERE `key` = :key AND hlc = :hlc")
    suspend fun markConflictNoticePushed(key: String, hlc: Hlc)
}
