package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Caso de referência da PJ em docs/dominio.md (dados fictícios). */
class BusinessTest {

    private val month = YearMonth.of(2027, 3)
    private val day = LocalDate.of(2027, 3, 10)
    private val plan = BusinessPlan(
        currency = BusinessCurrency.EUR,
        plannedIncome = 400_000,
        plannedRate = 60_000,
        taxBasisPointsOfNotes = 600,
        grossProLabore = 200_000,
        operationalCosts = listOf(BusinessCost("o1", "Contador", 60_000, inBrl = true, day = 10), BusinessCost("o2", "Internet", 5_000, inBrl = false)),
        electiveCosts = listOf(BusinessCost("e1", "Curso", 20_000, inBrl = false)),
    )
    private val entries = listOf(
        BusinessIncomeEntry("i1", "Contrato A", 300_000, 60_000, day),
        BusinessIncomeEntry("i2", "Contrato B", 200_000, 60_000, day),
    )
    private val data = BusinessMonthData(month, entries, incomeComplete = true)
    private fun calc(p: BusinessPlan = plan, d: BusinessMonthData = data, open: Boolean = true) = calculateBusinessMonth(BusinessMonth(p, d, open))
    private fun payment(id: String, amount: Long, brl: Long?, date: LocalDate = day) = BusinessPayment(month, id, amount, brl, date)

    @Test
    fun `cascata do caso de referencia`() {
        val r = calc()
        assertEquals(500_000, r.income)
        assertEquals(3_000_000, r.notesBrl)
        assertEquals(listOf(30_000L, 3_667L, 10_000L, 5_000L), r.operational.map { it.amount })
        assertEquals(listOf(180_000L, 22_000L, 60_000L, null), r.operational.map { it.brlAmount })
        assertEquals(451_333, r.afterOperational)
        assertEquals(45_133, r.tithe!!.amount)
        assertEquals(406_200, r.afterTithe)
        assertEquals(386_200, r.available)
        assertFalse(r.rateMissing)
    }

    @Test
    fun `mes aberto usa a prevista ate marcar completa`() {
        assertEquals(400_000, calc(d = data.copy(incomeComplete = false)).income)
        assertEquals(400_000, calc(d = BusinessMonthData(month, incomeComplete = true)).income)
        assertTrue(calc().incomeConfirmed)
    }

    @Test
    fun `mes fechado nunca usa a prevista`() {
        assertEquals(500_000, calc(d = data.copy(incomeComplete = false), open = false).income)
        val empty = calc(d = BusinessMonthData(month), open = false)
        assertEquals(0, empty.income)
        assertEquals(0, empty.tithe!!.amount)
        assertTrue(empty.available < 0)
    }

    @Test
    fun `dizimo desligado nao desconta mesmo com pagamento antigo`() {
        val r = calc(plan.copy(titheEnabled = false), data.copy(payments = listOf(payment(TITHE_ID, 45_133, null))))
        assertNull(r.tithe)
        assertEquals(431_333, r.available)
    }

    @Test
    fun `cotacao de pagamento, retirada e nota vale so para ela mesma`() {
        // R$ 600 custaram € 120 (5,0000), a retirada saiu a 5,5000 e uma nota a 7,0000: o INSS segue na prevista, 6,0000.
        val d = data.copy(
            incomeEntries = entries + BusinessIncomeEntry("i3", "Contrato C", 100_000, 70_000, day.plusDays(2)),
            withdrawals = listOf(BusinessWithdrawal("w", "L", 10_000, 55_000, day.plusDays(3))),
            payments = listOf(payment("o1", 12_000, 60_000, day.plusDays(1))),
        )
        val r = calc(d = d)
        assertEquals(12_000, r.operational[2].effective)
        assertEquals(3_667, r.operational[1].amount)
        assertEquals(3_700_000, r.notesBrl)
        assertEquals(60_000, plan.estimateRate)
    }

    @Test
    fun `custo dispensado vale zero so no mes e aumenta a base do dizimo`() {
        val r = calc(d = data.copy(skips = listOf(BusinessSkip(month, "o2"), BusinessSkip(month, "e1"), BusinessSkip(month.plusMonths(1), "o1"))))
        assertEquals(listOf(false, false, false, true), r.operational.map { it.skipped })
        assertEquals(5_000, r.operational[3].amount) // o previsto continua visível
        assertEquals(43_667, r.operationalTotal)
        assertEquals(45_633, r.tithe!!.amount)
        assertEquals(0, r.electiveTotal)
        assertEquals(410_700, r.available)
        // Mês fechado segue a mesma regra; mês futuro volta ao previsto.
        val d = data.copy(skips = listOf(BusinessSkip(month, "e1")))
        assertEquals(0, calc(d = d, open = false).electiveTotal)
        val row = businessTimeline(books(BusinessMonth(plan, d, isOpen = true)))
        val without = businessTimeline(books(BusinessMonth(plan, data, isOpen = true)))
        assertEquals(20_000, row[0].available - without[0].available)
        assertEquals(without[1].available, row[1].available)
    }

    @Test
    fun `pagamento vence a dispensa e o dizimo nao se dispensa`() {
        val d = data.copy(payments = listOf(payment("e1", 19_000, null)), skips = listOf(BusinessSkip(month, "e1"), BusinessSkip(month, TITHE_ID)))
        val r = calc(d = d)
        assertFalse(r.elective[0].skipped)
        assertEquals(19_000, r.electiveTotal)
        assertFalse(r.tithe!!.skipped)
        assertEquals(45_133, r.tithe!!.effective)
    }

    @Test
    fun `custo em real dispensado nao pede cotacao`() {
        val p = plan.copy(plannedRate = 0)
        val empty = BusinessMonthData(month)
        assertTrue(calc(p, empty).rateMissing)
        assertTrue(calc(p, empty.copy(skips = listOf(INSS_ID, "o1").map { BusinessSkip(month, it) })).rateMissing) // falta o imposto
        assertFalse(calc(p, empty.copy(skips = listOf(TAX_ID, INSS_ID, "o1").map { BusinessSkip(month, it) })).rateMissing)
    }

    @Test
    fun `total e estimado enquanto falta pagar conta em real`() {
        val r = calc()
        assertTrue(r.operationalEstimated)
        assertTrue(r.titheEstimated)
        assertFalse(r.electiveEstimated) // eletivo na moeda da conta não depende de cotação
        assertTrue(calc(plan.copy(electiveCosts = listOf(BusinessCost("e1", "Curso", 20_000, inBrl = true)))).electiveEstimated)

        val brlPaid = listOf(payment(TAX_ID, 30_000, 180_000), payment(INSS_ID, 3_600, 22_000), payment("o1", 9_900, 60_000))
        val almost = calc(d = data.copy(payments = brlPaid))
        assertFalse(almost.operationalEstimated)
        assertTrue(almost.titheEstimated) // falta a internet, que ainda pode vir com outro valor
        val done = data.copy(payments = brlPaid + payment("o2", 5_000, null))
        assertFalse(calc(d = done).titheEstimated)
        assertTrue(calc(d = done.copy(incomeComplete = false)).titheEstimated)
        assertFalse(calc(d = data.copy(payments = listOf(payment(TITHE_ID, 45_133, null)))).titheEstimated)
        // Dispensado não está pendente: não deixa o total estimado.
        val skipped = data.copy(payments = brlPaid.filter { it.costId != "o1" }, skips = listOf(BusinessSkip(month, "o1"), BusinessSkip(month, "o2")))
        assertFalse(calc(d = skipped).operationalEstimated)
        assertFalse(calc(d = skipped).titheEstimated)
    }

    @Test
    fun `conta em real ignora cotacao`() {
        val brl = plan.withCurrency(BusinessCurrency.BRL)
        assertEquals(2_400_000, brl.plannedIncome)
        assertEquals(listOf(60_000L, 30_000L), brl.operationalCosts.map { it.amount })
        val r = calc(brl, BusinessMonthData(month))
        assertEquals(2_400_000, r.notesBrl)
        assertEquals(144_000, r.operational[0].amount)
        assertTrue(r.operational.all { it.brlAmount == null })
        assertFalse(r.rateMissing)
    }

    @Test
    fun `de real para dolar os custos seguem em real e falta a cotacao`() {
        val usd = plan.withCurrency(BusinessCurrency.BRL).withCurrency(BusinessCurrency.USD)
        assertEquals(0, usd.plannedIncome)
        assertTrue((usd.operationalCosts + usd.electiveCosts).all { it.inBrl })
        assertTrue(calc(usd, BusinessMonthData(month)).rateMissing)
    }

    private fun books(vararg months: BusinessMonth, cash: Long = 10_000) = BusinessBooks(true, cash, months.toList())
    private fun simple(m: YearMonth, income: Long, out: Long, open: Boolean = false, currency: BusinessCurrency = BusinessCurrency.EUR) = BusinessMonth(
        BusinessPlan(currency, plannedIncome = 70_000, plannedRate = 60_000, titheEnabled = false),
        BusinessMonthData(
            m, listOf(BusinessIncomeEntry("i$m", "A", income, 60_000, m.atDay(1))), incomeComplete = true,
            withdrawals = if (out == 0L) emptyList() else listOf(BusinessWithdrawal("w$m", "L", out, out * 6, m.atDay(2))),
        ),
        open,
    )

    @Test
    fun `caixa acumula a sobra e linha do tempo junta passado e futuro`() {
        val b = books(simple(month.minusMonths(2), 100_000, 80_000), simple(month.minusMonths(1), 100_000, 110_000), simple(month, 100_000, 40_000, open = true))
        assertEquals(10_000, carriedCash(b, month.minusMonths(2)))
        assertEquals(20_000, carriedCash(b, month))
        val t = businessTimeline(b)
        assertEquals(14, t.size)
        assertEquals(listOf(TimelineKind.CLOSED, TimelineKind.CLOSED, TimelineKind.OPEN, TimelineKind.PLANNED), t.take(4).map { it.kind })
        assertEquals(listOf(30_000L, 20_000L, 80_000L, 150_000L), t.take(4).map { it.cash })
        assertEquals(month.plusMonths(11), t.last().month)
    }

    @Test
    fun `meses de outra moeda ficam fora do caixa e do grafico`() {
        val b = books(simple(month.minusMonths(1), 999_999, 0, currency = BusinessCurrency.USD), simple(month, 100_000, 0, open = true))
        assertNull(carriedCash(b, month.minusMonths(1)))
        assertEquals(10_000, carriedCash(b, month))
        assertEquals(TimelineKind.OPEN, businessTimeline(b).first().kind)
    }

    @Test
    fun `sugere a aliquota do imposto pago`() {
        fun suggestion(brl: Long, d: BusinessMonthData = data) =
            d.copy(payments = listOf(payment(TAX_ID, 31_000, brl))).let { suggestedTaxBasisPoints(plan, calc(d = it)) }
        assertEquals(630, suggestion(189_000))
        assertNull(suggestion(180_000))
        assertNull(suggestion(189_000, data.copy(incomeComplete = false)))
        assertNull(suggestedTaxBasisPoints(plan, calc()))
    }

    // ---- Cotação vigente ----

    /** Digitada ao meio do dia 10. */
    private val typedAt = 5_000L

    private fun conversion(date: LocalDate, wall: Long, rate: Long, key: String = "k", kind: RateSource = RateSource.WITHDRAWAL, counter: Int = 0) =
        RateConversion(date, Hlc(wall, counter, "dev"), key, rate, kind)

    private fun typed(vararg conversions: RateConversion, rate: Long = 61_000, at: Long = typedAt) =
        currentRate(rate, at, day.takeIf { at > 0 }, conversions.toList())

    @Test
    fun `sem digitada vale a transacao de data mais recente ou a inicial`() {
        assertEquals(CurrentRate(INITIAL_RATE, RateSource.INITIAL), currentRate(0, 0, null, emptyList()))
        // Sem cotação (0) não participa.
        assertEquals(CurrentRate(INITIAL_RATE, RateSource.INITIAL), currentRate(0, 0, null, listOf(conversion(day, 1, 0))))
        // Vale a data, não a ordem de gravação.
        val newer = conversion(day, 1, 62_000, kind = RateSource.PAYMENT)
        val late = conversion(day.minusDays(1), 9, 58_000)
        assertEquals(CurrentRate(62_000, RateSource.PAYMENT, day), currentRate(0, 0, null, listOf(late, newer)))
    }

    @Test
    fun `digitada sem data de digitacao perde para qualquer transacao`() {
        assertEquals(CurrentRate(61_000, RateSource.TYPED), typed(at = 0))
        val old = conversion(day.minusYears(1), 1, 58_000)
        assertEquals(CurrentRate(58_000, RateSource.WITHDRAWAL, old.date), typed(old, at = 0))
    }

    @Test
    fun `digitada vale ate a proxima transacao`() {
        val typedRate = CurrentRate(61_000, RateSource.TYPED)
        assertEquals(typedRate, typed())
        // Mesmo dia, gravada antes: a digitada vence.
        assertEquals(typedRate, typed(conversion(day, typedAt - 1, 62_000)))
        assertEquals(typedRate, typed(conversion(day, typedAt, 62_000)))
        // Mesmo dia, gravada depois: a transação vence.
        assertEquals(CurrentRate(62_000, RateSource.WITHDRAWAL, day), typed(conversion(day, typedAt + 1, 62_000)))
        // Atrasada: gravada depois, mas de data anterior à digitação.
        assertEquals(typedRate, typed(conversion(day.minusDays(1), typedAt + 1, 62_000)))
    }

    @Test
    fun `empate na data decide pelo hlc e depois pela chave`() {
        val a = conversion(day, 10, 62_000, key = "a")
        val b = conversion(day, 11, 63_000, key = "a")
        assertEquals(63_000, currentRate(0, 0, null, listOf(b, a)).rate)
        assertEquals(64_000, currentRate(0, 0, null, listOf(conversion(day, 10, 64_000, counter = 1), a)).rate)
        val c = conversion(day, 10, 65_000, key = "b")
        assertEquals(65_000, currentRate(0, 0, null, listOf(c, a)).rate)
        assertEquals(65_000, currentRate(0, 0, null, listOf(a, c)).rate)
    }

    @Test
    fun `cotacao fora do comum passa de 10 por cento`() {
        assertFalse(isUnusualRate(66_000, 60_000)) // 10% exato
        assertFalse(isUnusualRate(54_000, 60_000))
        assertTrue(isUnusualRate(66_001, 60_000))
        assertTrue(isUnusualRate(53_999, 60_000))
        assertTrue(isUnusualRate(612_000, 60_000))
        assertFalse(isUnusualRate(0, 60_000))
        assertFalse(isUnusualRate(60_000, 0))
    }

    @Test
    fun `trocar a moeda zera a cotacao e quando foi digitada`() {
        val typed = plan.copy(plannedRateSetAt = typedAt)
        listOf(typed.withCurrency(BusinessCurrency.BRL), typed.withCurrency(BusinessCurrency.USD)).forEach {
            assertEquals(0, it.plannedRate)
            assertEquals(0, it.plannedRateSetAt)
        }
        val fromBrl = typed.copy(currency = BusinessCurrency.BRL).withCurrency(BusinessCurrency.EUR)
        assertEquals(0, fromBrl.plannedRateSetAt)
        assertEquals(typed, typed.withCurrency(BusinessCurrency.EUR))
    }

    @Test
    fun `cotacao digitada e conversoes`() {
        assertEquals(60_500, parseRate("6,05"))
        assertEquals(61_250, parseRate("6.125")) // ponto é decimal, não milhar
        assertEquals(12_345_678, parseRate("1.234,5678"))
        listOf("", "abc", "0", "-5", "1e9").forEach { assertEquals(0, parseRate(it)) }
        assertEquals(3_667, brlToAccount(22_000, 60_000))
        assertEquals(0, brlToAccount(22_000, 0))
        assertEquals(22_002, accountToBrl(3_667, 60_000))
        assertEquals(60_000, effectiveRate(60_000, 10_000))
        assertNull(effectiveRate(60_000, 0))
    }
}
