package com.softwaremchaves.entraesai.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.softwaremchaves.entraesai.domain.AllocationKind
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

// Só acesso a dados: nenhuma regra de cálculo aqui. Funções `suspend` rodam fora da thread de UI;
// as que devolvem Flow emitem de novo sempre que a tabela muda.
@Dao
interface BudgetDao {

    // ---- Plano ----
    @Query("SELECT * FROM plan_settings WHERE id = 1") fun observePlanSettings(): Flow<PlanSettingsEntity?>
    @Query("SELECT * FROM bank_fixed_cost ORDER BY position") fun observeBankFixedCosts(): Flow<List<BankFixedCostEntity>>
    @Query("SELECT * FROM card_fixed_cost ORDER BY position") fun observeCardFixedCosts(): Flow<List<CardFixedCostEntity>>
    @Query("SELECT * FROM installment ORDER BY position") fun observeInstallments(): Flow<List<InstallmentEntity>>
    @Query("SELECT * FROM variable_category ORDER BY position") fun observeVariableCategories(): Flow<List<VariableCategoryEntity>>

    @Query("SELECT * FROM plan_settings WHERE id = 1") suspend fun planSettings(): PlanSettingsEntity?
    @Query("SELECT * FROM bank_fixed_cost ORDER BY position") suspend fun bankFixedCosts(): List<BankFixedCostEntity>
    @Query("SELECT * FROM card_fixed_cost ORDER BY position") suspend fun cardFixedCosts(): List<CardFixedCostEntity>
    @Query("SELECT * FROM installment ORDER BY position") suspend fun installments(): List<InstallmentEntity>
    @Query("SELECT * FROM variable_category ORDER BY position") suspend fun variableCategories(): List<VariableCategoryEntity>

    @Upsert suspend fun upsertPlanSettings(settings: PlanSettingsEntity)
    @Insert suspend fun insertBankFixedCosts(items: List<BankFixedCostEntity>)
    @Insert suspend fun insertCardFixedCosts(items: List<CardFixedCostEntity>)
    @Insert suspend fun insertInstallments(items: List<InstallmentEntity>)
    @Insert suspend fun insertVariableCategories(items: List<VariableCategoryEntity>)
    @Query("DELETE FROM bank_fixed_cost") suspend fun deleteBankFixedCosts()
    @Query("DELETE FROM card_fixed_cost") suspend fun deleteCardFixedCosts()
    @Query("DELETE FROM installment") suspend fun deleteInstallments()
    @Query("DELETE FROM variable_category") suspend fun deleteVariableCategories()

    // ---- Mês (datas entre o primeiro e o último dia) ----
    @Query("SELECT * FROM income_entry WHERE date BETWEEN :from AND :to ORDER BY date, id")
    fun observeIncomeEntries(from: LocalDate, to: LocalDate): Flow<List<IncomeEntryEntity>>
    @Query("SELECT * FROM expense WHERE date BETWEEN :from AND :to ORDER BY date, id")
    fun observeExpenses(from: LocalDate, to: LocalDate): Flow<List<ExpenseEntity>>
    @Query("SELECT * FROM bill_payment WHERE month = :month") fun observeBillPayments(month: YearMonth): Flow<List<BillPaymentEntity>>
    @Query("SELECT * FROM bill_skip WHERE month = :month") fun observeBillSkips(month: YearMonth): Flow<List<BillSkipEntity>>
    @Query("SELECT * FROM allocation_mark WHERE month = :month") fun observeAllocationMarks(month: YearMonth): Flow<List<AllocationMarkEntity>>
    @Query("SELECT * FROM month_status WHERE month = :month") fun observeMonthStatus(month: YearMonth): Flow<MonthStatusEntity?>

    @Query("SELECT * FROM income_entry WHERE date BETWEEN :from AND :to ORDER BY date, id")
    suspend fun incomeEntries(from: LocalDate, to: LocalDate): List<IncomeEntryEntity>
    @Query("SELECT * FROM expense WHERE date BETWEEN :from AND :to ORDER BY date, id")
    suspend fun expenses(from: LocalDate, to: LocalDate): List<ExpenseEntity>
    @Query("SELECT * FROM bill_payment WHERE month = :month") suspend fun billPayments(month: YearMonth): List<BillPaymentEntity>
    @Query("SELECT * FROM allocation_mark WHERE month = :month") suspend fun allocationMarks(month: YearMonth): List<AllocationMarkEntity>
    @Query("SELECT * FROM month_status WHERE month = :month") suspend fun monthStatus(month: YearMonth): MonthStatusEntity?

    @Upsert suspend fun upsertIncomeEntries(items: List<IncomeEntryEntity>)
    @Upsert suspend fun upsertExpenses(items: List<ExpenseEntity>)
    @Upsert suspend fun upsertBillPayments(items: List<BillPaymentEntity>)
    @Upsert suspend fun upsertBillSkips(items: List<BillSkipEntity>)
    @Upsert suspend fun upsertAllocationMarks(items: List<AllocationMarkEntity>)
    @Upsert suspend fun upsertMonthStatuses(items: List<MonthStatusEntity>)
    @Query("DELETE FROM income_entry WHERE id = :id") suspend fun deleteIncomeEntry(id: String)
    @Query("DELETE FROM expense WHERE id = :id") suspend fun deleteExpense(id: String)
    @Query("DELETE FROM bill_payment WHERE month = :month AND fixedCostId = :fixedCostId")
    suspend fun deleteBillPayment(month: YearMonth, fixedCostId: String)
    @Query("DELETE FROM bill_skip WHERE month = :month AND fixedCostId = :fixedCostId")
    suspend fun deleteBillSkip(month: YearMonth, fixedCostId: String)
    @Query("DELETE FROM allocation_mark WHERE month = :month AND kind = :kind")
    suspend fun deleteAllocationMark(month: YearMonth, kind: AllocationKind)

    @Query("SELECT name FROM expense GROUP BY name COLLATE NOCASE ORDER BY MAX(date) DESC")
    fun observeExpenseNames(): Flow<List<String>>

    @Query("SELECT * FROM expense WHERE name = :name COLLATE NOCASE ORDER BY date DESC, rowid DESC LIMIT 1")
    suspend fun lastExpenseNamed(name: String): ExpenseEntity?

    // ---- Meses fechados e estado do app ----
    @Query("SELECT * FROM closed_month WHERE month = :month") fun observeClosedMonth(month: YearMonth): Flow<ClosedMonthEntity?>
    @Query("SELECT month FROM closed_month ORDER BY month DESC") fun observeClosedMonthList(): Flow<List<YearMonth>>
    @Query("SELECT * FROM closed_month WHERE month = :month") suspend fun closedMonth(month: YearMonth): ClosedMonthEntity?
    @Query("SELECT * FROM closed_month ORDER BY month") suspend fun closedMonths(): List<ClosedMonthEntity>
    @Upsert suspend fun upsertClosedMonths(items: List<ClosedMonthEntity>)

    @Query("SELECT * FROM app_state WHERE id = 1") fun observeAppState(): Flow<AppStateEntity?>
    @Query("SELECT * FROM app_state WHERE id = 1") suspend fun appState(): AppStateEntity?
    @Upsert suspend fun upsertAppState(state: AppStateEntity)

    // ---- Backup: tudo de uma vez ----
    @Query("SELECT * FROM income_entry ORDER BY date, id") suspend fun allIncomeEntries(): List<IncomeEntryEntity>
    @Query("SELECT * FROM expense ORDER BY date, id") suspend fun allExpenses(): List<ExpenseEntity>
    @Query("SELECT * FROM bill_payment ORDER BY month, fixedCostId") suspend fun allBillPayments(): List<BillPaymentEntity>
    @Query("SELECT * FROM bill_skip ORDER BY month, fixedCostId") suspend fun allBillSkips(): List<BillSkipEntity>
    @Query("SELECT * FROM allocation_mark ORDER BY month, kind") suspend fun allAllocationMarks(): List<AllocationMarkEntity>
    @Query("SELECT * FROM month_status ORDER BY month") suspend fun allMonthStatuses(): List<MonthStatusEntity>
}
