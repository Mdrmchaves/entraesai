package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

// Todo valor monetário é Long em centavos. IDs são UUIDs em String.

/** Id fixo da categoria especial Desfrute (não é variável e não entra em teto nem margem). */
const val LEISURE_CATEGORY_ID = "leisure"

/** Id fixo da categoria Reembolsáveis: aparece em "Variáveis no mês" (quanto cobrar), mas fica fora de todas as contas. */
const val REIMBURSABLE_CATEGORY_ID = "reimbursable"

/** Plano: vale para todos os meses (um snapshot dele congela um mês fechado). */
data class Plan(
    val plannedIncomeName: String,
    val plannedIncome: Long,
    /** Oferta em pontos-base sobre a RECEITA do mês (200 = 2%). */
    val offeringBasisPointsOfIncome: Int = 200,
    val savings: Long,
    /** Limite mensal do envelope de Desfrute. */
    val leisure: Long,
    val cashReserve: Long,
    /** Dia de fechamento da fatura (1..28): a partir das 00:00 dele já é o mês seguinte. Nulo = mês do calendário. Ver Period.kt. */
    val closingDay: Int? = null,
    val bankFixedCosts: List<BankFixedCost> = emptyList(),
    val cardFixedCosts: List<CardFixedCost> = emptyList(),
    val installments: List<Installment> = emptyList(),
    val variableCategories: List<VariableCategory> = emptyList(),
) {
    init {
        require(closingDay == null || closingDay in 1..MAX_CLOSING_DAY) { "Dia de fechamento deve estar entre 1 e $MAX_CLOSING_DAY." }
    }
}

data class BankFixedCost(val id: String, val name: String, val amount: Long, val day: Int? = null) {
    init {
        require(day == null || day in 1..31) { "day deve estar entre 1 e 31" }
    }
}

data class CardFixedCost(val id: String, val name: String, val amount: Long)

/** [totalCount] nulo = sem fim. */
data class Installment(
    val id: String,
    val name: String,
    val amount: Long,
    val firstMonth: YearMonth,
    val totalCount: Int?,
) {
    /** 0 no primeiro mês; negativo antes dele. */
    fun indexIn(month: YearMonth): Long = ChronoUnit.MONTHS.between(firstMonth, month)

    fun isActiveIn(month: YearMonth): Boolean {
        val k = indexIn(month)
        return k >= 0 && (totalCount == null || k < totalCount)
    }

    /** Último mês cobrado, ou nulo se não tem fim. */
    val lastMonth: YearMonth? get() = totalCount?.let { firstMonth.plusMonths(it - 1L) }
}

data class VariableCategory(val id: String, val name: String, val planned: Long = 0) {
    val isReimbursable: Boolean get() = id == REIMBURSABLE_CATEGORY_ID
}

enum class PaymentMethod { CARD, CASH }

data class IncomeEntry(val id: String, val name: String, val amount: Long, val date: LocalDate)

data class Expense(
    val id: String,
    val name: String,
    val amount: Long,
    val date: LocalDate,
    val categoryId: String,
    val method: PaymentMethod,
) {
    val isLeisure: Boolean get() = categoryId == LEISURE_CATEGORY_ID
    val isReimbursable: Boolean get() = categoryId == REIMBURSABLE_CATEGORY_ID

    /** Desfrute e Reembolsáveis não entram no teto, na margem nem no capital de giro. */
    val countsInBudget: Boolean get() = !isLeisure && !isReimbursable
}

/** Pagamento real de um fixo no extrato, por (mês, conta). */
data class BillPayment(val month: YearMonth, val fixedCostId: String, val amount: Long, val date: LocalDate)

/** Conta fixa dispensada no mês (alguém pagou, crédito etc.): vale zero naquele mês e não fica pendente. */
data class BillSkip(val month: YearMonth, val fixedCostId: String)

enum class AllocationKind { OFFERING, SAVINGS }

/** Marcação de pago de Oferta ou Reserva, por mês. Sem valor. */
data class AllocationMark(val month: YearMonth, val kind: AllocationKind)

/** O que foi realizado em um mês. Itens de outros meses são ignorados nos cálculos. */
data class MonthData(
    val month: YearMonth,
    val incomeEntries: List<IncomeEntry> = emptyList(),
    /** Marcado pelo usuário quando todas as entradas do mês chegaram (decisão 0 em docs/dominio.md). */
    val incomeComplete: Boolean = false,
    val expenses: List<Expense> = emptyList(),
    val billPayments: List<BillPayment> = emptyList(),
    val allocationMarks: List<AllocationMark> = emptyList(),
    /** Datas que pertencem a este mês (com dia de fechamento, atravessa o mês do calendário). */
    val period: MonthPeriod = MonthPeriod.calendar(month),
    /** Contas fixas dispensadas neste mês (decisão 7 em docs/dominio.md). */
    val billSkips: List<BillSkip> = emptyList(),
) {
    init {
        require(period.month == month) { "Período de ${period.month} em dados de $month" }
    }

    val monthIncomeEntries: List<IncomeEntry> get() = incomeEntries.filter { it.date in period }
    val monthExpenses: List<Expense> get() = expenses.filter { it.date in period }
    fun paymentFor(fixedCostId: String): BillPayment? =
        billPayments.firstOrNull { it.month == month && it.fixedCostId == fixedCostId }
    fun isMarked(kind: AllocationKind): Boolean = allocationMarks.any { it.month == month && it.kind == kind }
    /** Pagamento vence a dispensa: se as duas existirem, vale o pago. */
    fun isSkipped(fixedCostId: String): Boolean =
        paymentFor(fixedCostId) == null && billSkips.any { it.month == month && it.fixedCostId == fixedCostId }
}
