package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.deletedAt
import com.softwaremchaves.entraesai.domain.sync.edited
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue

/**
 * Integração contra um servidor LOCAL (nunca o de produção): cripto real + HttpSyncApi + dois aparelhos em memória.
 * Ignorado sem a variável SYNC_TEST_URL. Para rodar:
 *   cd server; npm run db:migrate:local; npx wrangler dev --local --port 8787
 *   $env:SYNC_TEST_URL = "http://127.0.0.1:8787"; .\gradlew :app:testDebugUnitTest --tests "*SyncLocalServerTest*"
 */
class SyncLocalServerTest {
    private val url: String = System.getenv("SYNC_TEST_URL").orEmpty()

    private class Device(val url: String) {
        val store = FakeStore()
        val engine = SyncEngine(HttpSyncApi(), store, url)
    }

    @Test
    fun doisAparelhosConvergemContraOServidorLocal() = runBlocking<Unit> {
        assumeTrue("defina SYNC_TEST_URL (servidor local) para rodar", url.isNotBlank())
        check(url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost")) { "só servidor local" }
        var t = System.currentTimeMillis() - 60_000
        fun rec(key: String, kind: RecordKind, device: String, payload: String = "{\"v\":1}") = SyncRecord.created(key, kind, Hlc(t++, 0, device), payload)

        val a = Device(url)
        // seed com HLC mínimo (deviceId vazio) tem que subir: o servidor aceita baseline
        a.store.put(SyncRecord.baseline("plan/current/settings", RecordKind.PLAN, "{\"v\":0}"))
        a.store.put(rec("expense/a1", RecordKind.DATA, "devA"))
        val code = a.engine.createBudget("Aparelho A")
        assertTrue(code.startsWith("ES1-"))
        a.engine.sync()
        assertTrue(a.store.dirty.isEmpty(), "dirty = ${a.store.dirty}")
        assertNull(a.engine.status.value.lastError)

        val b = Device(url)
        b.store.edit(rec("expense/so-do-b-antes", RecordKind.DATA, "devB"))
        b.engine.join(a.engine.createInvite().link, "Aparelho B")
        assertEquals(setOf("plan/current/settings", "expense/a1"), b.store.records.keys) // substituiu tudo

        // B grava lançamento, instala parcela e tenta plano (membro não envia plano)
        b.store.edit(rec("expense/b1", RecordKind.DATA, "devB"))
        b.store.edit(rec("installment/current/i1", RecordKind.INSTALLMENT, "devB"))
        b.store.edit(rec("plan/current/bank/x", RecordKind.PLAN, "devB"))
        b.engine.sync()
        assertEquals(setOf("plan/current/bank/x"), b.store.dirty)

        // A edita um lançamento e apaga outro; B edita o do A (dois sentidos)
        a.engine.sync()
        val a1 = a.store.records.getValue("expense/a1")
        a.store.edit(a1.edited(Hlc(t++, 0, "devA"), "{\"v\":2}"))
        a.store.edit(a.store.records.getValue("expense/b1").deletedAt(Hlc(t++, 0, "devA")))
        a.engine.sync()
        b.engine.sync()
        a.engine.sync()

        assertEquals("{\"v\":2}", b.store.records.getValue("expense/a1").payload)
        assertTrue(b.store.records.getValue("expense/b1").deleted)
        for (k in listOf("expense/a1", "expense/b1", "installment/current/i1", "plan/current/settings")) {
            assertEquals(a.store.records[k], b.store.records[k], k)
        }
        assertEquals(DeviceRole.MEMBER, b.store.stored!!.role)

        // dono recupera num aparelho novo e o antigo perde acesso
        val c = Device(url)
        c.engine.recover(code, "Aparelho C")
        assertEquals(DeviceRole.OWNER, c.store.stored!!.role)
        assertEquals(a.store.records.keys, c.store.records.keys)
        a.engine.sync()
        assertNull(a.store.stored)
    }
}
