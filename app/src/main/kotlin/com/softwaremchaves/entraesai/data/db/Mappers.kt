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

fun Plan.settingsEntity() = PlanSettingsEntity(
    plannedIncomeName = plannedIncomeName,
    plannedIncome = plannedIncome,
    offeringBasisPointsOfIncome = offeringBasisPointsOfIncome,
    savings = savings,
    leisure = leisure,
    cashReserve = cashReserve,
    closingDay = closingDay,
)

fun Plan.bankFixedCostEntities() = bankFixedCosts.mapIndexed { i, it -> BankFixedCostEntity(it.id, it.name, it.amount, it.day, i) }
fun Plan.cardFixedCostEntities() = cardFixedCosts.mapIndexed { i, it -> CardFixedCostEntity(it.id, it.name, it.amount, i) }
fun Plan.installmentEntities() =
    installments.mapIndexed { i, it -> InstallmentEntity(it.id, it.name, it.amount, it.firstMonth, it.totalCount, i) }
fun Plan.variableCategoryEntities() = variableCategories.mapIndexed { i, it -> VariableCategoryEntity(it.id, it.name, it.planned, i) }

fun IncomeEntryEntity.toDomain() = IncomeEntry(id, name, amount, date)
fun IncomeEntry.toEntity() = IncomeEntryEntity(id, name, amount, date)
fun ExpenseEntity.toDomain() = Expense(id, name, amount, date, categoryId, method)
fun Expense.toEntity() = ExpenseEntity(id, name, amount, date, categoryId, method)
fun BillPaymentEntity.toDomain() = BillPayment(month, fixedCostId, amount, date)
fun BillPayment.toEntity() = BillPaymentEntity(month, fixedCostId, amount, date)
fun BillSkipEntity.toDomain() = BillSkip(month, fixedCostId)
fun BillSkip.toEntity() = BillSkipEntity(month, fixedCostId)
fun AllocationMarkEntity.toDomain() = AllocationMark(month, kind)
fun AllocationMark.toEntity() = AllocationMarkEntity(month, kind)
