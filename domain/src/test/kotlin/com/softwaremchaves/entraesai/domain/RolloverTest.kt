package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class RolloverTest {

    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)

    @Test
    fun `mesmo mes nao fecha nada`() {
        assertEquals(Rollover(emptyList(), oct), rollover(oct, LocalDate.of(2026, 10, 31), null))
    }

    @Test
    fun `virada simples no mes do calendario`() {
        assertEquals(Rollover(listOf(oct), nov), rollover(oct, LocalDate.of(2026, 11, 1), null))
    }

    @Test
    fun `com fechamento dia 2 outubro fecha as 00h de 2 de novembro`() {
        assertEquals(Rollover(emptyList(), oct), rollover(oct, LocalDate.of(2026, 11, 1), 2))
        assertEquals(Rollover(listOf(oct), nov), rollover(oct, LocalDate.of(2026, 11, 2), 2))
    }

    @Test
    fun `meses sem uso tambem fecham, inclusive na virada do ano`() {
        val r = rollover(nov, LocalDate.of(2027, 2, 10), null)
        assertEquals(listOf(nov, YearMonth.of(2026, 12), YearMonth.of(2027, 1)), r.monthsToClose)
        assertEquals(YearMonth.of(2027, 2), r.openMonth)
        // Com dia 2, 10/02 já está no período de fevereiro (02/02 a 01/03).
        assertEquals(YearMonth.of(2027, 2), rollover(nov, LocalDate.of(2027, 2, 10), 2).openMonth)
        // E 01/02 ainda é janeiro (02/01 a 01/02).
        assertEquals(YearMonth.of(2027, 1), rollover(nov, LocalDate.of(2027, 2, 1), 2).openMonth)
    }

    @Test
    fun `relogio voltando nao fecha nem reabre`() {
        assertEquals(Rollover(emptyList(), oct), rollover(oct, LocalDate.of(2026, 9, 15), 2))
    }
}
