package com.softwaremchaves.entraesai.domain.sync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MergeTest {

    private fun hlc(wall: Long, device: String = "a", counter: Int = 0) = Hlc(wall, counter, device)
    private val key = "expense/1"
    private val original = SyncRecord.created(key, RecordKind.DATA, hlc(100, "a"), "mercado 50")

    @Test
    fun `registro novo e aplicado sem conflito`() {
        assertEquals(MergeResult(original, null), merge(null, original))
    }

    @Test
    fun `receber a mesma versao de novo nao muda nada`() {
        assertEquals(MergeResult(null, null), merge(original, original))
    }

    @Test
    fun `edicao normal vinda do outro aparelho nao e conflito`() {
        val edited = original.edited(hlc(200, "b"), "mercado 55")
        assertEquals(MergeResult(edited, null), merge(original, edited))
        // E a versão antiga chegando depois não volta e não avisa.
        assertEquals(MergeResult(null, null), merge(edited, original))
    }

    @Test
    fun `duas edicoes sem uma ver a outra viram conflito e vence a mais recente`() {
        val mine = original.edited(hlc(200, "a"), "mercado 55")
        val hers = original.edited(hlc(300, "b"), "mercado 60")

        val onMine = merge(mine, hers)
        assertEquals(hers, onMine.apply)
        assertEquals(Conflict(winner = hers, loser = mine), onMine.conflict)

        // No outro aparelho o resultado é o mesmo, e o aviso tem a mesma chave.
        val onHers = merge(hers, mine)
        assertNull(onHers.apply)
        assertEquals(onMine.conflict, onHers.conflict)
        assertEquals(onMine.conflict!!.noticeKey, onHers.conflict!!.noticeKey)
    }

    @Test
    fun `apagar e editar ao mesmo tempo vence o mais recente`() {
        val deleted = original.deletedAt(hlc(300, "a"))
        val edited = original.edited(hlc(200, "b"), "mercado 60")
        val r = merge(edited, deleted)
        assertEquals(deleted, r.apply)
        assertEquals(Conflict(deleted, edited), r.conflict)

        val editedLater = original.edited(hlc(400, "b"), "mercado 60")
        val r2 = merge(deleted, editedLater)
        assertEquals(editedLater, r2.apply)
        assertEquals(Conflict(editedLater, deleted), r2.conflict)
    }

    @Test
    fun `dois apagaram ou mesmo conteudo nao avisa`() {
        val del1 = original.deletedAt(hlc(200, "a"))
        val del2 = original.deletedAt(hlc(300, "b"))
        assertEquals(MergeResult(del2, null), merge(del1, del2))

        val same1 = original.edited(hlc(200, "a"), "mercado 60")
        val same2 = original.edited(hlc(300, "b"), "mercado 60")
        assertEquals(MergeResult(same2, null), merge(same1, same2))
    }

    @Test
    fun `seed perde para edicao real e nao avisa`() {
        val seed = SyncRecord.baseline("plan/bank/agua", RecordKind.PLAN, "Água 120")
        val ownerDeleted = seed.deletedAt(hlc(500, "dono"))
        // Celular novo da esposa traz o seed; o dono já tinha apagado o item.
        assertEquals(MergeResult(ownerDeleted, null), merge(seed, ownerDeleted))
        assertEquals(MergeResult(null, null), merge(ownerDeleted, seed))
        // Mesmo criado do zero (sem base) por quem não viu o seed.
        val fresh = SyncRecord.created("plan/bank/agua", RecordKind.PLAN, hlc(500, "dono"), "Água 130")
        assertEquals(MergeResult(fresh, null), merge(seed, fresh))
    }

    @Test
    fun `dois baselines diferentes desempatam pelo conteudo, igual nos dois aparelhos`() {
        val a = SyncRecord.baseline("closed/2026-11", RecordKind.PLAN, "snapshot A")
        val b = SyncRecord.baseline("closed/2026-11", RecordKind.PLAN, "snapshot B")
        assertEquals(MergeResult(b, null), merge(a, b))
        assertEquals(MergeResult(null, null), merge(b, a))
    }

    @Test
    fun `snapshot provisorio do membro cede ao do dono, mesmo perdendo no desempate`() {
        val mine = SyncRecord.baseline("plan/2026-11/settings", RecordKind.PLAN, "snapshot Z") // ganharia pelo conteúdo
        val owners = SyncRecord.baseline("plan/2026-11/settings", RecordKind.PLAN, "snapshot A")
        assertEquals(MergeResult(owners, null), mergeAs(DeviceRole.MEMBER, mine, owners))
        // O dono segue a regra normal.
        assertEquals(MergeResult(null, null), mergeAs(DeviceRole.OWNER, mine, owners))
        // Baseline de tipo que o membro pode enviar (parcela) segue a regra normal.
        val instMine = SyncRecord.baseline("installment/2026-11/tv", RecordKind.INSTALLMENT, "Z")
        val instRemote = SyncRecord.baseline("installment/2026-11/tv", RecordKind.INSTALLMENT, "A")
        assertEquals(MergeResult(null, null), mergeAs(DeviceRole.MEMBER, instMine, instRemote))
        // Edição real local continua vencendo o baseline remoto.
        val edited = mine.edited(hlc(500, "dono"), "editado")
        assertEquals(MergeResult(null, null), mergeAs(DeviceRole.MEMBER, edited, owners))
    }

    @Test
    fun `pagar a mesma conta nos dois celulares e conflito de criacao`() {
        val k = "bill_payment/2026-12/agua"
        val mine = SyncRecord.created(k, RecordKind.DATA, hlc(100, "a"), "120,00")
        val hers = SyncRecord.created(k, RecordKind.DATA, hlc(110, "b"), "125,00")
        assertEquals(Conflict(hers, mine), merge(mine, hers).conflict)
    }

    @Test
    fun `editar depois de um conflito resolvido nao gera outro aviso`() {
        val mine = original.edited(hlc(200, "a"), "55")
        val hers = original.edited(hlc(300, "b"), "60")
        val afterHers = hers.edited(hlc(400, "b"), "65") // ela continuou editando a versão vencedora
        // Quem tinha a versão vencedora recebe uma edição normal.
        assertNull(merge(hers, afterHers).conflict)
        // Quem ainda tinha a minha versão também não avisa de novo: a edição dela partiu de algo mais novo que a
        // minha, e o aviso desse conflito já foi gravado por quem o detectou (e sincroniza para todos).
        assertNull(merge(mine, afterHers).conflict)
        assertNotNull(merge(mine, hers).conflict)
    }

    @Test
    fun `desfazer grava a versao perdedora como nova edicao`() {
        val mine = original.edited(hlc(200, "a"), "55")
        val hers = original.edited(hlc(300, "b"), "60")
        val conflict = merge(mine, hers).conflict!!

        val undone = conflict.undo(current = hers, role = DeviceRole.MEMBER, hlc = hlc(400, "a"))!!
        assertEquals("55", undone.payload)
        assertEquals(hers.hlc, undone.baseHlc)
        // No outro aparelho, desfazer chega como edição normal.
        assertEquals(MergeResult(undone, null), merge(hers, undone))
    }

    @Test
    fun `desfazer apagar restaura e desfazer edicao reapaga`() {
        val del = original.deletedAt(hlc(300, "a"))
        val edit = original.edited(hlc(200, "b"), "60")
        val c = merge(edit, del).conflict!!
        val restored = c.undo(del, DeviceRole.OWNER, hlc(400, "b"))!!
        assertFalse(restored.deleted)
        assertEquals("60", restored.payload)

        val c2 = merge(del, original.edited(hlc(500, "b"), "70")).conflict!!
        val redeleted = c2.undo(c2.winner, DeviceRole.OWNER, hlc(600, "a"))!!
        assertTrue(redeleted.deleted)
    }

    @Test
    fun `nao desfaz se o registro foi editado depois do conflito`() {
        val mine = original.edited(hlc(200, "a"), "55")
        val hers = original.edited(hlc(300, "b"), "60")
        val conflict = merge(mine, hers).conflict!!
        val later = hers.edited(hlc(400, "b"), "65")
        assertFalse(conflict.canUndo(later, DeviceRole.OWNER))
        assertNull(conflict.undo(later, DeviceRole.OWNER, hlc(500, "a")))
    }

    @Test
    fun `membro nao desfaz conflito do plano, mas desfaz de parcela`() {
        val planA = SyncRecord.created("plan/settings", RecordKind.PLAN, hlc(100, "dono"), "x")
        val planB = planA.copy(hlc = hlc(110, "dono2"), payload = "y")
        val c = merge(planA, planB).conflict!!
        assertFalse(c.canUndo(planB, DeviceRole.MEMBER))
        assertTrue(c.canUndo(planB, DeviceRole.OWNER))

        val instA = SyncRecord.created("installment/tv", RecordKind.INSTALLMENT, hlc(100, "a"), "10x")
        val instB = instA.copy(hlc = hlc(110, "b"), payload = "12x")
        assertTrue(merge(instA, instB).conflict!!.canUndo(instB, DeviceRole.MEMBER))
    }

    @Test
    fun `permissoes de gravacao`() {
        RecordKind.entries.forEach { assertTrue(DeviceRole.OWNER.canWrite(it)) }
        assertFalse(DeviceRole.MEMBER.canWrite(RecordKind.PLAN))
        assertTrue(DeviceRole.MEMBER.canWrite(RecordKind.INSTALLMENT))
        assertTrue(DeviceRole.MEMBER.canWrite(RecordKind.DATA))
        assertTrue(DeviceRole.MEMBER.canWrite(RecordKind.PROPOSAL))
    }

    @Test
    fun `estado final nao depende da ordem nem de repeticao`() {
        val random = Random(42)
        repeat(200) {
            val versions = randomHistory(random)
            val expected = mergeAll(emptyMap(), versions).state
            val shuffled = versions.shuffled(random)
            val withRepeats = (shuffled + shuffled.shuffled(random).take(random.nextInt(versions.size + 1))).shuffled(random)
            assertEquals(expected, mergeAll(emptyMap(), shuffled).state)
            assertEquals(expected, mergeAll(emptyMap(), withRepeats).state)
            // Mesclar em dois lotes (associatividade): primeiro uma parte, depois o resto.
            val cut = random.nextInt(shuffled.size + 1)
            val partial = mergeAll(emptyMap(), shuffled.take(cut)).state
            assertEquals(expected, mergeAll(partial, shuffled.drop(cut)).state)
        }
    }

    @Test
    fun `mergeAll nao repete o mesmo aviso`() {
        val mine = original.edited(hlc(200, "a"), "55")
        val hers = original.edited(hlc(300, "b"), "60")
        val batch = mergeAll(mapOf(key to mine), listOf(hers, hers, mine))
        assertEquals(1, batch.conflicts.size)
        assertEquals(hers, batch.state[key])
        assertEquals(listOf(hers), batch.applied)
    }

    /** Versões aleatórias de alguns registros, editadas em 3 aparelhos que às vezes não se viram. */
    private fun randomHistory(random: Random): List<SyncRecord> {
        val devices = listOf("a", "b", "c")
        val out = mutableListOf<SyncRecord>()
        repeat(3) { k ->
            val key = "r$k"
            val seen = mutableListOf(SyncRecord.baseline(key, RecordKind.DATA, "seed"))
            out += seen.first()
            var wall = 1L
            repeat(random.nextInt(1, 6)) {
                val base = seen[random.nextInt(seen.size)]
                // Às vezes no mesmo ms, para exercitar o desempate por contador e aparelho.
                wall += random.nextLong(0, 3)
                val h = Hlc(wall, random.nextInt(0, 2), devices[random.nextInt(devices.size)])
                if (h <= base.hlc) return@repeat
                val next = if (random.nextInt(4) == 0) base.deletedAt(h) else base.edited(h, "v${random.nextInt(5)}")
                seen += next
                out += next
            }
        }
        return out
    }
}
