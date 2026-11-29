package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth

/** SEED() de docs/prototipo/index.html, com as parcelas convertidas para data absoluta. */
object PrototypeSeed {
    val OCT_2026: YearMonth = YearMonth.of(2026, 10)

    val plan = Plan(
        plannedIncomeName = "Salário",
        plannedIncome = 900_000,
        offeringBasisPointsOfIncome = 200,
        savings = 100_000,
        leisure = 40_000,
        cashReserve = 40_000,
        bankFixedCosts = listOf(
            BankFixedCost("f1", "Aluguel + condomínio", 220_000),
            BankFixedCost("f2", "Água", 12_000),
            BankFixedCost("f3", "Energia", 18_000),
            BankFixedCost("f4", "Gás", 8_000),
            BankFixedCost("f5", "Plano de saúde", 65_000),
            BankFixedCost("f6", "Financiamento do carro", 120_000, day = 9),
            BankFixedCost("f7", "Streaming de TV", 3_500, day = 27),
            BankFixedCost("f8", "Academia", 12_000, day = 17),
            BankFixedCost("f9", "Celular", 6_000, day = 5),
        ),
        cardFixedCosts = listOf(
            CardFixedCost("c1", "Curso online", 25_000),
            CardFixedCost("c2", "Armazenamento na nuvem", 1_000),
            CardFixedCost("c3", "Proteção (seguros)", 9_000),
            CardFixedCost("c4", "Streaming de música", 2_190),
            CardFixedCost("c5", "Seguro do carro", 22_000),
        ),
        installments = listOf(
            Installment("p1", "Notebook", 45_000, OCT_2026, totalCount = 2),
            Installment("p2", "Geladeira", 18_000, OCT_2026, totalCount = 8),
            Installment("p3", "Curso de inglês", 15_000, OCT_2026, totalCount = null),
        ),
        variableCategories = listOf(
            VariableCategory("v1", "Alimentação básica"),
            VariableCategory("v2", "Alimentação supérflua"),
            VariableCategory("v3", "Combustível"),
            VariableCategory("v4", "Variáveis"),
            VariableCategory("v5", "Genérico"),
        ),
    )

    private val lastDay = LocalDate.of(2026, 10, 31)

    val october = MonthData(
        month = OCT_2026,
        incomeEntries = listOf(IncomeEntry("e1", "Salário", 900_000, LocalDate.of(2026, 10, 5))),
        incomeComplete = true,
        expenses = listOf(
            Expense("l1", "Acumulado até aqui (planilha)", 25_000, lastDay, "v1", PaymentMethod.CARD),
            Expense("l2", "Acumulado até aqui (planilha)", 12_000, lastDay, "v3", PaymentMethod.CARD),
            Expense("l3", "Acumulado até aqui (planilha)", 4_500, lastDay, "v5", PaymentMethod.CARD),
        ),
    )
}
