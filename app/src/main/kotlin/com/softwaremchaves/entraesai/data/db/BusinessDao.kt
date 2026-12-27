package com.softwaremchaves.entraesai.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

// Acesso aos dados da PJ: nenhuma regra aqui. Mesmas convenções do BudgetDao: leituras para a tela e para o backup
// ignoram lápides; as funções `...Row` e `...OfScope` devolvem também lápides, para achar a versão anterior.
@Dao
interface BusinessDao {

    // ---- Estado local do aparelho ----
    @Query("SELECT * FROM business_state WHERE id = 1") fun observeState(): Flow<BusinessStateEntity?>
    @Query("SELECT * FROM business_state WHERE id = 1") suspend fun state(): BusinessStateEntity?
    @Upsert suspend fun upsertState(state: BusinessStateEntity)

    // ---- Leitura (só linhas vivas) ----
    @Query("SELECT * FROM business_plan_settings WHERE deleted = 0 ORDER BY scope") fun observePlanSettings(): Flow<List<BusinessPlanSettingsEntity>>
    @Query("SELECT * FROM business_cost WHERE deleted = 0 ORDER BY scope, elective, position") fun observeCosts(): Flow<List<BusinessCostEntity>>
    @Query("SELECT * FROM business_income_entry WHERE deleted = 0 ORDER BY date, id") fun observeIncomeEntries(): Flow<List<BusinessIncomeEntryEntity>>
    @Query("SELECT * FROM business_withdrawal WHERE deleted = 0 ORDER BY date, id") fun observeWithdrawals(): Flow<List<BusinessWithdrawalEntity>>
    @Query("SELECT * FROM business_payment WHERE deleted = 0 ORDER BY month, costId") fun observePayments(): Flow<List<BusinessPaymentEntity>>
    @Query("SELECT * FROM business_skip WHERE deleted = 0 ORDER BY month, costId") fun observeSkips(): Flow<List<BusinessSkipEntity>>
    @Query("SELECT * FROM business_month_status WHERE deleted = 0 ORDER BY month") fun observeMonthStatuses(): Flow<List<BusinessMonthStatusEntity>>
    @Query("SELECT * FROM business_closed_month WHERE deleted = 0 ORDER BY month") fun observeClosedMonths(): Flow<List<BusinessClosedMonthEntity>>

    @Query("SELECT * FROM business_income_entry WHERE deleted = 0 ORDER BY date, id") suspend fun allIncomeEntries(): List<BusinessIncomeEntryEntity>
    @Query("SELECT * FROM business_withdrawal WHERE deleted = 0 ORDER BY date, id") suspend fun allWithdrawals(): List<BusinessWithdrawalEntity>
    @Query("SELECT * FROM business_payment WHERE deleted = 0 ORDER BY month, costId") suspend fun allPayments(): List<BusinessPaymentEntity>
    @Query("SELECT * FROM business_skip WHERE deleted = 0 ORDER BY month, costId") suspend fun allSkips(): List<BusinessSkipEntity>
    @Query("SELECT * FROM business_month_status WHERE deleted = 0 ORDER BY month") suspend fun allMonthStatuses(): List<BusinessMonthStatusEntity>
    @Query("SELECT * FROM business_closed_month WHERE deleted = 0 ORDER BY month") suspend fun allClosedMonths(): List<BusinessClosedMonthEntity>
    @Query("SELECT * FROM business_plan_settings WHERE scope = :scope AND deleted = 0")
    suspend fun planSettings(scope: String): BusinessPlanSettingsEntity?
    @Query("SELECT * FROM business_cost WHERE scope = :scope AND deleted = 0 ORDER BY elective, position")
    suspend fun costs(scope: String): List<BusinessCostEntity>
    @Query("SELECT * FROM business_closed_month WHERE month = :month AND deleted = 0")
    suspend fun closedMonth(month: YearMonth): BusinessClosedMonthEntity?

    /** Quantos lançamentos (entradas, retiradas e pagamentos) o mês tem. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM business_income_entry WHERE deleted = 0 AND date BETWEEN :from AND :to) + " +
            "(SELECT COUNT(*) FROM business_withdrawal WHERE deleted = 0 AND date BETWEEN :from AND :to) + " +
            "(SELECT COUNT(*) FROM business_payment WHERE deleted = 0 AND month = :month)",
    )
    suspend fun entryCount(month: YearMonth, from: LocalDate, to: LocalDate): Int

    // ---- Com lápides ----
    @Query("SELECT * FROM business_cost WHERE scope = :scope") suspend fun costsOfScope(scope: String): List<BusinessCostEntity>
    @Query("SELECT * FROM business_plan_settings WHERE scope = :scope") suspend fun planSettingsRow(scope: String): BusinessPlanSettingsEntity?
    @Query("SELECT * FROM business_cost WHERE scope = :scope AND id = :id") suspend fun costRow(scope: String, id: String): BusinessCostEntity?
    @Query("SELECT * FROM business_income_entry WHERE id = :id") suspend fun incomeEntryRow(id: String): BusinessIncomeEntryEntity?
    @Query("SELECT * FROM business_withdrawal WHERE id = :id") suspend fun withdrawalRow(id: String): BusinessWithdrawalEntity?
    @Query("SELECT * FROM business_payment WHERE month = :month AND costId = :costId") suspend fun paymentRow(month: YearMonth, costId: String): BusinessPaymentEntity?
    @Query("SELECT * FROM business_skip WHERE month = :month AND costId = :costId") suspend fun skipRow(month: YearMonth, costId: String): BusinessSkipEntity?
    @Query("SELECT * FROM business_month_status WHERE month = :month") suspend fun monthStatusRow(month: YearMonth): BusinessMonthStatusEntity?
    @Query("SELECT * FROM business_closed_month WHERE month = :month") suspend fun closedMonthRow(month: YearMonth): BusinessClosedMonthEntity?

    // ---- Escrita ----
    @Upsert suspend fun upsertPlanSettings(items: List<BusinessPlanSettingsEntity>)
    @Upsert suspend fun upsertCosts(items: List<BusinessCostEntity>)
    @Upsert suspend fun upsertIncomeEntries(items: List<BusinessIncomeEntryEntity>)
    @Upsert suspend fun upsertWithdrawals(items: List<BusinessWithdrawalEntity>)
    @Upsert suspend fun upsertPayments(items: List<BusinessPaymentEntity>)
    @Upsert suspend fun upsertSkips(items: List<BusinessSkipEntity>)
    @Upsert suspend fun upsertMonthStatuses(items: List<BusinessMonthStatusEntity>)
    @Upsert suspend fun upsertClosedMonths(items: List<BusinessClosedMonthEntity>)

    // ---- Sync: tabelas inteiras ----
    @Query("DELETE FROM business_plan_settings") suspend fun deleteAllPlanSettings()
    @Query("DELETE FROM business_cost") suspend fun deleteAllCosts()
    @Query("DELETE FROM business_income_entry") suspend fun deleteAllIncomeEntries()
    @Query("DELETE FROM business_withdrawal") suspend fun deleteAllWithdrawals()
    @Query("DELETE FROM business_payment") suspend fun deleteAllPayments()
    @Query("DELETE FROM business_skip") suspend fun deleteAllSkips()
    @Query("DELETE FROM business_month_status") suspend fun deleteAllMonthStatuses()
    @Query("DELETE FROM business_closed_month") suspend fun deleteAllClosedMonths()
    @Query("UPDATE business_plan_settings SET dirty = 1") suspend fun dirtyAllPlanSettings()
    @Query("UPDATE business_cost SET dirty = 1") suspend fun dirtyAllCosts()
    @Query("UPDATE business_income_entry SET dirty = 1") suspend fun dirtyAllIncomeEntries()
    @Query("UPDATE business_withdrawal SET dirty = 1") suspend fun dirtyAllWithdrawals()
    @Query("UPDATE business_payment SET dirty = 1") suspend fun dirtyAllPayments()
    @Query("UPDATE business_skip SET dirty = 1") suspend fun dirtyAllSkips()
    @Query("UPDATE business_month_status SET dirty = 1") suspend fun dirtyAllMonthStatuses()
    @Query("UPDATE business_closed_month SET dirty = 1") suspend fun dirtyAllClosedMonths()

    // ---- Sync: fila de envio (inclui lápides) ----
    @Query("SELECT * FROM business_plan_settings WHERE dirty = 1") suspend fun dirtyPlanSettings(): List<BusinessPlanSettingsEntity>
    @Query("SELECT * FROM business_cost WHERE dirty = 1") suspend fun dirtyCosts(): List<BusinessCostEntity>
    @Query("SELECT * FROM business_income_entry WHERE dirty = 1") suspend fun dirtyIncomeEntries(): List<BusinessIncomeEntryEntity>
    @Query("SELECT * FROM business_withdrawal WHERE dirty = 1") suspend fun dirtyWithdrawals(): List<BusinessWithdrawalEntity>
    @Query("SELECT * FROM business_payment WHERE dirty = 1") suspend fun dirtyPayments(): List<BusinessPaymentEntity>
    @Query("SELECT * FROM business_skip WHERE dirty = 1") suspend fun dirtySkips(): List<BusinessSkipEntity>
    @Query("SELECT * FROM business_month_status WHERE dirty = 1") suspend fun dirtyMonthStatuses(): List<BusinessMonthStatusEntity>
    @Query("SELECT * FROM business_closed_month WHERE dirty = 1") suspend fun dirtyClosedMonths(): List<BusinessClosedMonthEntity>

    // dirty = 0 só onde a linha ainda tem o mesmo hlc enviado (se foi editada nesse meio tempo, continua suja).
    @Query("UPDATE business_plan_settings SET dirty = 0 WHERE scope = :scope AND hlc = :hlc")
    suspend fun markPlanSettingsPushed(scope: String, hlc: Hlc)
    @Query("UPDATE business_cost SET dirty = 0 WHERE scope = :scope AND id = :id AND hlc = :hlc")
    suspend fun markCostPushed(scope: String, id: String, hlc: Hlc)
    @Query("UPDATE business_income_entry SET dirty = 0 WHERE id = :id AND hlc = :hlc")
    suspend fun markIncomeEntryPushed(id: String, hlc: Hlc)
    @Query("UPDATE business_withdrawal SET dirty = 0 WHERE id = :id AND hlc = :hlc")
    suspend fun markWithdrawalPushed(id: String, hlc: Hlc)
    @Query("UPDATE business_payment SET dirty = 0 WHERE month = :month AND costId = :costId AND hlc = :hlc")
    suspend fun markPaymentPushed(month: YearMonth, costId: String, hlc: Hlc)
    @Query("UPDATE business_skip SET dirty = 0 WHERE month = :month AND costId = :costId AND hlc = :hlc")
    suspend fun markSkipPushed(month: YearMonth, costId: String, hlc: Hlc)
    @Query("UPDATE business_month_status SET dirty = 0 WHERE month = :month AND hlc = :hlc")
    suspend fun markMonthStatusPushed(month: YearMonth, hlc: Hlc)
    @Query("UPDATE business_closed_month SET dirty = 0 WHERE month = :month AND hlc = :hlc")
    suspend fun markClosedMonthPushed(month: YearMonth, hlc: Hlc)
}
