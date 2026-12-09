package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.PrototypeSeed.october
import com.softwaremchaves.entraesai.domain.PrototypeSeed.plan
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

// Decisão 9: Reembolsáveis aparece em "Variáveis no mês" (quanto cobrar), mas não entra em nenhuma conta.
class ReimbursableTest {

    private val withReimbursable = plan.copy(
        variableCategories = plan.variableCategories + VariableCategory(REIMBURSABLE_CATEGORY_ID, "Reembolsáveis", planned = 50_000),
    )
    private val day = LocalDate.of(2026, 10, 15)
    private val onCard = Expense("r1", "Remédio da mãe", 20_000, day, REIMBURSABLE_CATEGORY_ID, PaymentMethod.CARD)
    private val inCash = Expense("r2", "Uber do trabalho", 3_000, day, REIMBURSABLE_CATEGORY_ID, PaymentMethod.CASH)

    @Test
    fun `nao entra em variaveis, margem, uso do cartao nem capital de giro`() {
        val base = calculateMonth(withReimbursable, october)
        val r = calculateMonth(withReimbursable, october.copy(expenses = october.expenses + onCard + inCash))
        assertEquals(base.variables, r.variables)
        assertEquals(58_810, r.freeMargin)
        assertEquals(base.cashSpent, r.cashSpent)
        assertEquals(cardUsage(base), cardUsage(r))
        assertEquals(23_000, r.reimbursableSpent)
    }

    @Test
    fun `previsto de Reembolsaveis nao entra na projecao`() {
        assertEquals(
            calculateMonth(plan, october, offset = 1).freeMargin,
            calculateMonth(withReimbursable, october, offset = 1).freeMargin,
        )
    }

    @Test
    fun `aparece em Variaveis no mes com total e quantidade`() {
        val spending = variableSpending(withReimbursable, october.copy(expenses = october.expenses + onCard + inCash))
        val line = spending.single { it.category.isReimbursable }
        assertEquals(23_000, line.spent)
        assertEquals(2, line.count)
    }

    @Test
    fun `usar gastos como previsto deixa Reembolsaveis como estava`() {
        val updated = useActualAsPlanned(withReimbursable, october.copy(expenses = october.expenses + onCard))
        assertEquals(50_000, updated.variableCategories.single { it.isReimbursable }.planned)
    }
}
