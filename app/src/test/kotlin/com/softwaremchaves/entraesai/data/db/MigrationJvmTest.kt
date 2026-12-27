package com.softwaremchaves.entraesai.data.db

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Base dos testes de migração manual: SQLite em memória via JDBC, montado com os esquemas exportados em app/schemas. */
abstract class MigrationJvmTest {
    private val schemaDir = File("schemas/com.softwaremchaves.entraesai.data.db.AppDatabase")
    private val connections = mutableListOf<Connection>()

    @AfterTest fun close() = connections.forEach { it.close() }

    protected fun newConnection() = DriverManager.getConnection("jdbc:sqlite::memory:").also { connections += it }

    protected fun database(version: Int): JsonObject =
        Json.parseToJsonElement(File(schemaDir, "$version.json").readText()).jsonObject["database"]!!.jsonObject

    /** Cria o esquema exportado de [version] (tabelas e índices). */
    protected fun createSchema(c: Connection, version: Int) {
        for (entity in database(version)["entities"]!!.jsonArray.map { it.jsonObject }) {
            val table = entity["tableName"]!!.jsonPrimitive.content
            c.createStatement().use { it.execute(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            for (index in (entity["indices"] as? JsonArray).orEmpty().map { it.jsonObject }) {
                c.createStatement().use { it.execute(index["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)) }
            }
        }
    }

    protected class JdbcSql(val c: Connection) : MigrationSql {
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

    protected fun Connection.rows(sql: String): List<List<Any?>> = JdbcSql(this).query(sql)
    protected fun Connection.count(table: String) = (rows("SELECT COUNT(*) FROM $table")[0][0] as Long).toInt()

    /** Mesmas tabelas, colunas e índices que o Room exportou para [version]; nenhuma tabela a mais. */
    protected fun assertSchema(version: Int, migrated: Connection) {
        val fresh = newConnection().also { createSchema(it, version) }
        for (table in database(version)["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }) {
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
        val tables = "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name"
        assertEquals(fresh.rows(tables), migrated.rows(tables))
    }
}
