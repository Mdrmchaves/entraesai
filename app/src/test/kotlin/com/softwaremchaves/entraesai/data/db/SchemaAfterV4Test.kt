package com.softwaremchaves.entraesai.data.db

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A v5 e a v6 só acrescentam tabelas da PJ, e a v7 só mexe nelas: nenhuma tabela da v4 (a do sync, já instalada nos celulares) pode mudar. */
class SchemaAfterV4Test {
    private fun entities(version: Int): Map<String, JsonObject> =
        Json.parseToJsonElement(File("schemas/com.softwaremchaves.entraesai.data.db.AppDatabase/$version.json").readText())
            .jsonObject["database"]!!.jsonObject["entities"]!!.jsonArray.map { it.jsonObject }
            .associateBy { it["tableName"]!!.jsonPrimitive.content }

    @Test
    fun `v5 mantem as tabelas da v4 e acrescenta so as da PJ`() {
        val v4 = entities(4)
        val v5 = entities(5)
        assertTrue("sync_state" in v4 && v4.keys.none { it.startsWith("business_") })
        assertEquals(v4, v5.filterKeys { it in v4 })
        assertEquals(
            setOf(
                "business_settings", "business_cost", "business_income_entry", "business_withdrawal",
                "business_payment", "business_month_status", "business_closed_month",
            ),
            v5.keys - v4.keys,
        )
    }

    @Test
    fun `v6 so acrescenta as dispensas da PJ`() {
        val v5 = entities(5)
        val v6 = entities(6)
        assertEquals(v5, v6.filterKeys { it in v5 })
        assertEquals(setOf("business_skip"), v6.keys - v5.keys)
    }

    @Test
    fun `v7 so mexe nas tabelas da PJ`() {
        fun personal(version: Int) = entities(version).filterKeys { !it.startsWith("business_") }
        assertEquals(personal(6), personal(7))
    }

    @Test
    fun `v8 so acrescenta a data da cotacao no plano da PJ`() {
        val v7 = entities(7)
        val v8 = entities(8)
        val table = "business_plan_settings"
        assertEquals(v7 - table, v8 - table)
        fun fields(entity: JsonObject) = (entity["fields"] as JsonArray).map { it.jsonObject }.toSet()
        val added = fields(v8.getValue(table)) - fields(v7.getValue(table))
        assertEquals(listOf("plannedRateSetAt"), added.map { it["columnName"]!!.jsonPrimitive.content })
        assertTrue(fields(v8.getValue(table)).containsAll(fields(v7.getValue(table))))
        assertEquals(v7.getValue(table)["primaryKey"], v8.getValue(table)["primaryKey"])
    }
}
