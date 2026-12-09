package com.softwaremchaves.entraesai.data.db

import com.softwaremchaves.entraesai.data.Seed
import com.softwaremchaves.entraesai.data.backup.encodePlan
import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.CardFixedCost
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.VariableCategory
import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Roda a migração 3 -> 4 de verdade (o mesmo SQL do app) num SQLite em memória via JDBC, sobre um banco v3
 * montado com o esquema exportado em app/schemas/3.json. Não substitui o MigrationTest de aparelho
 * (que valida pelo Room), mas confere dados e esquema sem precisar de celular.
 */
class MigrationV3ToV4Test {
    private val schemaDir = File("schemas/com.softwaremchaves.entraesai.data.db.AppDatabase")
    private val connections = mutableListOf<Connection>()

    @AfterTest fun close() = connections.forEach { it.close() }

    private fun newConnection() = DriverManager.getConnection("jdbc:sqlite::memory:").also { connections += it }

    private fun database(version: Int): JsonObject =
        Json.parseToJsonElement(File(schemaDir, "$version.json").readText()).jsonObject["database"]!!.jsonObject

    /** Cria o esquema exportado de [version] (tabelas e índices). */
    private fun createSchema(c: Connection, version: Int) {
        for (entity in database(version)["entities"]!!.jsonArray.map { it.jsonObject }) {
            val table = entity["tableName"]!!.jsonPrimitive.content
            c.createStatement().use { it.execute(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            for (index in (entity["indices"] as? JsonArray).orEmpty().map { it.jsonObject }) {
                c.createStatement().use { it.execute(index["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            }
        }
    }

    private class JdbcSql(val c: Connection) : MigrationSql {
        override fun exec(sql: String, vararg args: Any?) {
            c.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                st.execute()
            }
        }

        override fun query(sql: String, vararg args: Any?): List<List<Any?>> =
            c.prepareStatement(sql).use { st ->
                args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
                st.executeQuery().use { rs ->
                    buildList {
                        while (rs.next()) add(List(rs.metaData.columnCount) { i -> rs.getObject(i + 1).let { if (it is Number) it.toLong() else it } })
                    }
                }
            }
    }

    private fun Connection.rows(sql: String): List<List<Any?>> = JdbcSql(this).query(sql)
    private fun Connection.count(table: String) = (rows("SELECT COUNT(*) FROM $table")[0][0] as Long).toInt()

    // Plano do usuário na v3: "Variáveis" (v4) com previsto > 0 e "Genérico" (v5) no fim.
    private val v1 = "id-v1"
    private val v3 = "id-v3"
    private fun oldPlan(savings: Long) = Plan(
        plannedIncomeName = "Salário", plannedIncome = 900_000, savings = savings, leisure = 40_000, cashReserve = 40_000, closingDay = 2,
        bankFixedCosts = listOf(BankFixedCost("b1", "Aluguel", 220_000), BankFixedCost("b2", "Água", 12_000, day = 9)),
        cardFixedCosts = listOf(CardFixedCost("c1", "Curso", 25_000)),
        installments = listOf(Installment("p1", "Notebook", 45_000, YearMonth.of(2026, 10), 2), Installment("p3", "Inglês", 15_000, YearMonth.of(2026, 10), null)),
        variableCategories = listOf(
            VariableCategory("v1", "Alimentação básica", 50_000),
            VariableCategory("v3", "Combustível", 20_000),
            VariableCategory(Seed.categoryRevision.removedId, "Variáveis", 30_000),
            VariableCategory(Seed.categoryRevision.targetId, "Genérico", 10_000),
        ),
    )

    private fun v3Database(): Connection {
        val c = newConnection()
        createSchema(c, 3)
        val sql = JdbcSql(c)
        sql.exec("INSERT INTO plan_settings VALUES (1, 'Salário', 900000, 200, 100000, 40000, 40000, 2)")
        sql.exec("INSERT INTO bank_fixed_cost VALUES ('b1', 'Aluguel', 220000, NULL, 0)")
        sql.exec("INSERT INTO bank_fixed_cost VALUES ('b2', 'Água', 12000, 9, 1)")
        sql.exec("INSERT INTO card_fixed_cost VALUES ('c1', 'Curso', 25000, 0)")
        sql.exec("INSERT INTO installment VALUES ('p1', 'Notebook', 45000, '2026-10', 2, 0)")
        sql.exec("INSERT INTO installment VALUES ('p3', 'Inglês', 15000, '2026-10', NULL, 1)")
        oldPlan(100_000).variableCategories.forEachIndexed { i, v ->
            sql.exec("INSERT INTO variable_category VALUES (?, ?, ?, ?)", v.id, v.name, v.planned, i)
        }
        sql.exec("INSERT INTO income_entry VALUES ('e1', 'Salário', 900000, '2026-10-05')")
        sql.exec("INSERT INTO expense VALUES ('x1', 'Mercado', 25000, '2026-10-20', 'v1', 'CARD')")
        sql.exec("INSERT INTO expense VALUES ('x2', 'Diversos', 7000, '2026-10-21', ?, 'CASH')", Seed.categoryRevision.removedId)
        sql.exec("INSERT INTO bill_payment VALUES ('2026-10', 'b2', 13500, '2026-10-10')")
        sql.exec("INSERT INTO bill_skip VALUES ('2026-10', 'b1')")
        sql.exec("INSERT INTO allocation_mark VALUES ('2026-10', 'OFFERING')")
        sql.exec("INSERT INTO month_status VALUES ('2026-10', 1)")
        sql.exec("INSERT INTO closed_month VALUES ('2026-08', ?, 1780000000000)", encodePlan(oldPlan(90_000)))
        sql.exec("INSERT INTO closed_month VALUES ('2026-09', ?, 1790000000000)", encodePlan(oldPlan(95_000)))
        sql.exec("INSERT INTO app_state VALUES (1, '2026-10')")
        return c
    }

    private val now = 1_800_000_000_000
    private val migHlc = Hlc(now, 0, "dev-1").encode()

    @Test
    fun `migra sem perder nada e deixa tudo sujo com o hlc da migracao`() {
        val c = v3Database()
        migrateV3toV4(JdbcSql(c), "dev-1", now)

        // Contagens: nada some. 4 categorias -> 4 (Variáveis sai, Reembolsáveis entra); plano de 2 meses fechados copiado.
        assertEquals(1 + 2, c.count("plan_settings"))
        assertEquals(2 * 3, c.count("bank_fixed_cost"))
        assertEquals(1 * 3, c.count("card_fixed_cost"))
        assertEquals(2 * 3, c.count("installment"))
        assertEquals(4 * 3, c.count("variable_category"))
        assertEquals(1, c.count("income_entry"))
        assertEquals(2, c.count("expense"))
        assertEquals(1, c.count("bill_payment"))
        assertEquals(1, c.count("bill_skip"))
        assertEquals(1, c.count("allocation_mark"))
        assertEquals(1, c.count("month_status"))
        assertEquals(2, c.count("closed_month"))
        assertEquals(listOf(listOf("2026-10")), c.rows("SELECT openMonth FROM app_state"))

        // Toda linha migrada: hlc da migração, sem base, viva e suja.
        for (table in listOf(
            "plan_settings", "bank_fixed_cost", "card_fixed_cost", "installment", "variable_category", "income_entry", "expense",
            "bill_payment", "bill_skip", "allocation_mark", "month_status", "closed_month",
        )) {
            val n = c.count(table)
            assertEquals(n, (c.rows("SELECT COUNT(*) FROM $table WHERE hlc = '$migHlc' AND baseHlc IS NULL AND deleted = 0 AND dirty = 1")[0][0] as Long).toInt(), table)
        }

        // Esquema novo: sync_state preenchido, tabelas novas vazias, nenhuma tabela sobrando.
        assertEquals(listOf(listOf(1L, "dev-1", migHlc)), c.rows("SELECT id, deviceId, lastHlc FROM sync_state"))
        assertEquals(0, c.count("proposal"))
        assertEquals(0, c.count("conflict_notice"))
        assertEquals(0, c.count("sync_account"))
        val tables = c.rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").map { it[0] as String }.toSet()
        val expected = database(4)["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }.toSet()
        assertEquals(expected, tables)
    }

    @Test
    fun `plano atual ganha o previsto de Variaveis em Generico e Reembolsaveis no fim`() {
        val c = v3Database()
        migrateV3toV4(JdbcSql(c), "dev-1", now)
        val r = Seed.categoryRevision
        assertEquals(
            listOf(
                listOf("v1", "Alimentação básica", 50_000L, 0L),
                listOf("v3", "Combustível", 20_000L, 1L),
                listOf(r.targetId, "Genérico", 40_000L, 2L), // 10.000 + 30.000 de Variáveis
                listOf(r.added.id, "Reembolsáveis", 0L, 3L),
            ),
            c.rows("SELECT id, name, planned, position FROM variable_category WHERE scope = 'current' ORDER BY position"),
        )
        // O resto do plano atual vem igual, com o escopo.
        assertEquals(
            listOf(listOf("current", "Salário", 900_000L, 200L, 100_000L, 40_000L, 40_000L, 2L)),
            c.rows("SELECT scope, plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve, closingDay FROM plan_settings WHERE scope = 'current'"),
        )
        assertEquals(
            listOf(listOf("b1", "Aluguel", 220_000L, null, 0L), listOf("b2", "Água", 12_000L, 9L, 1L)),
            c.rows("SELECT id, name, amount, day, position FROM bank_fixed_cost WHERE scope = 'current' ORDER BY position"),
        )
        assertEquals(
            listOf(listOf("p1", "Notebook", 45_000L, "2026-10", 2L, 0L), listOf("p3", "Inglês", 15_000L, "2026-10", null, 1L)),
            c.rows("SELECT id, name, amount, firstMonth, totalCount, position FROM installment WHERE scope = 'current' ORDER BY position"),
        )
        // Lançamento de Variáveis foi para Genérico; o outro não mexeu.
        assertEquals(
            listOf(listOf("x1", "v1"), listOf("x2", r.targetId)),
            c.rows("SELECT id, categoryId FROM expense ORDER BY id"),
        )
        assertEquals(listOf(listOf(7_000L, "CASH", "2026-10-21")), c.rows("SELECT amount, method, date FROM expense WHERE id = 'x2'"))
    }

    @Test
    fun `meses fechados viram linhas do plano com escopo do mes, ja revisadas`() {
        val c = v3Database()
        migrateV3toV4(JdbcSql(c), "dev-1", now)
        val r = Seed.categoryRevision
        assertEquals(
            listOf(listOf("2026-08", 1_780_000_000_000L), listOf("2026-09", 1_790_000_000_000L)),
            c.rows("SELECT month, closedAtEpochMillis FROM closed_month ORDER BY month"),
        )
        for ((month, savings) in listOf("2026-08" to 90_000L, "2026-09" to 95_000L)) {
            assertEquals(listOf(listOf(savings, 2L)), c.rows("SELECT savings, closingDay FROM plan_settings WHERE scope = '$month'"), month)
            assertEquals(listOf("b1", "b2"), c.rows("SELECT id FROM bank_fixed_cost WHERE scope = '$month' ORDER BY position").map { it[0] }, month)
            assertEquals(listOf("c1"), c.rows("SELECT id FROM card_fixed_cost WHERE scope = '$month'").map { it[0] }, month)
            assertEquals(listOf("p1", "p3"), c.rows("SELECT id FROM installment WHERE scope = '$month' ORDER BY position").map { it[0] }, month)
            assertEquals(
                listOf(listOf("v1", 50_000L), listOf("v3", 20_000L), listOf(r.targetId, 40_000L), listOf(r.added.id, 0L)),
                c.rows("SELECT id, planned FROM variable_category WHERE scope = '$month' ORDER BY position"),
                month,
            )
        }
    }

    @Test
    fun `dados de pagamento, dispensa, marcacao e entrada ficam intactos`() {
        val c = v3Database()
        migrateV3toV4(JdbcSql(c), "dev-1", now)
        assertEquals(listOf(listOf("2026-10", "b2", 13_500L, "2026-10-10")), c.rows("SELECT month, fixedCostId, amount, date FROM bill_payment"))
        assertEquals(listOf(listOf("2026-10", "b1")), c.rows("SELECT month, fixedCostId FROM bill_skip"))
        assertEquals(listOf(listOf("2026-10", "OFFERING")), c.rows("SELECT month, kind FROM allocation_mark"))
        assertEquals(listOf(listOf("2026-10", 1L)), c.rows("SELECT month, incomeComplete FROM month_status"))
        assertEquals(listOf(listOf("e1", "Salário", 900_000L, "2026-10-05")), c.rows("SELECT id, name, amount, date FROM income_entry"))
    }

    @Test
    fun `esquema migrado e identico ao esquema novo exportado pelo Room`() {
        val migrated = v3Database().also { migrateV3toV4(JdbcSql(it), "dev-1", now) }
        val fresh = newConnection().also { createSchema(it, 4) }
        for (table in database(4)["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }) {
            // (nome, tipo, not null, default, posição na chave) de cada coluna; a ordem das colunas também conta.
            val query = "SELECT name, type, \"notnull\", dflt_value, pk FROM pragma_table_info('$table')"
            assertEquals(fresh.rows(query), migrated.rows(query), "colunas de $table")
            val indexes = "SELECT name, \"unique\" FROM pragma_index_list('$table') WHERE origin = 'c' ORDER BY name"
            assertEquals(fresh.rows(indexes), migrated.rows(indexes), "índices de $table")
            for (index in fresh.rows(indexes).map { it[0] as String }) {
                val cols = "SELECT name FROM pragma_index_info('$index')"
                assertEquals(fresh.rows(cols), migrated.rows(cols), "colunas do índice $index")
            }
        }
        assertTrue(migrated.rows("SELECT name FROM sqlite_master WHERE name LIKE '%_new'").isEmpty())
    }

    @Test
    fun `banco sem plano nem meses fechados migra sem inventar categorias`() {
        val c = newConnection()
        createSchema(c, 3)
        migrateV3toV4(JdbcSql(c), "dev-1", now)
        assertEquals(0, c.count("variable_category"))
        assertEquals(0, c.count("plan_settings"))
        assertEquals(1, c.count("sync_state"))
    }

    @Test
    fun `plano atual que ja tem Reembolsaveis e sem Variaveis nao muda`() {
        val c = newConnection()
        createSchema(c, 3)
        val sql = JdbcSql(c)
        sql.exec("INSERT INTO plan_settings VALUES (1, 'Salário', 900000, 200, 100000, 40000, 40000, NULL)")
        Seed.plan.variableCategories.forEachIndexed { i, v -> sql.exec("INSERT INTO variable_category VALUES (?, ?, ?, ?)", v.id, v.name, v.planned, i) }
        migrateV3toV4(sql, "dev-1", now)
        assertEquals(
            Seed.plan.variableCategories.map { it.id },
            c.rows("SELECT id FROM variable_category WHERE scope = 'current' ORDER BY position").map { it[0] },
        )
    }

    @Test
    fun `snapshot ilegivel cancela a migracao em vez de perder dado`() {
        val c = newConnection()
        createSchema(c, 3)
        JdbcSql(c).exec("INSERT INTO closed_month VALUES ('2026-09', 'isto nao e json', 1)")
        val e = kotlin.runCatching { migrateV3toV4(JdbcSql(c), "dev-1", now) }.exceptionOrNull()
        assertTrue(e is IllegalStateException && "2026-09" in e.message.orEmpty())
    }
}
