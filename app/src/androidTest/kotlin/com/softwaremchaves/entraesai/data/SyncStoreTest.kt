package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.sync.SyncStore
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

// Roda no celular, com bancos em memória (nunca toca no banco real do app).
@RunWith(AndroidJUnit4::class)
class SyncStoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databases = mutableListOf<AppDatabase>()

    private inner class Device {
        val db = AppDatabase.inMemory(context).also { databases += it }
        val repo = BudgetRepository(db)
        val store = SyncStore(db)
    }

    private val oct = YearMonth.of(2026, 10)
    private val oct31 = LocalDate.of(2026, 10, 31)
    private val food = Seed.plan.variableCategories[0].id
    private val fixedAt = Instant.parse("2026-10-31T12:00:00Z")
    private fun expense(id: String, amount: Long) = Expense(id, "Mercado", amount, LocalDate.of(2026, 10, 20), food, PaymentMethod.CARD)

    @After fun closeDatabases() = databases.forEach { it.close() }

    @Test
    fun seedNaoVaiParaAFilaMasEdicaoVai() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        assertTrue(d.store.pending().isEmpty())

        d.repo.saveExpense(oct, expense("x", 1_000))
        val pending = d.store.pending()
        assertEquals(listOf("expense/x"), pending.map { it.key })
        assertEquals(RecordKind.DATA, pending.single().kind)
        assertNull(pending.single().baseHlc)

        d.store.markPushed(pending)
        assertTrue(d.store.pending().isEmpty())
    }

    @Test
    fun excluirGeraLapideESomeDasLeituras() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        val e = expense("x", 1_000)
        d.repo.saveExpense(oct, e)
        val created = d.store.pending().single()
        d.store.markPushed(listOf(created))

        d.repo.deleteExpense(e)
        assertTrue(d.repo.state(oct).data.expenses.none { it.id == "x" })
        val tomb = d.store.pending().single()
        assertTrue(tomb.deleted)
        assertNull(tomb.payload)
        assertEquals(created.hlc, tomb.baseHlc)
        assertTrue(tomb.hlc > created.hlc)

        // Excluir de novo não muda nada; lápide continua visível para a mesclagem.
        d.repo.deleteExpense(e)
        assertEquals(tomb, d.store.pending().single())
        assertEquals(tomb, d.store.localRecord("expense/x"))
        // Recriar com o mesmo id ressuscita partindo da lápide.
        d.repo.saveExpense(oct, e)
        val back = d.store.localRecord("expense/x")!!
        assertEquals(tomb.hlc, back.baseHlc)
        assertTrue(!back.deleted)
    }

    @Test
    fun gravarOMesmoConteudoNaoGravaNada() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        d.repo.saveExpense(oct, expense("x", 1_000))
        val first = d.store.pending().single()
        d.repo.saveExpense(oct, expense("x", 1_000))
        assertEquals(first, d.store.pending().single())
        d.repo.saveExpense(oct, expense("x", 1_001))
        assertTrue(d.store.pending().single().hlc > first.hlc)
    }

    @Test
    fun markPushedSoLimpaSeOHlcAindaEOMesmo() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        d.repo.saveExpense(oct, expense("x", 1_000))
        val sent = d.store.pending()
        d.repo.saveExpense(oct, expense("x", 2_000)) // editada durante o envio
        d.store.markPushed(sent)
        assertEquals(listOf("expense/x"), d.store.pending().map { it.key })
    }

    @Test
    fun editarOPlanoSujaSoOQueMudou() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        d.repo.updatePlan(oct) { it.copy(savings = 150_000) }
        assertEquals(listOf("plan/current/settings"), d.store.pending().map { it.key })
        assertEquals(RecordKind.PLAN, d.store.pending().single().kind)
        d.store.markPushed(d.store.pending())

        val water = Seed.plan.bankFixedCosts[1]
        d.repo.updatePlan(oct) { p -> p.copy(bankFixedCosts = p.bankFixedCosts.filter { it.id != water.id }) }
        val keys = d.store.pending().map { it.key }
        assertTrue("plan/current/bank/${water.id}" in keys)
        assertTrue(d.store.pending().single { it.key == "plan/current/bank/${water.id}" }.deleted)
        assertTrue(d.repo.plan.first().bankFixedCosts.none { it.id == water.id })
    }

    @Test
    fun viradaCopiaOPlanoComHlcMinimoSujoSemTocarNoSeed() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        d.repo.start(LocalDate.of(2026, 11, 1))
        val pending = d.store.pending()
        assertTrue("plan/2026-10/closed" in pending.map { it.key })
        assertTrue(pending.all { it.hlc == Hlc.MIN })
        assertTrue(pending.none { it.key.startsWith("plan/current") })
        assertEquals(Seed.plan.bankFixedCosts.size, pending.count { it.key.startsWith("plan/2026-10/bank/") })
    }

    @Test
    fun tabelaDeSyncRecusaChaveDesconhecidaSemQuebrar() = runBlocking<Unit> {
        val d = Device()
        d.repo.start(oct31)
        val future = SyncRecord.created("futuro/abc", RecordKind.DATA, Hlc(5, 0, "z"), "{}")
        val batch = d.store.applyRemote(listOf(future), DeviceRole.OWNER)
        assertTrue(batch.applied.isEmpty())
        assertNull(d.store.localRecord("futuro/abc"))
    }

    @Test
    fun seedDeBancoNovoNaoRessuscitaItemApagadoNoOutro() = runBlocking<Unit> {
        val a = Device()
        a.repo.start(oct31)
        a.repo.deleteExpense(Seed.expenses[2])
        assertTrue(a.store.pending().single().deleted)

        // O outro aparelho recebe a lápide ANTES de abrir o app pela primeira vez (seed depois).
        val b = Device()
        b.store.applyRemote(a.store.pending(), DeviceRole.OWNER)
        b.repo.start(oct31)
        assertEquals(2, b.repo.state(oct).data.expenses.size)
        assertTrue(b.repo.state(oct).data.expenses.none { it.id == Seed.expenses[2].id })

        // E se recebe depois do seed, a lápide vence o baseline sem gerar aviso de conflito.
        val c = Device()
        c.repo.start(oct31)
        val batch = c.store.applyRemote(a.store.pending(), DeviceRole.OWNER)
        assertTrue(batch.conflicts.isEmpty())
        assertEquals(2, c.repo.state(oct).data.expenses.size)
    }

    @Test
    fun doisAparelhosTrocandoAFilaConvergemInclusiveComConflito() = runBlocking<Unit> {
        val a = Device()
        val b = Device()
        a.repo.start(oct31)
        b.repo.start(oct31)
        val seeded = Seed.expenses[2]

        // A exclui o lançamento do seed e cria outro; B edita o mesmo lançamento do seed e o plano, sem ver nada de A.
        a.repo.deleteExpense(seeded)
        a.repo.saveExpense(oct, expense("so-a", 1_111))
        b.repo.saveExpense(oct, seeded.copy(amount = 9_999))
        b.repo.updatePlan(oct) { it.copy(savings = 123_000) }

        val fromA = a.store.pending()
        val fromB = b.store.pending()
        val toB = b.store.applyRemote(fromA, DeviceRole.OWNER)
        val toA = a.store.applyRemote(fromB, DeviceRole.OWNER)
        assertEquals(1, toB.conflicts.size) // excluir x editar, sem ter visto um ao outro
        assertEquals(1, toA.conflicts.size)
        assertEquals(toB.conflicts.single().noticeKey, toA.conflicts.single().noticeKey)

        // Segunda rodada leva os avisos de conflito (cada aparelho gravou o seu, com a mesma chave).
        b.store.applyRemote(a.store.pending(), DeviceRole.OWNER)
        a.store.applyRemote(b.store.pending(), DeviceRole.OWNER)

        val keys = (a.store.pending() + b.store.pending()).map { it.key }.distinct()
        assertTrue(keys.any { it.startsWith("conflict/") })
        for (key in keys) assertEquals(a.store.localRecord(key), b.store.localRecord(key), key)
        assertEquals(a.repo.exportBackup(fixedAt), b.repo.exportBackup(fixedAt))
        assertEquals(1, a.db.budgetDao().conflictNotices().size)
        assertEquals(1, b.db.budgetDao().conflictNotices().size)
        assertNotNull(a.repo.state(oct).data.expenses.firstOrNull { it.id == "so-a" })
        assertEquals(123_000, a.repo.plan.first().savings)
        assertEquals(123_000, b.repo.plan.first().savings)

        // Repetir a troca não muda nada.
        val before = a.repo.exportBackup(fixedAt)
        a.store.applyRemote(b.store.pending(), DeviceRole.OWNER)
        assertEquals(before, a.repo.exportBackup(fixedAt))
    }

    private suspend fun BudgetRepository.state(month: YearMonth) =
        monthState(month).first { it != null }!!
}
