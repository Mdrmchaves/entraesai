package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.db.AllocationMarkEntity
import com.softwaremchaves.entraesai.data.db.BankFixedCostEntity
import com.softwaremchaves.entraesai.data.db.BillPaymentEntity
import com.softwaremchaves.entraesai.data.db.BillSkipEntity
import com.softwaremchaves.entraesai.data.db.BusinessClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.BusinessCostEntity
import com.softwaremchaves.entraesai.data.db.BusinessIncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.BusinessMonthStatusEntity
import com.softwaremchaves.entraesai.data.db.BusinessPaymentEntity
import com.softwaremchaves.entraesai.data.db.BusinessPlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.BusinessSkipEntity
import com.softwaremchaves.entraesai.data.db.BusinessWithdrawalEntity
import com.softwaremchaves.entraesai.data.db.CardFixedCostEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.ExpenseEntity
import com.softwaremchaves.entraesai.data.db.IncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.InstallmentEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.PlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.data.db.SCOPE_CURRENT
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.VariableCategoryEntity
import com.softwaremchaves.entraesai.data.db.settingsEntity
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/*
 * Linha do banco <-> SyncRecord (decisão 8). Kotlin puro (sem Room/DAO), para ter teste JVM.
 * O payload é JSON CANÔNICO: um DTO por tipo, só com campos de conteúdo (sem hlc/baseHlc/deleted/dirty,
 * sem escopo nem chave, sem o horário local de fechamento), na ordem de declaração e sem formatação.
 * A mesclagem compara payloads como texto, então o mesmo conteúdo precisa gerar sempre a mesma string.
 * Lápide: payload nulo.
 */

// ---------- Conteúdo de cada tipo ----------

@Serializable
internal data class PlanSettingsPayload(
    val plannedIncomeName: String, val plannedIncome: Long, val offeringBasisPointsOfIncome: Int,
    val savings: Long, val leisure: Long, val cashReserve: Long, val closingDay: Int?,
)

@Serializable internal data class BankPayload(val name: String, val amount: Long, val day: Int?, val position: Int)
@Serializable internal data class CardPayload(val name: String, val amount: Long, val position: Int)
@Serializable internal data class InstallmentPayload(val name: String, val amount: Long, val firstMonth: String, val totalCount: Int?, val position: Int)
@Serializable internal data class CategoryPayload(val name: String, val planned: Long, val position: Int)

/** Mês fechado, dispensa e marcação não têm conteúdo além de existir. */
@Serializable internal class PresencePayload

@Serializable internal data class IncomePayload(val name: String, val amount: Long, val date: String)
@Serializable internal data class ExpensePayload(val name: String, val amount: Long, val date: String, val categoryId: String, val method: String)
@Serializable internal data class BillPaymentPayload(val amount: Long, val date: String)
@Serializable internal data class MonthStatusPayload(val incomeComplete: Boolean)

@Serializable
internal data class ProposalPayload(
    val targetKey: String, val proposerDeviceId: String, val proposerName: String = "", val proposalBaseHlc: String?, val proposalDeleted: Boolean,
    val payload: String?, val status: String,
)

@Serializable
internal data class ConflictPayload(
    val recordKey: String, val kind: String, val winnerHlc: String, val winnerDeleted: Boolean, val winnerPayload: String?,
    val loserHlc: String, val loserDeleted: Boolean, val loserPayload: String?, val resolved: Boolean,
)

// PJ (decisão 10). Mês fechado usa PresencePayload e status de mês usa MonthStatusPayload.

@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class BusinessSettingsPayload(
    val openingCash: Long, val currency: String, val plannedIncome: Long, val plannedRate: Long, val taxBasisPointsOfNotes: Int,
    val grossProLabore: Long, val inssBasisPointsOfProLabore: Int, val titheEnabled: Boolean,
    /** Desde a 0.6.0. Com 0 não vai no JSON, que fica igual ao da 0.5.0 (senão surgiriam conflitos falsos). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val plannedRateSetAt: Long = 0,
)

@Serializable
internal data class BusinessCostPayload(
    val name: String, val amount: Long, val inBrl: Boolean, val day: Int?, val elective: Boolean, val position: Int,
)
@Serializable internal data class BusinessIncomePayload(val name: String, val amount: Long, val noteRate: Long, val date: String)
@Serializable internal data class BusinessWithdrawalPayload(val name: String, val amount: Long, val brlAmount: Long, val date: String)
@Serializable internal data class BusinessPaymentPayload(val amount: Long, val brlAmount: Long?, val date: String)

// ---------- Chaves ----------

/** Chave de registro já interpretada: diz de que tabela e de que linha ela é. */
sealed interface RowKey {
    val kind: RecordKind

    data class PlanSettings(val scope: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class Bank(val scope: String, val id: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class Card(val scope: String, val id: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class Category(val scope: String, val id: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class Installment(val scope: String, val id: String) : RowKey { override val kind get() = RecordKind.INSTALLMENT }
    data class ClosedMonth(val month: YearMonth) : RowKey { override val kind get() = RecordKind.PLAN }
    data class Income(val id: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class Expense(val id: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BillPayment(val month: YearMonth, val fixedCostId: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BillSkip(val month: YearMonth, val fixedCostId: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class AllocationMark(val month: YearMonth, val allocation: AllocationKind) : RowKey { override val kind get() = RecordKind.DATA }
    data class MonthStatus(val month: YearMonth) : RowKey { override val kind get() = RecordKind.DATA }
    data class BusinessSettings(val scope: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class BusinessCost(val scope: String, val id: String) : RowKey { override val kind get() = RecordKind.PLAN }
    data class BusinessClosedMonth(val month: YearMonth) : RowKey { override val kind get() = RecordKind.PLAN }
    data class BusinessIncome(val id: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BusinessWithdrawal(val id: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BusinessPayment(val month: YearMonth, val costId: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BusinessSkip(val month: YearMonth, val costId: String) : RowKey { override val kind get() = RecordKind.DATA }
    data class BusinessMonthStatus(val month: YearMonth) : RowKey { override val kind get() = RecordKind.DATA }
    data class Proposal(val key: String) : RowKey { override val kind get() = RecordKind.PROPOSAL }
    data class ConflictNotice(val key: String) : RowKey { override val kind get() = RecordKind.DATA }
}

object SyncCodec {
    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true // payload de uma versão futura com campos a mais continua legível
    }

    private inline fun <reified P> encode(payload: P): String = json.encodeToString(payload)
    private inline fun <reified P> decode(text: String): P = json.decodeFromString(text)

    /** Conteúdo de um payload como o DTO do tipo (só para descrever na tela); nulo se ilegível ou de tipo sem conteúdo. */
    internal fun decodePayload(key: RowKey, text: String): Any? = try {
        when (key) {
            is RowKey.PlanSettings -> decode<PlanSettingsPayload>(text)
            is RowKey.Bank -> decode<BankPayload>(text)
            is RowKey.Card -> decode<CardPayload>(text)
            is RowKey.Category -> decode<CategoryPayload>(text)
            is RowKey.Installment -> decode<InstallmentPayload>(text)
            is RowKey.ClosedMonth, is RowKey.BillSkip, is RowKey.AllocationMark, is RowKey.BusinessClosedMonth, is RowKey.BusinessSkip ->
                PresencePayload()
            is RowKey.Income -> decode<IncomePayload>(text)
            is RowKey.Expense -> decode<ExpensePayload>(text)
            is RowKey.BillPayment -> decode<BillPaymentPayload>(text)
            is RowKey.MonthStatus, is RowKey.BusinessMonthStatus -> decode<MonthStatusPayload>(text)
            is RowKey.BusinessSettings -> decode<BusinessSettingsPayload>(text)
            is RowKey.BusinessCost -> decode<BusinessCostPayload>(text)
            is RowKey.BusinessIncome -> decode<BusinessIncomePayload>(text)
            is RowKey.BusinessWithdrawal -> decode<BusinessWithdrawalPayload>(text)
            is RowKey.BusinessPayment -> decode<BusinessPaymentPayload>(text)
            is RowKey.Proposal -> decode<ProposalPayload>(text)
            is RowKey.ConflictNotice -> decode<ConflictPayload>(text)
        }
    } catch (e: RuntimeException) {
        null
    }

    // ---- Chaves ----

    fun keyOf(e: PlanSettingsEntity) = "plan/${e.scope}/settings"
    fun keyOf(e: BankFixedCostEntity) = "plan/${e.scope}/bank/${e.id}"
    fun keyOf(e: CardFixedCostEntity) = "plan/${e.scope}/card/${e.id}"
    fun keyOf(e: VariableCategoryEntity) = "plan/${e.scope}/category/${e.id}"
    fun keyOf(e: InstallmentEntity) = "installment/${e.scope}/${e.id}"
    fun keyOf(e: ClosedMonthEntity) = "plan/${e.month}/closed"
    fun keyOf(e: IncomeEntryEntity) = "income/${e.id}"
    fun keyOf(e: ExpenseEntity) = "expense/${e.id}"
    fun keyOf(e: BillPaymentEntity) = "bill_payment/${e.month}/${e.fixedCostId}"
    fun keyOf(e: BillSkipEntity) = "bill_skip/${e.month}/${e.fixedCostId}"
    fun keyOf(e: AllocationMarkEntity) = "allocation_mark/${e.month}/${e.kind.name}"
    fun keyOf(e: MonthStatusEntity) = "month_status/${e.month}"
    fun keyOf(e: BusinessPlanSettingsEntity) = "business/plan/${e.scope}/settings"
    fun keyOf(e: BusinessCostEntity) = "business/plan/${e.scope}/cost/${e.id}"
    fun keyOf(e: BusinessClosedMonthEntity) = "business/plan/${e.month}/closed"
    fun keyOf(e: BusinessIncomeEntryEntity) = "business/income/${e.id}"
    fun keyOf(e: BusinessWithdrawalEntity) = "business/withdrawal/${e.id}"
    fun keyOf(e: BusinessPaymentEntity) = "business/payment/${e.month}/${e.costId}"
    fun keyOf(e: BusinessSkipEntity) = "business/skip/${e.month}/${e.costId}"
    fun keyOf(e: BusinessMonthStatusEntity) = "business/month_status/${e.month}"
    fun keyOf(e: ProposalEntity) = e.key
    fun keyOf(e: ConflictNoticeEntity) = e.key

    /** Nulo para chave de prefixo desconhecido (versão futura) ou malformada: quem aplica ignora. */
    fun parseKey(key: String): RowKey? = try {
        val p = key.split('/', limit = 4)
        when (p[0]) {
            "plan" -> when {
                p.size == 3 && p[2] == "settings" && validScope(p[1]) -> RowKey.PlanSettings(p[1])
                p.size == 3 && p[2] == "closed" -> RowKey.ClosedMonth(YearMonth.parse(p[1]))
                p.size == 4 && validScope(p[1]) && p[3].isNotEmpty() -> when (p[2]) {
                    "bank" -> RowKey.Bank(p[1], p[3])
                    "card" -> RowKey.Card(p[1], p[3])
                    "category" -> RowKey.Category(p[1], p[3])
                    else -> null
                }
                else -> null
            }
            "installment" -> {
                val q = key.split('/', limit = 3)
                if (q.size == 3 && validScope(q[1]) && q[2].isNotEmpty()) RowKey.Installment(q[1], q[2]) else null
            }
            "income" -> idAfter(key, "income/")?.let { RowKey.Income(it) }
            "expense" -> idAfter(key, "expense/")?.let { RowKey.Expense(it) }
            "bill_payment", "bill_skip" -> {
                val q = key.split('/', limit = 3)
                if (q.size != 3 || q[2].isEmpty()) null
                else if (p[0] == "bill_payment") RowKey.BillPayment(YearMonth.parse(q[1]), q[2])
                else RowKey.BillSkip(YearMonth.parse(q[1]), q[2])
            }
            "allocation_mark" -> if (p.size == 3) RowKey.AllocationMark(YearMonth.parse(p[1]), AllocationKind.valueOf(p[2])) else null
            "month_status" -> if (p.size == 2) RowKey.MonthStatus(YearMonth.parse(p[1])) else null
            "business" -> parseBusinessKey(key.removePrefix("business/"))
            "proposal" -> if (key.length > "proposal/".length) RowKey.Proposal(key) else null
            "conflict" -> if (key.length > "conflict/".length) RowKey.ConflictNotice(key) else null
            else -> null
        }
    } catch (e: RuntimeException) { // data ou enum inválidos
        null
    }

    /** Chave da PJ já sem o prefixo "business/". */
    private fun parseBusinessKey(rest: String): RowKey? {
        val p = rest.split('/', limit = 4)
        return when (p[0]) {
            "plan" -> when {
                p.size == 3 && p[2] == "settings" && validScope(p[1]) -> RowKey.BusinessSettings(p[1])
                p.size == 3 && p[2] == "closed" -> RowKey.BusinessClosedMonth(YearMonth.parse(p[1]))
                p.size == 4 && p[2] == "cost" && validScope(p[1]) && p[3].isNotEmpty() -> RowKey.BusinessCost(p[1], p[3])
                else -> null
            }
            "income" -> idAfter(rest, "income/")?.let { RowKey.BusinessIncome(it) }
            "withdrawal" -> idAfter(rest, "withdrawal/")?.let { RowKey.BusinessWithdrawal(it) }
            "payment" -> {
                val q = rest.split('/', limit = 3)
                if (q.size == 3 && q[2].isNotEmpty()) RowKey.BusinessPayment(YearMonth.parse(q[1]), q[2]) else null
            }
            "skip" -> {
                val q = rest.split('/', limit = 3)
                if (q.size == 3 && q[2].isNotEmpty()) RowKey.BusinessSkip(YearMonth.parse(q[1]), q[2]) else null
            }
            "month_status" -> if (p.size == 2) RowKey.BusinessMonthStatus(YearMonth.parse(p[1])) else null
            else -> null
        }
    }

    private fun validScope(scope: String) = scope == SCOPE_CURRENT || runCatching { YearMonth.parse(scope) }.isSuccess
    private fun idAfter(key: String, prefix: String) = key.removePrefix(prefix).takeIf { it.isNotEmpty() }

    // ---- Linha -> registro ----

    private fun record(key: String, kind: RecordKind, sync: SyncMeta, payload: () -> String) =
        SyncRecord(key, kind, sync.hlc, sync.baseHlc, sync.deleted, if (sync.deleted) null else payload())

    fun record(e: PlanSettingsEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) {
        encode(PlanSettingsPayload(e.plannedIncomeName, e.plannedIncome, e.offeringBasisPointsOfIncome, e.savings, e.leisure, e.cashReserve, e.closingDay))
    }
    fun record(e: BankFixedCostEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) { encode(BankPayload(e.name, e.amount, e.day, e.position)) }
    fun record(e: CardFixedCostEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) { encode(CardPayload(e.name, e.amount, e.position)) }
    fun record(e: VariableCategoryEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) { encode(CategoryPayload(e.name, e.planned, e.position)) }
    fun record(e: InstallmentEntity) = record(keyOf(e), RecordKind.INSTALLMENT, e.sync) {
        encode(InstallmentPayload(e.name, e.amount, e.firstMonth.toString(), e.totalCount, e.position))
    }
    fun record(e: ClosedMonthEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) { encode(PresencePayload()) }
    fun record(e: IncomeEntryEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(IncomePayload(e.name, e.amount, e.date.toString())) }
    fun record(e: ExpenseEntity) = record(keyOf(e), RecordKind.DATA, e.sync) {
        encode(ExpensePayload(e.name, e.amount, e.date.toString(), e.categoryId, e.method.name))
    }
    fun record(e: BillPaymentEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(BillPaymentPayload(e.amount, e.date.toString())) }
    fun record(e: BillSkipEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(PresencePayload()) }
    fun record(e: AllocationMarkEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(PresencePayload()) }
    fun record(e: MonthStatusEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(MonthStatusPayload(e.incomeComplete)) }
    fun record(e: BusinessPlanSettingsEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) {
        encode(
            BusinessSettingsPayload(
                e.openingCash, e.currency.name, e.plannedIncome, e.plannedRate, e.taxBasisPointsOfNotes,
                e.grossProLabore, e.inssBasisPointsOfProLabore, e.titheEnabled, e.plannedRateSetAt,
            ),
        )
    }
    fun record(e: BusinessCostEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) {
        encode(BusinessCostPayload(e.name, e.amount, e.inBrl, e.day, e.elective, e.position))
    }
    fun record(e: BusinessClosedMonthEntity) = record(keyOf(e), RecordKind.PLAN, e.sync) { encode(PresencePayload()) }
    fun record(e: BusinessIncomeEntryEntity) = record(keyOf(e), RecordKind.DATA, e.sync) {
        encode(BusinessIncomePayload(e.name, e.amount, e.noteRate, e.date.toString()))
    }
    fun record(e: BusinessWithdrawalEntity) = record(keyOf(e), RecordKind.DATA, e.sync) {
        encode(BusinessWithdrawalPayload(e.name, e.amount, e.brlAmount, e.date.toString()))
    }
    fun record(e: BusinessPaymentEntity) = record(keyOf(e), RecordKind.DATA, e.sync) {
        encode(BusinessPaymentPayload(e.amount, e.brlAmount, e.date.toString()))
    }
    fun record(e: BusinessSkipEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(PresencePayload()) }
    fun record(e: BusinessMonthStatusEntity) = record(keyOf(e), RecordKind.DATA, e.sync) { encode(MonthStatusPayload(e.incomeComplete)) }
    fun record(e: ProposalEntity) = record(keyOf(e), RecordKind.PROPOSAL, e.sync) {
        encode(ProposalPayload(e.targetKey, e.proposerDeviceId, e.proposerName, e.proposalBaseHlc?.encode(), e.proposalDeleted, e.payload, e.status.name))
    }
    fun record(e: ConflictNoticeEntity) = record(keyOf(e), RecordKind.DATA, e.sync) {
        encode(
            ConflictPayload(
                e.recordKey, e.kind.name, e.winnerHlc.encode(), e.winnerDeleted, e.winnerPayload,
                e.loserHlc.encode(), e.loserDeleted, e.loserPayload, e.resolved,
            ),
        )
    }

    // ---- Registro -> linha ----

    /**
     * Linha correspondente a [record] (com dirty = false, hlc/baseHlc/deleted do registro), ou nulo se a chave
     * é desconhecida. [existing] é a linha local da mesma chave, se houver: uma lápide mantém o conteúdo dela;
     * sem linha local, o conteúdo é um marcador (a linha nunca aparece, por causa de `deleted`).
     * Lança exceção se o payload de um registro vivo estiver ilegível.
     */
    fun toEntity(record: SyncRecord, existing: SyncedRow<*>?, nowMillis: Long): SyncedRow<*>? {
        val rowKey = parseKey(record.key) ?: return null
        val meta = SyncMeta(record.hlc, record.baseHlc, record.deleted, dirty = false)

        @Suppress("UNCHECKED_CAST")
        fun <E : SyncedRow<E>, P> build(placeholder: () -> E, content: (P) -> E, payload: (String) -> P): E =
            if (record.deleted) ((existing as E?) ?: placeholder()).withSync(meta)
            else content(payload(record.payload!!)).withSync(meta)

        return when (rowKey) {
            is RowKey.PlanSettings -> build(
                { PlanSettingsEntity(rowKey.scope, "", 0, 0, 0, 0, 0, null, meta) },
                { p: PlanSettingsPayload ->
                    PlanSettingsEntity(rowKey.scope, p.plannedIncomeName, p.plannedIncome, p.offeringBasisPointsOfIncome, p.savings, p.leisure, p.cashReserve, p.closingDay, meta)
                },
            ) { decode(it) }
            is RowKey.Bank -> build(
                { BankFixedCostEntity(rowKey.scope, rowKey.id, "", 0, null, 0, meta) },
                { p: BankPayload -> BankFixedCostEntity(rowKey.scope, rowKey.id, p.name, p.amount, p.day, p.position, meta) },
            ) { decode(it) }
            is RowKey.Card -> build(
                { CardFixedCostEntity(rowKey.scope, rowKey.id, "", 0, 0, meta) },
                { p: CardPayload -> CardFixedCostEntity(rowKey.scope, rowKey.id, p.name, p.amount, p.position, meta) },
            ) { decode(it) }
            is RowKey.Category -> build(
                { VariableCategoryEntity(rowKey.scope, rowKey.id, "", 0, 0, meta) },
                { p: CategoryPayload -> VariableCategoryEntity(rowKey.scope, rowKey.id, p.name, p.planned, p.position, meta) },
            ) { decode(it) }
            is RowKey.Installment -> build(
                { InstallmentEntity(rowKey.scope, rowKey.id, "", 0, YearMonth.of(1970, 1), null, 0, meta) },
                { p: InstallmentPayload ->
                    InstallmentEntity(rowKey.scope, rowKey.id, p.name, p.amount, YearMonth.parse(p.firstMonth), p.totalCount, p.position, meta)
                },
            ) { decode(it) }
            is RowKey.ClosedMonth -> build(
                { ClosedMonthEntity(rowKey.month, nowMillis, meta) },
                { _: PresencePayload -> ((existing as ClosedMonthEntity?)?.copy(sync = meta)) ?: ClosedMonthEntity(rowKey.month, nowMillis, meta) },
            ) { decode(it) }
            is RowKey.Income -> build(
                { IncomeEntryEntity(rowKey.id, "", 0, LocalDate.EPOCH, meta) },
                { p: IncomePayload -> IncomeEntryEntity(rowKey.id, p.name, p.amount, LocalDate.parse(p.date), meta) },
            ) { decode(it) }
            is RowKey.Expense -> build(
                { ExpenseEntity(rowKey.id, "", 0, LocalDate.EPOCH, "", PaymentMethod.CARD, meta) },
                { p: ExpensePayload -> ExpenseEntity(rowKey.id, p.name, p.amount, LocalDate.parse(p.date), p.categoryId, PaymentMethod.valueOf(p.method), meta) },
            ) { decode(it) }
            is RowKey.BillPayment -> build(
                { BillPaymentEntity(rowKey.month, rowKey.fixedCostId, 0, LocalDate.EPOCH, meta) },
                { p: BillPaymentPayload -> BillPaymentEntity(rowKey.month, rowKey.fixedCostId, p.amount, LocalDate.parse(p.date), meta) },
            ) { decode(it) }
            is RowKey.BillSkip -> build(
                { BillSkipEntity(rowKey.month, rowKey.fixedCostId, meta) },
                { _: PresencePayload -> BillSkipEntity(rowKey.month, rowKey.fixedCostId, meta) },
            ) { decode(it) }
            is RowKey.AllocationMark -> build(
                { AllocationMarkEntity(rowKey.month, rowKey.allocation, meta) },
                { _: PresencePayload -> AllocationMarkEntity(rowKey.month, rowKey.allocation, meta) },
            ) { decode(it) }
            is RowKey.MonthStatus -> build(
                { MonthStatusEntity(rowKey.month, false, meta) },
                { p: MonthStatusPayload -> MonthStatusEntity(rowKey.month, p.incomeComplete, meta) },
            ) { decode(it) }
            is RowKey.BusinessSettings -> build(
                { BusinessPlan().settingsEntity(rowKey.scope, 0) },
                { p: BusinessSettingsPayload ->
                    BusinessPlanSettingsEntity(
                        rowKey.scope, p.openingCash, BusinessCurrency.valueOf(p.currency), p.plannedIncome, p.plannedRate, p.taxBasisPointsOfNotes,
                        p.grossProLabore, p.inssBasisPointsOfProLabore, p.titheEnabled, p.plannedRateSetAt, meta,
                    )
                },
            ) { decode(it) }
            is RowKey.BusinessCost -> build(
                { BusinessCostEntity(rowKey.scope, rowKey.id, "", 0, false, null, false, 0, meta) },
                { p: BusinessCostPayload -> BusinessCostEntity(rowKey.scope, rowKey.id, p.name, p.amount, p.inBrl, p.day, p.elective, p.position, meta) },
            ) { decode(it) }
            is RowKey.BusinessClosedMonth -> build(
                { BusinessClosedMonthEntity(rowKey.month, nowMillis, meta) },
                { _: PresencePayload -> (existing as BusinessClosedMonthEntity?) ?: BusinessClosedMonthEntity(rowKey.month, nowMillis, meta) },
            ) { decode(it) }
            is RowKey.BusinessIncome -> build(
                { BusinessIncomeEntryEntity(rowKey.id, "", 0, 0, LocalDate.EPOCH, meta) },
                { p: BusinessIncomePayload -> BusinessIncomeEntryEntity(rowKey.id, p.name, p.amount, p.noteRate, LocalDate.parse(p.date), meta) },
            ) { decode(it) }
            is RowKey.BusinessWithdrawal -> build(
                { BusinessWithdrawalEntity(rowKey.id, "", 0, 0, LocalDate.EPOCH, meta) },
                { p: BusinessWithdrawalPayload -> BusinessWithdrawalEntity(rowKey.id, p.name, p.amount, p.brlAmount, LocalDate.parse(p.date), meta) },
            ) { decode(it) }
            is RowKey.BusinessPayment -> build(
                { BusinessPaymentEntity(rowKey.month, rowKey.costId, 0, null, LocalDate.EPOCH, meta) },
                { p: BusinessPaymentPayload -> BusinessPaymentEntity(rowKey.month, rowKey.costId, p.amount, p.brlAmount, LocalDate.parse(p.date), meta) },
            ) { decode(it) }
            is RowKey.BusinessSkip -> build(
                { BusinessSkipEntity(rowKey.month, rowKey.costId, meta) },
                { _: PresencePayload -> BusinessSkipEntity(rowKey.month, rowKey.costId, meta) },
            ) { decode(it) }
            is RowKey.BusinessMonthStatus -> build(
                { BusinessMonthStatusEntity(rowKey.month, false, meta) },
                { p: MonthStatusPayload -> BusinessMonthStatusEntity(rowKey.month, p.incomeComplete, meta) },
            ) { decode(it) }
            is RowKey.Proposal -> build(
                { ProposalEntity(rowKey.key, "", "", "", null, true, null, ProposalStatus.PENDING, meta) },
                { p: ProposalPayload ->
                    ProposalEntity(
                        rowKey.key, p.targetKey, p.proposerDeviceId, p.proposerName, p.proposalBaseHlc?.let(Hlc::parse), p.proposalDeleted,
                        p.payload, ProposalStatus.valueOf(p.status), meta,
                    )
                },
            ) { decode(it) }
            is RowKey.ConflictNotice -> build(
                { ConflictNoticeEntity(rowKey.key, "", RecordKind.DATA, Hlc.MIN, true, null, Hlc.MIN, true, null, true, meta) },
                { p: ConflictPayload ->
                    ConflictNoticeEntity(
                        rowKey.key, p.recordKey, RecordKind.valueOf(p.kind), Hlc.parse(p.winnerHlc), p.winnerDeleted, p.winnerPayload,
                        Hlc.parse(p.loserHlc), p.loserDeleted, p.loserPayload, p.resolved, meta,
                    )
                },
            ) { decode(it) }
        }
    }

    /** O registro pode ser aplicado: chave conhecida e payload legível. */
    fun isApplicable(record: SyncRecord): Boolean =
        runCatching { toEntity(record, null, 0) != null }.getOrDefault(false)
}
