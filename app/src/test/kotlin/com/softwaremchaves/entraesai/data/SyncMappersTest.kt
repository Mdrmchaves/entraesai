package com.softwaremchaves.entraesai.data

import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.canUndo
import com.softwaremchaves.entraesai.domain.sync.undo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncMappersTest {
    private val loserHlc = Hlc(1_000, 0, "a")
    private val winnerHlc = Hlc(2_000, 0, "b")

    private fun notice(kind: RecordKind = RecordKind.DATA) = ConflictNoticeEntity(
        "conflict/expense/l1/${loserHlc.encode()}", "expense/l1", kind,
        winnerHlc, false, "{\"w\":1}", loserHlc, false, "{\"l\":1}", false, SyncMeta(Hlc(3_000, 0, "a")),
    )

    // O registro atual guarda o baseHlc do vencedor, que o aviso não guarda: ainda assim deve valer como o vencedor.
    private val current = SyncRecord("expense/l1", RecordKind.DATA, winnerHlc, Hlc(500, 0, "b"), false, "{\"w\":1}")

    @Test
    fun `desfaz enquanto o registro atual e o vencedor`() {
        val conflict = notice().toConflict(current)
        assertTrue(conflict.canUndo(current, DeviceRole.MEMBER))
        val undone = conflict.undo(current, DeviceRole.MEMBER, Hlc(4_000, 0, "a"))!!
        assertEquals("{\"l\":1}", undone.payload)
        assertEquals(winnerHlc, undone.baseHlc)
    }

    @Test
    fun `nao desfaz se o registro foi editado depois`() {
        val edited = current.copy(hlc = Hlc(3_500, 0, "b"), payload = "{\"w\":2}")
        assertFalse(notice().toConflict(edited).canUndo(edited, DeviceRole.OWNER))
        assertFalse(notice().toConflict(null).canUndo(null, DeviceRole.OWNER))
    }

    @Test
    fun `membro nao desfaz conflito do plano`() {
        val plan = current.copy(key = "plan/current/bank/b1", kind = RecordKind.PLAN)
        val n = notice(RecordKind.PLAN).copy(recordKey = plan.key)
        assertFalse(n.toConflict(plan).canUndo(plan, DeviceRole.MEMBER))
        assertTrue(n.toConflict(plan).canUndo(plan, DeviceRole.OWNER))
        assertNull(n.toConflict(plan).undo(plan, DeviceRole.MEMBER, Hlc(4_000, 0, "a")))
    }
}
