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

class BillsTest {

    private val oct20 = LocalDate.of(2026, 10, 20)

    @Test
    fun `ordem por dia com sem-dia no fim`() {
        val names = monthBills(plan, october, oct20).items.map { it.name }
        assertEquals(
            listOf(
                "Oferta", "Reserva financeira", "Celular", "Financiamento do carro", "Academia", "Streaming de TV",
                "Aluguel + condomínio", "Água", "Energia", "Gás", "Plano de saúde",
            ),
            names,
        )
    }

    @Test
    fun `nada pago no dia 20`() {
        val s = monthBills(plan, october, oct20)
        assertEquals(11, s.totalCount)
        assertEquals(0, s.paidCount)
        assertEquals(18_000, s.items.first().amount)
        assertEquals(18_000 + 100_000 + 464_500L, s.remainingAmount)
        // Atrasadas: Oferta, Reserva, Celular (5), Financiamento (9), Academia (17).
        assertEquals(5, s.overdueCount)
        assertEquals("Streaming de TV", s.next?.name)
    }

    @Test
    fun `atrasada so conta no mes corrente`() {
        val s = monthBills(plan, october, LocalDate.of(2026, 11, 2))
        assertEquals(0, s.overdueCount)
        assertEquals("Oferta", s.next?.name)
    }

    @Test
    fun `proxima volta para a primeira nao paga quando todas com dia passaram`() {
        val s = monthBills(plan, october, LocalDate.of(2026, 10, 28))
        assertEquals("Oferta", s.next?.name)
        assertEquals(6, s.overdueCount)
    }

    @Test
    fun `pagamentos e marcacoes valem so no proprio mes`() {
        val data = october.copy(
            billPayments = listOf(
                BillPayment(OCT_2026, "f2", 13_500, LocalDate.of(2026, 10, 10)),
                BillPayment(OCT_2026.minusMonths(1), "f3", 18_000, LocalDate.of(2026, 9, 10)),
            ),
            allocationMarks = listOf(
                AllocationMark(OCT_2026, AllocationKind.OFFERING),
                AllocationMark(OCT_2026.minusMonths(1), AllocationKind.SAVINGS),
            ),
        )
        val s = monthBills(plan, data, oct20)
        assertEquals(2, s.paidCount)
        assertEquals(18_000 + 13_500L, s.paidAmount)
        assertEquals(100_000 + 464_500 - 12_000L, s.remainingAmount)
        val water = s.items.single { it.ref == BillRef.Fixed("f2") }
        assertEquals(12_000, water.amount)
        assertEquals(13_500, water.paidAmount)
        assertEquals(4, s.overdueCount) // Oferta saiu das atrasadas
        assertFalse(s.items.single { it.ref == BillRef.Fixed("f3") }.paid)
        assertFalse(s.items.single { it.ref == BillRef.Allocation(AllocationKind.SAVINGS) }.paid)
    }

    @Test
    fun `tudo pago nao tem proxima`() {
        val data = october.copy(
            billPayments = plan.bankFixedCosts.map { BillPayment(OCT_2026, it.id, it.amount, oct20) },
            allocationMarks = AllocationKind.entries.map { AllocationMark(OCT_2026, it) },
        )
        val s = monthBills(plan, data, oct20)
        assertEquals(11, s.paidCount)
        assertEquals(0, s.remainingAmount)
        assertEquals(0, s.overdueCount)
        assertNull(s.next)
    }

    private fun fixed(name: String) = plan.bankFixedCosts.first { it.name == name }

    @Test
    fun `conta dispensada sai do falta pagar das atrasadas e do total`() {
        val celular = fixed("Celular") // R$ 60,00, dia 5: estava atrasada no dia 20
        val data = october.copy(billSkips = listOf(BillSkip(OCT_2026, celular.id)))
        val s = monthBills(plan, data, oct20)
        assertEquals(10, s.totalCount)
        assertEquals(1, s.skippedCount)
        assertEquals(0, s.paidCount)
        assertEquals(18_000 + 100_000 + 464_500L - 6_000, s.remainingAmount)
        assertEquals(4, s.overdueCount)
        val item = s.items.first { it.name == "Celular" }
        assertTrue(item.skipped)
        assertFalse(item.pending)
    }

    @Test
    fun `conta dispensada vale zero e sobe a margem so no proprio mes`() {
        val aluguel = fixed("Aluguel + condomínio")
        val data = october.copy(billSkips = listOf(BillSkip(OCT_2026, aluguel.id)))
        val before = calculateMonth(plan, october)
        val after = calculateMonth(plan, data)
        assertEquals(before.bankFixedCosts - aluguel.amount, after.bankFixedCosts)
        assertEquals(before.freeMargin + aluguel.amount, after.freeMargin)
        // Mês seguinte (projeção) segue o previsto.
        assertEquals(calculateMonth(plan, october, 1).bankFixedCosts, calculateMonth(plan, data, 1).bankFixedCosts)
        // Dispensa de outro mês não vale aqui.
        val otherMonth = october.copy(billSkips = listOf(BillSkip(OCT_2026.plusMonths(1), aluguel.id)))
        assertEquals(before.freeMargin, calculateMonth(plan, otherMonth).freeMargin)
    }

    @Test
    fun `pagamento vence a dispensa`() {
        val agua = fixed("Água")
        val data = october.copy(
            billSkips = listOf(BillSkip(OCT_2026, agua.id)),
            billPayments = listOf(BillPayment(OCT_2026, agua.id, 12_500, LocalDate.of(2026, 10, 12))),
        )
        assertFalse(data.isSkipped(agua.id))
        assertTrue(monthBills(plan, data, oct20).items.first { it.name == "Água" }.paid)
        assertEquals(calculateMonth(plan, october).bankFixedCosts + 500, calculateMonth(plan, data).bankFixedCosts)
    }
}
