package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.backup.BackupFile
import com.softwaremchaves.entraesai.data.backup.BackupFormatException
import com.softwaremchaves.entraesai.data.backup.ClosedMonthDto
import com.softwaremchaves.entraesai.data.backup.encodeBackup
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.domain.VariableCategory
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.calculateMonth
import com.softwaremchaves.entraesai.domain.cardUsage
import com.softwaremchaves.entraesai.domain.newInstallment
import java.time.Instant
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
class BudgetRepositoryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databases = mutableListOf<AppDatabase>()
    private fun newRepository() = BudgetRepository(AppDatabase.inMemory(context).also { databases += it })

    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val oct31 = LocalDate.of(2026, 10, 31)
    private val food get() = Seed.plan.variableCategories[0].id

    private suspend fun BudgetRepository.state(month: YearMonth) = monthState(month).filterNotNull().first()
    private suspend fun BudgetRepository.margin(month: YearMonth) = state(month).let { calculateMonth(it.plan, it.data).freeMargin }

    @After fun closeDatabases() = databases.forEach { it.close() }

    @Test
    fun seedReproduzOsNumerosDoPrototipo() = runBlocking<Unit> {
        val repo = newRepository()
        assertEquals(oct, repo.start(oct31))
        val open = repo.openMonthState.first()
        val r = calculateMonth(open.plan, open.data)
        assertEquals(237_500, r.cardCeiling)
        assertEquals(100_310, r.spendableAmount)
        assertEquals(58_810, r.freeMargin)
        assertEquals(178_690, cardUsage(r).used)
        assertEquals(Seed.plan, open.plan) // ordem das listas preservada
        assertTrue(open.isOpen)
        assertEquals(MonthPeriod.calendar(oct), open.period)
    }

    @Test
    fun startDuasVezesNaoDuplicaOSeed() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(oct31)
        assertEquals(3, repo.openMonthState.first().data.expenses.size)
    }

    @Test
    fun viradaFechaMesesComSnapshotQueNaoSegueOPlanoAtual() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        assertEquals(YearMonth.of(2026, 12), repo.start(LocalDate.of(2026, 12, 3)))
        assertEquals(listOf(oct, nov, YearMonth.of(2026, 12)), repo.monthList.first())

        // Reajuste do aluguel no plano atual não muda outubro.
        val dec = YearMonth.of(2026, 12)
        repo.updatePlan(dec) { p -> p.copy(bankFixedCosts = p.bankFixedCosts.map { if (it.name.startsWith("Aluguel")) it.copy(amount = 300_000) else it }) }
        val closed = repo.state(oct)
        assertFalse(closed.isOpen)
        assertNotNull(closed.closedAt)
        assertEquals(58_810, calculateMonth(closed.plan, closed.data).freeMargin)

        // Mês aberto já usa o plano novo e não herda dados de outubro.
        val open = repo.openMonthState.first()
        assertEquals(dec, open.month)
        assertEquals(0, open.data.expenses.size)
        // Fixos do seed (464.500) com o aluguel indo de 220.000 para 300.000.
        assertEquals(544_500, calculateMonth(open.plan, open.data).bankFixedCosts)
    }

    @Test
    fun mesFechadoAceitaEdicaoDeDadosSemMexerNoAberto() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(LocalDate.of(2026, 11, 1))
        val openBefore = repo.margin(nov)

        repo.saveExpense(oct, Expense("x", "Esquecido", 10_000, oct31, food, PaymentMethod.CARD))
        repo.setAllocationMark(oct, AllocationKind.OFFERING, true)
        repo.payBill(BillPayment(oct, Seed.plan.bankFixedCosts[1].id, 13_500, LocalDate.of(2026, 10, 10)))

        assertEquals(58_810 - 10_000 - 1_500L, repo.margin(oct))
        assertEquals(openBefore, repo.margin(nov))
        assertTrue(repo.state(oct).data.isMarked(AllocationKind.OFFERING))
    }

    @Test
    fun planoDeMesFechadoEditaSoOSnapshot() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(LocalDate.of(2026, 11, 1))
        repo.updatePlan(oct) { it.copy(savings = 150_000) }
        assertEquals(150_000, repo.state(oct).plan.savings)
        assertEquals(100_000, repo.plan.first().savings)
        // O dia de fechamento de mês fechado não muda.
        assertFailsWith<NotEditableException> { repo.updatePlan(oct) { it.copy(closingDay = 2) } }
    }

    @Test
    fun dataForaDoPeriodoEMesFuturoSaoRecusados() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        val e = assertFailsWith<DateOutsidePeriodException> {
            repo.saveExpense(oct, Expense("x", "Novembro", 1_000, LocalDate.of(2026, 11, 5), food, PaymentMethod.CARD))
        }
        assertEquals("A data precisa estar entre 01/10 e 31/10.", e.message)
        assertFailsWith<NotEditableException> { repo.setAllocationMark(nov, AllocationKind.OFFERING, true) }
        assertFailsWith<NotEditableException> { repo.setAllocationMark(YearMonth.of(2026, 9), AllocationKind.OFFERING, true) }
    }

    @Test
    fun fechamentoDia2ViraParaNovembroNoDia2() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.updatePlan(oct) { it.copy(closingDay = 2) }
        // Primeiro mês do app começa no dia 1.
        assertEquals(MonthPeriod(oct, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)), repo.state(oct).period)

        assertEquals(oct, repo.start(LocalDate.of(2026, 11, 1)))
        repo.saveExpense(oct, Expense("p", "Posto 01/11", 20_000, LocalDate.of(2026, 11, 1), food, PaymentMethod.CARD))
        assertEquals(58_810 - 20_000L, repo.margin(oct))

        assertEquals(nov, repo.start(LocalDate.of(2026, 11, 2)))
        assertEquals(MonthPeriod(nov, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 1)), repo.state(nov).period)
        // O lançamento de 01/11 continua em outubro.
        assertEquals(0, repo.state(nov).data.monthExpenses.size)
    }

    @Test
    fun mudarODiaDeFechamentoValeSoDaquiPraFrente() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.updatePlan(oct) { it.copy(closingDay = 2) }
        repo.start(LocalDate.of(2026, 11, 2)) // fecha outubro com dia 2
        repo.updatePlan(nov) { it.copy(closingDay = 10) }
        assertEquals(MonthPeriod(oct, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)), repo.state(oct).period)
        assertEquals(MonthPeriod(nov, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 9)), repo.state(nov).period)
        assertEquals(nov, repo.start(LocalDate.of(2026, 12, 9)))
        assertEquals(YearMonth.of(2026, 12), repo.start(LocalDate.of(2026, 12, 10)))
    }

    @Test
    fun pagamentoEMarcacaoSaoPorMes() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.payBill(BillPayment(oct, Seed.plan.bankFixedCosts[1].id, 13_500, LocalDate.of(2026, 10, 10)))
        repo.setAllocationMark(oct, AllocationKind.OFFERING, true)
        assertEquals(57_310, repo.margin(oct))

        repo.start(LocalDate.of(2026, 11, 1))
        val novData = repo.openMonthState.first().data
        assertTrue(novData.billPayments.isEmpty() && novData.allocationMarks.isEmpty())
    }

    @Test
    fun backupRestauraEmAparelhoNovoSemDuplicar() = runBlocking<Unit> {
        val old = newRepository()
        old.start(oct31)
        old.saveExpense(oct, Expense("novo", "Mercado", 12_345, LocalDate.of(2026, 10, 20), food, PaymentMethod.CARD))
        old.payBill(BillPayment(oct, Seed.plan.bankFixedCosts[1].id, 13_500, LocalDate.of(2026, 10, 10)))
        old.start(LocalDate.of(2026, 11, 2)) // fecha outubro
        val json = old.exportBackup()

        // Aparelho novo, já em novembro: o seed fecha outubro sozinho, depois o backup é importado duas vezes.
        val fresh = newRepository()
        fresh.start(LocalDate.of(2026, 11, 2))
        fresh.importBackup(json)
        val summary = fresh.importBackup(json)
        assertEquals(4, summary.expenses)

        val closed = fresh.state(oct)
        assertEquals(4, closed.data.expenses.size) // 3 do seed + Mercado, sem duplicar
        assertEquals(1, closed.data.billPayments.size)
        assertEquals(old.exportBackup().substringAfter("\"openMonth\""), fresh.exportBackup().substringAfter("\"openMonth\""))
    }

    @Test
    fun backupInvalidoNaoAlteraNada() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        val at = Instant.parse("2026-10-31T12:00:00Z")
        val before = repo.exportBackup(at)
        assertFailsWith<BackupFormatException> { repo.importBackup("{\"schemaVersion\": 99}") }
        assertEquals(before, repo.exportBackup(at))
    }

    @Test
    fun updatePlanAplicaEdicoesEmSequenciaSemPerder() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.updatePlan(oct) { it.copy(savings = 150_000) }
        repo.updatePlan(oct) { it.copy(bankFixedCosts = it.bankFixedCosts.drop(1)) }
        val plan = repo.plan.first()
        assertEquals(150_000, plan.savings)
        assertEquals(Seed.plan.bankFixedCosts.drop(1), plan.bankFixedCosts) // ordem preservada
    }

    @Test
    fun nomesDeGastosParaSugestao() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.saveExpense(oct, Expense("m", "Mercado", 1_000, LocalDate.of(2026, 10, 30), food, PaymentMethod.CARD))
        assertEquals(listOf("Acumulado até aqui (planilha)", "Mercado"), repo.expenseNames.first().sorted())
    }

    @Test
    fun sugereCategoriaPeloNomeRepetido() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        val fuel = Seed.plan.variableCategories[2].id
        repo.saveExpense(oct, Expense("p1", "Posto Shell", 20_000, LocalDate.of(2026, 10, 3), fuel, PaymentMethod.CARD))
        assertEquals(fuel, repo.suggestedCategoryFor(" posto shell "))
        assertNull(repo.suggestedCategoryFor("Padaria"))
    }

    @Test
    fun parcelaEmMesFechadoPropagaParaOsSeguintesEORemoverTambem() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        val dec = YearMonth.of(2026, 12)
        repo.start(LocalDate.of(2026, 12, 3)) // out e nov fechados, dez aberto
        val before = listOf(oct, nov, dec).associateWith { repo.margin(it) }

        // 3x a partir de outubro: cobra out, nov e dez.
        val tv = newInstallment("tv", "TV", 10_000, totalCount = 3, currentNumber = 1, month = oct)
        assertEquals(listOf(oct, nov, dec), repo.addInstallment(oct, tv))
        listOf(oct, nov, dec).forEach { assertEquals(before[it]!! - 10_000, repo.margin(it), "margem de $it") }
        assertTrue(repo.plan.first().installments.any { it.id == "tv" })

        // 2x a partir de outubro: termina em nov, não entra no plano atual.
        val fone = newInstallment("fone", "Fone", 5_000, totalCount = 2, currentNumber = 1, month = oct)
        assertEquals(listOf(oct, nov), repo.addInstallment(oct, fone))
        assertFalse(repo.plan.first().installments.any { it.id == "fone" })

        // Remover em novembro preserva outubro e tira de nov e dez.
        assertEquals(listOf(nov, dec), repo.removeInstallment(nov, "tv"))
        assertTrue(repo.state(oct).plan.installments.any { it.id == "tv" })
        assertFalse(repo.state(nov).plan.installments.any { it.id == "tv" })
        assertFalse(repo.plan.first().installments.any { it.id == "tv" })
        assertEquals(before[dec], repo.margin(dec))
    }

    @Test
    fun editarLancamentoMantemOIdENaoDuplica() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(LocalDate.of(2026, 11, 1))
        val e = Expense("ed", "Mercado", 10_000, LocalDate.of(2026, 10, 5), food, PaymentMethod.CARD)
        repo.saveExpense(oct, e)
        val before = repo.state(oct).data.expenses.size

        repo.saveExpense(oct, e.copy(name = "Mercado Atacadão", amount = 12_345, method = PaymentMethod.CASH))
        val after = repo.state(oct).data.expenses
        assertEquals(before, after.size)
        val edited = after.single { it.id == "ed" }
        assertEquals("Mercado Atacadão", edited.name)
        assertEquals(12_345, edited.amount)
        assertEquals(PaymentMethod.CASH, edited.method)

        // Data fora do período do mês é recusada e o original fica.
        assertFailsWith<DateOutsidePeriodException> { repo.saveExpense(oct, e.copy(date = LocalDate.of(2026, 11, 3))) }
        assertEquals(12_345, repo.state(oct).data.expenses.single { it.id == "ed" }.amount)
    }

    @Test
    fun dispensarContaSobeAMargemSoNoMesEPagarDesfazADispensa() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(LocalDate.of(2026, 11, 1)) // out fechado, nov aberto
        val agua = Seed.plan.bankFixedCosts.single { it.name == "Água" }
        val octBefore = repo.margin(oct)
        val novBefore = repo.margin(nov)

        repo.setBillSkipped(oct, agua.id, true)
        assertEquals(octBefore + agua.amount, repo.margin(oct))
        assertEquals(novBefore, repo.margin(nov))
        assertTrue(repo.state(oct).data.isSkipped(agua.id))

        // Pagar tira a dispensa; dispensar de novo apaga o pagamento.
        repo.payBill(BillPayment(oct, agua.id, 12_500, LocalDate.of(2026, 10, 12)))
        assertFalse(repo.state(oct).data.isSkipped(agua.id))
        assertEquals(octBefore - 500, repo.margin(oct))
        repo.setBillSkipped(oct, agua.id, true)
        assertNull(repo.state(oct).data.paymentFor(agua.id))

        // Backup leva a dispensa; voltar a cobrar restaura a margem.
        val fresh = newRepository()
        fresh.start(oct31)
        fresh.start(LocalDate.of(2026, 11, 1))
        fresh.importBackup(repo.exportBackup())
        assertTrue(fresh.state(oct).data.isSkipped(agua.id))
        repo.setBillSkipped(oct, agua.id, false)
        assertEquals(octBefore, repo.margin(oct))
    }

    @Test
    fun backupAntigoComVariaveisViraGenericoEReembolsaveis() = runBlocking<Unit> {
        val repo = newRepository()
        repo.start(oct31)
        repo.start(LocalDate.of(2026, 11, 2)) // out fechado, nov aberto
        val r = Seed.categoryRevision
        val oldPlan = Seed.plan.copy(
            variableCategories = listOf(
                VariableCategory("v1", "Alimentação básica", 50_000),
                VariableCategory(r.removedId, "Variáveis", 30_000),
                VariableCategory(r.targetId, "Genérico", 10_000),
            ),
        )
        val sep = YearMonth.of(2026, 9)
        val file = BackupFile(
            schemaVersion = 3, exportedAt = "2026-11-02T12:00:00Z", openMonth = "2026-11", plan = oldPlan.toDto(),
            expenses = listOf(Expense("old", "Antigo", 5_000, LocalDate.of(2026, 11, 3), r.removedId, PaymentMethod.CARD).toDto()),
            closedMonths = listOf(ClosedMonthDto("2026-09", oldPlan.toDto(), "2026-10-01T03:00:00Z")),
        )
        repo.importBackup(encodeBackup(file))

        val expectedIds = listOf("v1", r.targetId, r.added.id)
        assertEquals(expectedIds, repo.plan.first().variableCategories.map { it.id })
        assertEquals(40_000, repo.plan.first().variableCategories.single { it.id == r.targetId }.planned)
        assertEquals(expectedIds, repo.state(sep).plan.variableCategories.map { it.id })
        assertEquals(r.targetId, repo.state(nov).data.expenses.single { it.id == "old" }.categoryId)
    }
}
