package com.softwaremchaves.entraesai.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import java.time.LocalDate
import java.time.YearMonth

// Tabelas da PJ (sincronizáveis desde a versão 7 do banco; na 5 e na 6 eram só locais). Mesmas convenções do PF: centavos (Long), datas em texto ISO, metadados de sync
// em toda tabela sincronizável, exclusão por lápide e plano com escopo ("current" ou o mês).

/** Uma linha só (id = 1), local de cada aparelho: se a PJ está ligada aqui e qual é o mês aberto. Não sincroniza. */
@Entity(tableName = "business_state")
data class BusinessStateEntity(@PrimaryKey val id: Int = 1, val enabled: Boolean, val openMonth: YearMonth)

/** Valores do plano de um escopo. [openingCash] só tem sentido no escopo atual; nos meses fechados é 0. */
@Entity(tableName = "business_plan_settings", primaryKeys = ["scope"])
data class BusinessPlanSettingsEntity(
    val scope: String,
    val openingCash: Long,
    val currency: BusinessCurrency,
    val plannedIncome: Long,
    val plannedRate: Long,
    val taxBasisPointsOfNotes: Int,
    val grossProLabore: Long,
    val inssBasisPointsOfProLabore: Int,
    val titheEnabled: Boolean,
    /** Quando a cotação foi digitada (ms); 0 = nunca. */
    @ColumnInfo(defaultValue = "0") val plannedRateSetAt: Long,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessPlanSettingsEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "business_cost", primaryKeys = ["scope", "id"])
data class BusinessCostEntity(
    val scope: String,
    val id: String,
    val name: String,
    val amount: Long,
    val inBrl: Boolean,
    val day: Int?,
    val elective: Boolean,
    val position: Int,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessCostEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "business_income_entry", indices = [Index("date")])
data class BusinessIncomeEntryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val noteRate: Long,
    val date: LocalDate,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessIncomeEntryEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "business_withdrawal", indices = [Index("date")])
data class BusinessWithdrawalEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val brlAmount: Long,
    val date: LocalDate,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessWithdrawalEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "business_payment", primaryKeys = ["month", "costId"])
data class BusinessPaymentEntity(
    val month: YearMonth,
    val costId: String,
    val amount: Long,
    val brlAmount: Long?,
    val date: LocalDate,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessPaymentEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Custo dispensado no mês. Exclusivo com o pagamento do mesmo (mês, custo). */
@Entity(tableName = "business_skip", primaryKeys = ["month", "costId"])
data class BusinessSkipEntity(
    val month: YearMonth,
    val costId: String,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessSkipEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "business_month_status")
data class BusinessMonthStatusEntity(
    @PrimaryKey val month: YearMonth,
    val incomeComplete: Boolean,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessMonthStatusEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Mês fechado da PJ; o plano dele fica nas tabelas do plano, com scope = mês. O horário é só local. */
@Entity(tableName = "business_closed_month")
data class BusinessClosedMonthEntity(
    @PrimaryKey val month: YearMonth,
    val closedAtEpochMillis: Long,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BusinessClosedMonthEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}
