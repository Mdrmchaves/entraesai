package com.softwaremchaves.entraesai.data

import androidx.room.withTransaction
import com.softwaremchaves.entraesai.data.backup.BACKUP_SCHEMA_VERSION
import com.softwaremchaves.entraesai.data.backup.BackupFile
import com.softwaremchaves.entraesai.data.backup.ClosedMonthDto
import com.softwaremchaves.entraesai.data.backup.MonthStatusDto
import com.softwaremchaves.entraesai.data.backup.decodeBackup
import com.softwaremchaves.entraesai.data.backup.encodeBackup
import com.softwaremchaves.entraesai.data.backup.toDomain
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.AppStateEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.SCOPE_CURRENT
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.bankFixedCostEntities
import com.softwaremchaves.entraesai.data.db.cardFixedCostEntities
import com.softwaremchaves.entraesai.data.db.installmentEntities
import com.softwaremchaves.entraesai.data.db.planOf
import com.softwaremchaves.entraesai.data.db.settingsEntity
import com.softwaremchaves.entraesai.data.db.toDomain
import com.softwaremchaves.entraesai.data.db.toEntity
import com.softwaremchaves.entraesai.data.db.variableCategoryEntities
import com.softwaremchaves.entraesai.data.sync.SyncClock
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.AllocationMark
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.BillSkip
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.installmentAddMonths
import com.softwaremchaves.entraesai.domain.installmentRemoveMonths
import com.softwaremchaves.entraesai.domain.withInstallment
import com.softwaremchaves.entraesai.domain.withoutInstallment
import com.softwaremchaves.entraesai.domain.MonthData
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.periodEnd
import com.softwaremchaves.entraesai.domain.periodOf
import com.softwaremchaves.entraesai.domain.rollover
import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Um mês pronto para os cálculos do :domain: plano do mês (snapshot se fechado) e o realizado. */
data class MonthState(val plan: Plan, val data: MonthData, val isOpen: Boolean, val closedAt: Instant?) {
    val month: YearMonth get() = data.month
    val period: MonthPeriod get() = data.period
}

data class ImportSummary(val incomeEntries: Int, val expenses: Int, val billPayments: Int, val closedMonths: Int)

/** Escrita recusada (mês futuro, inexistente ou mudança proibida). Mensagem pronta para a tela. */
open class NotEditableException(message: String) : IllegalStateException(message)

class DateOutsidePeriodException(val period: MonthPeriod) :
    NotEditableException("A data precisa estar entre ${period.start.dmy()} e ${period.end.dmy()}.")

private fun LocalDate.dmy() = "%02d/%02d".format(dayOfMonth, monthValue)

/**
 * Como uma linha é gravada (decisão 8): [put] devolve a linha a gravar (ou nulo se nada muda) e
 * [drop] a lápide de uma linha que saiu (ou nulo se não deve sumir).
 */
private interface WritePolicy {
    suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E?
    suspend fun <E : SyncedRow<E>> drop(existing: E): E?
}

/**
 * Única porta de entrada para os dados. Leituras são Flows (a UI se atualiza sozinha);
 * escritas são suspend e aceitam o mês aberto e os fechados (com data dentro do período).
 *
 * Por baixo (v4): toda linha tem metadados de sync. Editar grava hlc novo, baseHlc = versão anterior e dirty = 1;
 * excluir grava uma lápide; gravar o mesmo conteúdo que já existe não grava nada. O plano é gravado item a item,
 * com escopo ("current" ou o mês). Leituras ignoram lápides.
 */
class BudgetRepository(
    private val db: AppDatabase,
    /** Avisa o agendador do sync depois de cada escrita local (default: nada; o app não pareado não muda). */
    private val onLocalChange: () -> Unit = {},
) {
    private val dao = db.budgetDao()
    private val clock = SyncClock(dao)

    /** Transação de escrita; só depois do commit avisa que há o que sincronizar. */
    private suspend fun <T> write(block: suspend () -> T): T = db.withTransaction { block() }.also { onLocalChange() }

    // ---------- Política de gravação ----------

    /** Edição do usuário (ou importação de backup): hlc novo, suja, sem regravar o que não mudou. */
    private val edit = object : WritePolicy {
        override suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E? {
            if (existing != null && !existing.sync.deleted && existing.withSync(SyncMeta.NONE) == content.withSync(SyncMeta.NONE)) return null
            return content.withSync(SyncMeta(clock.tick(), existing?.sync?.hlc, deleted = false, dirty = true))
        }

        override suspend fun <E : SyncedRow<E>> drop(existing: E): E? =
            if (existing.sync.deleted) null
            else existing.withSync(SyncMeta(clock.tick(), existing.sync.hlc, deleted = true, dirty = true))
    }

    /**
     * Seed (dirty = false) e fechamento automático de mês (dirty = true): hlc mínimo, para nunca vencerem uma edição
     * real, e só se a linha ainda não existe (a versão do servidor pode ter chegado antes; apagada, não ressuscita).
     */
    private fun insertOnly(dirty: Boolean) = object : WritePolicy {
        override suspend fun <E : SyncedRow<E>> put(existing: E?, content: E): E? =
            if (existing != null) null else content.withSync(SyncMeta(Hlc.MIN, baseHlc = null, deleted = false, dirty = dirty))

        override suspend fun <E : SyncedRow<E>> drop(existing: E): E? = null
    }

    private suspend fun <E : SyncedRow<E>> put(policy: WritePolicy, existing: E?, content: E, upsert: suspend (List<E>) -> Unit) {
        policy.put(existing, content)?.let { upsert(listOf(it)) }
    }

    private suspend fun <E : SyncedRow<E>> drop(policy: WritePolicy, existing: E?, upsert: suspend (List<E>) -> Unit) {
        if (existing != null) policy.drop(existing)?.let { upsert(listOf(it)) }
    }

    /** Diff item a item: novo ou mudado grava, sumido vira lápide, igual não faz nada. */
    private suspend fun <E : SyncedRow<E>> putList(
        policy: WritePolicy,
        existing: List<E>,
        wanted: List<E>,
        id: (E) -> String,
        upsert: suspend (List<E>) -> Unit,
    ) {
        val byId = existing.associateBy(id)
        val wantedIds = wanted.mapTo(HashSet(), id)
        val out = ArrayList<E>()
        wanted.forEach { policy.put(byId[id(it)], it)?.let(out::add) }
        existing.filter { id(it) !in wantedIds }.forEach { policy.drop(it)?.let(out::add) }
        if (out.isNotEmpty()) upsert(out)
    }

    /**
     * Chamar na abertura do app: cria o seed na primeira vez e faz a virada de mês
     * (fecha os meses que ficaram para trás copiando o plano atual para o escopo de cada mês).
     */
    suspend fun start(today: LocalDate, now: Instant = Instant.now()): YearMonth = write {
        if (dao.appState() == null) seed()
        val state = dao.appState()!!
        val turn = rollover(state.openMonth, today, currentPlan().closingDay)
        if (turn.monthsToClose.isNotEmpty()) {
            val plan = currentPlan()
            val copy = insertOnly(dirty = true)
            for (month in turn.monthsToClose) {
                writePlan(month.toString(), plan, copy)
                put(copy, dao.closedMonthRow(month), ClosedMonthEntity(month, now.toEpochMilli(), SyncMeta.NONE)) { dao.upsertClosedMonths(it) }
            }
            dao.upsertAppState(AppStateEntity(openMonth = turn.openMonth))
        }
        turn.openMonth
    }

    private suspend fun seed() {
        val baseline = insertOnly(dirty = false)
        writePlan(SCOPE_CURRENT, Seed.plan, baseline)
        Seed.incomeEntries.forEach { put(baseline, dao.incomeEntryRow(it.id), it.toEntity()) { rows -> dao.upsertIncomeEntries(rows) } }
        Seed.expenses.forEach { put(baseline, dao.expenseRow(it.id), it.toEntity()) { rows -> dao.upsertExpenses(rows) } }
        put(baseline, dao.monthStatusRow(Seed.month), MonthStatusEntity(Seed.month, Seed.INCOME_COMPLETE, SyncMeta.NONE)) { dao.upsertMonthStatuses(it) }
        dao.upsertAppState(AppStateEntity(openMonth = Seed.month))
    }

    // ---------- Leitura ----------

    val openMonth: Flow<YearMonth> = dao.observeAppState().filterNotNull().map { it.openMonth }

    private fun planFlow(scope: String): Flow<Plan?> = combine(
        dao.observePlanSettings(scope),
        dao.observeBankFixedCosts(scope),
        dao.observeCardFixedCosts(scope),
        dao.observeInstallments(scope),
        dao.observeVariableCategories(scope),
    ) { settings, bank, card, installments, categories -> settings?.let { planOf(it, bank, card, installments, categories) } }

    /** Plano atual (vale para o mês aberto e os futuros). */
    val plan: Flow<Plan> = planFlow(SCOPE_CURRENT).filterNotNull()

    /** Meses navegáveis: os fechados e o aberto, do mais antigo ao mais novo. */
    val monthList: Flow<List<YearMonth>> = combine(dao.observeClosedMonthList(), openMonth) { closed, open ->
        (closed + open).distinct().sorted()
    }

    private data class MonthHeader(val plan: Plan, val period: MonthPeriod, val isOpen: Boolean, val closedAt: Instant?)

    /**
     * Estado de qualquer mês navegável (aberto ou fechado); nulo se o mês não existe no app.
     * O plano é o do escopo do mês (fechado) ou o atual (aberto); o período depende do fechamento do mês anterior.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun monthState(month: YearMonth): Flow<MonthState?> {
        val previous = month.minusMonths(1)
        return combine(
            dao.observeAppState().filterNotNull(),
            plan,
            dao.observeClosedMonth(month),
            planFlow(month.toString()),
            combine(dao.observeClosedMonth(previous), dao.observePlanSettings(previous.toString())) { closed, settings ->
                if (closed != null && settings != null) periodEnd(previous, settings.closingDay) else null
            },
        ) { state, current, closed, closedPlan, previousEnd ->
            val isOpen = state.openMonth == month
            val monthPlan = if (isOpen) current else closedPlan.takeIf { closed != null }
            monthPlan?.let {
                val closedAt = closed?.let { c -> Instant.ofEpochMilli(c.closedAtEpochMillis) }
                MonthHeader(it, periodOf(month, it.closingDay, previousEnd), isOpen, closedAt)
            }
        }.distinctUntilChanged().flatMapLatest { header ->
            if (header == null) {
                flowOf(null)
            } else {
                monthData(header.period).map { MonthState(header.plan, it, header.isOpen, header.closedAt) }
            }
        }
    }

    private fun monthData(period: MonthPeriod): Flow<MonthData> {
        val month = period.month
        return combine(
            dao.observeIncomeEntries(period.start, period.end),
            dao.observeExpenses(period.start, period.end),
            dao.observeBillPayments(month),
            dao.observeAllocationMarks(month),
            dao.observeMonthStatus(month),
        ) { entries, expenses, payments, marks, status ->
            MonthData(
                month = month,
                incomeEntries = entries.map { it.toDomain() },
                incomeComplete = status?.incomeComplete ?: false,
                expenses = expenses.map { it.toDomain() },
                billPayments = payments.map { it.toDomain() },
                allocationMarks = marks.map { it.toDomain() },
                period = period,
            )
        }.combine(dao.observeBillSkips(month)) { data, skips -> data.copy(billSkips = skips.map { it.toDomain() }) }
    }

    // flatMapLatest: quando o mês aberto muda, troca a consulta pela do novo mês.
    @OptIn(ExperimentalCoroutinesApi::class)
    val openMonthState: Flow<MonthState> = openMonth.flatMapLatest { monthState(it).filterNotNull() }

    /** Nomes já usados em lançamentos, do mais recente para o mais antigo (sugestões no Lançar). */
    val expenseNames: Flow<List<String>> = dao.observeExpenseNames()

    /** "Nome repetido sugere a categoria da última vez." */
    suspend fun suggestedCategoryFor(name: String): String? =
        name.trim().takeIf { it.isNotEmpty() }?.let { dao.lastExpenseNamed(it)?.categoryId }

    // ---------- Escrita: mês aberto ou fechado (decisão 1); nunca futuro ----------

    /** Período de um mês existente, lido direto do banco (usar dentro de transação). */
    private suspend fun periodFor(month: YearMonth): MonthPeriod {
        val open = dao.appState()!!.openMonth
        if (month.isAfter(open)) throw NotEditableException("Ainda não dá para lançar em $month: o mês aberto é $open.")
        val plan = if (month == open) {
            currentPlan()
        } else {
            closedPlan(month) ?: throw NotEditableException("O mês $month não existe no app.")
        }
        val previous = month.minusMonths(1)
        val previousEnd = closedPlan(previous)?.let { periodEnd(previous, it.closingDay) }
        return periodOf(month, plan.closingDay, previousEnd)
    }

    private suspend fun requireEditable(month: YearMonth, date: LocalDate? = null) {
        val period = periodFor(month)
        if (date != null && date !in period) throw DateOutsidePeriodException(period)
    }

    suspend fun saveExpense(month: YearMonth, expense: Expense) = write {
        requireEditable(month, expense.date)
        put(edit, dao.expenseRow(expense.id), expense.toEntity()) { dao.upsertExpenses(it) }
    }

    suspend fun deleteExpense(expense: Expense) = write {
        drop(edit, dao.expenseRow(expense.id)) { dao.upsertExpenses(it) }
    }

    suspend fun saveIncomeEntry(month: YearMonth, entry: IncomeEntry) = write {
        requireEditable(month, entry.date)
        put(edit, dao.incomeEntryRow(entry.id), entry.toEntity()) { dao.upsertIncomeEntries(it) }
    }

    suspend fun deleteIncomeEntry(entry: IncomeEntry) = write {
        drop(edit, dao.incomeEntryRow(entry.id)) { dao.upsertIncomeEntries(it) }
    }

    suspend fun setIncomeComplete(month: YearMonth, complete: Boolean) = write {
        requireEditable(month)
        put(edit, dao.monthStatusRow(month), MonthStatusEntity(month, complete, SyncMeta.NONE)) { dao.upsertMonthStatuses(it) }
    }

    /** Pagar põe lápide na dispensa do mesmo (mês, conta), se houver. */
    suspend fun payBill(payment: BillPayment) = write {
        requireEditable(payment.month, payment.date)
        drop(edit, dao.billSkipRow(payment.month, payment.fixedCostId)) { dao.upsertBillSkips(it) }
        put(edit, dao.billPaymentRow(payment.month, payment.fixedCostId), payment.toEntity()) { dao.upsertBillPayments(it) }
    }

    /** Dispensa (ou volta a cobrar) uma conta fixa só em [month]. Dispensar põe lápide no pagamento do mês, se houver. */
    suspend fun setBillSkipped(month: YearMonth, fixedCostId: String, skipped: Boolean) = write {
        requireEditable(month)
        if (skipped) {
            drop(edit, dao.billPaymentRow(month, fixedCostId)) { dao.upsertBillPayments(it) }
            put(edit, dao.billSkipRow(month, fixedCostId), BillSkip(month, fixedCostId).toEntity()) { dao.upsertBillSkips(it) }
        } else {
            drop(edit, dao.billSkipRow(month, fixedCostId)) { dao.upsertBillSkips(it) }
        }
    }

    suspend fun undoBillPayment(month: YearMonth, fixedCostId: String) = write {
        drop(edit, dao.billPaymentRow(month, fixedCostId)) { dao.upsertBillPayments(it) }
    }

    suspend fun setAllocationMark(month: YearMonth, kind: AllocationKind, marked: Boolean) = write {
        requireEditable(month)
        val existing = dao.allocationMarkRow(month, kind)
        if (marked) put(edit, existing, AllocationMark(month, kind).toEntity()) { dao.upsertAllocationMarks(it) }
        else drop(edit, existing) { dao.upsertAllocationMarks(it) }
    }

    /** Salva o plano atual inteiro (é pequeno; a ordem das listas vira a posição). Meses fechados não mudam. */
    suspend fun savePlan(plan: Plan) = write { writePlan(SCOPE_CURRENT, plan, edit) }

    /**
     * Lê o plano do mês, aplica [change] e salva numa transação (edições seguidas não se atropelam).
     * Mês aberto: altera o plano atual, que vale também para os próximos. Mês fechado: altera só o
     * plano do escopo dele; o dia de fechamento de mês fechado não muda (criaria buraco entre os meses).
     */
    suspend fun updatePlan(month: YearMonth, change: (Plan) -> Plan) = write {
        periodFor(month) // valida que o mês existe e não é futuro
        if (month == dao.appState()!!.openMonth) {
            writePlan(SCOPE_CURRENT, change(currentPlan()), edit)
        } else {
            val before = closedPlan(month)!!
            val after = change(before)
            if (after.closingDay != before.closingDay) {
                throw NotEditableException("O dia de fechamento de um mês fechado não pode mudar.")
            }
            writePlan(month.toString(), after, edit)
        }
    }

    /**
     * Cadastra uma compra parcelada lançada em [month]. Em mês fechado ela também entra nos
     * fechados seguintes em que cobra e no plano atual (ver installmentAddMonths).
     * Devolve os meses alterados, em ordem.
     */
    suspend fun addInstallment(month: YearMonth, installment: Installment): List<YearMonth> = write {
        periodFor(month)
        val open = dao.appState()!!.openMonth
        val closed = dao.closedMonths()
        val targets = installmentAddMonths(installment, month, closed.map { it.month } + open, open)
        rewritePlans(targets, open) { it.withInstallment(installment) }
        targets
    }

    /** Remove a parcela de [month] e de todos os meses seguintes, incluindo o plano atual. Devolve os meses alterados. */
    suspend fun removeInstallment(month: YearMonth, id: String): List<YearMonth> = write {
        periodFor(month)
        val open = dao.appState()!!.openMonth
        val closed = dao.closedMonths()
        val targets = installmentRemoveMonths(month, closed.map { it.month } + open, open)
        rewritePlans(targets, open) { it.withoutInstallment(id) }
        targets
    }

    // O diff por item faz com que só as linhas de parcela dos meses afetados sejam regravadas.
    private suspend fun rewritePlans(months: List<YearMonth>, open: YearMonth, change: (Plan) -> Plan) {
        for (month in months) {
            if (month == open) {
                writePlan(SCOPE_CURRENT, change(currentPlan()), edit)
            } else {
                closedPlan(month)?.let { writePlan(month.toString(), change(it), edit) }
            }
        }
    }

    /** Grava o plano de um escopo item a item (nada de apagar a tabela inteira). */
    private suspend fun writePlan(scope: String, plan: Plan, policy: WritePolicy) {
        put(policy, dao.planSettingsRow(scope), plan.settingsEntity(scope)) { dao.upsertPlanSettings(it) }
        putList(policy, dao.bankFixedCostsAll(scope), plan.bankFixedCostEntities(scope), { it.id }) { dao.upsertBankFixedCosts(it) }
        putList(policy, dao.cardFixedCostsAll(scope), plan.cardFixedCostEntities(scope), { it.id }) { dao.upsertCardFixedCosts(it) }
        putList(policy, dao.installmentsAll(scope), plan.installmentEntities(scope), { it.id }) { dao.upsertInstallments(it) }
        putList(policy, dao.variableCategoriesAll(scope), plan.variableCategoryEntities(scope), { it.id }) { dao.upsertVariableCategories(it) }
    }

    private suspend fun planOfScope(scope: String): Plan? = dao.planSettings(scope)?.let {
        planOf(it, dao.bankFixedCosts(scope), dao.cardFixedCosts(scope), dao.installments(scope), dao.variableCategories(scope))
    }

    private suspend fun currentPlan(): Plan = planOfScope(SCOPE_CURRENT)!!

    /** Plano do mês fechado; nulo se o mês não está fechado (ou ainda sem plano). */
    private suspend fun closedPlan(month: YearMonth): Plan? =
        if (dao.closedMonth(month) == null) null else planOfScope(month.toString())

    // ---------- Backup ----------

    suspend fun exportBackup(now: Instant = Instant.now()): String = db.withTransaction {
        val file = BackupFile(
            schemaVersion = BACKUP_SCHEMA_VERSION,
            exportedAt = now.toString(),
            openMonth = dao.appState()!!.openMonth.toString(),
            plan = currentPlan().toDto(),
            incomeEntries = dao.allIncomeEntries().map { it.toDomain().toDto() },
            expenses = dao.allExpenses().map { it.toDomain().toDto() },
            billPayments = dao.allBillPayments().map { it.toDomain().toDto() },
            billSkips = dao.allBillSkips().map { it.toDomain().toDto() },
            allocationMarks = dao.allAllocationMarks().map { it.toDomain().toDto() },
            monthStatuses = dao.allMonthStatuses().map { MonthStatusDto(it.month.toString(), it.incomeComplete) },
            closedMonths = dao.closedMonths().mapNotNull {
                planOfScope(it.month.toString())?.let { plan ->
                    ClosedMonthDto(it.month.toString(), plan.toDto(), Instant.ofEpochMilli(it.closedAtEpochMillis).toString())
                }
            },
        )
        encodeBackup(file)
    }

    /**
     * Restaura um backup. O plano é substituído pelo do arquivo; lançamentos, entradas, pagamentos,
     * marcações e meses fechados são mesclados por id/chave (reimportar não duplica; o que só existe
     * no aparelho fica). Tudo passa pelos caminhos normais de gravação (hlc novo, dirty = 1, o que não mudou
     * não é regravado) e a decisão 9 (categorias) é aplicada ao que vem de backups antigos.
     * Lança BackupFormatException com mensagem para a tela se o arquivo for inválido.
     */
    suspend fun importBackup(text: String): ImportSummary {
        val file = decodeBackup(text) // valida tudo antes de abrir a transação
        val revision = Seed.categoryRevision
        return write {
            val open = dao.appState()!!.openMonth
            writePlan(SCOPE_CURRENT, revision.apply(file.plan.toDomain()), edit)
            file.incomeEntries.map { it.toDomain() }.forEach {
                put(edit, dao.incomeEntryRow(it.id), it.toEntity()) { rows -> dao.upsertIncomeEntries(rows) }
            }
            file.expenses.map { revision.apply(it.toDomain()) }.forEach {
                put(edit, dao.expenseRow(it.id), it.toEntity()) { rows -> dao.upsertExpenses(rows) }
            }
            file.billPayments.map { it.toDomain() }.forEach {
                put(edit, dao.billPaymentRow(it.month, it.fixedCostId), it.toEntity()) { rows -> dao.upsertBillPayments(rows) }
            }
            file.billSkips.map { it.toDomain() }.forEach {
                put(edit, dao.billSkipRow(it.month, it.fixedCostId), it.toEntity()) { rows -> dao.upsertBillSkips(rows) }
            }
            file.allocationMarks.map { it.toDomain() }.forEach {
                put(edit, dao.allocationMarkRow(it.month, it.kind), it.toEntity()) { rows -> dao.upsertAllocationMarks(rows) }
            }
            file.monthStatuses.forEach {
                val month = YearMonth.parse(it.month)
                put(edit, dao.monthStatusRow(month), MonthStatusEntity(month, it.incomeComplete, SyncMeta.NONE)) { rows -> dao.upsertMonthStatuses(rows) }
            }
            // Só meses anteriores ao aberto daqui; o mês aberto continua editável.
            val closed = file.closedMonths.filter { YearMonth.parse(it.month).isBefore(open) }
            for (cm in closed) {
                val month = YearMonth.parse(cm.month)
                writePlan(month.toString(), revision.apply(cm.plan.toDomain()), edit)
                val closedAt = Instant.parse(cm.closedAt).toEpochMilli()
                val existing = dao.closedMonthRow(month)
                if (existing != null && !existing.sync.deleted) {
                    // O horário de fechamento é só local: acompanha o backup sem virar edição.
                    if (existing.closedAtEpochMillis != closedAt) dao.upsertClosedMonths(listOf(existing.copy(closedAtEpochMillis = closedAt)))
                } else {
                    put(edit, existing, ClosedMonthEntity(month, closedAt, SyncMeta.NONE)) { dao.upsertClosedMonths(it) }
                }
            }
            ImportSummary(file.incomeEntries.size, file.expenses.size, file.billPayments.size, closed.size)
        }
    }
}
