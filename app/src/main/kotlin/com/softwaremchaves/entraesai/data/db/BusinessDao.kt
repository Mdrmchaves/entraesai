package com.softwaremchaves.entraesai.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

// Acesso aos dados da PJ: nenhuma regra aqui.
@Dao
interface BusinessDao {

    // ---- Configuração e plano ----
    @Query("SELECT * FROM business_settings WHERE id = 1") fun observeSettings(): Flow<BusinessSettingsEntity?>
    @Query("SELECT * FROM business_cost ORDER BY elective, position") fun observeCosts(): Flow<List<BusinessCostEntity>>
    @Query("SELECT * FROM business_settings WHERE id = 1") suspend fun settings(): BusinessSettingsEntity?
    @Query("SELECT * FROM business_cost ORDER BY elective, position") suspend fun costs(): List<BusinessCostEntity>
    @Upsert suspend fun upsertSettings(settings: BusinessSettingsEntity)
    @Insert suspend fun insertCosts(items: List<BusinessCostEntity>)
    @Query("DELETE FROM business_cost") suspend fun deleteCosts()

    // ---- Lançamentos ----
    @Query("SELECT * FROM business_income_entry ORDER BY date, id") fun observeIncomeEntries(): Flow<List<BusinessIncomeEntryEntity>>
    @Query("SELECT * FROM business_withdrawal ORDER BY date, id") fun observeWithdrawals(): Flow<List<BusinessWithdrawalEntity>>
    @Query("SELECT * FROM business_payment ORDER BY month, costId") fun observePayments(): Flow<List<BusinessPaymentEntity>>
    @Query("SELECT * FROM business_skip ORDER BY month, costId") fun observeSkips(): Flow<List<BusinessSkipEntity>>
    @Query("SELECT * FROM business_month_status ORDER BY month") fun observeMonthStatuses(): Flow<List<BusinessMonthStatusEntity>>

    @Query("SELECT * FROM business_income_entry ORDER BY date, id") suspend fun allIncomeEntries(): List<BusinessIncomeEntryEntity>
    @Query("SELECT * FROM business_withdrawal ORDER BY date, id") suspend fun allWithdrawals(): List<BusinessWithdrawalEntity>
    @Query("SELECT * FROM business_payment ORDER BY month, costId") suspend fun allPayments(): List<BusinessPaymentEntity>
    @Query("SELECT * FROM business_skip ORDER BY month, costId") suspend fun allSkips(): List<BusinessSkipEntity>
    @Query("SELECT * FROM business_month_status ORDER BY month") suspend fun allMonthStatuses(): List<BusinessMonthStatusEntity>

    /** Quantos lançamentos (entradas, retiradas e pagamentos) o mês tem. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM business_income_entry WHERE date BETWEEN :from AND :to) + " +
            "(SELECT COUNT(*) FROM business_withdrawal WHERE date BETWEEN :from AND :to) + " +
            "(SELECT COUNT(*) FROM business_payment WHERE month = :month)",
    )
    suspend fun entryCount(month: YearMonth, from: LocalDate, to: LocalDate): Int

    @Upsert suspend fun upsertIncomeEntries(items: List<BusinessIncomeEntryEntity>)
    @Upsert suspend fun upsertWithdrawals(items: List<BusinessWithdrawalEntity>)
    @Upsert suspend fun upsertPayments(items: List<BusinessPaymentEntity>)
    @Upsert suspend fun upsertSkips(items: List<BusinessSkipEntity>)
    @Upsert suspend fun upsertMonthStatuses(items: List<BusinessMonthStatusEntity>)
    @Query("DELETE FROM business_income_entry WHERE id = :id") suspend fun deleteIncomeEntry(id: String)
    @Query("DELETE FROM business_withdrawal WHERE id = :id") suspend fun deleteWithdrawal(id: String)
    @Query("DELETE FROM business_payment WHERE month = :month AND costId = :costId")
    suspend fun deletePayment(month: YearMonth, costId: String)
    @Query("DELETE FROM business_skip WHERE month = :month AND costId = :costId")
    suspend fun deleteSkip(month: YearMonth, costId: String)

    /** Pago vence a dispensa do mesmo (mês, custo). */
    @Query(
        "DELETE FROM business_skip WHERE EXISTS (SELECT 1 FROM business_payment p " +
            "WHERE p.month = business_skip.month AND p.costId = business_skip.costId)",
    )
    suspend fun deletePaidSkips()

    // ---- Meses fechados ----
    @Query("SELECT * FROM business_closed_month ORDER BY month") fun observeClosedMonths(): Flow<List<BusinessClosedMonthEntity>>
    @Query("SELECT * FROM business_closed_month ORDER BY month") suspend fun closedMonths(): List<BusinessClosedMonthEntity>
    @Query("SELECT * FROM business_closed_month WHERE month = :month") suspend fun closedMonth(month: YearMonth): BusinessClosedMonthEntity?
    @Upsert suspend fun upsertClosedMonths(items: List<BusinessClosedMonthEntity>)
}
