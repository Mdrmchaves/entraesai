package com.softwaremchaves.entraesai.data

import androidx.room.withTransaction
import com.softwaremchaves.entraesai.data.backup.BACKUP_SCHEMA_VERSION
import com.softwaremchaves.entraesai.data.backup.BackupFile
import com.softwaremchaves.entraesai.data.backup.ClosedMonthDto
import com.softwaremchaves.entraesai.data.backup.MonthStatusDto
import com.softwaremchaves.entraesai.data.backup.decodeBackup
import com.softwaremchaves.entraesai.data.backup.decodePlan
import com.softwaremchaves.entraesai.data.backup.encodeBackup
import com.softwaremchaves.entraesai.data.backup.encodePlan
import com.softwaremchaves.entraesai.data.backup.toDomain
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.AppStateEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.bankFixedCostEntities
import com.softwaremchaves.entraesai.data.db.cardFixedCostEntities
import com.softwaremchaves.entraesai.data.db.installmentEntities
import com.softwaremchaves.entraesai.data.db.planOf
import com.softwaremchaves.entraesai.data.db.settingsEntity
import com.softwaremchaves.entraesai.data.db.toDomain
import com.softwaremchaves.entraesai.data.db.toEntity
import com.softwaremchaves.entraesai.data.db.variableCategoryEntities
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
 * Única porta de entrada para os dados. Leituras são Flows (a UI se atualiza sozinha);
 * escritas são suspend e aceitam o mês aberto e os fechados (com data dentro do período).
 */
class BudgetRepository(private val db: AppDatabase) {
    private val dao = db.budgetDao()

    /**
     * Chamar na abertura do app: cria o seed na primeira vez e faz a virada de mês
     * (fecha os meses que ficaram para trás com o plano atual como snapshot).
     */
    suspend fun start(today: LocalDate, now: Instant = Instant.now()): YearMonth = db.withTransaction {
        if (dao.appState() == null) seed()
        val state = dao.appState()!!
        val turn = rollover(state.openMonth, today, currentPlan().closingDay)
        if (turn.monthsToClose.isNotEmpty()) {
            val planJson = encodePlan(currentPlan())
            dao.upsertClosedMonths(turn.monthsToClose.map { ClosedMonthEntity(it, planJson, now.toEpochMilli()) })
            dao.upsertAppState(AppStateEntity(openMonth = turn.openMonth))
        }
        turn.openMonth
    }

    private suspend fun seed() {
        replacePlan(Seed.plan)
        dao.upsertIncomeEntries(Seed.incomeEntries.map { it.toEntity() })
        dao.upsertExpenses(Seed.expenses.map { it.toEntity() })
        dao.upsertMonthStatuses(listOf(MonthStatusEntity(Seed.month, Seed.INCOME_COMPLETE)))
        dao.upsertAppState(AppStateEntity(openMonth = Seed.month))
    }

    // ---------- Leitura ----------

    val openMonth: Flow<YearMonth> = dao.observeAppState().filterNotNull().map { it.openMonth }

    /** Plano atual (vale para o mês aberto e os futuros). */
    val plan: Flow<Plan> = combine(
        dao.observePlanSettings().filterNotNull(),
        dao.observeBankFixedCosts(),
        dao.observeCardFixedCosts(),
        dao.observeInstallments(),
        dao.observeVariableCategories(),
        ::planOf,
    )

    /** Meses navegáveis: os fechados e o aberto, do mais antigo ao mais novo. */
    val monthList: Flow<List<YearMonth>> = combine(dao.observeClosedMonthList(), openMonth) { closed, open ->
        (closed + open).distinct().sorted()
    }

    private data class MonthHeader(val plan: Plan, val period: MonthPeriod, val isOpen: Boolean, val closedAt: Instant?)

    /**
     * Estado de qualquer mês navegável (aberto ou fechado); nulo se o mês não existe no app.
     * O plano é o snapshot (fechado) ou o atual (aberto); o período depende do fechamento do mês anterior.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun monthState(month: YearMonth): Flow<MonthState?> {
        val previous = month.minusMonths(1)
        return combine(
            dao.observeAppState().filterNotNull(),
            plan,
            dao.observeClosedMonth(month),
            dao.observeClosedMonth(previous),
        ) { state, current, closed, previousClosed ->
            val isOpen = state.openMonth == month
            val monthPlan = if (isOpen) current else closed?.let { decodePlan(it.planJson) }
            monthPlan?.let {
                val previousEnd = previousClosed?.let { p -> periodEnd(previous, decodePlan(p.planJson).closingDay) }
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

    /** Estados dos meses fechados, do mais antigo ao mais novo; lista vazia sem nenhum. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val closedMonthStates: Flow<List<MonthState>> = dao.observeClosedMonthList().distinctUntilChanged().flatMapLatest { months ->
        // combine de lista vazia não emite.
        if (months.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(months.sorted().map { monthState(it).filterNotNull() }) { it.toList() }
        }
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
            dao.closedMonth(month)?.let { decodePlan(it.planJson) } ?: throw NotEditableException("O mês $month não existe no app.")
        }
        val previous = month.minusMonths(1)
        val previousEnd = dao.closedMonth(previous)?.let { periodEnd(previous, decodePlan(it.planJson).closingDay) }
        return periodOf(month, plan.closingDay, previousEnd)
    }

    private suspend fun requireEditable(month: YearMonth, date: LocalDate? = null) {
        val period = periodFor(month)
        if (date != null && date !in period) throw DateOutsidePeriodException(period)
    }

    suspend fun saveExpense(month: YearMonth, expense: Expense) = db.withTransaction {
        requireEditable(month, expense.date)
        dao.upsertExpenses(listOf(expense.toEntity()))
    }

    suspend fun deleteExpense(expense: Expense) = dao.deleteExpense(expense.id)

    suspend fun saveIncomeEntry(month: YearMonth, entry: IncomeEntry) = db.withTransaction {
        requireEditable(month, entry.date)
        dao.upsertIncomeEntries(listOf(entry.toEntity()))
    }

    suspend fun deleteIncomeEntry(entry: IncomeEntry) = dao.deleteIncomeEntry(entry.id)

    suspend fun setIncomeComplete(month: YearMonth, complete: Boolean) = db.withTransaction {
        requireEditable(month)
        dao.upsertMonthStatuses(listOf(MonthStatusEntity(month, complete)))
    }

    /** Pagar tira a dispensa do mesmo (mês, conta), se houver. */
    suspend fun payBill(payment: BillPayment) = db.withTransaction {
        requireEditable(payment.month, payment.date)
        dao.deleteBillSkip(payment.month, payment.fixedCostId)
        dao.upsertBillPayments(listOf(payment.toEntity()))
    }

    /** Dispensa (ou volta a cobrar) uma conta fixa só em [month]. Dispensar apaga o pagamento do mês, se houver. */
    suspend fun setBillSkipped(month: YearMonth, fixedCostId: String, skipped: Boolean) = db.withTransaction {
        requireEditable(month)
        if (skipped) {
            dao.deleteBillPayment(month, fixedCostId)
            dao.upsertBillSkips(listOf(BillSkip(month, fixedCostId).toEntity()))
        } else {
            dao.deleteBillSkip(month, fixedCostId)
        }
    }

    suspend fun undoBillPayment(month: YearMonth, fixedCostId: String) = dao.deleteBillPayment(month, fixedCostId)

    suspend fun setAllocationMark(month: YearMonth, kind: AllocationKind, marked: Boolean) = db.withTransaction {
        requireEditable(month)
        if (marked) dao.upsertAllocationMarks(listOf(AllocationMark(month, kind).toEntity()))
        else dao.deleteAllocationMark(month, kind)
    }

    /** Salva o plano atual inteiro (é pequeno; a ordem das listas vira a posição). Meses fechados não mudam. */
    suspend fun savePlan(plan: Plan) = db.withTransaction { replacePlan(plan) }

    /**
     * Lê o plano do mês, aplica [change] e salva numa transação (edições seguidas não se atropelam).
     * Mês aberto: altera o plano atual, que vale também para os próximos. Mês fechado: altera só o
     * snapshot dele; o dia de fechamento de mês fechado não muda (criaria buraco entre os meses).
     */
    suspend fun updatePlan(month: YearMonth, change: (Plan) -> Plan) = db.withTransaction {
        periodFor(month) // valida que o mês existe e não é futuro
        if (month == dao.appState()!!.openMonth) {
            replacePlan(change(currentPlan()))
        } else {
            val closed = dao.closedMonth(month)!!
            val before = decodePlan(closed.planJson)
            val after = change(before)
            if (after.closingDay != before.closingDay) {
                throw NotEditableException("O dia de fechamento de um mês fechado não pode mudar.")
            }
            dao.upsertClosedMonths(listOf(closed.copy(planJson = encodePlan(after))))
        }
    }

    /**
     * Cadastra uma compra parcelada lançada em [month]. Em mês fechado ela também entra nos
     * fechados seguintes em que cobra e no plano atual (ver installmentAddMonths).
     * Devolve os meses alterados, em ordem.
     */
    suspend fun addInstallment(month: YearMonth, installment: Installment): List<YearMonth> = db.withTransaction {
        periodFor(month)
        val open = dao.appState()!!.openMonth
        val closed = dao.closedMonths()
        val targets = installmentAddMonths(installment, month, closed.map { it.month } + open, open)
        rewritePlans(targets, closed, open) { it.withInstallment(installment) }
        targets
    }

    /** Remove a parcela de [month] e de todos os meses seguintes, incluindo o plano atual. Devolve os meses alterados. */
    suspend fun removeInstallment(month: YearMonth, id: String): List<YearMonth> = db.withTransaction {
        periodFor(month)
        val open = dao.appState()!!.openMonth
        val closed = dao.closedMonths()
        val targets = installmentRemoveMonths(month, closed.map { it.month } + open, open)
        rewritePlans(targets, closed, open) { it.withoutInstallment(id) }
        targets
    }

    private suspend fun rewritePlans(months: List<YearMonth>, closed: List<ClosedMonthEntity>, open: YearMonth, change: (Plan) -> Plan) {
        val changed = closed.filter { it.month in months }.map { it.copy(planJson = encodePlan(change(decodePlan(it.planJson)))) }
        if (changed.isNotEmpty()) dao.upsertClosedMonths(changed)
        if (open in months) replacePlan(change(currentPlan()))
    }

    private suspend fun replacePlan(plan: Plan) {
        dao.upsertPlanSettings(plan.settingsEntity())
        dao.deleteBankFixedCosts(); dao.insertBankFixedCosts(plan.bankFixedCostEntities())
        dao.deleteCardFixedCosts(); dao.insertCardFixedCosts(plan.cardFixedCostEntities())
        dao.deleteInstallments(); dao.insertInstallments(plan.installmentEntities())
        dao.deleteVariableCategories(); dao.insertVariableCategories(plan.variableCategoryEntities())
    }

    private suspend fun currentPlan(): Plan = planOf(
        dao.planSettings()!!,
        dao.bankFixedCosts(),
        dao.cardFixedCosts(),
        dao.installments(),
        dao.variableCategories(),
    )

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
            closedMonths = dao.closedMonths().map {
                ClosedMonthDto(it.month.toString(), decodePlan(it.planJson).toDto(), Instant.ofEpochMilli(it.closedAtEpochMillis).toString())
            },
            business = exportBusiness(db.businessDao()),
        )
        encodeBackup(file)
    }

    /**
     * Restaura um backup. O plano é substituído pelo do arquivo; lançamentos, entradas, pagamentos,
     * marcações e meses fechados são mesclados por id/chave (reimportar não duplica; o que só existe
     * no aparelho fica). Lança BackupFormatException com mensagem para a tela se o arquivo for inválido.
     */
    suspend fun importBackup(text: String): ImportSummary {
        val file = decodeBackup(text) // valida tudo antes de abrir a transação
        return db.withTransaction {
            val open = dao.appState()!!.openMonth
            replacePlan(file.plan.toDomain())
            dao.upsertIncomeEntries(file.incomeEntries.map { it.toDomain().toEntity() })
            dao.upsertExpenses(file.expenses.map { it.toDomain().toEntity() })
            dao.upsertBillPayments(file.billPayments.map { it.toDomain().toEntity() })
            dao.upsertBillSkips(file.billSkips.map { it.toDomain().toEntity() })
            dao.upsertAllocationMarks(file.allocationMarks.map { it.toDomain().toEntity() })
            dao.upsertMonthStatuses(file.monthStatuses.map { MonthStatusEntity(YearMonth.parse(it.month), it.incomeComplete) })
            // Só meses anteriores ao aberto daqui; o mês aberto continua editável.
            val closed = file.closedMonths
                .map { ClosedMonthEntity(YearMonth.parse(it.month), encodePlan(it.plan.toDomain()), Instant.parse(it.closedAt).toEpochMilli()) }
                .filter { it.month.isBefore(open) }
            dao.upsertClosedMonths(closed)
            file.business?.let { importBusiness(db.businessDao(), it) }
            ImportSummary(file.incomeEntries.size, file.expenses.size, file.billPayments.size, closed.size)
        }
    }
}
