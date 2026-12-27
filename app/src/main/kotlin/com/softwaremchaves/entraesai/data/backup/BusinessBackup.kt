package com.softwaremchaves.entraesai.data.backup

import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessSkip
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.Serializable

// Parte da PJ no backup (desde a versão 4).

@Serializable
data class BusinessBackupDto(
    val enabled: Boolean,
    val openMonth: String,
    val openingCash: Long,
    val plan: BusinessPlanDto,
    val incomeEntries: List<BusinessIncomeEntryDto> = emptyList(),
    val withdrawals: List<BusinessWithdrawalDto> = emptyList(),
    val payments: List<BusinessPaymentDto> = emptyList(),
    /** Desde a versão 5. */
    val skips: List<BusinessSkipDto> = emptyList(),
    val monthStatuses: List<MonthStatusDto> = emptyList(),
    val closedMonths: List<BusinessClosedMonthDto> = emptyList(),
)

@Serializable
data class BusinessPlanDto(
    val currency: String,
    val plannedIncome: Long,
    val plannedRate: Long,
    val taxBasisPointsOfNotes: Int,
    val grossProLabore: Long,
    val inssBasisPointsOfProLabore: Int,
    val titheEnabled: Boolean,
    val operationalCosts: List<BusinessCostDto>,
    val electiveCosts: List<BusinessCostDto>,
    /** Desde a versão 6. */
    val plannedRateSetAt: Long = 0,
)

@Serializable data class BusinessCostDto(val id: String, val name: String, val amount: Long, val inBrl: Boolean, val day: Int? = null)
@Serializable data class BusinessIncomeEntryDto(val id: String, val name: String, val amount: Long, val noteRate: Long, val date: String)
@Serializable data class BusinessWithdrawalDto(val id: String, val name: String, val amount: Long, val brlAmount: Long, val date: String)
@Serializable data class BusinessPaymentDto(
    val month: String,
    val costId: String,
    val amount: Long,
    val brlAmount: Long? = null,
    val date: String,
)
@Serializable data class BusinessSkipDto(val month: String, val costId: String)
@Serializable data class BusinessClosedMonthDto(val month: String, val plan: BusinessPlanDto, val closedAt: String)

// ---- Domínio ↔ DTO ----

fun BusinessCost.toDto() = BusinessCostDto(id, name, amount, inBrl, day)
fun BusinessCostDto.toDomain() = BusinessCost(id, name, amount, inBrl, day)

fun BusinessPlan.toDto() = BusinessPlanDto(
    currency.name, plannedIncome, plannedRate, taxBasisPointsOfNotes, grossProLabore, inssBasisPointsOfProLabore,
    titheEnabled, operationalCosts.map { it.toDto() }, electiveCosts.map { it.toDto() }, plannedRateSetAt,
)

fun BusinessPlanDto.toDomain() = BusinessPlan(
    currency = BusinessCurrency.valueOf(currency),
    plannedIncome = plannedIncome,
    plannedRate = plannedRate,
    plannedRateSetAt = plannedRateSetAt,
    taxBasisPointsOfNotes = taxBasisPointsOfNotes,
    grossProLabore = grossProLabore,
    inssBasisPointsOfProLabore = inssBasisPointsOfProLabore,
    titheEnabled = titheEnabled,
    operationalCosts = operationalCosts.map { it.toDomain() },
    electiveCosts = electiveCosts.map { it.toDomain() },
)

fun BusinessIncomeEntry.toDto() = BusinessIncomeEntryDto(id, name, amount, noteRate, date.toString())
fun BusinessIncomeEntryDto.toDomain() = BusinessIncomeEntry(id, name, amount, noteRate, LocalDate.parse(date))
fun BusinessWithdrawal.toDto() = BusinessWithdrawalDto(id, name, amount, brlAmount, date.toString())
fun BusinessWithdrawalDto.toDomain() = BusinessWithdrawal(id, name, amount, brlAmount, LocalDate.parse(date))
fun BusinessPayment.toDto() = BusinessPaymentDto(month.toString(), costId, amount, brlAmount, date.toString())
fun BusinessPaymentDto.toDomain() = BusinessPayment(YearMonth.parse(month), costId, amount, brlAmount, LocalDate.parse(date))
fun BusinessSkip.toDto() = BusinessSkipDto(month.toString(), costId)
fun BusinessSkipDto.toDomain() = BusinessSkip(YearMonth.parse(month), costId)

/** Snapshot de mês fechado como era guardado nos bancos v5 e v6; só a migração para o v7 usa. */
fun decodeBusinessPlan(json: String): BusinessPlan = backupJson.decodeFromString(BusinessPlanDto.serializer(), json).toDomain()

/** Converte tudo uma vez para recusar dado inválido antes de importar. Lança RuntimeException. */
fun BusinessBackupDto.validate() {
    YearMonth.parse(openMonth)
    plan.toDomain()
    incomeEntries.forEach { it.toDomain() }
    withdrawals.forEach { it.toDomain() }
    payments.forEach { it.toDomain() }
    skips.forEach { it.toDomain() }
    monthStatuses.forEach { YearMonth.parse(it.month) }
    closedMonths.forEach { YearMonth.parse(it.month); it.plan.toDomain(); Instant.parse(it.closedAt) }
}
