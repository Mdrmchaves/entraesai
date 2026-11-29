package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth

/** Resultado da virada: meses a fechar (com snapshot do plano) e o novo mês aberto. */
data class Rollover(val monthsToClose: List<YearMonth>, val openMonth: YearMonth)

/**
 * Fecha cada mês cujo período já terminou antes de [today], a partir de [lastOpen], inclusive meses
 * sem uso. Com fechamento no dia 2, outubro continua aberto em 01/11 e fecha em 02/11.
 * Se o relógio voltar, nada fecha e o mês aberto fica.
 */
fun rollover(lastOpen: YearMonth, today: LocalDate, closingDay: Int?): Rollover {
    val months = generateSequence(lastOpen) { it.plusMonths(1) }
        .takeWhile { periodEnd(it, closingDay).isBefore(today) }
        .toList()
    return Rollover(months, months.lastOrNull()?.plusMonths(1) ?: lastOpen)
}
