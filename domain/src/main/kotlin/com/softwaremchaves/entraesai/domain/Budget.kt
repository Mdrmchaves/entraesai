package com.softwaremchaves.entraesai.domain

import java.time.YearMonth

/** Números de um mês. Os nomes seguem o glossário de docs/dominio.md. */
data class MonthResult(
    val month: YearMonth,
    val income: Long,
    val offering: Long,
    /** oferta + reserva + desfrute */
    val allocations: Long,
    /** saldoParaGastos = receita − alocações */
    val balanceForSpending: Long,
    val bankFixedCosts: Long,
    val cashReserve: Long,
    val cardCeiling: Long,
    val cardFixedCosts: Long,
    val cardAvailable: Long,
    val installments: Long,
    val spendableAmount: Long,
    val variables: Long,
    /** Capital de giro usado (lançamentos em dinheiro fora do Desfrute). Só informativo. */
    val cashSpent: Long,
    val leisureSpent: Long,
    /** Reembolsáveis lançados no mês (quanto cobrar). Fora de todas as contas. */
    val reimbursableSpent: Long = 0,
    val freeMargin: Long,
)

/**
 * Calcula o mês [openMonth].month + [offset]. Offset 0 é o mês aberto e usa o realizado
 * de [openMonth]; offsets > 0 usam só o previsto do [plan].
 */
fun calculateMonth(plan: Plan, openMonth: MonthData, offset: Int = 0): MonthResult {
    require(offset >= 0) { "offset negativo: meses passados usam o snapshot do mês fechado" }
    val month = openMonth.month.plusMonths(offset.toLong())
    val realized = offset == 0

    val entries = openMonth.monthIncomeEntries
    val income = if (realized && openMonth.incomeComplete && entries.isNotEmpty()) {
        entries.sumOf { it.amount }
    } else {
        plan.plannedIncome
    }
    val offering = offeringOf(income, plan.offeringBasisPointsOfIncome)
    val allocations = offering + plan.savings + plan.leisure
    val balanceForSpending = income - allocations

    val bankFixedCosts = plan.bankFixedCosts.sumOf { cost ->
        when {
            !realized -> cost.amount
            openMonth.isSkipped(cost.id) -> 0L
            else -> openMonth.paymentFor(cost.id)?.amount ?: cost.amount
        }
    }
    val ceiling = balanceForSpending - bankFixedCosts - plan.cashReserve
    val cardFixedCosts = plan.cardFixedCosts.sumOf { it.amount }
    val cardAvailable = ceiling - cardFixedCosts
    val installments = plan.installments.filter { it.isActiveIn(month) }.sumOf { it.amount }
    val spendable = cardAvailable - installments

    val expenses = if (realized) openMonth.monthExpenses else emptyList()
    val variables = if (realized) {
        expenses.filter { it.method == PaymentMethod.CARD && it.countsInBudget }.sumOf { it.amount }
    } else {
        plan.variableCategories.filter { !it.isReimbursable }.sumOf { it.planned }
    }
    val cashSpent = expenses.filter { it.method == PaymentMethod.CASH && it.countsInBudget }.sumOf { it.amount }
    val leisureSpent = expenses.filter { it.isLeisure }.sumOf { it.amount }
    val reimbursableSpent = expenses.filter { it.isReimbursable }.sumOf { it.amount }

    return MonthResult(
        month = month,
        income = income,
        offering = offering,
        allocations = allocations,
        balanceForSpending = balanceForSpending,
        bankFixedCosts = bankFixedCosts,
        cashReserve = plan.cashReserve,
        cardCeiling = ceiling,
        cardFixedCosts = cardFixedCosts,
        cardAvailable = cardAvailable,
        installments = installments,
        spendableAmount = spendable,
        variables = variables,
        cashSpent = cashSpent,
        leisureSpent = leisureSpent,
        reimbursableSpent = reimbursableSpent,
        freeMargin = spendable - variables,
    )
}

/** round(receita × pontosBase / 10000), meio para cima (igual ao Math.round do protótipo). */
fun offeringOf(income: Long, basisPoints: Int): Long = Math.floorDiv(income * basisPoints + 5_000, 10_000L)

/** Projeção: [months] meses a partir do mês aberto (mês 0 realizado, demais previstos). */
fun projection(plan: Plan, openMonth: MonthData, months: Int = 12): List<MonthResult> =
    (0 until months).map { calculateMonth(plan, openMonth, it) }

data class CategorySpending(val category: VariableCategory, val spent: Long, val count: Int)

/** "Variáveis no mês": gasto e quantidade de lançamentos por categoria, em qualquer forma de pagamento. */
fun variableSpending(plan: Plan, openMonth: MonthData): List<CategorySpending> {
    val byCategory = openMonth.monthExpenses.groupBy { it.categoryId }
    return plan.variableCategories.map { category ->
        val expenses = byCategory[category.id].orEmpty()
        CategorySpending(category, expenses.sumOf { it.amount }, expenses.size)
    }
}

enum class CardStatus { OK, WARNING, OVER }

data class CardUsage(
    val used: Long,
    val ceiling: Long,
    /** Uso em pontos-base do teto (7524 = 75,24%), arredondado; nulo quando o teto ≤ 0 e há uso. */
    val basisPoints: Long?,
    val status: CardStatus,
)

/** Uso do cartão no mês aberto: fixos no cartão + parcelas + variáveis. < 80% ok, ≥ 80% atenção, ≥ 100% estourou. */
fun cardUsage(result: MonthResult): CardUsage {
    val used = result.cardFixedCosts + result.installments + result.variables
    val ceiling = result.cardCeiling
    if (ceiling <= 0) {
        return if (used > 0) CardUsage(used, ceiling, null, CardStatus.OVER) else CardUsage(used, ceiling, 0, CardStatus.OK)
    }
    // Comparações em inteiros para não depender de ponto flutuante.
    val status = when {
        used >= ceiling -> CardStatus.OVER
        used * 10 >= ceiling * 8 -> CardStatus.WARNING
        else -> CardStatus.OK
    }
    val basisPoints = Math.floorDiv(used * 20_000 + ceiling, 2 * ceiling)
    return CardUsage(used, ceiling, basisPoints, status)
}

/** "Usar gastos deste mês como previsto": o previsto de cada categoria passa a ser o gasto do mês aberto. */
fun useActualAsPlanned(plan: Plan, openMonth: MonthData): Plan {
    val spent = variableSpending(plan, openMonth).associate { it.category.id to it.spent }
    // Reembolsáveis fica com previsto 0: não entra na conta.
    return plan.copy(variableCategories = plan.variableCategories.map { if (it.isReimbursable) it else it.copy(planned = spent[it.id] ?: 0) })
}
