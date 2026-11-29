package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.PrototypeSeed.OCT_2026
import com.softwaremchaves.entraesai.domain.PrototypeSeed.october
import com.softwaremchaves.entraesai.domain.PrototypeSeed.plan
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PeriodTest {

    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private val nov = OCT_2026.plusMonths(1)

    @Test
    fun `sem dia de fechamento e o mes do calendario`() {
        assertEquals(MonthPeriod.calendar(OCT_2026), periodOf(OCT_2026, null, periodEnd(OCT_2026.minusMonths(1), null)))
        // Dia 1 também é o mês do calendário.
        assertEquals(MonthPeriod.calendar(OCT_2026), periodOf(OCT_2026, 1, periodEnd(OCT_2026.minusMonths(1), 1)))
        assertEquals(d(10, 31), periodEnd(OCT_2026, null))
    }

    @Test
    fun `fechamento dia 2 - outubro vai de 02-10 a 01-11`() {
        val p = periodOf(OCT_2026, 2, periodEnd(OCT_2026.minusMonths(1), 2))
        assertEquals(MonthPeriod(OCT_2026, d(10, 2), d(11, 1)), p)
        assertTrue(d(11, 1) in p)
        assertTrue(d(10, 2) in p)
        assertFalse(d(10, 1) in p)
        assertFalse(d(11, 2) in p) // 00:00 do dia 2 já é novembro
    }

    @Test
    fun `primeiro mes do app comeca no dia 1`() {
        assertEquals(MonthPeriod(OCT_2026, d(10, 1), d(11, 1)), periodOf(OCT_2026, 2, previousEnd = null))
    }

    @Test
    fun `virada do ano`() {
        val dec = YearMonth.of(2026, 12)
        assertEquals(MonthPeriod(dec, d(12, 2), d(1, 1, 2027)), periodOf(dec, 2, periodEnd(nov, 2)))
    }

    @Test
    fun `mudar o dia vale so daqui pra frente, sem buraco nem sobreposicao`() {
        // Outubro fechou com dia 2; novembro em diante com dia 10.
        val octEnd = periodEnd(OCT_2026, 2)
        val novP = periodOf(nov, 10, octEnd)
        assertEquals(MonthPeriod(nov, d(11, 2), d(12, 9)), novP) // mês de transição mais longo
        val decP = periodOf(nov.plusMonths(1), 10, novP.end)
        assertEquals(d(12, 10), decP.start)
        // E o inverso: de 10 para 2 deixa a transição mais curta.
        assertEquals(MonthPeriod(nov, d(11, 10), d(12, 1)), periodOf(nov, 2, periodEnd(OCT_2026, 10)))
    }

    @Test
    fun `dia de fechamento invalido`() {
        assertFailsWith<IllegalArgumentException> { periodEnd(OCT_2026, 29) }
        assertFailsWith<IllegalArgumentException> { plan.copy(closingDay = 0) }
    }

    @Test
    fun `lancamentos contam pelo periodo, nao pelo mes do calendario`() {
        val p = periodOf(OCT_2026, 2, periodEnd(OCT_2026.minusMonths(1), 2))
        val data = october.copy(
            period = p,
            expenses = october.expenses +
                Expense("n1", "Posto 01/11", 10_000, d(11, 1), "v3", PaymentMethod.CARD) +
                Expense("o1", "Mercado 01/10", 5_000, d(10, 1), "v1", PaymentMethod.CARD),
        )
        val r = calculateMonth(plan.copy(closingDay = 2), data)
        assertEquals(41_500 + 10_000L, r.variables) // 01/11 entra, 01/10 fica no mês anterior
    }

    @Test
    fun `contas com dia caem na data dentro do periodo`() {
        val p = MonthPeriod(OCT_2026, d(10, 2), d(11, 1))
        assertEquals(d(10, 5), dueDateIn(p, 5))
        assertEquals(d(11, 1), dueDateIn(p, 1))
        assertEquals(d(10, 2), dueDateIn(p, 2))
        assertEquals(d(10, 31), dueDateIn(p, 31))
        // Período curto de transição (10/11 a 01/12) não tem dia 5.
        assertEquals(null, dueDateIn(MonthPeriod(nov, d(11, 10), d(12, 1)), 5))
    }

    @Test
    fun `checklist com fechamento dia 2 ordena por data e atrasa pela data`() {
        val p = MonthPeriod(OCT_2026, d(10, 2), d(11, 1))
        val withDay1 = plan.copy(closingDay = 2, bankFixedCosts = plan.bankFixedCosts + BankFixedCost("f10", "Internet", 10_000, day = 1))
        val data = october.copy(period = p)

        val s = monthBills(withDay1, data, d(11, 1)) // 01/11 é o último dia de outubro
        // Internet (dia 1) vem depois de Streaming de TV (dia 27): 01/11 é o fim do período.
        val dated = s.items.filter { it.day != null }.map { it.name }
        assertEquals(listOf("Oferta", "Reserva financeira", "Celular", "Financiamento do carro", "Academia", "Streaming de TV", "Internet"), dated)
        assertEquals(6, s.overdueCount) // tudo até Streaming de TV passou; Internet vence hoje
        assertEquals("Internet", s.next?.name)

        // Em 31/10 as 6 contas com data até 27/10 estão atrasadas; a Internet (01/11) ainda não.
        assertEquals(6, monthBills(withDay1, data, d(10, 31)).overdueCount)
        // Em 02/11 já é novembro: fora do período não há atrasadas.
        assertEquals(0, monthBills(withDay1, data, d(11, 2)).overdueCount)
    }
}
