package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.db.AllocationMarkEntity
import com.softwaremchaves.entraesai.data.db.BankFixedCostEntity
import com.softwaremchaves.entraesai.data.db.BillPaymentEntity
import com.softwaremchaves.entraesai.data.db.BillSkipEntity
import com.softwaremchaves.entraesai.data.db.BusinessPlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.BusinessCostEntity
import com.softwaremchaves.entraesai.data.db.BusinessClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.BusinessIncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.BusinessWithdrawalEntity
import com.softwaremchaves.entraesai.data.db.BusinessPaymentEntity
import com.softwaremchaves.entraesai.data.db.BusinessMonthStatusEntity
import com.softwaremchaves.entraesai.data.db.BusinessSkipEntity
import com.softwaremchaves.entraesai.data.db.CardFixedCostEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.ExpenseEntity
import com.softwaremchaves.entraesai.data.db.IncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.InstallmentEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.PlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.VariableCategoryEntity
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncCodecTest {
    private val hlc = Hlc(1_765_300_000_000, 3, "dev-a")
    private val base = Hlc(1_765_200_000_000, 0, "dev-b")
    private val live = SyncMeta(hlc, base, deleted = false, dirty = true)
    // O que volta de um registro recebido: mesmas marcas, mas já não está suja.
    private val received = live.copy(dirty = false)
    private val oct = YearMonth.of(2026, 10)
    private val day = LocalDate.of(2026, 10, 5)

    private fun rows(sync: SyncMeta): List<Pair<SyncedRow<*>, SyncRecord>> {
        val list = listOf<SyncedRow<*>>(
            PlanSettingsEntity("current", "Salário", 900_000, 200, 100_000, 40_000, 40_000, 2, sync),
            BankFixedCostEntity("current", "b1", "Aluguel", 220_000, 9, 0, sync),
            BankFixedCostEntity("2026-10", "b2", "Água", 12_000, null, 1, sync),
            CardFixedCostEntity("current", "c1", "Curso", 25_000, 0, sync),
            VariableCategoryEntity("2026-10", "v1", "Alimentação", 50_000, 0, sync),
            InstallmentEntity("current", "p1", "Notebook", 45_000, oct, 2, 0, sync),
            InstallmentEntity("2026-10", "p3", "Inglês", 15_000, oct, null, 2, sync),
            ClosedMonthEntity(oct, 1_700_000_000_000, sync),
            IncomeEntryEntity("e1", "Salário", 900_000, day, sync),
            ExpenseEntity("l1", "Mercado \"Bom\" – ç", 25_000, day, "v1", PaymentMethod.CARD, sync),
            BillPaymentEntity(oct, "b1", 13_500, day, sync),
            BillSkipEntity(oct, "b2", sync),
            AllocationMarkEntity(oct, AllocationKind.OFFERING, sync),
            MonthStatusEntity(oct, true, sync),
            BusinessPlanSettingsEntity("current", 70_000, BusinessCurrency.USD, 500_000, 60_500, 400, 200_000, 1_100, true, 1_765_100_000_000, sync),
            BusinessCostEntity("current", "k1", "Internet", 12_100, true, 5, false, 0, sync),
            BusinessCostEntity("2026-10", "k2", "Curso", 3_000, false, null, true, 1, sync),
            BusinessClosedMonthEntity(oct, 1_700_000_000_000, sync),
            BusinessIncomeEntryEntity("bi", "Contrato", 500_000, 60_500, day, sync),
            BusinessWithdrawalEntity("bw", "Lucros", 100_000, 605_000, day, sync),
            BusinessPaymentEntity(oct, "tax", 5_000, 30_250, day, sync),
            BusinessPaymentEntity(oct, "k2", 3_000, null, day, sync),
            BusinessSkipEntity(oct, "k3", sync),
            BusinessMonthStatusEntity(oct, true, sync),
            ProposalEntity("proposal/plan/current/bank/b1/dev-b", "plan/current/bank/b1", "dev-b", "Celular da Ana", base, false, "{\"x\":1}", ProposalStatus.PENDING, sync),
            ConflictNoticeEntity("conflict/expense/l1/${base.encode()}", "expense/l1", RecordKind.DATA, hlc, false, "{\"a\":1}", base, true, null, false, sync),
        )
        return list.map { it to RowAccess.recordOf(it) }
    }

    @Test
    fun `ida e volta de cada tipo preserva a linha`() {
        for ((row, record) in rows(live)) {
            assertEquals(hlc, record.hlc)
            assertEquals(base, record.baseHlc)
            assertFalse(record.deleted)
            assertNotNull(record.payload)
            val back = SyncCodec.toEntity(record, null, nowMillis = 1_700_000_000_000)
            assertEquals<Any?>(row.withSync(received), back, "tipo ${row::class.simpleName}")
        }
    }

    @Test
    fun `conteudo igual gera exatamente o mesmo payload`() {
        val a = rows(live)
        val b = rows(SyncMeta(Hlc(9, 9, "outro"), null, deleted = false, dirty = false))
        for (i in a.indices) {
            assertEquals(a[i].second.payload, b[i].second.payload, "tipo ${a[i].first::class.simpleName}")
            assertTrue(a[i].second.sameContentAs(b[i].second))
            assertEquals(a[i].second.key, b[i].second.key)
        }
    }

    @Test
    fun `o payload e json canonico so com conteudo`() {
        val expense = ExpenseEntity("l1", "Mercado", 25_000, day, "v1", PaymentMethod.CARD, live)
        assertEquals(
            """{"name":"Mercado","amount":25000,"date":"2026-10-05","categoryId":"v1","method":"CARD"}""",
            SyncCodec.record(expense).payload,
        )
        // Sem conteúdo além de existir; closedAt local não vai.
        assertEquals("{}", SyncCodec.record(BillSkipEntity(oct, "b2", live)).payload)
        assertEquals("{}", SyncCodec.record(ClosedMonthEntity(oct, 123, live)).payload)
        assertEquals(
            SyncCodec.record(ClosedMonthEntity(oct, 1, live)).payload,
            SyncCodec.record(ClosedMonthEntity(oct, 2, live)).payload,
        )
        // Valores nulos aparecem explícitos (encodeDefaults), para a string não depender de como foi montada.
        assertEquals(
            """{"name":"Água","amount":12000,"day":null,"position":1}""",
            SyncCodec.record(BankFixedCostEntity("2026-10", "b2", "Água", 12_000, null, 1, live)).payload,
        )
    }

    @Test
    fun `cotacao sem data de digitacao gera o mesmo payload da versao anterior`() {
        val old = BusinessPlanSettingsEntity("current", 70_000, BusinessCurrency.USD, 500_000, 60_500, 400, 200_000, 1_100, true, 0, live)
        val payload = """{"openingCash":70000,"currency":"USD","plannedIncome":500000,"plannedRate":60500,""" +
            """"taxBasisPointsOfNotes":400,"grossProLabore":200000,"inssBasisPointsOfProLabore":1100,"titheEnabled":true}"""
        assertEquals(payload, SyncCodec.record(old).payload)
        assertEquals(old.copy(sync = received), SyncCodec.toEntity(SyncCodec.record(old), null, nowMillis = 0))

        val typed = old.copy(plannedRateSetAt = 1_765_100_000_000)
        assertEquals(payload.dropLast(1) + ""","plannedRateSetAt":1765100000000}""", SyncCodec.record(typed).payload)
        assertEquals(typed.copy(sync = received), SyncCodec.toEntity(SyncCodec.record(typed), null, nowMillis = 0))
    }

    @Test
    fun `conteudo diferente gera payload diferente`() {
        val a = ExpenseEntity("l1", "Mercado", 25_000, day, "v1", PaymentMethod.CARD, live)
        assertNotEquals(SyncCodec.record(a).payload, SyncCodec.record(a.copy(amount = 25_001)).payload)
        val b = BankFixedCostEntity("current", "b1", "Aluguel", 1, 9, 0, live)
        assertNotEquals(SyncCodec.record(b).payload, SyncCodec.record(b.copy(position = 1)).payload)
    }

    @Test
    fun `lapide nao tem payload e mantem o conteudo local`() {
        val tomb = live.copy(deleted = true)
        for ((_, record) in rows(tomb)) {
            assertTrue(record.deleted)
            assertNull(record.payload)
        }
        val local = ExpenseEntity("l1", "Mercado", 25_000, day, "v1", PaymentMethod.CARD, live)
        val record = SyncCodec.record(local.copy(sync = tomb))
        val back = SyncCodec.toEntity(record, local, 0) as ExpenseEntity
        assertEquals(local.copy(sync = tomb.copy(dirty = false)), back)
        // Sem linha local, a lápide vira uma linha marcador que nunca aparece (deleted = true).
        val orphan = SyncCodec.toEntity(record, null, 0) as ExpenseEntity
        assertTrue(orphan.sync.deleted)
        assertEquals("l1", orphan.id)
    }

    @Test
    fun `chave desconhecida ou malformada e ignorada`() {
        for (key in listOf("futuro/abc", "plan/current/coisa/x", "plan/2026-13/closed", "month_status/xx", "allocation_mark/2026-10/NADA", "plan/ontem/bank/x", "expense/",
            "business/", "business/plan/current/bank/x", "business/plan/2026-13/closed", "business/plan/ontem/cost/x", "business/income/", "business/payment/2026-10", "business/skip/2026-10", "business/skip/2026-10/")) {
            assertNull(SyncCodec.parseKey(key), key)
            val record = SyncRecord.created(key, RecordKind.DATA, hlc, "{}")
            assertNull(SyncCodec.toEntity(record, null, 0), key)
            assertFalse(SyncCodec.isApplicable(record), key)
        }
    }

    @Test
    fun `payload ilegivel nao e aplicavel`() {
        assertFalse(SyncCodec.isApplicable(SyncRecord.created("expense/l1", RecordKind.DATA, hlc, "nao e json")))
        assertFalse(SyncCodec.isApplicable(SyncRecord.created("income/e1", RecordKind.DATA, hlc, """{"name":"a","amount":1,"date":"ontem"}""")))
        assertTrue(SyncCodec.isApplicable(SyncRecord.created("month_status/2026-10", RecordKind.DATA, hlc, """{"incomeComplete":true}""")))
    }

    @Test
    fun `payload com campo a mais de uma versao futura ainda le`() {
        val record = SyncRecord.created("month_status/2026-10", RecordKind.DATA, hlc, """{"incomeComplete":true,"novo":1}""")
        assertEquals<Any?>(MonthStatusEntity(oct, true, SyncMeta(hlc)), SyncCodec.toEntity(record, null, 0))
    }

    @Test
    fun `chaves seguem a tabela da especificacao`() {
        val keys = rows(live).map { it.second.key }
        assertEquals(
            listOf(
                "plan/current/settings", "plan/current/bank/b1", "plan/2026-10/bank/b2", "plan/current/card/c1",
                "plan/2026-10/category/v1", "installment/current/p1", "installment/2026-10/p3", "plan/2026-10/closed",
                "income/e1", "expense/l1", "bill_payment/2026-10/b1", "bill_skip/2026-10/b2",
                "allocation_mark/2026-10/OFFERING", "month_status/2026-10",
                "business/plan/current/settings", "business/plan/current/cost/k1", "business/plan/2026-10/cost/k2", "business/plan/2026-10/closed",
                "business/income/bi", "business/withdrawal/bw", "business/payment/2026-10/tax", "business/payment/2026-10/k2",
                "business/skip/2026-10/k3", "business/month_status/2026-10",
                "proposal/plan/current/bank/b1/dev-b", "conflict/expense/l1/${base.encode()}",
            ),
            keys,
        )
        assertEquals(RecordKind.PLAN, rows(live)[0].second.kind)
        assertEquals(RecordKind.INSTALLMENT, rows(live)[5].second.kind)
        assertEquals(RecordKind.DATA, rows(live)[9].second.kind)
        // O plano da PJ passa por proposta como o do PF; o resto dela é dado comum.
        for ((_, record) in rows(live).filter { it.second.key.startsWith("business/") }) {
            assertEquals(if (record.key.startsWith("business/plan/")) RecordKind.PLAN else RecordKind.DATA, record.kind, record.key)
        }
        assertEquals(RecordKind.PROPOSAL, rows(live).first { it.second.key.startsWith("proposal/") }.second.kind)
        // Toda chave gerada volta a ser interpretada.
        keys.forEach { assertNotNull(SyncCodec.parseKey(it), it) }
    }
}
