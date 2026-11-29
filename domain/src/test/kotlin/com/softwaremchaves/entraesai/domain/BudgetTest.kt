package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.PrototypeSeed.OCT_2026
import com.softwaremchaves.entraesai.domain.PrototypeSeed.october
import com.softwaremchaves.entraesai.domain.PrototypeSeed.plan
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

// Casos de referência de docs/dominio.md (mesmos números de docs/prototipo/check.js).
class BudgetTest {

    @Test
    fun `mes aberto do prototipo`() {
        val r = calculateMonth(plan, october)
        assertEquals(900_000, r.income)
        assertEquals(18_000, r.offering)
        assertEquals(742_000, r.balanceForSpending)
        assertEquals(464_500, r.bankFixedCosts)
        assertEquals(237_500, r.cardCeiling)
        assertEquals(59_190, r.cardFixedCosts)
        assertEquals(178_310, r.cardAvailable)
        assertEquals(78_000, r.installments)
        assertEquals(100_310, r.spendableAmount)
        assertEquals(41_500, r.variables)
        assertEquals(58_810, r.freeMargin)
        assertEquals(0, r.cashSpent)
        assertEquals(0, r.leisureSpent)
    }

    @Test
    fun `uso do cartao 75,24 por cento ok`() {
        val u = cardUsage(calculateMonth(plan, october))
        assertEquals(178_690, u.used)
        assertEquals(7_524, u.basisPoints)
        assertEquals(CardStatus.OK, u.status)
    }

    @Test
    fun `status do cartao nos limites de 80 e 100 por cento`() {
        val base = calculateMonth(plan, october)
        fun status(used: Long, ceiling: Long) =
            cardUsage(base.copy(cardCeiling = ceiling, cardFixedCosts = used, installments = 0, variables = 0)).status
        assertEquals(CardStatus.OK, status(79_999, 100_000))
        assertEquals(CardStatus.WARNING, status(80_000, 100_000))
        assertEquals(CardStatus.WARNING, status(99_999, 100_000))
        assertEquals(CardStatus.OVER, status(100_000, 100_000))
        assertEquals(CardStatus.OVER, status(1, 0))
        assertEquals(CardStatus.OK, status(0, 0))
    }

    @Test
    fun `valor disponivel nos 12 meses da projecao`() {
        val expected = listOf(100_310L, 100_310) + List(6) { 145_310L } + List(4) { 163_310L }
        val rows = projection(plan, october)
        assertEquals(expected, rows.map { it.spendableAmount })
        assertEquals((0L..11).map { OCT_2026.plusMonths(it) }, rows.map { it.month })
    }

    @Test
    fun `parcelas por mes`() {
        assertEquals(78_000, calculateMonth(plan, october, 1).installments)
        assertEquals(33_000, calculateMonth(plan, october, 2).installments)
        assertEquals(15_000, calculateMonth(plan, october, 8).installments)
    }

    @Test
    fun `meses futuros usam variaveis previstas`() {
        assertEquals(0, calculateMonth(plan, october, 1).variables)
        val planned = plan.copy(variableCategories = plan.variableCategories.map { it.copy(planned = 10_000) })
        val r = calculateMonth(planned, october, 1)
        assertEquals(50_000, r.variables)
        assertEquals(r.spendableAmount - 50_000, r.freeMargin)
    }

    @Test
    fun `agua paga por valor real vale so no mes aberto`() {
        val data = october.copy(billPayments = listOf(BillPayment(OCT_2026, "f2", 13_500, LocalDate.of(2026, 10, 10))))
        val r = calculateMonth(plan, data)
        assertEquals(466_000, r.bankFixedCosts)
        assertEquals(236_000, r.cardCeiling)
        assertEquals(57_310, r.freeMargin)
        assertEquals(464_500, calculateMonth(plan, data, 1).bankFixedCosts)
    }

    @Test
    fun `pagamento de outro mes nao vale no mes aberto`() {
        val data = october.copy(
            billPayments = listOf(BillPayment(YearMonth.of(2026, 9), "f2", 13_500, LocalDate.of(2026, 9, 10))),
        )
        assertEquals(464_500, calculateMonth(plan, data).bankFixedCosts)
    }

    @Test
    fun `entrada extra com receita completa`() {
        val extra = IncomeEntry("e2", "Extra", 50_000, LocalDate.of(2026, 10, 20))
        val data = october.copy(incomeEntries = october.incomeEntries + extra)
        val r = calculateMonth(plan, data)
        assertEquals(950_000, r.income)
        assertEquals(19_000, r.offering)
        assertEquals(286_500, r.cardCeiling)
        assertEquals(107_810, r.freeMargin)
        assertEquals(900_000, calculateMonth(plan, data, 1).income)
    }

    @Test
    fun `entrada parcial sem receita completa usa a prevista`() {
        val data = october.copy(
            incomeEntries = listOf(IncomeEntry("e1", "Metade", 650_000, LocalDate.of(2026, 10, 5))),
            incomeComplete = false,
        )
        assertEquals(900_000, calculateMonth(plan, data).income)
        assertEquals(650_000, calculateMonth(plan, data.copy(incomeComplete = true)).income)
    }

    @Test
    fun `receita completa sem entradas usa a prevista`() {
        assertEquals(900_000, calculateMonth(plan, october.copy(incomeEntries = emptyList())).income)
    }

    @Test
    fun `entrada e lancamento de outro mes sao ignorados`() {
        val sept = LocalDate.of(2026, 9, 30)
        val data = october.copy(
            incomeEntries = october.incomeEntries + IncomeEntry("e9", "Setembro", 99_000, sept),
            expenses = october.expenses + Expense("l9", "Setembro", 99_000, sept, "v1", PaymentMethod.CARD),
        )
        val r = calculateMonth(plan, data)
        assertEquals(900_000, r.income)
        assertEquals(41_500, r.variables)
    }

    @Test
    fun `desfrute nao entra em variaveis nem margem`() {
        val base = calculateMonth(plan, october)
        val leisure = Expense("d1", "Cinema", 12_000, LocalDate.of(2026, 10, 15), LEISURE_CATEGORY_ID, PaymentMethod.CARD)
        val r = calculateMonth(plan, october.copy(expenses = october.expenses + leisure))
        assertEquals(12_000, r.leisureSpent)
        assertEquals(base.variables, r.variables)
        assertEquals(base.freeMargin, r.freeMargin)
        assertEquals(0, r.cashSpent)
        assertEquals(cardUsage(base), cardUsage(r))
    }

    @Test
    fun `dinheiro conta no capital de giro e nao no cartao`() {
        val day = LocalDate.of(2026, 10, 15)
        val data = october.copy(
            expenses = october.expenses +
                Expense("x1", "Feira", 8_000, day, "v1", PaymentMethod.CASH) +
                Expense("x2", "Bar", 3_000, day, LEISURE_CATEGORY_ID, PaymentMethod.CASH),
        )
        val r = calculateMonth(plan, data)
        assertEquals(8_000, r.cashSpent)
        assertEquals(3_000, r.leisureSpent)
        assertEquals(41_500, r.variables)
        assertEquals(58_810, r.freeMargin)
    }

    @Test
    fun `gasto por categoria conta cartao e dinheiro e ignora desfrute`() {
        val day = LocalDate.of(2026, 10, 15)
        val data = october.copy(
            expenses = october.expenses +
                Expense("x1", "Feira", 8_000, day, "v1", PaymentMethod.CASH) +
                Expense("x2", "Bar", 3_000, day, LEISURE_CATEGORY_ID, PaymentMethod.CARD),
        )
        val spending = variableSpending(plan, data).associate { it.category.id to (it.spent to it.count) }
        assertEquals(33_000L to 2, spending["v1"])
        assertEquals(0L to 0, spending["v2"])
        assertEquals(12_000L to 1, spending["v3"])
        assertEquals(4_500L to 1, spending["v5"])
        assertEquals(5, spending.size)
    }

    @Test
    fun `oferta arredonda meio para cima`() {
        assertEquals(18_000, offeringOf(900_000, 200))
        assertEquals(22_500, offeringOf(900_000, 250))
        assertEquals(1, offeringOf(25, 200)) // 0,5 → 1
        assertEquals(0, offeringOf(24, 200)) // 0,48 → 0
    }
}
