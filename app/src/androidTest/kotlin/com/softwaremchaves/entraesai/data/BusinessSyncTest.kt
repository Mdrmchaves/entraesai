package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.SyncAccountEntity
import com.softwaremchaves.entraesai.data.sync.SyncAccount
import com.softwaremchaves.entraesai.data.sync.SyncStore
import com.softwaremchaves.entraesai.data.sync.SecretSealer
import com.softwaremchaves.entraesai.domain.BusinessBooks
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.INITIAL_RATE
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.canWrite
import java.time.LocalDate
import java.time.YearMonth
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** A PJ na sincronização (decisões 8 e 10): dois bancos em memória trocando a fila de envio, sem servidor. */
@RunWith(AndroidJUnit4::class)
class BusinessSyncTest {

    private object PlainSealer : SecretSealer {
        override fun seal(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        override fun open(sealed: String): ByteArray = Base64.getDecoder().decode(sealed)
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databases = mutableListOf<AppDatabase>()

    private inner class Device(val role: DeviceRole) {
        val db = AppDatabase.inMemory(context).also { databases += it }
        val budget = BudgetRepository(db)
        val repo = BusinessRepository(db)
        val store = SyncStore(db, sealer = PlainSealer)

        suspend fun books(): BusinessBooks = repo.books.filterNotNull().first()

        /** Liga a PF e pareia; a PJ fica como está. */
        suspend fun pair(today: LocalDate = oct15) = apply {
            budget.start(today)
            db.budgetDao().upsertSyncAccount(
                SyncAccountEntity(
                    serverUrl = "https://example.invalid", budgetId = "b", deviceId = "srv-$role", deviceName = "Celular $role", role = role,
                    sealedToken = "x", sealedKey = "x", lastSeq = 0, lastSyncAtMillis = null, lastError = null,
                ),
            )
        }

        /** Envia a fila para [other], como o servidor faria: registros do plano de um membro são recusados. */
        suspend fun sendTo(other: Device) {
            val sent = store.pending().filter { role.canWrite(it.kind) }
            other.store.applyRemote(sent, other.role)
            store.markPushed(sent)
        }
    }

    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val oct15 = LocalDate.of(2026, 10, 15)
    private val nov2 = LocalDate.of(2026, 11, 2)
    private val internet = BusinessCost("c1", "Internet", 12_100, inBrl = true, day = 5)
    private val entry = BusinessIncomeEntry("e1", "Contrato", 500_000, 60_500, oct15)
    private val withdrawal = BusinessWithdrawal("w1", "Lucros", 100_000, 605_000, oct15)

    @After fun closeDatabases() = databases.forEach { it.close() }

    /** Dono com PJ completa em outubro, já virada para novembro. */
    private suspend fun ownerWithBusiness() = Device(DeviceRole.OWNER).pair().apply {
        repo.setEnabled(true, oct15)
        repo.updatePlan(oct) { it.copy(plannedIncome = 500_000, plannedRate = 60_500, operationalCosts = listOf(internet)) }
        repo.setOpeningCash(70_000)
        repo.saveIncomeEntry(oct, entry)
        repo.saveWithdrawal(oct, withdrawal)
        repo.pay(BusinessPayment(oct, "c1", 2_000, 12_100, oct15))
        repo.setIncomeComplete(oct, true)
        repo.start(nov2)
    }

    @Test
    fun aPjInteiraChegaNoOutroAparelhoMasLigarEDeCadaUm() = runBlocking<Unit> {
        val owner = ownerWithBusiness()
        val member = Device(DeviceRole.MEMBER).pair()
        owner.sendTo(member)

        assertNull(member.repo.books.first()) // os dados estão lá, mas a PJ está desligada neste celular
        member.repo.setEnabled(true, nov2)
        assertEquals(owner.books(), member.books())
        assertEquals(listOf(oct, nov), member.books().months.map { it.month })
        assertTrue(owner.store.pending().isEmpty())
    }

    @Test
    fun ligarAPjSemMexerNoPlanoNaoEnviaNada() = runBlocking<Unit> {
        val a = Device(DeviceRole.OWNER).pair()
        a.repo.setEnabled(true, oct15)
        assertTrue(a.store.pending().isEmpty())
        assertEquals(BusinessPlan(plannedRate = INITIAL_RATE), a.books().open.plan)
        // Só o custo vai: a configuração padrão não pode vencer a de outro aparelho.
        a.repo.updatePlan(oct) { it.copy(operationalCosts = listOf(internet)) }
        assertEquals(listOf("business/plan/current/cost/c1"), a.store.pending().map { it.key })
        assertEquals(listOf(internet), a.books().open.plan.operationalCosts)
    }

    @Test
    fun lancamentosDoMembroChegamNoDonoEExclusaoTambem() = runBlocking<Unit> {
        val owner = ownerWithBusiness()
        val member = Device(DeviceRole.MEMBER).pair()
        owner.sendTo(member)
        member.repo.setEnabled(true, nov2)

        val extra = BusinessIncomeEntry("e2", "Extra", 30_000, 60_000, nov2)
        member.repo.saveIncomeEntry(nov, extra)
        member.repo.deleteWithdrawal("w1")
        member.sendTo(owner)

        assertEquals(listOf(extra), owner.books().open.data.incomeEntries)
        assertTrue(owner.books().month(oct)!!.data.withdrawals.isEmpty())
        assertEquals(owner.books(), member.books())
    }

    @Test
    fun edicaoDoMembroNoPlanoViraPropostaEORemovidoSoPerdeOPagamentoAoAprovar() = runBlocking<Unit> {
        val owner = ownerWithBusiness()
        val member = Device(DeviceRole.MEMBER).pair()
        owner.sendTo(member)
        member.repo.setEnabled(true, nov2)
        owner.repo.pay(BusinessPayment(nov, "c1", 2_000, 12_100, nov2))
        owner.sendTo(member)

        assertEquals(1, member.repo.updatePlan(nov) { it.copy(operationalCosts = emptyList()) })
        assertEquals(listOf(internet), member.books().open.plan.operationalCosts)
        assertEquals(1, member.books().open.data.payments.size)
        assertFailsWith<NotEditableException> { member.repo.changeCurrency(BusinessCurrency.USD) }

        member.sendTo(owner)
        val view = owner.budget.proposals.first().single()
        assertFalse(view.isStale)
        assertEquals("business/plan/current/cost/c1", view.proposal.targetKey)
        owner.budget.approveProposal(view.proposal.key)
        assertTrue(owner.books().open.plan.operationalCosts.isEmpty())
        assertTrue(owner.books().open.data.payments.isEmpty())
        assertEquals(1, owner.books().month(oct)!!.data.payments.size)

        owner.sendTo(member)
        assertEquals(owner.books(), member.books())
    }

    @Test
    fun membroQueLigaPrimeiroPropoeEODonoRecebe() = runBlocking<Unit> {
        val owner = Device(DeviceRole.OWNER).pair()
        val member = Device(DeviceRole.MEMBER).pair()
        member.repo.setEnabled(true, oct15)
        assertEquals(1, member.repo.updatePlan(oct) { it.copy(plannedIncome = 400_000) })
        member.sendTo(owner)
        val view = owner.budget.proposals.first().single()
        assertFalse(view.isStale)
        owner.budget.approveProposal(view.proposal.key)
        owner.sendTo(member)
        assertEquals(400_000, member.books().open.plan.plannedIncome)
        owner.repo.setEnabled(true, oct15)
        assertEquals(400_000, owner.books().open.plan.plannedIncome)
    }

    @Test
    fun fechamentoAutomaticoDoMembroCedeAoDoDono() = runBlocking<Unit> {
        val owner = Device(DeviceRole.OWNER).pair()
        val member = Device(DeviceRole.MEMBER).pair()
        owner.repo.setEnabled(true, oct15)
        member.repo.setEnabled(true, oct15)
        owner.repo.updatePlan(oct) { it.copy(plannedIncome = 500_000) }
        // O membro vira o mês sem ter recebido o plano do dono.
        member.repo.start(nov2)
        assertEquals(0, member.books().month(oct)!!.plan.plannedIncome)
        owner.repo.start(nov2)
        owner.sendTo(member)
        assertEquals(500_000, member.books().month(oct)!!.plan.plannedIncome)
        assertEquals(owner.books(), member.books())
    }

    @Test
    fun conflitoDaPjAvisaEPodeSerDesfeito() = runBlocking<Unit> {
        val a = ownerWithBusiness()
        val b = Device(DeviceRole.MEMBER).pair()
        a.sendTo(b)
        b.repo.setEnabled(true, nov2)
        a.repo.saveIncomeEntry(oct, entry.copy(amount = 510_000))
        b.repo.saveIncomeEntry(oct, entry.copy(amount = 520_000))
        val fromA = a.store.pending()
        b.sendTo(a)
        b.store.applyRemote(fromA, DeviceRole.MEMBER)

        val conflict = a.budget.conflicts.first().single()
        assertTrue(conflict.canUndo)
        val kept = a.books().month(oct)!!.data.incomeEntries.single().amount
        assertEquals(kept, b.books().month(oct)!!.data.incomeEntries.single().amount)
        assertTrue(a.budget.undoConflict(conflict.notice.key))
        assertEquals(1_030_000 - kept, a.books().month(oct)!!.data.incomeEntries.single().amount)
    }

    @Test
    fun entrarNoOrcamentoSubstituiTambemAPj() = runBlocking<Unit> {
        val owner = ownerWithBusiness()
        val joining = Device(DeviceRole.MEMBER)
        joining.budget.start(nov2)
        joining.repo.setEnabled(true, nov2)
        joining.repo.saveIncomeEntry(nov, entry.copy(id = "antigo", date = nov2))
        joining.repo.updatePlan(nov) { it.copy(plannedIncome = 1) }

        val account = SyncAccount("https://example.invalid", "b", "d", "Celular", DeviceRole.OWNER, "token", ByteArray(32), 0)
        owner.store.saveAccount(account, markAllDirty = true)
        joining.store.replaceAllWith(owner.store.pending(), account.copy(role = DeviceRole.MEMBER))
        assertEquals(owner.books(), joining.books())
    }

    @Test
    fun dispensaChegaNoOutroAparelhoEPagarDesfaz() = runBlocking<Unit> {
        val owner = ownerWithBusiness()
        val member = Device(DeviceRole.MEMBER).pair()
        owner.sendTo(member)
        member.repo.setEnabled(true, nov2)

        member.repo.setCostSkipped(nov, "c1", true)
        assertEquals(listOf("business/skip/2026-11/c1"), member.store.pending().map { it.key })
        member.sendTo(owner)
        assertTrue(owner.books().open.data.isSkipped("c1"))

        owner.repo.pay(BusinessPayment(nov, "c1", 2_000, 12_100, nov2))
        owner.sendTo(member)
        assertTrue(member.books().open.data.skips.isEmpty())
        assertEquals(listOf("c1"), member.books().open.data.payments.map { it.costId })
    }
}
