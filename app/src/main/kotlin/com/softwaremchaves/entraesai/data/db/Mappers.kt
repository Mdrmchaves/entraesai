package com.softwaremchaves.entraesai.data.db

import com.softwaremchaves.entraesai.domain.AllocationMark
import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.BillSkip
import com.softwaremchaves.entraesai.domain.CardFixedCost
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.VariableCategory

// Tabela ↔ domínio. A posição nas listas do plano vem da ordem da lista.
// Os metadados de sync de entidades criadas aqui são só um marcador (SyncMeta.NONE): quem grava é o repositório.

fun planOf(
    settings: PlanSettingsEntity,
    bankFixedCosts: List<BankFixedCostEntity>,
    cardFixedCosts: List<CardFixedCostEntity>,
    installments: List<InstallmentEntity>,
    variableCategories: List<VariableCategoryEntity>,
) = Plan(
    plannedIncomeName = settings.plannedIncomeName,
    plannedIncome = settings.plannedIncome,
    offeringBasisPointsOfIncome = settings.offeringBasisPointsOfIncome,
    savings = settings.savings,
    leisure = settings.leisure,
    cashReserve = settings.cashReserve,
    closingDay = settings.closingDay,
    bankFixedCosts = bankFixedCosts.map { BankFixedCost(it.id, it.name, it.amount, it.day) },
    cardFixedCosts = cardFixedCosts.map { CardFixedCost(it.id, it.name, it.amount) },
    installments = installments.map { Installment(it.id, it.name, it.amount, it.firstMonth, it.totalCount) },
    variableCategories = variableCategories.map { VariableCategory(it.id, it.name, it.planned) },
)

fun Plan.settingsEntity(scope: String) = PlanSettingsEntity(
    scope = scope,
    plannedIncomeName = plannedIncomeName,
    plannedIncome = plannedIncome,
    offeringBasisPointsOfIncome = offeringBasisPointsOfIncome,
    savings = savings,
    leisure = leisure,
    cashReserve = cashReserve,
    closingDay = closingDay,
    sync = SyncMeta.NONE,
)

fun Plan.bankFixedCostEntities(scope: String) =
    bankFixedCosts.mapIndexed { i, it -> BankFixedCostEntity(scope, it.id, it.name, it.amount, it.day, i, SyncMeta.NONE) }
fun Plan.cardFixedCostEntities(scope: String) =
    cardFixedCosts.mapIndexed { i, it -> CardFixedCostEntity(scope, it.id, it.name, it.amount, i, SyncMeta.NONE) }
fun Plan.installmentEntities(scope: String) =
    installments.mapIndexed { i, it -> InstallmentEntity(scope, it.id, it.name, it.amount, it.firstMonth, it.totalCount, i, SyncMeta.NONE) }
fun Plan.variableCategoryEntities(scope: String) =
    variableCategories.mapIndexed { i, it -> VariableCategoryEntity(scope, it.id, it.name, it.planned, i, SyncMeta.NONE) }

fun IncomeEntryEntity.toDomain() = IncomeEntry(id, name, amount, date)
fun IncomeEntry.toEntity() = IncomeEntryEntity(id, name, amount, date, SyncMeta.NONE)
fun ExpenseEntity.toDomain() = Expense(id, name, amount, date, categoryId, method)
fun Expense.toEntity() = ExpenseEntity(id, name, amount, date, categoryId, method, SyncMeta.NONE)
fun BillPaymentEntity.toDomain() = BillPayment(month, fixedCostId, amount, date)
fun BillPayment.toEntity() = BillPaymentEntity(month, fixedCostId, amount, date, SyncMeta.NONE)
fun BillSkipEntity.toDomain() = BillSkip(month, fixedCostId)
fun BillSkip.toEntity() = BillSkipEntity(month, fixedCostId, SyncMeta.NONE)
fun AllocationMarkEntity.toDomain() = AllocationMark(month, kind)
fun AllocationMark.toEntity() = AllocationMarkEntity(month, kind, SyncMeta.NONE)
