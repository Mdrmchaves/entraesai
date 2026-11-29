package com.softwaremchaves.entraesai.ui

import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.Plan
import java.time.YearMonth

/** Parcela pronta para exibir, com o texto de situação em relação ao mês aberto. */
data class InstallmentRow(val installment: Installment, val activeNow: Boolean, val info: String)

/** Ordenadas pelo fim (sem fim por último), como no protótipo. */
fun installmentRows(plan: Plan, month: YearMonth): List<InstallmentRow> =
    plan.installments
        .sortedBy { it.lastMonth ?: YearMonth.of(9999, 12) }
        .map { InstallmentRow(it, it.isActiveIn(month), installmentInfo(it, month)) }

/** "parcela 3 de 10 · termina em mai/27", "começa em nov/26 · termina em jan/27", "sem fim". */
fun installmentInfo(p: Installment, month: YearMonth): String {
    val end = p.lastMonth
    val endText = when {
        end == null -> "sem fim"
        end.isBefore(month) -> "terminou em ${shortMonth(end)}"
        else -> "termina em ${shortMonth(end)}"
    }
    val index = p.indexIn(month)
    return when {
        index < 0 -> "começa em ${shortMonth(p.firstMonth)} · $endText"
        p.totalCount != null && p.isActiveIn(month) -> "parcela ${index + 1} de ${p.totalCount} · $endText"
        else -> endText
    }
}
