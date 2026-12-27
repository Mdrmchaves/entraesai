package com.softwaremchaves.entraesai.data.db

import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessSkip
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal

// Tabela ↔ domínio da PJ. A posição dos custos vem da ordem da lista.
// Os metadados de sync criados aqui são só um marcador (SyncMeta.NONE): quem grava é o repositório.

fun businessPlanOf(settings: BusinessPlanSettingsEntity, costs: List<BusinessCostEntity>): BusinessPlan {
    val (elective, operational) = costs.sortedBy { it.position }.partition { it.elective }
    return BusinessPlan(
        currency = settings.currency,
        plannedIncome = settings.plannedIncome,
        plannedRate = settings.plannedRate,
        plannedRateSetAt = settings.plannedRateSetAt,
        taxBasisPointsOfNotes = settings.taxBasisPointsOfNotes,
        grossProLabore = settings.grossProLabore,
        inssBasisPointsOfProLabore = settings.inssBasisPointsOfProLabore,
        titheEnabled = settings.titheEnabled,
        operationalCosts = operational.map { it.toDomain() },
        electiveCosts = elective.map { it.toDomain() },
    )
}

fun BusinessPlan.settingsEntity(scope: String, openingCash: Long) = BusinessPlanSettingsEntity(
    scope = scope,
    openingCash = openingCash,
    currency = currency,
    plannedIncome = plannedIncome,
    plannedRate = plannedRate,
    taxBasisPointsOfNotes = taxBasisPointsOfNotes,
    grossProLabore = grossProLabore,
    inssBasisPointsOfProLabore = inssBasisPointsOfProLabore,
    titheEnabled = titheEnabled,
    plannedRateSetAt = plannedRateSetAt,
    sync = SyncMeta.NONE,
)

fun BusinessPlan.costEntities(scope: String): List<BusinessCostEntity> {
    fun rows(costs: List<BusinessCost>, elective: Boolean) =
        costs.mapIndexed { i, it -> BusinessCostEntity(scope, it.id, it.name, it.amount, it.inBrl, it.day, elective, i, SyncMeta.NONE) }
    return rows(operationalCosts, elective = false) + rows(electiveCosts, elective = true)
}

fun BusinessCostEntity.toDomain() = BusinessCost(id, name, amount, inBrl, day)
fun BusinessIncomeEntryEntity.toDomain() = BusinessIncomeEntry(id, name, amount, noteRate, date)
fun BusinessIncomeEntry.toEntity() = BusinessIncomeEntryEntity(id, name, amount, noteRate, date, SyncMeta.NONE)
fun BusinessWithdrawalEntity.toDomain() = BusinessWithdrawal(id, name, amount, brlAmount, date)
fun BusinessWithdrawal.toEntity() = BusinessWithdrawalEntity(id, name, amount, brlAmount, date, SyncMeta.NONE)
fun BusinessPaymentEntity.toDomain() = BusinessPayment(month, costId, amount, brlAmount, date)
fun BusinessSkipEntity.toDomain() = BusinessSkip(month, costId)
fun BusinessSkip.toEntity() = BusinessSkipEntity(month, costId, SyncMeta.NONE)
fun BusinessPayment.toEntity() = BusinessPaymentEntity(month, costId, amount, brlAmount, date, SyncMeta.NONE)
