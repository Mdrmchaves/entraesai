package com.softwaremchaves.entraesai.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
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

    @Test
    fun v3ParaV4MantemGastosECriaTabelasDaPj() {
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO expense (id, name, amount, date, categoryId, method) VALUES ('l1', 'Mercado', 25000, '2026-10-31', 'v1', 'CARD')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true)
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
}
