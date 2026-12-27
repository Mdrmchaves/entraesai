package com.softwaremchaves.entraesai.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProposalTest {

    private val water = SyncRecord.created("plan/bank/agua", RecordKind.PLAN, Hlc(100, 0, "dono"), "Água 120")

    @Test
    fun `membro propoe e dono aprova como edicao dele`() {
        val p = proposeEdit(water.key, water, proposerDeviceId = "esposa", payload = "Água 135")
        assertEquals(ProposalStatus.PENDING, p.status)
        assertEquals("proposal/plan/bank/agua/esposa", p.key)
        assertFalse(p.isStale(water))

        val (record, decided) = p.approve(water, Hlc(200, 0, "dono"))
        assertEquals("Água 135", record.payload)
        assertEquals(RecordKind.PLAN, record.kind)
        assertEquals(water.hlc, record.baseHlc)
        assertEquals(ProposalStatus.APPROVED, decided.status)
        // Chega nos outros aparelhos como edição normal.
        assertEquals(MergeResult(record, null), merge(water, record))
    }

    @Test
    fun `proposta de exclusao e de item novo`() {
        val del = proposeDelete(water, "esposa")
        assertTrue(del.approve(water, Hlc(200, 0, "dono")).first.deleted)

        val novo = proposeEdit("plan/bank/internet", current = null, proposerDeviceId = "esposa", payload = "Internet 100")
        val (record, _) = novo.approve(null, Hlc(200, 0, "dono"))
        assertNull(record.baseHlc)
        assertEquals("Internet 100", record.payload)
    }

    @Test
    fun `dono e avisado quando o item mudou depois da proposta`() {
        val p = proposeEdit(water.key, water, "esposa", "Água 135")
        val changed = water.edited(Hlc(150, 0, "dono"), "Água 125")
        assertTrue(p.isStale(changed))
        assertTrue(p.isStale(null)) // item apagado depois
    }

    @Test
    fun `recusar e nao decidir duas vezes`() {
        val p = proposeEdit(water.key, water, "esposa", "Água 135")
        val rejected = p.reject()
        assertEquals(ProposalStatus.REJECTED, rejected.status)
        assertFailsWith<IllegalStateException> { rejected.approve(water, Hlc(200, 0, "dono")) }
        assertFailsWith<IllegalStateException> { rejected.reject() }
    }

    @Test
    fun `parcela e lancamento nao passam por proposta`() {
        val inst = SyncRecord.created("installment/tv", RecordKind.INSTALLMENT, Hlc(1, 0, "a"), "10x")
        assertFailsWith<IllegalArgumentException> { proposeEdit(inst.key, inst, "esposa", "12x") }
        assertFailsWith<IllegalArgumentException> { proposeDelete(inst, "esposa") }
    }

    @Test
    fun `nova proposta do mesmo membro para o mesmo item usa a mesma chave`() {
        val p1 = proposeEdit(water.key, water, "esposa", "Água 135")
        val p2 = proposeEdit(water.key, water, "esposa", "Água 140")
        assertEquals(p1.key, p2.key)
    }
}
