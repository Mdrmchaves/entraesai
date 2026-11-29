package com.softwaremchaves.entraesai.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.PaymentMethod
import java.time.LocalDate
import java.time.YearMonth

// Tabelas do Room. Dinheiro em centavos (Long); datas em texto ISO (ordenam certo no SQLite).
// Enums são gravados pelo nome. O plano tem uma linha só (id = 1) mais as listas com posição.

@Entity(tableName = "plan_settings")
data class PlanSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val plannedIncomeName: String,
    val plannedIncome: Long,
    val offeringBasisPointsOfIncome: Int,
    val savings: Long,
    val leisure: Long,
    val cashReserve: Long,
    /** Desde a versão 2 do banco. Nulo = fim do mês. */
    val closingDay: Int? = null,
)

@Entity(tableName = "bank_fixed_cost")
data class BankFixedCostEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val day: Int?,
    val position: Int,
)

@Entity(tableName = "card_fixed_cost")
data class CardFixedCostEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val position: Int,
)

@Entity(tableName = "installment")
data class InstallmentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val firstMonth: YearMonth,
    val totalCount: Int?,
    val position: Int,
)

@Entity(tableName = "variable_category")
data class VariableCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val planned: Long,
    val position: Int,
)

@Entity(tableName = "income_entry", indices = [Index("date")])
data class IncomeEntryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val date: LocalDate,
)

@Entity(tableName = "expense", indices = [Index("date")])
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val date: LocalDate,
    val categoryId: String,
    val method: PaymentMethod,
)

@Entity(tableName = "bill_payment", primaryKeys = ["month", "fixedCostId"])
data class BillPaymentEntity(
    val month: YearMonth,
    val fixedCostId: String,
    val amount: Long,
    val date: LocalDate,
)

/** Conta fixa dispensada no mês (decisão 7). Exclusiva com o pagamento do mesmo (mês, conta). */
@Entity(tableName = "bill_skip", primaryKeys = ["month", "fixedCostId"])
data class BillSkipEntity(
    val month: YearMonth,
    val fixedCostId: String,
)

@Entity(tableName = "allocation_mark", primaryKeys = ["month", "kind"])
data class AllocationMarkEntity(
    val month: YearMonth,
    val kind: AllocationKind,
)

/** Estado por mês que não é lista: hoje só a marcação "receita do mês completa". */
@Entity(tableName = "month_status")
data class MonthStatusEntity(
    @PrimaryKey val month: YearMonth,
    val incomeComplete: Boolean,
)

/** Mês fechado: snapshot imutável do plano efetivo, em JSON (mesmo formato do backup). */
@Entity(tableName = "closed_month")
data class ClosedMonthEntity(
    @PrimaryKey val month: YearMonth,
    val planJson: String,
    val closedAtEpochMillis: Long,
)

@Entity(tableName = "app_state")
data class AppStateEntity(
    @PrimaryKey val id: Int = 1,
    val openMonth: YearMonth,
)
