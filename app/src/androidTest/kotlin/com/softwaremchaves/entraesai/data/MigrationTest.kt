package com.softwaremchaves.entraesai.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.backup.encodePlan
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.MIGRATION_3_4
import com.softwaremchaves.entraesai.data.db.MIGRATION_6_7
import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.VariableCategory
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Garante que o banco do celular sobe de versão sem perder dados.
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val name = "migration-test.db"

    @Test
    fun v1ParaV2MantemOPlanoEAdicionaFechamentoNulo() {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO plan_settings (id, plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve) " +
                    "VALUES (1, 'Salário', 900000, 200, 100000, 40000, 40000)",
            )
            execSQL("INSERT INTO expense (id, name, amount, date, categoryId, method) VALUES ('l1', 'Mercado', 25000, '2026-10-31', 'v1', 'CARD')")
            close()
        }

        val db = helper.runMigrationsAndValidate(name, 2, true)
        db.query("SELECT plannedIncome, closingDay FROM plan_settings WHERE id = 1").use {
            assertTrue(it.moveToFirst())
            assertEquals(900_000, it.getLong(0))
            assertTrue(it.isNull(1))
        }
        db.query("SELECT COUNT(*) FROM expense").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
    }

    @Test
    fun v2ParaV3MantemPagamentosECriaTabelaDeDispensas() {
        helper.createDatabase(name, 2).apply {
            execSQL("INSERT INTO bill_payment (month, fixedCostId, amount, date) VALUES ('2026-10', 'f1', 13500, '2026-10-10')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 3, true)
        db.query("SELECT amount FROM bill_payment WHERE fixedCostId = 'f1'").use {
            assertTrue(it.moveToFirst())
            assertEquals(13_500, it.getLong(0))
        }
        db.execSQL("INSERT INTO bill_skip (month, fixedCostId) VALUES ('2026-11', 'f1')")
        db.query("SELECT COUNT(*) FROM bill_skip").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
    }

    // Plano da v3: "Variáveis" com previsto > 0 e "Genérico" depois dela.
    private fun planV3(savings: Long) = Plan(
        plannedIncomeName = "Salário", plannedIncome = 900_000, savings = savings, leisure = 40_000, cashReserve = 40_000,
        bankFixedCosts = listOf(BankFixedCost("f1", "Aluguel", 220_000), BankFixedCost("f2", "Água", 12_000, day = 9)),
        variableCategories = listOf(
            VariableCategory("v1", "Alimentação básica", 50_000),
            VariableCategory(Seed.categoryRevision.removedId, "Variáveis", 30_000),
            VariableCategory(Seed.categoryRevision.targetId, "Genérico", 10_000),
        ),
    )

    private fun androidx.sqlite.db.SupportSQLiteDatabase.longs(sql: String): List<Long> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    private fun androidx.sqlite.db.SupportSQLiteDatabase.texts(sql: String): List<String> =
        query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    @Test
    fun v3ParaV4MigraOPlanoPorEscopoRevisaCategoriasESujaTudo() {
        val removed = Seed.categoryRevision.removedId
        val target = Seed.categoryRevision.targetId
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO plan_settings VALUES (1, 'Salário', 900000, 200, 100000, 40000, 40000, NULL)")
            execSQL("INSERT INTO bank_fixed_cost VALUES ('f1', 'Aluguel', 220000, NULL, 0)")
            execSQL("INSERT INTO bank_fixed_cost VALUES ('f2', 'Água', 12000, 9, 1)")
            execSQL("INSERT INTO variable_category VALUES ('v1', 'Alimentação básica', 50000, 0)")
            execSQL("INSERT INTO variable_category VALUES ('$removed', 'Variáveis', 30000, 1)")
            execSQL("INSERT INTO variable_category VALUES ('$target', 'Genérico', 10000, 2)")
            execSQL("INSERT INTO expense VALUES ('x1', 'Mercado', 25000, '2026-10-20', 'v1', 'CARD')")
            execSQL("INSERT INTO expense VALUES ('x2', 'Diversos', 7000, '2026-10-21', '$removed', 'CASH')")
            execSQL("INSERT INTO bill_payment VALUES ('2026-10', 'f2', 13500, '2026-10-10')")
            execSQL("INSERT INTO bill_skip VALUES ('2026-10', 'f1')")
            execSQL("INSERT INTO closed_month VALUES ('2026-09', ?, 1790000000000)", arrayOf(encodePlan(planV3(95_000))))
            execSQL("INSERT INTO app_state VALUES (1, '2026-10')")
            close()
        }

        val db = helper.runMigrationsAndValidate(name, 4, true, MIGRATION_3_4)

        // Plano atual: Variáveis somada em Genérico, Reembolsáveis no fim.
        assertEquals(
            listOf("v1", target, Seed.categoryRevision.added.id),
            db.texts("SELECT id FROM variable_category WHERE scope = 'current' ORDER BY position"),
        )
        assertEquals(listOf(40_000L), db.longs("SELECT planned FROM variable_category WHERE scope = 'current' AND id = '$target'"))
        // Snapshot do mês fechado virou linhas com scope = mês, já revistas.
        assertEquals(listOf(95_000L), db.longs("SELECT savings FROM plan_settings WHERE scope = '2026-09'"))
        assertEquals(listOf("f1", "f2"), db.texts("SELECT id FROM bank_fixed_cost WHERE scope = '2026-09' ORDER BY position"))
        assertEquals(
            listOf("v1", target, Seed.categoryRevision.added.id),
            db.texts("SELECT id FROM variable_category WHERE scope = '2026-09' ORDER BY position"),
        )
        assertEquals(listOf(1_790_000_000_000L), db.longs("SELECT closedAtEpochMillis FROM closed_month WHERE month = '2026-09'"))
        // Lançamentos de Variáveis foram para Genérico; nada foi perdido.
        assertEquals(listOf("v1", target), db.texts("SELECT categoryId FROM expense ORDER BY id"))
        assertEquals(listOf(13_500L), db.longs("SELECT amount FROM bill_payment"))
        assertEquals(listOf(1L), db.longs("SELECT COUNT(*) FROM bill_skip"))
        // Tudo sujo, com o mesmo hlc da migração, e o relógio do aparelho já existe.
        for (table in listOf("plan_settings", "bank_fixed_cost", "variable_category", "expense", "bill_payment", "bill_skip", "closed_month")) {
            assertEquals(listOf(0L), db.longs("SELECT COUNT(*) FROM $table WHERE dirty = 0 OR deleted = 1 OR baseHlc IS NOT NULL"), table)
            assertEquals(listOf(1L), db.longs("SELECT COUNT(DISTINCT hlc) FROM $table"), table)
        }
        assertEquals(1, db.texts("SELECT deviceId FROM sync_state WHERE id = 1").size)
        assertEquals(db.texts("SELECT hlc FROM expense LIMIT 1"), db.texts("SELECT lastHlc FROM sync_state WHERE id = 1"))
    }

    @Test
    fun v4ParaV5MantemGastosECriaTabelasDaPj() {
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO expense (id, name, amount, date, categoryId, method, hlc) VALUES ('l1', 'Mercado', 25000, '2026-10-31', 'v1', 'CARD', 'h1')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true)
        db.query("SELECT amount FROM expense WHERE id = 'l1'").use {
            assertTrue(it.moveToFirst())
            assertEquals(25_000, it.getLong(0))
        }
        db.execSQL(
            "INSERT INTO business_settings (id, enabled, openMonth, openingCash, currency, plannedIncome, plannedRate, " +
                "taxBasisPointsOfNotes, grossProLabore, inssBasisPointsOfProLabore, titheEnabled) " +
                "VALUES (1, 1, '2026-11', 0, 'EUR', 0, 0, 0, 0, 1100, 1)",
        )
        db.query("SELECT COUNT(*) FROM business_settings").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
    }

    @Test
    fun v5ParaV6MantemPagamentosDaPjECriaTabelaDeDispensas() {
        helper.createDatabase(name, 5).apply {
            execSQL("INSERT INTO business_payment (month, costId, amount, brlAmount, date) VALUES ('2026-12', 'c1', 5000, 30000, '2026-12-10')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 6, true)
        db.query("SELECT amount FROM business_payment WHERE costId = 'c1'").use {
            assertTrue(it.moveToFirst())
            assertEquals(5_000, it.getLong(0))
        }
        db.execSQL("INSERT INTO business_skip (month, costId) VALUES ('2026-12', 'c2')")
    }

    @Test
    fun v6ParaV7LevaAPjParaOSync() {
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO sync_state VALUES (1, 'dev-a', '001765300000000-000003-dev-a')")
            execSQL("INSERT INTO sync_account VALUES (1, 'https://example.invalid', 'b', 'd', 'Celular', 'OWNER', 't', 'k', 321, 9, NULL)")
            execSQL("INSERT INTO business_settings VALUES (1, 1, '2026-12', 70000, 'EUR', 500000, 60500, 600, 0, 1100, 1)")
            execSQL("INSERT INTO business_cost VALUES ('c1', 'Contador', 65000, 1, 10, 0, 0)")
            execSQL("INSERT INTO business_payment VALUES ('2026-12', 'c1', 10800, 65000, '2026-12-10')")
            execSQL("INSERT INTO business_skip VALUES ('2026-12', 'c2')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7)
        fun value(sql: String) = db.query(sql).use { it.moveToFirst(); it.getLong(0) }
        assertEquals(70_000, value("SELECT openingCash FROM business_plan_settings WHERE scope = 'current'"))
        assertEquals(65_000, value("SELECT amount FROM business_cost WHERE scope = 'current' AND id = 'c1'"))
        assertEquals(10_800, value("SELECT amount FROM business_payment WHERE dirty = 1"))
        assertEquals(1, value("SELECT COUNT(*) FROM business_skip WHERE dirty = 1"))
        assertEquals(0, value("SELECT lastSeq FROM sync_account"))
    }

    @Test
    fun v7ParaV8AcrescentaADataDaCotacaoZerada() {
        helper.createDatabase(name, 7).apply {
            execSQL(
                "INSERT INTO business_plan_settings (scope, openingCash, currency, plannedIncome, plannedRate, taxBasisPointsOfNotes, " +
                    "grossProLabore, inssBasisPointsOfProLabore, titheEnabled, hlc, baseHlc, deleted, dirty) " +
                    "VALUES ('current', 70000, 'EUR', 500000, 60500, 600, 0, 1100, 1, '001765300000000-000000-dev-a', NULL, 0, 0)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 8, true)
        db.query("SELECT plannedRate, plannedRateSetAt FROM business_plan_settings WHERE scope = 'current'").use {
            assertTrue(it.moveToFirst())
            assertEquals(60_500, it.getLong(0))
            assertEquals(0, it.getLong(1))
        }
    }
}
