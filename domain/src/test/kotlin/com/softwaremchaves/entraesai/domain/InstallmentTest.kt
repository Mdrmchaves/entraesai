package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.PrototypeSeed.OCT_2026
import com.softwaremchaves.entraesai.domain.PrototypeSeed.october
import com.softwaremchaves.entraesai.domain.PrototypeSeed.plan
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallmentTest {

    @Test
    fun `parcela nova comecando no mes seguinte com 3 parcelas`() {
        // Equivale ao caso de referência start = 1, left = 3.
        val p = newInstallment("n1", "TV", 50_000, totalCount = 3, currentNumber = 0, month = OCT_2026)
        assertEquals(YearMonth.of(2026, 11), p.firstMonth)
        val withNew = plan.copy(installments = plan.installments + p)
        val extra = (0..4).map {
            calculateMonth(withNew, october, it).installments - calculateMonth(plan, october, it).installments
        }
        assertEquals(listOf(0L, 50_000, 50_000, 50_000, 0), extra)
    }

    @Test
    fun `parcela 3 de 10 neste mes comecou ha dois meses e termina em maio`() {
        val p = newInstallment("n2", "Geladeira", 20_000, totalCount = 10, currentNumber = 3, month = OCT_2026)
        assertEquals(YearMonth.of(2026, 8), p.firstMonth)
        assertEquals(YearMonth.of(2027, 5), p.lastMonth)
        assertEquals(2, p.indexIn(OCT_2026)) // parcela 3
        // No protótipo: start 0, left = 10 − 3 + 1 = 8 meses a partir de outubro.
        assertEquals(8, (0L..20).count { p.isActiveIn(OCT_2026.plusMonths(it)) })
    }

    @Test
    fun `parcela 1 de 1 vale so no mes aberto`() {
        val p = newInstallment("n3", "Sapato", 9_000, totalCount = 1, currentNumber = 1, month = OCT_2026)
        assertTrue(p.isActiveIn(OCT_2026))
        assertFalse(p.isActiveIn(OCT_2026.plusMonths(1)))
        assertFalse(p.isActiveIn(OCT_2026.minusMonths(1)))
    }

    @Test
    fun `sem fim continua ativa e nao tem ultimo mes`() {
        val p = Installment("p", "Assinatura", 1_000, OCT_2026, totalCount = null)
        assertTrue(p.isActiveIn(OCT_2026.plusMonths(500)))
        assertFalse(p.isActiveIn(OCT_2026.minusMonths(1)))
        assertNull(p.lastMonth)
    }

    @Test
    fun `virada de mes nao quebra a parcela`() {
        // O problema do left relativo: em novembro, p1 (restam 2 em outubro) ainda cobra uma vez.
        val nov = MonthData(OCT_2026.plusMonths(1))
        assertEquals(78_000, calculateMonth(plan, nov).installments)
        assertEquals(33_000, calculateMonth(plan, nov, 1).installments)
    }

    @Test
    fun `validacoes do parcelado`() {
        assertFailsWith<IllegalArgumentException> { newInstallment("x", "", 0, 3, 1, OCT_2026) }
        assertFailsWith<IllegalArgumentException> { newInstallment("x", "", 100, 0, 0, OCT_2026) }
        assertFailsWith<IllegalArgumentException> { newInstallment("x", "", 100, 99, 0, OCT_2026) }
        assertFailsWith<IllegalArgumentException> { newInstallment("x", "", 100, 3, 4, OCT_2026) }
        assertFailsWith<IllegalArgumentException> { newInstallment("x", "", 100, 3, -1, OCT_2026) }
        assertEquals("Compra parcelada", newInstallment("x", "  ", 100, 98, 98, OCT_2026).name)
    }

    private val nov = OCT_2026.plusMonths(1)
    private val dec = OCT_2026.plusMonths(2)
    private val jan = OCT_2026.plusMonths(3)
    private val months = listOf(OCT_2026, nov, dec, jan) // jan aberto

    @Test
    fun `parcela lancada em mes fechado entra nos seguintes em que cobra e no plano atual`() {
        val p = newInstallment("a", "TV", 10_000, totalCount = 10, currentNumber = 1, month = OCT_2026)
        assertEquals(months, installmentAddMonths(p, OCT_2026, months, jan))
    }

    @Test
    fun `parcela que termina antes do mes aberto nao entra no plano atual`() {
        // 2x a partir de outubro: cobra out e nov; dez fechado e jan aberto ficam de fora.
        val p = newInstallment("b", "Fone", 10_000, totalCount = 2, currentNumber = 1, month = OCT_2026)
        assertEquals(listOf(OCT_2026, nov), installmentAddMonths(p, OCT_2026, months, jan))
    }

    @Test
    fun `parcela que so comeca no mes seguinte fica visivel no mes do lancamento`() {
        val p = newInstallment("c", "Sofá", 10_000, totalCount = 1, currentNumber = 0, month = OCT_2026)
        assertEquals(listOf(OCT_2026, nov), installmentAddMonths(p, OCT_2026, months, jan))
    }

    @Test
    fun `lancar no mes aberto so mexe no plano atual`() {
        val p = newInstallment("d", "Mesa", 10_000, totalCount = 3, currentNumber = 3, month = jan)
        assertEquals(listOf(jan), installmentAddMonths(p, jan, months, jan))
    }

    @Test
    fun `remover a partir de um mes tira dele em diante e preserva os anteriores`() {
        assertEquals(listOf(nov, dec, jan), installmentRemoveMonths(nov, months, jan))
        assertEquals(listOf(jan), installmentRemoveMonths(jan, months, jan))
    }

    @Test
    fun `withInstallment troca pelo id sem duplicar`() {
        val p = newInstallment("e", "TV", 10_000, 3, 1, OCT_2026)
        val twice = plan.withInstallment(p).withInstallment(p.copy(amount = 20_000))
        assertEquals(plan.installments.size + 1, twice.installments.size)
        assertEquals(20_000, twice.installments.last().amount)
        assertEquals(plan, twice.withoutInstallment("e"))
    }
}
