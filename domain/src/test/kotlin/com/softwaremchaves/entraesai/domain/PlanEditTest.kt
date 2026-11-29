package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.PrototypeSeed.OCT_2026
import com.softwaremchaves.entraesai.domain.PrototypeSeed.october
import com.softwaremchaves.entraesai.domain.PrototypeSeed.plan
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanEditTest {

    private val p1 = plan.installments[0] // 45.000, restam 2 em outubro
    private val p2 = plan.installments[1] // 18.000, restam 8
    private val p3 = plan.installments[2] // sem fim

    @Test
    fun `parcelas restantes contando o mes`() {
        assertEquals(2, p1.remainingCount(OCT_2026))
        assertEquals(1, p1.remainingCount(OCT_2026.plusMonths(1)))
        assertEquals(0, p1.remainingCount(OCT_2026.plusMonths(5)))
        assertNull(p3.remainingCount(OCT_2026))
        val future = Installment("f", "Futura", 1_000, OCT_2026.plusMonths(2), 3)
        assertEquals(3, future.remainingCount(OCT_2026))
    }

    @Test
    fun `ainda a pagar ignora sem fim`() {
        assertEquals(45_000L * 2 + 18_000L * 8, remainingCommitment(plan.installments, OCT_2026))
    }

    @Test
    fun `editar meses restantes mantem o primeiro mes`() {
        val nov = OCT_2026.plusMonths(1)
        // Em novembro p2 está na parcela 2; "restam 3" → total 1 + 3 = 4, termina em jan/27.
        val edited = p2.withRemaining(nov, 3)
        assertEquals(OCT_2026, edited.firstMonth)
        assertEquals(4, edited.totalCount)
        assertEquals(3, edited.remainingCount(nov))
        assertEquals(OCT_2026.plusMonths(3), edited.lastMonth)
    }

    @Test
    fun `restam zero encerra e vazio vira sem fim`() {
        val ended = p1.withRemaining(OCT_2026, 0)
        assertFalse(ended.isActiveIn(OCT_2026))
        val endless = p1.withRemaining(OCT_2026, null)
        assertNull(endless.totalCount)
        assertTrue(endless.isActiveIn(OCT_2026.plusMonths(50)))
    }

    @Test
    fun `usar gastos do mes como previsto`() {
        val data = october.copy(
            expenses = october.expenses + Expense("d", "Cinema", 5_000, LocalDate.of(2026, 10, 2), LEISURE_CATEGORY_ID, PaymentMethod.CARD),
        )
        val updated = useActualAsPlanned(plan, data)
        assertEquals(listOf(25_000L, 0, 12_000, 0, 4_500), updated.variableCategories.map { it.planned })
        // Projeção passa a descontar o previsto nos meses futuros.
        assertEquals(calculateMonth(plan, data, 1).freeMargin - 41_500, calculateMonth(updated, data, 1).freeMargin)
    }

    @Test
    fun `percentual em pontos-base`() {
        assertEquals(200, parsePercentBasisPoints("2"))
        assertEquals(250, parsePercentBasisPoints("2,5"))
        assertEquals(0, parsePercentBasisPoints("-3"))
        assertEquals(0, parsePercentBasisPoints("abc"))
    }
}
