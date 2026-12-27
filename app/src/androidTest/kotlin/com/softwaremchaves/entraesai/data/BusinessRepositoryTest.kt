package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.TAX_ID
import com.softwaremchaves.entraesai.domain.TITHE_ID
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

// Roda no celular (./gradlew connectedDebugAndroidTest), com banco em memória.
@RunWith(AndroidJUnit4::class)
class BusinessRepositoryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databases = mutableListOf<AppDatabase>()
    private fun newDatabase() = AppDatabase.inMemory(context).also { databases += it }

    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)
    private val jan = YearMonth.of(2027, 1)
    private val oct15 = LocalDate.of(2026, 10, 15)

    private val entry = BusinessIncomeEntry("e1", "Contrato", 500_000, 60_000, oct15)

    private suspend fun BusinessRepository.current() = books.filterNotNull().first()

    @After fun closeDatabases() = databases.forEach { it.close() }

    @Test
    fun ligarCriaZeradoEDesligarMantemOsDados() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        assertNull(repo.books.first())
        assertFalse(repo.enabled.first())

        repo.setEnabled(true, oct15)
        val books = repo.current()
        assertEquals(0, books.openingCash)
        assertEquals(oct, books.open.month)
        assertEquals(0, books.open.plan.plannedIncome)
        assertTrue(books.open.data.isEmpty)

        repo.saveIncomeEntry(oct, entry)
        repo.setEnabled(false, oct15)
        assertFalse(repo.enabled.first())
        assertEquals(listOf(entry), repo.current().open.data.incomeEntries)
    }

    @Test
    fun religarMesesDepoisNaoCriaMesesIntermediarios() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        repo.saveIncomeEntry(oct, entry)
        repo.setEnabled(false, oct15)
        repo.start(LocalDate.of(2027, 1, 5)) // desligada: nada muda
        assertEquals(oct, repo.current().open.month)

        repo.setEnabled(true, LocalDate.of(2027, 1, 5))
        assertEquals(listOf(oct, jan), repo.current().months.map { it.month })
    }

    @Test
    fun viradaFechaComSnapshot() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        repo.updatePlan(oct) { it.copy(plannedIncome = 500_000) }
        repo.start(LocalDate.of(2026, 11, 1))
        repo.updatePlan(nov) { it.copy(plannedIncome = 600_000) }

        val books = repo.current()
        assertEquals(nov, books.open.month)
        assertEquals(500_000, books.month(oct)!!.plan.plannedIncome)
        assertFalse(books.month(oct)!!.isOpen)
        assertEquals(600_000, books.open.plan.plannedIncome)
    }

    @Test
    fun dataForaDoMesERecusada() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        assertFailsWith<DateOutsidePeriodException> { repo.saveIncomeEntry(oct, entry.copy(date = LocalDate.of(2026, 11, 1))) }
        assertFailsWith<NotEditableException> { repo.setIncomeComplete(nov, true) }
        assertFailsWith<NotEditableException> {
            repo.pay(BusinessPayment(oct, TAX_ID, 5_000, 30_000, LocalDate.of(2027, 1, 1)))
        }
    }

    @Test
    fun impostoDeDezembroPagoEmJaneiroEAceito() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, LocalDate.of(2026, 12, 1))
        repo.start(LocalDate.of(2027, 1, 2))
        repo.pay(BusinessPayment(dec, TAX_ID, 5_000, 30_000, LocalDate.of(2027, 1, 20)))
        assertNotNull(repo.current().month(dec)!!.data.payments.singleOrNull())
    }

    @Test
    fun trocaDeMoedaBloqueadaComLancamentoEZeraOCaixaSemEle() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        repo.setOpeningCash(100_000)
        repo.saveIncomeEntry(oct, entry)
        assertFailsWith<NotEditableException> { repo.changeCurrency(BusinessCurrency.USD) }
        assertEquals(100_000, repo.current().openingCash)

        repo.deleteIncomeEntry(entry.id)
        repo.changeCurrency(BusinessCurrency.USD)
        assertEquals(BusinessCurrency.USD, repo.current().open.plan.currency)
        assertEquals(0, repo.current().openingCash)
    }

    @Test
    fun backupRestauraAPjEmOutroAparelhoSemDuplicar() = runBlocking<Unit> {
        val oldDb = newDatabase()
        val oldBudget = BudgetRepository(oldDb)
        val old = BusinessRepository(oldDb)
        oldBudget.start(oct15)
        old.setEnabled(true, oct15)
        old.updatePlan(oct) { it.copy(operationalCosts = listOf(BusinessCost("c1", "Internet", 10_000, inBrl = true, day = 5))) }
        old.saveIncomeEntry(oct, entry)
        old.start(LocalDate.of(2026, 11, 2))
        val json = oldBudget.exportBackup()

        val freshDb = newDatabase()
        val freshBudget = BudgetRepository(freshDb)
        val fresh = BusinessRepository(freshDb)
        freshBudget.start(LocalDate.of(2026, 11, 2))
        freshBudget.importBackup(json)
        freshBudget.importBackup(json)

        assertEquals(old.current(), fresh.current())
    }

    @Test
    fun removerCustoApagaOPagamentoSoNoMesEditado() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        repo.updatePlan(oct) { it.copy(electiveCosts = listOf(BusinessCost("c1", "Curso", 10_000, inBrl = false))) }
        repo.pay(BusinessPayment(oct, "c1", 10_000, null, oct15))
        repo.start(LocalDate.of(2026, 11, 2))

        repo.updatePlan(nov) { it.copy(electiveCosts = emptyList()) }
        assertEquals(1, repo.current().month(oct)!!.data.payments.size)
        repo.updatePlan(oct) { it.copy(electiveCosts = emptyList()) }
        assertTrue(repo.current().month(oct)!!.data.payments.isEmpty())
    }

    @Test
    fun importarComPjJaLigadaEmMesPosteriorFechaOMesDoArquivo() = runBlocking<Unit> {
        val oldDb = newDatabase()
        val old = BusinessRepository(oldDb)
        BudgetRepository(oldDb).start(oct15)
        old.setEnabled(true, oct15)
        old.saveIncomeEntry(oct, entry)
        val json = BudgetRepository(oldDb).exportBackup()

        val freshDb = newDatabase()
        val fresh = BusinessRepository(freshDb)
        BudgetRepository(freshDb).start(LocalDate.of(2026, 12, 5))
        fresh.setEnabled(true, LocalDate.of(2026, 12, 5))
        BudgetRepository(freshDb).importBackup(json)

        assertEquals(listOf(oct, dec), fresh.current().months.map { it.month })
        assertEquals(listOf(entry), fresh.current().month(oct)!!.data.incomeEntries)
    }

    @Test
    fun importarComPjParadaNumMesAnteriorMantemOsMesesFechadosDoArquivo() = runBlocking<Unit> {
        val sourceDb = newDatabase()
        val source = BusinessRepository(sourceDb)
        BudgetRepository(sourceDb).start(oct15)
        source.setEnabled(true, LocalDate.of(2026, 11, 5))
        source.updatePlan(nov) { it.copy(grossProLabore = 111_100) }
        source.start(LocalDate.of(2026, 12, 1)) // novembro fecha com o próprio plano
        source.updatePlan(dec) { it.copy(grossProLabore = 222_200) }
        val json = BudgetRepository(sourceDb).exportBackup()

        val staleDb = newDatabase()
        val stale = BusinessRepository(staleDb)
        BudgetRepository(staleDb).start(LocalDate.of(2026, 12, 5))
        stale.setEnabled(true, oct15)
        stale.saveIncomeEntry(oct, entry)
        stale.setEnabled(false, oct15) // parada em outubro
        BudgetRepository(staleDb).importBackup(json)
        stale.start(LocalDate.of(2026, 12, 5))

        val books = stale.current()
        assertEquals(listOf(oct, nov, dec), books.months.map { it.month })
        assertEquals(listOf(0L, 111_100L, 222_200L), books.months.map { it.plan.grossProLabore })
        assertEquals(listOf(entry), books.month(oct)!!.data.incomeEntries)
    }

    @Test
    fun dispensarEPagarSeExcluemERemoverOCustoLimpaADispensa() = runBlocking<Unit> {
        val repo = BusinessRepository(newDatabase())
        repo.setEnabled(true, oct15)
        repo.updatePlan(oct) { it.copy(electiveCosts = listOf(BusinessCost("c1", "Curso", 10_000, inBrl = false))) }
        val payment = BusinessPayment(oct, "c1", 10_000, null, oct15)

        repo.pay(payment)
        repo.setCostSkipped(oct, "c1", true)
        assertTrue(repo.current().open.data.payments.isEmpty())
        assertTrue(repo.current().open.data.isSkipped("c1"))

        repo.pay(payment)
        assertTrue(repo.current().open.data.skips.isEmpty())

        repo.setCostSkipped(oct, "c1", true)
        repo.setCostSkipped(oct, "c1", false)
        assertFalse(repo.current().open.data.isSkipped("c1"))
        assertFailsWith<NotEditableException> { repo.setCostSkipped(oct, TITHE_ID, true) }
        assertFailsWith<NotEditableException> { repo.setCostSkipped(nov, "c1", true) }

        repo.setCostSkipped(oct, "c1", true)
        repo.updatePlan(oct) { it.copy(electiveCosts = emptyList()) }
        assertTrue(repo.current().open.data.skips.isEmpty())
    }

    @Test
    fun backupLevaAsDispensasEPagamentoVence() = runBlocking<Unit> {
        val oldDb = newDatabase()
        val old = BusinessRepository(oldDb)
        BudgetRepository(oldDb).start(oct15)
        old.setEnabled(true, oct15)
        old.setCostSkipped(oct, "c1", true)
        old.setCostSkipped(oct, "c2", true)
        val json = BudgetRepository(oldDb).exportBackup()

        val freshDb = newDatabase()
        val fresh = BusinessRepository(freshDb)
        BudgetRepository(freshDb).start(oct15)
        fresh.setEnabled(true, oct15)
        fresh.pay(BusinessPayment(oct, "c2", 10_000, null, oct15))
        BudgetRepository(freshDb).importBackup(json)
        assertEquals(listOf("c1"), fresh.current().open.data.skips.map { it.costId })
    }
}
