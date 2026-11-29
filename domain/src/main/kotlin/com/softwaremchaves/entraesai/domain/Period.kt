package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth

/** Maior dia de fechamento aceito (todo mês tem dia 28). */
const val MAX_CLOSING_DAY = 28

/**
 * Período de um mês do orçamento. Com fechamento no dia 2, "Outubro" vai de 02/10 a 01/11
 * (às 00:00 do dia 2 a fatura vira e já começa o mês seguinte):
 * o nome é o do mês em que o período começa (decisão 6 em docs/dominio.md).
 */
data class MonthPeriod(val month: YearMonth, val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "Período inválido: $start a $end" }
    }

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    companion object {
        /** Mês do calendário (sem dia de fechamento). */
        fun calendar(month: YearMonth) = MonthPeriod(month, month.atDay(1), month.atEndOfMonth())
    }
}

/**
 * Último dia do mês [month]: a véspera do dia [closingDay] do mês seguinte (o dia de fechamento já é
 * do mês novo). Sem dia, ou com dia 1, é o fim do próprio mês (mês do calendário).
 */
fun periodEnd(month: YearMonth, closingDay: Int?): LocalDate {
    require(closingDay == null || closingDay in 1..MAX_CLOSING_DAY) { "Dia de fechamento deve estar entre 1 e $MAX_CLOSING_DAY." }
    return if (closingDay == null) month.atEndOfMonth() else month.plusMonths(1).atDay(closingDay).minusDays(1)
}

/**
 * Período de [month]: começa no dia seguinte ao fim do mês anterior ([previousEnd]) e termina no
 * fechamento deste mês. Cada mês usa o próprio dia de fechamento, então mudar o dia vale só daqui
 * para frente, sem buraco nem sobreposição. [previousEnd] nulo (primeiro mês do app): começa no dia 1.
 */
fun periodOf(month: YearMonth, closingDay: Int?, previousEnd: LocalDate?): MonthPeriod =
    MonthPeriod(month, previousEnd?.plusDays(1) ?: month.atDay(1), periodEnd(month, closingDay))
