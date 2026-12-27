package com.softwaremchaves.entraesai.data.db

import com.softwaremchaves.entraesai.data.backup.BusinessPlanDto
import com.softwaremchaves.entraesai.data.backup.backupJson
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.sql.Connection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Migração 6 -> 7: a PJ, antes só local, ganha os metadados do sync sem perder nada. Dados fictícios. */
class MigrationV6ToV7Test : MigrationJvmTest() {
    private val now = 1_800_000_000_000
    private val oldHlc = Hlc(now - 5, 3, "dev-1").encode()
    private val migHlc = Hlc(now, 0, "dev-1").encode()
    private val min = Hlc.MIN.encode()

    private val closedPlan = BusinessPlan(
        plannedIncome = 400_000, plannedRate = 59_000, taxBasisPointsOfNotes = 600, grossProLabore = 200_000, titheEnabled = false,
        operationalCosts = listOf(BusinessCost("c1", "Contador", 60_000, inBrl = true, day = 10)),
        electiveCosts = listOf(BusinessCost("c2", "Curso", 20_000, inBrl = false)),
    )

    private fun v6(role: String? = "OWNER", configured: Boolean = true): Connection {
        val c = newConnection()
        createSchema(c, 6)
        val sql = JdbcSql(c)
        sql.exec("INSERT INTO sync_state VALUES (1, 'dev-1', ?)", oldHlc)
        if (role != null) sql.exec("INSERT INTO sync_account VALUES (1, 'https://example.invalid', 'b', 'd', 'Celular', ?, 't', 'k', 321, 9, NULL)", role)
        sql.exec("INSERT INTO expense VALUES ('x1', 'Mercado', 25000, '2026-12-20', 'v1', 'CARD', ?, NULL, 0, 0)", oldHlc)
        if (!configured) {
            val d = BusinessPlan()
            sql.exec(
                "INSERT INTO business_settings VALUES (1, 1, '2026-12', 0, ?, ?, ?, ?, ?, ?, ?)", d.currency.name, d.plannedIncome, d.plannedRate,
                d.taxBasisPointsOfNotes, d.grossProLabore, d.inssBasisPointsOfProLabore, if (d.titheEnabled) 1 else 0,
            )
            return c
        }
        sql.exec("INSERT INTO business_settings VALUES (1, 1, '2026-12', 70000, 'USD', 500000, 60500, 600, 200000, 1100, 1)")
        sql.exec("INSERT INTO business_cost VALUES ('c1', 'Contador', 65000, 1, 10, 0, 0)")
        sql.exec("INSERT INTO business_cost VALUES ('c3', 'Livros', 5000, 0, NULL, 1, 0)")
        sql.exec("INSERT INTO business_income_entry VALUES ('e1', 'Contrato', 500000, 60500, '2026-12-05')")
        sql.exec("INSERT INTO business_withdrawal VALUES ('w1', 'Lucros', 100000, 605000, '2026-12-06')")
        sql.exec("INSERT INTO business_payment VALUES ('2026-12', 'c1', 10800, 65000, '2026-12-10')")
        sql.exec("INSERT INTO business_payment VALUES ('2026-11', 'c2', 19000, NULL, '2026-11-10')")
        sql.exec("INSERT INTO business_skip VALUES ('2026-12', 'c3')")
        sql.exec("INSERT INTO business_month_status VALUES ('2026-11', 1)")
        sql.exec("INSERT INTO business_closed_month VALUES ('2026-11', ?, 1790000000000)", backupJson.encodeToString(BusinessPlanDto.serializer(), closedPlan.toDto()))
        return c
    }

    private fun migrated(role: String? = "OWNER", configured: Boolean = true) =
        v6(role, configured).also { migrateV6toV7(JdbcSql(it), "novo", now) }

    private val planTables = listOf("business_plan_settings", "business_cost", "business_closed_month")
    private val dataTables = listOf("business_income_entry", "business_withdrawal", "business_payment", "business_skip", "business_month_status")

    @Test
    fun `nada se perde e o plano fechado vira linhas do mes`() {
        val c = migrated()
        assertEquals(listOf(listOf(1L, 1L, "2026-12")), c.rows("SELECT * FROM business_state"))
        assertEquals(
            listOf(
                listOf("2026-11", 0L, "EUR", 400_000L, 59_000L, 600L, 200_000L, closedPlan.inssBasisPointsOfProLabore.toLong(), 0L),
                listOf("current", 70_000L, "USD", 500_000L, 60_500L, 600L, 200_000L, 1_100L, 1L),
            ),
            c.rows(
                "SELECT scope, openingCash, currency, plannedIncome, plannedRate, taxBasisPointsOfNotes, grossProLabore, " +
                    "inssBasisPointsOfProLabore, titheEnabled FROM business_plan_settings ORDER BY scope",
            ),
        )
        assertEquals(
            listOf(
                listOf("2026-11", "c1", "Contador", 60_000L, 1L, 10L, 0L, 0L), listOf("2026-11", "c2", "Curso", 20_000L, 0L, null, 1L, 0L),
                listOf("current", "c1", "Contador", 65_000L, 1L, 10L, 0L, 0L), listOf("current", "c3", "Livros", 5_000L, 0L, null, 1L, 0L),
            ),
            c.rows("SELECT scope, id, name, amount, inBrl, day, elective, position FROM business_cost ORDER BY scope, id"),
        )
        assertEquals(listOf(listOf("e1", "Contrato", 500_000L, 60_500L, "2026-12-05")), c.rows("SELECT id, name, amount, noteRate, date FROM business_income_entry"))
        assertEquals(listOf(listOf("w1", "Lucros", 100_000L, 605_000L, "2026-12-06")), c.rows("SELECT id, name, amount, brlAmount, date FROM business_withdrawal"))
        assertEquals(
            listOf(listOf("2026-11", "c2", 19_000L, null, "2026-11-10"), listOf("2026-12", "c1", 10_800L, 65_000L, "2026-12-10")),
            c.rows("SELECT month, costId, amount, brlAmount, date FROM business_payment ORDER BY month"),
        )
        assertEquals(listOf(listOf("2026-12", "c3")), c.rows("SELECT month, costId FROM business_skip"))
        assertEquals(listOf(listOf("2026-11", 1L)), c.rows("SELECT month, incomeComplete FROM business_month_status"))
        assertEquals(listOf(listOf("2026-11", 1_790_000_000_000L)), c.rows("SELECT month, closedAtEpochMillis FROM business_closed_month"))
        // O PF não muda.
        assertEquals(listOf(listOf("x1", 25_000L, oldHlc, 0L)), c.rows("SELECT id, amount, hlc, dirty FROM expense"))
    }

    @Test
    fun `dono envia tudo com hlc novo e baixa tudo de novo`() {
        val c = migrated()
        for (table in planTables + dataTables) {
            assertEquals(listOf(listOf(migHlc, null, 0L, 1L)), c.rows("SELECT DISTINCT hlc, baseHlc, deleted, dirty FROM $table"), table)
        }
        assertEquals(listOf(listOf("dev-1", migHlc)), c.rows("SELECT deviceId, lastHlc FROM sync_state"))
        assertEquals(listOf(listOf(0L, "b", "OWNER")), c.rows("SELECT lastSeq, budgetId, role FROM sync_account"))
    }

    @Test
    fun `no membro o plano cede ao do dono e so os lancamentos sobem`() {
        val c = migrated(role = "MEMBER")
        for (table in planTables) assertEquals(listOf(listOf(min, 0L)), c.rows("SELECT DISTINCT hlc, dirty FROM $table"), table)
        for (table in dataTables) assertEquals(listOf(listOf(migHlc, 1L)), c.rows("SELECT DISTINCT hlc, dirty FROM $table"), table)
    }

    @Test
    fun `relogio do aparelho nao anda para tras`() {
        val c = v6()
        val ahead = Hlc(now + 1_000, 7, "dev-1")
        JdbcSql(c).exec("UPDATE sync_state SET lastHlc = ?", ahead.encode())
        migrateV6toV7(JdbcSql(c), "novo", now)
        assertEquals(listOf(listOf(Hlc(now + 1_000, 8, "dev-1").encode())), c.rows("SELECT lastHlc FROM sync_state"))
        assertEquals(listOf(listOf(Hlc(now + 1_000, 8, "dev-1").encode())), c.rows("SELECT DISTINCT hlc FROM business_income_entry"))
    }

    @Test
    fun `pj ligada sem configurar nao vira edicao do plano`() {
        val c = migrated(configured = false)
        assertEquals(1, c.count("business_state"))
        assertEquals(0, c.count("business_plan_settings"))
    }

    @Test
    fun `banco vazio, sem estado de sync, tambem migra`() {
        val c = newConnection()
        createSchema(c, 6)
        migrateV6toV7(JdbcSql(c), "novo", now)
        assertEquals(0, c.count("business_state"))
        assertEquals(listOf(listOf("novo")), c.rows("SELECT deviceId FROM sync_state"))
        assertSchema(7, c)
    }

    @Test
    fun `esquema migrado e identico ao exportado pelo Room`() = assertSchema(7, migrated())

    @Test
    fun `snapshot ilegivel cancela a migracao`() {
        val c = v6()
        JdbcSql(c).exec("UPDATE business_closed_month SET planJson = 'isto nao e json'")
        val e = runCatching { migrateV6toV7(JdbcSql(c), "novo", now) }.exceptionOrNull()
        assertTrue(e is IllegalStateException && "2026-11" in e.message.orEmpty())
    }
}
