package com.softwaremchaves.entraesai.data.backup

import com.softwaremchaves.entraesai.data.Seed
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.AllocationMark
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.BillSkip
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessSkip
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.TAX_ID
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackupFormatTest {

    private val file = BackupFile(
        schemaVersion = BACKUP_SCHEMA_VERSION,
        exportedAt = "2026-10-31T15:00:00Z",
        openMonth = "2026-10",
        plan = Seed.plan.toDto(),
        incomeEntries = Seed.incomeEntries.map { it.toDto() },
        expenses = Seed.expenses.map { it.toDto() },
        billPayments = listOf(BillPayment(Seed.month, Seed.plan.bankFixedCosts[1].id, 13_500, LocalDate.of(2026, 10, 10)).toDto()),
        billSkips = listOf(BillSkip(Seed.month, Seed.plan.bankFixedCosts[2].id).toDto()),
        allocationMarks = listOf(AllocationMark(Seed.month, AllocationKind.OFFERING).toDto()),
        monthStatuses = listOf(MonthStatusDto("2026-10", true)),
        closedMonths = listOf(ClosedMonthDto("2026-09", Seed.plan.toDto(), "2026-10-01T03:00:00Z")),
    )

    @Test
    fun `ida e volta preserva tudo`() {
        val text = encodeBackup(file)
        assertEquals(file, decodeBackup(text))
        assertTrue("\"schemaVersion\": 6" in text)
        assertTrue("\"amount\": 900000" in text) // centavos inteiros, nunca decimal
    }

    @Test
    fun `plano ida e volta pelo dominio`() {
        assertEquals(Seed.plan, decodePlan(encodePlan(Seed.plan)))
        val endless = Seed.plan.installments.single { it.totalCount == null }
        assertEquals(endless, decodePlan(encodePlan(Seed.plan)).installments.single { it.id == endless.id })
    }

    @Test
    fun `dia de fechamento vai e volta`() {
        val withDay = file.copy(plan = Seed.plan.copy(closingDay = 2).toDto())
        assertEquals(2, decodeBackup(encodeBackup(withDay)).plan.toDomain().closingDay)
    }

    @Test
    fun `backup v1 sem dia de fechamento continua sendo aceito`() {
        val v1 = encodeBackup(file.copy(schemaVersion = 1)).replace("\"closingDay\": null,", "")
        assertTrue("closingDay" !in v1)
        val decoded = decodeBackup(v1)
        assertEquals(1, decoded.schemaVersion)
        assertEquals(null, decoded.plan.toDomain().closingDay)
    }

    @Test
    fun `dia de fechamento invalido e recusado`() {
        val bad = file.copy(plan = file.plan.copy(closingDay = 31))
        assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(bad)) }
    }

    @Test
    fun `campos desconhecidos sao ignorados`() {
        val text = encodeBackup(file).replaceFirst("{", "{\n  \"campoFuturo\": 42,")
        assertEquals(file, decodeBackup(text))
    }

    @Test
    fun `versao mais nova e recusada`() {
        val e = assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(file.copy(schemaVersion = BACKUP_SCHEMA_VERSION + 1))) }
        assertTrue("mais nova" in e.message!!)
    }

    @Test
    fun `arquivo que nao e backup e recusado`() {
        assertFailsWith<BackupFormatException> { decodeBackup("{\"foo\": 1}") }
        assertFailsWith<BackupFormatException> { decodeBackup("não é json") }
    }

    @Test
    fun `dado invalido e recusado antes de importar`() {
        val badDate = file.copy(expenses = listOf(file.expenses[0].copy(date = "31/10/2026")))
        assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(badDate)) }
        val badMethod = file.copy(expenses = listOf(file.expenses[0].copy(method = "PIX")))
        assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(badMethod)) }
        val badMonth = file.copy(closedMonths = listOf(file.closedMonths[0].copy(month = "2026-13")))
        assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(badMonth)) }
    }

    private val businessPlan = BusinessPlan(
        currency = BusinessCurrency.EUR,
        plannedIncome = 500_000,
        plannedRate = 60_000,
        taxBasisPointsOfNotes = 500,
        grossProLabore = 200_000,
        operationalCosts = listOf(BusinessCost("c1", "Internet", 10_000, inBrl = true, day = 5)),
        electiveCosts = listOf(BusinessCost("c2", "Curso", 2_000, inBrl = false)),
    )

    private val business = BusinessBackupDto(
        enabled = true,
        openMonth = "2026-10",
        openingCash = 100_000,
        plan = businessPlan.toDto(),
        incomeEntries = listOf(BusinessIncomeEntry("e1", "Contrato", 500_000, 60_000, LocalDate.of(2026, 10, 5)).toDto()),
        withdrawals = listOf(BusinessWithdrawal("w1", "Lucros", 100_000, 600_000, LocalDate.of(2026, 10, 10)).toDto()),
        payments = listOf(BusinessPayment(YearMonth.of(2026, 10), TAX_ID, 5_000, 30_000, LocalDate.of(2026, 11, 20)).toDto()),
        skips = listOf(BusinessSkip(YearMonth.of(2026, 10), "c2").toDto()),
        monthStatuses = listOf(MonthStatusDto("2026-10", true)),
        closedMonths = listOf(BusinessClosedMonthDto("2026-09", businessPlan.toDto(), "2026-10-01T03:00:00Z")),
    )

    @Test
    fun `pj vai e volta`() {
        val withBusiness = file.copy(business = business)
        assertEquals(withBusiness, decodeBackup(encodeBackup(withBusiness)))
        assertEquals(businessPlan, businessPlan.toDto().toDomain())
    }

    @Test
    fun `backup v3 sem pj continua sendo aceito`() {
        val v3 = encodeBackup(file.copy(schemaVersion = 3)).replace(Regex(""",\s*"business": null"""), "")
        assertTrue("business" !in v3)
        val decoded = decodeBackup(v3)
        assertEquals(3, decoded.schemaVersion)
        assertEquals(null, decoded.business)
    }

    @Test
    fun `backup v4 com pj sem dispensas continua sendo aceito`() {
        val v4 = encodeBackup(file.copy(schemaVersion = 4, business = business.copy(skips = emptyList()))).replace(Regex(""""skips": \[\s*],\s*"""), "")
        assertTrue("\"skips\"" !in v4)
        assertEquals(emptyList(), decodeBackup(v4).business!!.skips)
    }

    @Test
    fun `backup v6 leva quando a cotacao foi digitada`() {
        val typed = business.copy(plan = businessPlan.copy(plannedRateSetAt = 1_765_100_000_000).toDto())
        val decoded = decodeBackup(encodeBackup(file.copy(business = typed)))
        assertEquals(1_765_100_000_000, decoded.business!!.plan.toDomain().plannedRateSetAt)
    }

    @Test
    fun `backup v5 sem data da cotacao continua sendo aceito`() {
        val v5 = encodeBackup(file.copy(schemaVersion = 5, business = business))
            .replace(Regex(""",\s*"plannedRateSetAt": 0"""), "")
        assertTrue("plannedRateSetAt" !in v5)
        val decoded = decodeBackup(v5)
        assertEquals(5, decoded.schemaVersion)
        assertEquals(business, decoded.business)
    }

    @Test
    fun `dado invalido da pj e recusado`() {
        fun assertRefused(bad: BusinessBackupDto) {
            assertFailsWith<BackupFormatException> { decodeBackup(encodeBackup(file.copy(business = bad))) }
        }
        assertRefused(business.copy(plan = business.plan.copy(currency = "XYZ")))
        assertRefused(business.copy(withdrawals = listOf(business.withdrawals[0].copy(date = "10/10/2026"))))
        assertRefused(business.copy(skips = listOf(BusinessSkipDto("2026-13", "c2"))))
        assertRefused(business.copy(payments = listOf(business.payments[0].copy(month = "2026-13"))))
    }

    @Test
    fun `seed tem ids deterministicos`() {
        assertEquals("2026-10", Seed.month.toString())
        assertEquals(YearMonth.of(2026, 10), Seed.plan.installments[0].firstMonth)
        // Mesmo UUID em toda instalação: restaurar backup não duplica o seed.
        assertEquals(java.util.UUID.nameUUIDFromBytes("entraesai-seed:f1".toByteArray()).toString(), Seed.plan.bankFixedCosts[0].id)
    }

    @Test
    fun `backup v2 sem contas dispensadas continua sendo aceito`() {
        val v2 = encodeBackup(file.copy(schemaVersion = 2, billSkips = emptyList())).replace(Regex(""""billSkips": \[\s*],?\s*"""), "")
        assertTrue("billSkips" !in v2)
        val decoded = decodeBackup(v2)
        assertEquals(2, decoded.schemaVersion)
        assertEquals(emptyList(), decoded.billSkips)
    }

    @Test
    fun `conta dispensada vai e volta`() {
        val decoded = decodeBackup(encodeBackup(file)).billSkips.map { it.toDomain() }
        assertEquals(listOf(BillSkip(Seed.month, Seed.plan.bankFixedCosts[2].id)), decoded)
    }
}
