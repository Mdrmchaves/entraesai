package com.softwaremchaves.entraesai.data.db

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A v5 só acrescenta as tabelas da PJ: nenhuma tabela da v4 (a do sync, já instalada nos celulares) pode mudar. */
class SchemaV4ToV5Test {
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
}
