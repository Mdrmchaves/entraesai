package com.softwaremchaves.entraesai.data

import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.CategoryRevision
import com.softwaremchaves.entraesai.domain.CardFixedCost
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.REIMBURSABLE_CATEGORY_ID
import com.softwaremchaves.entraesai.domain.VariableCategory
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/**
 * Dados iniciais na primeira abertura: dados fictícios de exemplo (SEED do protótipo), outubro/2026.
 * IDs são UUIDs determinísticos, iguais em toda instalação: restaurar um backup num aparelho novo
 * não duplica os itens do seed.
 */
object Seed {
    val month: YearMonth = YearMonth.of(2026, 10)

    private fun id(key: String): String = UUID.nameUUIDFromBytes("entraesai-seed:$key".toByteArray()).toString()

    val plan = Plan(
        plannedIncomeName = "Salário",
        plannedIncome = 900_000,
        offeringBasisPointsOfIncome = 200,
        savings = 100_000,
        leisure = 40_000,
        cashReserve = 40_000,
        bankFixedCosts = listOf(
            BankFixedCost(id("f1"), "Aluguel + condomínio", 220_000),
            BankFixedCost(id("f2"), "Água", 12_000),
            BankFixedCost(id("f3"), "Energia", 18_000),
            BankFixedCost(id("f4"), "Gás", 8_000),
            BankFixedCost(id("f5"), "Plano de saúde", 65_000),
            BankFixedCost(id("f6"), "Financiamento do carro", 120_000, day = 9),
            BankFixedCost(id("f7"), "Streaming de TV", 3_500, day = 27),
            BankFixedCost(id("f8"), "Academia", 12_000, day = 17),
            BankFixedCost(id("f9"), "Celular", 6_000, day = 5),
        ),
        cardFixedCosts = listOf(
            CardFixedCost(id("c1"), "Curso online", 25_000),
            CardFixedCost(id("c2"), "Armazenamento na nuvem", 1_000),
            CardFixedCost(id("c3"), "Proteção (seguros)", 9_000),
            CardFixedCost(id("c4"), "Streaming de música", 2_190),
            CardFixedCost(id("c5"), "Seguro do carro", 22_000),
        ),
        // "Restam N" em outubro virou total = N.
        installments = listOf(
            Installment(id("p1"), "Notebook", 45_000, month, totalCount = 2),
            Installment(id("p2"), "Geladeira", 18_000, month, totalCount = 8),
            Installment(id("p3"), "Curso de inglês", 15_000, month, totalCount = null),
        ),
        variableCategories = listOf(
            VariableCategory(id("v1"), "Alimentação básica"),
            VariableCategory(id("v2"), "Alimentação supérflua"),
            VariableCategory(id("v3"), "Combustível"),
            VariableCategory(id("v5"), "Genérico"),
            VariableCategory(REIMBURSABLE_CATEGORY_ID, "Reembolsáveis"),
        ),
    )

    /** Decisão 9: "Variáveis" (v4) sai, os lançamentos e o previsto dela vão para "Genérico" (v5) e "Reembolsáveis" (id fixo) entra. */
    val categoryRevision = CategoryRevision(id("v4"), id("v5"), "Genérico", VariableCategory(REIMBURSABLE_CATEGORY_ID, "Reembolsáveis"))

    val incomeEntries = listOf(
        IncomeEntry(id("e1"), "Salário", 900_000, LocalDate.of(2026, 10, 5)),
    )

    /** A única entrada já é a receita inteira do mês. */
    const val INCOME_COMPLETE = true

    private val lastDay = LocalDate.of(2026, 10, 31)
    val expenses = listOf(
        Expense(id("l1"), "Acumulado até aqui (planilha)", 25_000, lastDay, id("v1"), PaymentMethod.CARD),
        Expense(id("l2"), "Acumulado até aqui (planilha)", 12_000, lastDay, id("v3"), PaymentMethod.CARD),
        Expense(id("l3"), "Acumulado até aqui (planilha)", 4_500, lastDay, id("v5"), PaymentMethod.CARD),
    )
}
