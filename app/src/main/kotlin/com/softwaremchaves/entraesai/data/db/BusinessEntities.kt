package com.softwaremchaves.entraesai.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import java.time.LocalDate
import java.time.YearMonth

// Tabelas da PJ (versão 5 do banco; business_skip, da 6). Mesmas convenções das tabelas do PF: centavos (Long) e datas em texto ISO.

/** Uma linha só (id = 1): liga/desliga, mês aberto, caixa inicial e os valores do plano atual. */
@Entity(tableName = "business_settings")
data class BusinessSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean,
    val openMonth: YearMonth,
    val openingCash: Long,
    val currency: BusinessCurrency,
    val plannedIncome: Long,
    val plannedRate: Long,
    val taxBasisPointsOfNotes: Int,
    val grossProLabore: Long,
    val inssBasisPointsOfProLabore: Int,
    val titheEnabled: Boolean,
)

@Entity(tableName = "business_cost")
data class BusinessCostEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val inBrl: Boolean,
    val day: Int?,
    val elective: Boolean,
    val position: Int,
)

@Entity(tableName = "business_income_entry", indices = [Index("date")])
data class BusinessIncomeEntryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val noteRate: Long,
    val date: LocalDate,
)

@Entity(tableName = "business_withdrawal", indices = [Index("date")])
data class BusinessWithdrawalEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val brlAmount: Long,
    val date: LocalDate,
)

@Entity(tableName = "business_payment", primaryKeys = ["month", "costId"])
data class BusinessPaymentEntity(
    val month: YearMonth,
    val costId: String,
    val amount: Long,
    val brlAmount: Long?,
    val date: LocalDate,
)

/** Custo dispensado no mês. Exclusivo com o pagamento do mesmo (mês, custo). */
@Entity(tableName = "business_skip", primaryKeys = ["month", "costId"])
data class BusinessSkipEntity(
    val month: YearMonth,
    val costId: String,
)

@Entity(tableName = "business_month_status")
data class BusinessMonthStatusEntity(
    @PrimaryKey val month: YearMonth,
    val incomeComplete: Boolean,
)

/** Mês fechado da PJ: snapshot do plano em JSON (mesmo formato do backup). */
@Entity(tableName = "business_closed_month")
data class BusinessClosedMonthEntity(
    @PrimaryKey val month: YearMonth,
    val planJson: String,
    val closedAtEpochMillis: Long,
)
