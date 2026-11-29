package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth

/** Dia de vencimento de Oferta e Reserva no checklist. */
const val ALLOCATION_DUE_DAY = 5

sealed interface BillRef {
    data class Allocation(val kind: AllocationKind) : BillRef
    data class Fixed(val fixedCostId: String) : BillRef
}

data class BillItem(
    val ref: BillRef,
    val name: String,
    /** Valor previsto (para Oferta, calculado sobre a receita do mês). */
    val amount: Long,
    val day: Int?,
    val paid: Boolean,
    /** Só para fixos pagos. */
    val paidAmount: Long? = null,
    val paidDate: LocalDate? = null,
    /** Data do "dia" dentro do período do mês; nula se não tem dia (ou o período não contém esse dia). */
    val dueDate: LocalDate? = null,
    /** Fixo dispensado neste mês: não está pago nem pendente. */
    val skipped: Boolean = false,
) {
    /** Ainda a pagar (nem pago nem dispensado). */
    val pending: Boolean get() = !paid && !skipped
}

data class BillsSummary(
    /** Ordenados pela data dentro do período; sem dia no fim. */
    val items: List<BillItem>,
    /** Pagas entre as que contam (dispensadas ficam fora de "N de M pagas"). */
    val paidCount: Int,
    /** Soma paga (valor real quando houver). */
    val paidAmount: Long,
    /** "Falta pagar": soma prevista das não pagas. */
    val remainingAmount: Long,
    val overdueCount: Int,
    /** Nulo quando todas estão pagas. */
    val next: BillItem?,
) {
    /** Contas que valem neste mês: todas menos as dispensadas. */
    val totalCount: Int get() = items.count { !it.skipped }
    val skippedCount: Int get() = items.count { it.skipped }
}

/**
 * Primeira data do [period] com o dia [day] (no mês curto, o último dia). Com o período 02/10 a 01/11,
 * dia 5 → 05/10 e dia 1 → 01/11.
 */
fun dueDateIn(period: MonthPeriod, day: Int): LocalDate? =
    generateSequence(YearMonth.from(period.start)) { it.plusMonths(1) }
        .takeWhile { !it.isAfter(YearMonth.from(period.end)) }
        .map { it.atDay(minOf(day, it.lengthOfMonth())) }
        .firstOrNull { it in period }

/** Contas do mês. Desfrute não é conta. [today] decide atrasadas e próxima (só se estiver no período). */
fun monthBills(plan: Plan, monthData: MonthData, today: LocalDate): BillsSummary {
    val result = calculateMonth(plan, monthData)
    val period = monthData.period
    fun due(day: Int?) = day?.let { dueDateIn(period, it) }
    val allocations = listOf(
        BillItem(
            BillRef.Allocation(AllocationKind.OFFERING), "Oferta", result.offering, ALLOCATION_DUE_DAY,
            monthData.isMarked(AllocationKind.OFFERING), dueDate = due(ALLOCATION_DUE_DAY),
        ),
        BillItem(
            BillRef.Allocation(AllocationKind.SAVINGS), "Reserva financeira", plan.savings, ALLOCATION_DUE_DAY,
            monthData.isMarked(AllocationKind.SAVINGS), dueDate = due(ALLOCATION_DUE_DAY),
        ),
    )
    val fixed = plan.bankFixedCosts.map { cost ->
        val payment = monthData.paymentFor(cost.id)
        BillItem(
            BillRef.Fixed(cost.id), cost.name, cost.amount, cost.day, payment != null, payment?.amount, payment?.date,
            dueDate = due(cost.day), skipped = monthData.isSkipped(cost.id),
        )
    }
    // sortedBy é estável: empates mantêm a ordem do plano, como no protótipo.
    val items = (allocations + fixed).sortedBy { it.dueDate ?: LocalDate.MAX }
    val unpaid = items.filter { it.pending }

    val inPeriod = today in period
    val overdue = if (!inPeriod) 0 else unpaid.count { it.dueDate != null && it.dueDate.isBefore(today) }
    val next = if (!inPeriod) {
        unpaid.firstOrNull()
    } else {
        unpaid.firstOrNull { it.dueDate != null && !it.dueDate.isBefore(today) } ?: unpaid.firstOrNull()
    }

    return BillsSummary(
        items = items,
        paidCount = items.count { it.paid },
        paidAmount = items.filter { it.paid }.sumOf { it.paidAmount ?: it.amount },
        remainingAmount = unpaid.sumOf { it.amount },
        overdueCount = overdue,
        next = next,
    )
}
