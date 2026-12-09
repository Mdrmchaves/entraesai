package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.sync.crypto.RecordCipher
import com.softwaremchaves.entraesai.data.sync.crypto.RecoveryCodes
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class SyncEngineTest {
    private val url = "https://sync.example.test"
    private val server = FakeServer()

    private inner class Device(val name: String) {
        val store = FakeStore()
        val engine = SyncEngine(server, store, url, now = { 1_000L })
    }

    private var tick = 1_765_300_000_000L
    private fun rec(key: String, kind: RecordKind = RecordKind.DATA, payload: String = "{}", device: String = "dev") =
        SyncRecord.created(key, kind, Hlc(tick++, 0, device), payload)

    private fun run(block: suspend () -> Unit) = runBlocking { block() }

    /** Dono com orçamento criado e plano atual enviado. */
    private suspend fun owner(): Device = Device("dono").also { d ->
        d.store.put(rec("plan/current/settings", RecordKind.PLAN))
        d.engine.createBudget("dono", url)
        d.engine.sync()
    }

    private suspend fun member(owner: Device, local: List<SyncRecord> = emptyList()): Device = Device("membro").also { m ->
        local.forEach { m.store.put(it) }
        m.engine.join(owner.engine.createInvite().link, "membro")
    }

    @Test
    fun naoPareadoNaoFazNada() = run {
        val d = Device("a").also { it.store.edit(rec("expense/1")) }
        d.engine.sync()
        assertTrue(server.syncRequests.isEmpty())
        assertFalse(d.engine.status.value.paired)
        assertEquals(setOf("expense/1"), d.store.dirty)
    }

    @Test
    fun statusSaiDeSincronizandoAoTerminar() = run {
        val a = owner()
        a.store.edit(rec("expense/1", device = "a"))
        a.engine.sync()
        assertFalse(a.engine.status.value.syncing)
        assertTrue(a.engine.status.value.paired)
    }

    @Test
    fun createBudgetMarcaTudoSujoEDevolveCodigoComAChave() = run {
        val d = Device("a")
        d.store.put(SyncRecord.baseline("plan/current/settings", RecordKind.PLAN, "{}")) // seed: limpo
        d.store.put(rec("expense/1"))
        assertTrue(d.store.dirty.isEmpty())
        val code = d.engine.createBudget("Celular da Ana", url)
        assertEquals(setOf("plan/current/settings", "expense/1"), d.store.dirty)
        val account = d.store.stored!!
        assertEquals(DeviceRole.OWNER, account.role)
        val parsed = RecoveryCodes.parse(code)
        assertEquals(account.budgetId, parsed.budgetId)
        assertContentEquals(account.budgetKey, parsed.budgetKey)
        assertEquals(parsed.verifier, server.verifier)
        assertTrue(d.engine.status.value.paired)
        assertEquals(DeviceRole.OWNER, d.engine.status.value.role)
    }

    @Test
    fun enviaPuxaEGuardaLastSeq() = run {
        val a = owner()
        val b = member(a)
        a.store.edit(rec("expense/1", device = "a"))
        a.engine.sync()
        assertTrue(a.store.dirty.isEmpty())
        b.engine.sync()
        assertEquals("{}", b.store.records["expense/1"]?.payload)
        assertTrue(b.store.stored!!.lastSeq > 0)
        assertNull(b.engine.status.value.lastError)
        assertEquals(1_000L, b.engine.status.value.lastSyncAtMillis)
        // segundo sync sem novidades não reenvia nada
        server.syncRequests.clear()
        b.engine.sync()
        assertEquals(listOf(emptyList()), server.syncRequests)
    }

    @Test
    fun continuaPuxandoEnquantoHouverMais() = run {
        val small = FakeServer(pageSize = 2)
        val a = Device("a").also { it.store.put(rec("plan/current/settings", RecordKind.PLAN)) }
        val engineA = SyncEngine(small, a.store, url)
        engineA.createBudget("a", url)
        repeat(5) { a.store.edit(rec("expense/$it")) }
        engineA.sync() // 6 registros enviados, páginas de 2
        val b = FakeStore()
        val engineB = SyncEngine(small, b, url)
        engineB.join(engineA.createInvite().link, "b")
        assertEquals(6, b.records.size)
        // um membro novo só com pull: 3 páginas
        val c = FakeStore().also { it.stored = b.stored!!.copy(lastSeq = 0) }
        SyncEngine(small, c, url).sync()
        assertEquals(6, c.records.size)
    }

    @Test
    fun enviaEmLotesDe500() = run {
        val a = owner()
        server.syncRequests.clear()
        repeat(1_100) { a.store.edit(rec("expense/$it")) }
        a.engine.sync()
        assertEquals(listOf(500, 500, 100), server.syncRequests.map { it.size })
        assertTrue(a.store.dirty.isEmpty())
    }

    @Test
    fun rejeicoesStaleForbiddenEKindLimpamAFila() = run {
        val a = owner()
        val newer = rec("expense/1", device = "z")
        a.store.edit(newer)
        a.engine.sync()
        // outro aparelho com versão mais antiga da mesma chave -> stale
        val old = SyncRecord.created("expense/1", RecordKind.DATA, Hlc(1_700_000_000_000, 0, "old"), "{}")
        val b = member(a)
        b.store.edit(old)
        // chave já usada com outro tipo -> kind
        b.store.edit(SyncRecord.created("plan/current/settings", RecordKind.DATA, Hlc(tick++, 0, "b"), "{}"))
        // membro tentando plano -> forbidden (não chega a ser enviado pelo filtro; o servidor também recusaria)
        b.engine.sync()
        assertTrue(b.store.dirty.isEmpty(), "dirty = ${b.store.dirty}")
        assertNull(b.engine.status.value.lastError)
    }

    @Test
    fun relogioAdiantadoContinuaSujoEAvisa() = run {
        val a = owner()
        a.store.edit(rec("expense/1"))
        a.store.edit(rec("expense/2"))
        server.clockRejectKeys = setOf("expense/1")
        a.engine.sync()
        assertEquals(setOf("expense/1"), a.store.dirty)
        assertEquals(MSG_CLOCK, a.engine.status.value.lastError)
        // corrigido o relógio, o próximo sync envia e limpa o aviso
        server.clockRejectKeys = emptySet()
        a.engine.sync()
        assertTrue(a.store.dirty.isEmpty())
        assertNull(a.engine.status.value.lastError)
    }

    @Test
    fun membroNaoEnviaPlanoEOBaselineFicaSujo() = run {
        val a = owner()
        val b = member(a)
        b.store.edit(SyncRecord.baseline("plan/2026-10/bank/x", RecordKind.PLAN, "{}"))
        b.store.edit(rec("expense/m"))
        server.syncRequests.clear()
        b.engine.sync()
        assertEquals(listOf("expense/m"), server.syncRequests.flatten().map { it.key })
        assertEquals(setOf("plan/2026-10/bank/x"), b.store.dirty)
        assertNull(b.engine.status.value.lastError)
    }

    @Test
    fun erroDe401DesparearEMantemOsDados() = run {
        val a = owner()
        a.store.edit(rec("expense/1"))
        server.revokeAll()
        a.engine.sync()
        assertNull(a.store.stored)
        assertFalse(a.engine.status.value.paired)
        assertEquals(MSG_REMOVED, a.engine.status.value.lastError)
        assertTrue("expense/1" in a.store.records)
        // não pareado: nada mais é enviado
        server.syncRequests.clear()
        a.engine.sync()
        assertTrue(server.syncRequests.isEmpty())
    }

    @Test
    fun erroDeRedeNaoDerrubaEFicaNoStatus() = run {
        val a = owner()
        a.store.edit(rec("expense/1"))
        server.failNextSyncWith = java.net.UnknownHostException("x")
        a.engine.sync()
        assertEquals("Sem conexão com o servidor.", a.engine.status.value.lastError)
        assertTrue(a.engine.status.value.paired)
        assertEquals(setOf("expense/1"), a.store.dirty)
        a.engine.sync()
        assertNull(a.engine.status.value.lastError)
        assertTrue(a.store.dirty.isEmpty())
    }

    @Test
    fun registroIlegivelEPuladoOutrosAplicam() = run {
        val a = owner()
        val b = member(a)
        server.inject("expense/ruim", "data", Hlc(tick++, 0, "x").encode(), "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
        a.store.edit(rec("expense/bom", device = "a"))
        a.engine.sync()
        b.engine.sync()
        assertNotNull(b.store.records["expense/bom"])
        assertNull(b.store.records["expense/ruim"])
        assertEquals("1 registro(s) não puderam ser lidos.", b.engine.status.value.lastError)
        // não fica preso nele: lastSeq passou do registro ruim
        b.engine.sync()
        assertNull(b.engine.status.value.lastError)
    }

    @Test
    fun joinSubstituiTudoENaoMudaNadaSeFalharNoMeio() = run {
        val small = FakeServer(pageSize = 2)
        val a = FakeStore().also { it.put(rec("plan/current/settings", RecordKind.PLAN)) }
        val engineA = SyncEngine(small, a, url)
        engineA.createBudget("a", url)
        repeat(4) { a.edit(rec("expense/$it")) }
        engineA.sync()

        val local = FakeStore().also { it.edit(rec("expense/so-meu")); it.put(rec("plan/current/settings", RecordKind.PLAN)) }
        val engineB = SyncEngine(small, local, url)
        val link = engineA.createInvite().link
        small.failAfterSyncCalls = 1 // cai na segunda página
        assertFailsWith<IOException> { engineB.join(link, "b") }
        assertEquals(0, local.replaceCalls)
        assertNull(local.stored)
        assertEquals(setOf("expense/so-meu", "plan/current/settings"), local.records.keys)
        assertEquals(setOf("expense/so-meu"), local.dirty)
        assertEquals(1, small.removed.size, "o aparelho órfão é removido do servidor")

        small.failAfterSyncCalls = null
        engineB.join(engineA.createInvite().link, "b")
        assertEquals(a.records.keys, local.records.keys)
        assertTrue(local.dirty.isEmpty())
        assertEquals(DeviceRole.MEMBER, local.stored!!.role)
        assertEquals(DeviceRole.MEMBER, engineB.status.value.role)
    }

    @Test
    fun joinEmOrcamentoVazioFalhaSemSalvarConta() = run {
        val a = Device("a")
        a.engine.createBudget("a", url) // ninguém sincronizou: servidor sem plano
        val local = Device("b").also { it.store.edit(rec("expense/meu")) }
        assertFailsWith<EmptyBudgetException> { local.engine.join(a.engine.createInvite().link, "b") }
        assertNull(local.store.stored)
        assertEquals(setOf("expense/meu"), local.store.records.keys)
    }

    @Test
    fun joinComChaveErradaFalhaSemMudarNada() = run {
        val a = owner()
        val local = Device("b").also { it.store.edit(rec("expense/meu")) }
        val link = a.engine.createInvite().link
        val bad = link.replace(Regex("k=[^&]+"), "k=" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(RecordCipher.newBudgetKey()))
        assertFailsWith<SyncOperationException> { local.engine.join(bad, "b") }
        assertNull(local.store.stored)
        assertEquals(setOf("expense/meu"), local.store.records.keys)
    }

    @Test
    fun convergemNosDoisSentidos() = run {
        val a = owner()
        val b = member(a)
        a.store.edit(rec("expense/a", device = "a"))
        b.store.edit(rec("expense/b", device = "b"))
        a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertEquals(a.store.records.keys, b.store.records.keys)
        assertTrue("expense/a" in b.store.records && "expense/b" in a.store.records)
    }

    @Test
    fun recuperarVoltaDonoERevogaOAntigo() = run {
        val a = Device("a").also { it.store.put(rec("plan/current/settings", RecordKind.PLAN)); it.store.put(rec("expense/1")) }
        val code = a.engine.createBudget("a", url)
        a.engine.sync()
        val novo = Device("novo")
        novo.engine.recover(code, "novo", url)
        assertEquals(DeviceRole.OWNER, novo.store.stored!!.role)
        assertEquals(setOf("plan/current/settings", "expense/1"), novo.store.records.keys)
        assertContentEquals(a.store.stored!!.budgetKey, novo.store.stored!!.budgetKey)
        a.engine.sync() // aparelho antigo foi revogado
        assertNull(a.store.stored)
        assertEquals(MSG_REMOVED, a.engine.status.value.lastError)
    }

    @Test
    fun convitesSoParaODono() = run {
        val a = owner()
        val b = member(a)
        assertFailsWith<SyncOperationException> { b.engine.createInvite() }
    }

    @Test
    fun sairRemoveOAparelhoEApagaAContaMasMantemOsDados() = run {
        val a = owner()
        val b = member(a)
        val id = b.store.stored!!.deviceId
        b.engine.leave()
        assertNull(b.store.stored)
        assertTrue(id in server.removed)
        assertTrue("plan/current/settings" in b.store.records)
        assertFalse(b.engine.status.value.paired)
    }

    @Test
    fun transferirPosseViraMembro() = run {
        val a = owner()
        val b = member(a)
        a.engine.transferOwnership(b.store.stored!!.deviceId)
        assertEquals(DeviceRole.MEMBER, a.store.stored!!.role)
        assertEquals(DeviceRole.MEMBER, a.engine.status.value.role)
        assertEquals(2, a.engine.devices().size)
    }
}
