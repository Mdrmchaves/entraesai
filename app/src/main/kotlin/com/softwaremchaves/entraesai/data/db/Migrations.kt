package com.softwaremchaves.entraesai.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.softwaremchaves.entraesai.data.Seed
import com.softwaremchaves.entraesai.data.backup.decodeBusinessPlan
import com.softwaremchaves.entraesai.data.backup.decodePlan
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.VariableCategory
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.HlcClock
import java.util.UUID

/**
 * Banco v3 -> v4 (sync fase 2). Roda sobre os dados reais do usuário: nada pode ser perdido.
 * O Room executa a migração numa transação; se algo lançar exceção, o banco continua como era (v3).
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        migrateV3toV4(SupportSqlAdapter(db), UUID.randomUUID().toString(), System.currentTimeMillis())
    }
}

/** Banco v6 -> v7: a PJ, que era só local, entra no sync. Também roda sobre dados reais; exceção desfaz tudo. */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        migrateV6toV7(SupportSqlAdapter(db), UUID.randomUUID().toString(), System.currentTimeMillis())
    }
}

/** O mínimo de SQL que a migração precisa. Existe para a mesma lógica rodar no teste JVM (SQLite via JDBC). */
interface MigrationSql {
    fun exec(sql: String, vararg args: Any?)

    /** Linhas com valores Long, String ou nulo. */
    fun query(sql: String, vararg args: Any?): List<List<Any?>>
}

private class SupportSqlAdapter(private val db: SupportSQLiteDatabase) : MigrationSql {
    override fun exec(sql: String, vararg args: Any?) {
        if (args.isEmpty()) db.execSQL(sql) else db.execSQL(sql, arrayOf(*args))
    }

    override fun query(sql: String, vararg args: Any?): List<List<Any?>> =
        db.query(sql, arrayOf(*args)).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(List(c.columnCount) { i ->
                        when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> null
                            android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            else -> c.getString(i)
                        }
                    })
                }
            }
        }
}

// CREATE TABLE exatos do esquema 4 (copiados de app/schemas/.../4.json; o teste MigrationV3ToV4Test confere).
internal const val TABLE_NAME_TOKEN = "\${TABLE_NAME}"

private const val SYNC_COLUMNS = "`hlc` TEXT NOT NULL, `baseHlc` TEXT, `deleted` INTEGER NOT NULL DEFAULT 0, `dirty` INTEGER NOT NULL DEFAULT 0"

private fun create(columns: String, primaryKey: String) =
    "CREATE TABLE IF NOT EXISTS `$TABLE_NAME_TOKEN` ($columns, $SYNC_COLUMNS, PRIMARY KEY($primaryKey))"

private val CREATE_PLAN_SETTINGS = create(
    "`scope` TEXT NOT NULL, `plannedIncomeName` TEXT NOT NULL, `plannedIncome` INTEGER NOT NULL, `offeringBasisPointsOfIncome` INTEGER NOT NULL, " +
        "`savings` INTEGER NOT NULL, `leisure` INTEGER NOT NULL, `cashReserve` INTEGER NOT NULL, `closingDay` INTEGER",
    "`scope`",
)
private val CREATE_BANK = create(
    "`scope` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `day` INTEGER, `position` INTEGER NOT NULL",
    "`scope`, `id`",
)
private val CREATE_CARD = create(
    "`scope` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `position` INTEGER NOT NULL",
    "`scope`, `id`",
)
private val CREATE_INSTALLMENT = create(
    "`scope` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `firstMonth` TEXT NOT NULL, " +
        "`totalCount` INTEGER, `position` INTEGER NOT NULL",
    "`scope`, `id`",
)
private val CREATE_CATEGORY = create(
    "`scope` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `planned` INTEGER NOT NULL, `position` INTEGER NOT NULL",
    "`scope`, `id`",
)
private val CREATE_INCOME = create(
    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL",
    "`id`",
)
private val CREATE_EXPENSE = create(
    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `method` TEXT NOT NULL",
    "`id`",
)
private val CREATE_BILL_PAYMENT = create(
    "`month` TEXT NOT NULL, `fixedCostId` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL",
    "`month`, `fixedCostId`",
)
private val CREATE_BILL_SKIP = create("`month` TEXT NOT NULL, `fixedCostId` TEXT NOT NULL", "`month`, `fixedCostId`")
private val CREATE_ALLOCATION_MARK = create("`month` TEXT NOT NULL, `kind` TEXT NOT NULL", "`month`, `kind`")
private val CREATE_MONTH_STATUS = create("`month` TEXT NOT NULL, `incomeComplete` INTEGER NOT NULL", "`month`")
private val CREATE_CLOSED_MONTH = create("`month` TEXT NOT NULL, `closedAtEpochMillis` INTEGER NOT NULL", "`month`")
private const val CREATE_SYNC_STATE =
    "CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `lastHlc` TEXT NOT NULL, PRIMARY KEY(`id`))"
private const val CREATE_SYNC_ACCOUNT =
    "CREATE TABLE IF NOT EXISTS `sync_account` (`id` INTEGER NOT NULL, `serverUrl` TEXT NOT NULL, `budgetId` TEXT NOT NULL, `deviceId` TEXT NOT NULL, " +
        "`deviceName` TEXT NOT NULL, `role` TEXT NOT NULL, `sealedToken` TEXT NOT NULL, `sealedKey` TEXT NOT NULL, `lastSeq` INTEGER NOT NULL, " +
        "`lastSyncAtMillis` INTEGER, `lastError` TEXT, PRIMARY KEY(`id`))"
private val CREATE_PROPOSAL = create(
    "`key` TEXT NOT NULL, `targetKey` TEXT NOT NULL, `proposerDeviceId` TEXT NOT NULL, `proposerName` TEXT NOT NULL, `proposalBaseHlc` TEXT, " +
        "`proposalDeleted` INTEGER NOT NULL, `payload` TEXT, `status` TEXT NOT NULL",
    "`key`",
).replace(TABLE_NAME_TOKEN, "proposal")
private val CREATE_CONFLICT_NOTICE = create(
    "`key` TEXT NOT NULL, `recordKey` TEXT NOT NULL, `kind` TEXT NOT NULL, `winnerHlc` TEXT NOT NULL, `winnerDeleted` INTEGER NOT NULL, " +
        "`winnerPayload` TEXT, `loserHlc` TEXT NOT NULL, `loserDeleted` INTEGER NOT NULL, `loserPayload` TEXT, `resolved` INTEGER NOT NULL",
    "`key`",
).replace(TABLE_NAME_TOKEN, "conflict_notice")

private const val CURRENT = SCOPE_CURRENT

/**
 * Passos (decisão 8 e 9 em docs/dominio.md):
 * 1. Cada tabela é recriada com o esquema novo (SQLite não troca chave primária): cria `x_new`, copia, apaga `x`, renomeia.
 *    Toda linha migrada sai com hlc de migração, dirty = 1 (são dados reais e sobem no primeiro sync).
 * 2. O plano atual vira scope 'current'; o JSON de cada mês fechado vira linhas do plano com scope = mês.
 * 3. "Variáveis" sai e "Reembolsáveis" entra, no plano atual, nos snapshots e nos lançamentos.
 * 4. Cria sync_state (deviceId novo), proposal, conflict_notice e sync_account (vazia: só tem linha quando pareado).
 */
fun migrateV3toV4(sql: MigrationSql, deviceId: String, nowMillis: Long) {
    val hlc = Hlc(nowMillis, 0, deviceId).encode()
    val revision = Seed.categoryRevision

    fun rebuild(table: String, createSql: String, columns: String, newColumns: String = columns, scope: Boolean = false, indexes: List<String> = emptyList()) {
        sql.exec(createSql.replace(TABLE_NAME_TOKEN, "${table}_new"))
        val select = if (scope) "'$CURRENT', $columns" else columns
        val target = if (scope) "scope, $newColumns" else newColumns
        sql.exec("INSERT INTO ${table}_new ($target, hlc, baseHlc, deleted, dirty) SELECT $select, ?, NULL, 0, 1 FROM $table", hlc)
        sql.exec("DROP TABLE $table")
        sql.exec("ALTER TABLE ${table}_new RENAME TO $table")
        indexes.forEach { sql.exec(it) }
    }

    rebuild(
        "plan_settings", CREATE_PLAN_SETTINGS,
        "plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve, closingDay", scope = true,
    )
    rebuild("bank_fixed_cost", CREATE_BANK, "id, name, amount, day, position", scope = true)
    rebuild("card_fixed_cost", CREATE_CARD, "id, name, amount, position", scope = true)
    rebuild("installment", CREATE_INSTALLMENT, "id, name, amount, firstMonth, totalCount, position", scope = true)
    rebuild("variable_category", CREATE_CATEGORY, "id, name, planned, position", scope = true)
    rebuild(
        "income_entry", CREATE_INCOME, "id, name, amount, date",
        indexes = listOf("CREATE INDEX IF NOT EXISTS `index_income_entry_date` ON `income_entry` (`date`)"),
    )
    rebuild(
        "expense", CREATE_EXPENSE, "id, name, amount, date, categoryId, method",
        indexes = listOf("CREATE INDEX IF NOT EXISTS `index_expense_date` ON `expense` (`date`)"),
    )
    rebuild("bill_payment", CREATE_BILL_PAYMENT, "month, fixedCostId, amount, date")
    rebuild("bill_skip", CREATE_BILL_SKIP, "month, fixedCostId")
    rebuild("allocation_mark", CREATE_ALLOCATION_MARK, "month, kind")
    rebuild("month_status", CREATE_MONTH_STATUS, "month, incomeComplete")

    // Lançamentos de "Variáveis" passam para "Genérico".
    sql.exec("UPDATE expense SET categoryId = ? WHERE categoryId = ?", revision.targetId, revision.removedId)

    // Plano atual: soma o previsto de "Variáveis" em "Genérico" e acrescenta "Reembolsáveis" (só se há plano).
    if (sql.query("SELECT 1 FROM plan_settings WHERE scope = ?", CURRENT).isNotEmpty()) {
        val categories = sql.query("SELECT id, name, planned FROM variable_category WHERE scope = ? ORDER BY position", CURRENT)
            .map { VariableCategory(it[0] as String, it[1] as String, it[2] as Long) }
        val revised = revision.apply(categoriesOnly(categories)).variableCategories
        if (revised != categories) {
            sql.exec("DELETE FROM variable_category WHERE scope = ?", CURRENT)
            insertCategories(sql, CURRENT, revised, hlc)
        }
    }

    // Meses fechados: o snapshot em JSON vira linhas do plano com scope = mês.
    val closed = sql.query("SELECT month, planJson, closedAtEpochMillis FROM closed_month ORDER BY month")
    for (row in closed) {
        val month = row[0] as String
        val plan = try {
            revision.apply(decodePlan(row[1] as String))
        } catch (e: Exception) {
            throw IllegalStateException("Snapshot do mês $month ilegível; migração cancelada para não perder dados.", e)
        }
        insertPlan(sql, month, plan, hlc)
    }
    sql.exec(CREATE_CLOSED_MONTH.replace(TABLE_NAME_TOKEN, "closed_month_new"))
    sql.exec(
        "INSERT INTO closed_month_new (month, closedAtEpochMillis, hlc, baseHlc, deleted, dirty) " +
            "SELECT month, closedAtEpochMillis, ?, NULL, 0, 1 FROM closed_month",
        hlc,
    )
    sql.exec("DROP TABLE closed_month")
    sql.exec("ALTER TABLE closed_month_new RENAME TO closed_month")

    sql.exec(CREATE_SYNC_STATE)
    sql.exec("INSERT INTO sync_state (id, deviceId, lastHlc) VALUES (1, ?, ?)", deviceId, hlc)
    sql.exec(CREATE_PROPOSAL)
    sql.exec(CREATE_CONFLICT_NOTICE)
    sql.exec(CREATE_SYNC_ACCOUNT)
}

// Só as categorias importam para a revisão; o resto do Plan é preenchimento.
private fun categoriesOnly(categories: List<VariableCategory>) = Plan(
    plannedIncomeName = "", plannedIncome = 0, savings = 0, leisure = 0, cashReserve = 0, variableCategories = categories,
)

private fun insertCategories(sql: MigrationSql, scope: String, categories: List<VariableCategory>, hlc: String) {
    categories.forEachIndexed { i, c ->
        sql.exec(
            "INSERT INTO variable_category (scope, id, name, planned, position, hlc, baseHlc, deleted, dirty) VALUES (?, ?, ?, ?, ?, ?, NULL, 0, 1)",
            scope, c.id, c.name, c.planned, i, hlc,
        )
    }
}

private fun insertPlan(sql: MigrationSql, scope: String, plan: Plan, hlc: String) {
    sql.exec(
        "INSERT INTO plan_settings (scope, plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve, closingDay, " +
            "hlc, baseHlc, deleted, dirty) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 0, 1)",
        scope, plan.plannedIncomeName, plan.plannedIncome, plan.offeringBasisPointsOfIncome, plan.savings, plan.leisure, plan.cashReserve,
        plan.closingDay, hlc,
    )
    plan.bankFixedCosts.forEachIndexed { i, it ->
        sql.exec(
            "INSERT INTO bank_fixed_cost (scope, id, name, amount, day, position, hlc, baseHlc, deleted, dirty) VALUES (?, ?, ?, ?, ?, ?, ?, NULL, 0, 1)",
            scope, it.id, it.name, it.amount, it.day, i, hlc,
        )
    }
    plan.cardFixedCosts.forEachIndexed { i, it ->
        sql.exec(
            "INSERT INTO card_fixed_cost (scope, id, name, amount, position, hlc, baseHlc, deleted, dirty) VALUES (?, ?, ?, ?, ?, ?, NULL, 0, 1)",
            scope, it.id, it.name, it.amount, i, hlc,
        )
    }
    plan.installments.forEachIndexed { i, it ->
        sql.exec(
            "INSERT INTO installment (scope, id, name, amount, firstMonth, totalCount, position, hlc, baseHlc, deleted, dirty) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, 0, 1)",
            scope, it.id, it.name, it.amount, it.firstMonth.toString(), it.totalCount, i, hlc,
        )
    }
    insertCategories(sql, scope, plan.variableCategories, hlc)
}

// ---------- v6 -> v7: PJ no sync ----------

// CREATE TABLE exatos do esquema 7 (o teste MigrationV6ToV7Test confere).
private const val CREATE_BUSINESS_STATE =
    "CREATE TABLE IF NOT EXISTS `business_state` (`id` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `openMonth` TEXT NOT NULL, PRIMARY KEY(`id`))"
private val CREATE_BUSINESS_PLAN_SETTINGS = create(
    "`scope` TEXT NOT NULL, `openingCash` INTEGER NOT NULL, `currency` TEXT NOT NULL, `plannedIncome` INTEGER NOT NULL, " +
        "`plannedRate` INTEGER NOT NULL, `taxBasisPointsOfNotes` INTEGER NOT NULL, `grossProLabore` INTEGER NOT NULL, " +
        "`inssBasisPointsOfProLabore` INTEGER NOT NULL, `titheEnabled` INTEGER NOT NULL",
    "`scope`",
).replace(TABLE_NAME_TOKEN, "business_plan_settings")
private val CREATE_BUSINESS_COST = create(
    "`scope` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `inBrl` INTEGER NOT NULL, " +
        "`day` INTEGER, `elective` INTEGER NOT NULL, `position` INTEGER NOT NULL",
    "`scope`, `id`",
)
private val CREATE_BUSINESS_INCOME = create(
    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `noteRate` INTEGER NOT NULL, `date` TEXT NOT NULL",
    "`id`",
)
private val CREATE_BUSINESS_WITHDRAWAL = create(
    "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `brlAmount` INTEGER NOT NULL, `date` TEXT NOT NULL",
    "`id`",
)
private val CREATE_BUSINESS_PAYMENT = create(
    "`month` TEXT NOT NULL, `costId` TEXT NOT NULL, `amount` INTEGER NOT NULL, `brlAmount` INTEGER, `date` TEXT NOT NULL",
    "`month`, `costId`",
)
private val CREATE_BUSINESS_SKIP = create("`month` TEXT NOT NULL, `costId` TEXT NOT NULL", "`month`, `costId`")

/**
 * 1. business_settings vira business_state (local do aparelho) e uma linha do plano com scope 'current'. Um plano ainda
 *    nos valores padrão não vira linha: seria uma edição capaz de vencer o plano de outro aparelho.
 * 2. O JSON de cada mês fechado vira linhas do plano com scope = mês; as outras tabelas ganham os metadados de sync.
 *    Tudo sai com um hlc novo e dirty = 1, para subir no próximo sync.
 * 3. Num aparelho membro o plano fica com hlc mínimo e limpo: ele não pode enviá-lo, e o do dono tem de vencer.
 * 4. lastSeq volta a 0: a versão anterior ignorou os registros da PJ que já tenham vindo do servidor.
 *
 * [newDeviceId] só é usado se o aparelho ainda não tem um.
 */
fun migrateV6toV7(sql: MigrationSql, newDeviceId: String, nowMillis: Long) {
    val state = sql.query("SELECT deviceId, lastHlc FROM sync_state WHERE id = 1").firstOrNull()
    val deviceId = state?.get(0) as String? ?: newDeviceId
    val hlc = HlcClock(deviceId, { nowMillis }, state?.let { Hlc.parse(it[1] as String) } ?: Hlc.MIN).tick().encode()
    sql.exec("INSERT OR REPLACE INTO sync_state (id, deviceId, lastHlc) VALUES (1, ?, ?)", deviceId, hlc)

    val isMember = sql.query("SELECT 1 FROM sync_account WHERE role = ?", DeviceRole.MEMBER.name).isNotEmpty()
    val planHlc = if (isMember) Hlc.MIN.encode() else hlc
    val planDirty = if (isMember) 0 else 1

    fun rebuild(table: String, createSql: String, columns: String, plan: Boolean = false, scope: Boolean = false, index: String? = null) {
        sql.exec(createSql.replace(TABLE_NAME_TOKEN, "${table}_new"))
        val target = if (scope) "scope, $columns" else columns
        val select = if (scope) "'$CURRENT', $columns" else columns
        sql.exec(
            "INSERT INTO ${table}_new ($target, hlc, baseHlc, deleted, dirty) SELECT $select, ?, NULL, 0, ${if (plan) planDirty else 1} FROM $table",
            if (plan) planHlc else hlc,
        )
        sql.exec("DROP TABLE $table")
        sql.exec("ALTER TABLE ${table}_new RENAME TO $table")
        index?.let { sql.exec("CREATE INDEX IF NOT EXISTS `index_${table}_$it` ON `$table` (`$it`)") }
    }

    fun insertSettings(scope: String, plan: BusinessPlan, openingCash: Long) = sql.exec(
        "INSERT INTO business_plan_settings (scope, openingCash, currency, plannedIncome, plannedRate, taxBasisPointsOfNotes, grossProLabore, " +
            "inssBasisPointsOfProLabore, titheEnabled, hlc, baseHlc, deleted, dirty) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 0, ?)",
        scope, openingCash, plan.currency.name, plan.plannedIncome, plan.plannedRate, plan.taxBasisPointsOfNotes, plan.grossProLabore,
        plan.inssBasisPointsOfProLabore, if (plan.titheEnabled) 1 else 0, planHlc, planDirty,
    )

    sql.exec(CREATE_BUSINESS_STATE)
    sql.exec("INSERT INTO business_state (id, enabled, openMonth) SELECT id, enabled, openMonth FROM business_settings")
    sql.exec(CREATE_BUSINESS_PLAN_SETTINGS)
    sql.query(
        "SELECT openingCash, currency, plannedIncome, plannedRate, taxBasisPointsOfNotes, grossProLabore, inssBasisPointsOfProLabore, titheEnabled " +
            "FROM business_settings",
    ).forEach { r ->
        val openingCash = r[0] as Long
        val plan = BusinessPlan(
            currency = BusinessCurrency.valueOf(r[1] as String), plannedIncome = r[2] as Long, plannedRate = r[3] as Long,
            taxBasisPointsOfNotes = (r[4] as Long).toInt(), grossProLabore = r[5] as Long,
            inssBasisPointsOfProLabore = (r[6] as Long).toInt(), titheEnabled = r[7] == 1L,
        )
        if (plan != BusinessPlan() || openingCash != 0L) insertSettings(CURRENT, plan, openingCash)
    }
    sql.exec("DROP TABLE business_settings")

    rebuild("business_cost", CREATE_BUSINESS_COST, "id, name, amount, inBrl, day, elective, position", plan = true, scope = true)
    rebuild("business_income_entry", CREATE_BUSINESS_INCOME, "id, name, amount, noteRate, date", index = "date")
    rebuild("business_withdrawal", CREATE_BUSINESS_WITHDRAWAL, "id, name, amount, brlAmount, date", index = "date")
    rebuild("business_payment", CREATE_BUSINESS_PAYMENT, "month, costId, amount, brlAmount, date")
    rebuild("business_skip", CREATE_BUSINESS_SKIP, "month, costId")
    rebuild("business_month_status", CREATE_MONTH_STATUS, "month, incomeComplete")

    for (row in sql.query("SELECT month, planJson FROM business_closed_month ORDER BY month")) {
        val month = row[0] as String
        val plan = try {
            decodeBusinessPlan(row[1] as String)
        } catch (e: Exception) {
            throw IllegalStateException("Snapshot da PJ do mês $month ilegível; migração cancelada para não perder dados.", e)
        }
        insertSettings(month, plan, openingCash = 0)
        plan.costEntities(month).forEach {
            sql.exec(
                "INSERT INTO business_cost (scope, id, name, amount, inBrl, day, elective, position, hlc, baseHlc, deleted, dirty) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 0, ?)",
                it.scope, it.id, it.name, it.amount, if (it.inBrl) 1 else 0, it.day, if (it.elective) 1 else 0, it.position, planHlc, planDirty,
            )
        }
    }
    rebuild("business_closed_month", CREATE_CLOSED_MONTH, "month, closedAtEpochMillis", plan = true)

    sql.exec("UPDATE sync_account SET lastSeq = 0")
}
