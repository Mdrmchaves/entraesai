package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.sync.HttpSyncApi
import com.softwaremchaves.entraesai.data.sync.SecretSealer
import com.softwaremchaves.entraesai.data.sync.SyncEngine
import com.softwaremchaves.entraesai.data.sync.SyncStore
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.YearMonth
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Ponta a ponta com dois bancos Room em memória e o SyncStore real contra um servidor LOCAL.
 * Antes de rodar: no PC `npx wrangler dev --local --port 8787` (em server/) e `adb reverse tcp:8787 tcp:8787`.
 * Se o servidor não responder, o teste é ignorado. Só toca em bancos em memória e no build debug.
 */
@RunWith(AndroidJUnit4::class)
class SyncEndToEndTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val serverUrl = "http://127.0.0.1:8787"
    private val databases = mutableListOf<AppDatabase>()

    /** Selagem de mentira (sem Keystore): o teste não deve deixar chaves no aparelho. */
    private object PlainSealer : SecretSealer {
        override fun seal(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun open(sealed: String): ByteArray = Base64.getDecoder().decode(sealed)
    }

    private inner class Device {
        val db = AppDatabase.inMemory(context).also { databases += it }
        val repo = BudgetRepository(db)
        val store = SyncStore(db, sealer = PlainSealer)
        val engine = SyncEngine(HttpSyncApi(), store, serverUrl)
    }

    private val oct = YearMonth.of(2026, 10)
    private val oct31 = LocalDate.of(2026, 10, 31)
    private val food = Seed.plan.variableCategories[0].id
    private fun expense(id: String, amount: Long) = Expense(id, "Mercado", amount, LocalDate.of(2026, 10, 20), food, PaymentMethod.CARD)

    @After fun closeDatabases() = databases.forEach { it.close() }

    private fun serverIsUp() = runCatching {
        (URL("$serverUrl/v1/health").openConnection() as HttpURLConnection).run {
            connectTimeout = 2_000
            readTimeout = 2_000
            responseCode == 200
        }
    }.getOrDefault(false)

    @Test
    fun doisAparelhosConvergemPeloServidorLocal() = runBlocking<Unit> {
        assumeTrue("servidor local em $serverUrl não respondeu (adb reverse + wrangler dev)", serverIsUp())
        val a = Device()
        a.repo.start(oct31)
        a.repo.saveExpense(oct, expense("a1", 1_000))
        a.engine.createBudget("Aparelho A")
        a.engine.sync()
        assertTrue(a.store.pending().isEmpty(), "tudo enviado")

        val b = Device()
        b.repo.start(oct31)
        b.repo.saveExpense(oct, expense("so-do-b", 5)) // some ao entrar: o orçamento do servidor substitui
        b.engine.join(a.engine.createInvite().link, "Aparelho B")
        assertNotNull(b.store.localRecord("expense/a1"))
        assertTrue(b.store.localRecord("expense/so-do-b")?.deleted != false, "o lançamento local do B foi substituído")
        assertEquals(DeviceRole.MEMBER, b.engine.status.value.role)

        b.repo.saveExpense(oct, expense("b1", 2_000))
        b.engine.sync()
        a.repo.saveExpense(oct, expense("a1", 1_500))
        a.engine.sync()
        b.engine.sync()
        assertEquals(a.store.localRecord("expense/b1"), b.store.localRecord("expense/b1"))
        assertEquals(a.store.localRecord("expense/a1"), b.store.localRecord("expense/a1"))
        assertTrue(a.store.localRecord("expense/b1")?.payload?.contains("2000") == true)
    }
}
