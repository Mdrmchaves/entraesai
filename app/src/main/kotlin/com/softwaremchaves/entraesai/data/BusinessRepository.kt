package com.softwaremchaves.entraesai.data

import androidx.room.withTransaction
import com.softwaremchaves.entraesai.data.backup.BusinessBackupDto
import com.softwaremchaves.entraesai.data.backup.BusinessClosedMonthDto
import com.softwaremchaves.entraesai.data.backup.MonthStatusDto
import com.softwaremchaves.entraesai.data.backup.decodeBusinessPlan
import com.softwaremchaves.entraesai.data.backup.encodeBusinessPlan
import com.softwaremchaves.entraesai.data.backup.toDomain
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.BusinessClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.BusinessDao
import com.softwaremchaves.entraesai.data.db.BusinessMonthStatusEntity
import com.softwaremchaves.entraesai.data.db.BusinessSettingsEntity
import com.softwaremchaves.entraesai.data.db.businessPlanOf
import com.softwaremchaves.entraesai.data.db.costEntities
import com.softwaremchaves.entraesai.data.db.toDomain
import com.softwaremchaves.entraesai.data.db.toEntity
import com.softwaremchaves.entraesai.data.db.withPlan
import com.softwaremchaves.entraesai.domain.BusinessBooks
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessMonth
import com.softwaremchaves.entraesai.domain.BusinessMonthData
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessSkip
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.TITHE_ID
import com.softwaremchaves.entraesai.domain.referenceRate
import com.softwaremchaves.entraesai.domain.rollover
import com.softwaremchaves.entraesai.domain.withCurrency
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Porta de entrada para os dados da PJ. Mês da PJ é o mês do calendário. Escritas aceitam o mês
 * aberto e os fechados; o resto lança NotEditableException.
 */
class BusinessRepository(private val db: AppDatabase) {
    private val dao = db.businessDao()

    // ---------- Leitura ----------

    private data class Structure(
        val settings: BusinessSettingsEntity?,
        val plan: BusinessPlan?,
        val closed: List<Pair<YearMonth, BusinessPlan>>,
    )

    private val structure: Flow<Structure> = combine(
        dao.observeSettings(),
        dao.observeCosts(),
        dao.observeClosedMonths(),
    ) { settings, costs, closed ->
        Structure(
            settings,
            settings?.let { businessPlanOf(it, costs) },
            closed.map { it.month to decodeBusinessPlan(it.planJson) },
        )
    }

    private val entries: Flow<List<BusinessMonthData>> = combine(
        dao.observeIncomeEntries(),
        dao.observeWithdrawals(),
        dao.observePayments(),
        dao.observeSkips(),
        dao.observeMonthStatuses(),
    ) { income, withdrawals, payments, skips, statuses ->
        val incomeByMonth = income.map { it.toDomain() }.groupBy { YearMonth.from(it.date) }
        val withdrawalsByMonth = withdrawals.map { it.toDomain() }.groupBy { YearMonth.from(it.date) }
        val paymentsByMonth = payments.map { it.toDomain() }.groupBy { it.month }
        val skipsByMonth = skips.map { it.toDomain() }.groupBy { it.month }
        val complete = statuses.associate { it.month to it.incomeComplete }
        (incomeByMonth.keys + withdrawalsByMonth.keys + paymentsByMonth.keys + skipsByMonth.keys + complete.keys).map { month ->
            BusinessMonthData(
                month = month,
                incomeEntries = incomeByMonth[month].orEmpty(),
                incomeComplete = complete[month] ?: false,
                withdrawals = withdrawalsByMonth[month].orEmpty(),
                payments = paymentsByMonth[month].orEmpty(),
                skips = skipsByMonth[month].orEmpty(),
            )
        }
    }

    /** Nulo até a PJ ser ligada pela primeira vez. */
    val books: Flow<BusinessBooks?> = combine(structure, entries) { s, data ->
        val settings = s.settings ?: return@combine null
        val byMonth = data.associateBy { it.month }
        fun dataOf(month: YearMonth) = byMonth[month] ?: BusinessMonthData(month)
        // O filtro cobre o instante da virada em que as tabelas ainda não emitiram juntas.
        val closed = s.closed
            .filter { (month, _) -> month < settings.openMonth }
            .map { (month, plan) -> BusinessMonth(plan, dataOf(month), isOpen = false) }
        val open = BusinessMonth(s.plan!!, dataOf(settings.openMonth), isOpen = true)
        BusinessBooks(settings.enabled, settings.openingCash, closed + open)
    }.distinctUntilChanged()

    val enabled: Flow<Boolean> = books.map { it?.enabled ?: false }.distinctUntilChanged()

    // ---------- Ligar, desligar e virada ----------

    /** Virada de mês; não faz nada se a PJ está desligada ou nunca foi ligada. */
    suspend fun start(today: LocalDate, now: Instant = Instant.now()) = db.withTransaction<Unit> {
        val settings = dao.settings()
        if (settings != null && settings.enabled) {
            val turn = rollover(settings.openMonth, today, null)
            if (turn.monthsToClose.isNotEmpty()) {
                close(turn.monthsToClose, now)
                dao.upsertSettings(settings.copy(openMonth = turn.openMonth))
            }
        }
    }

    /**
     * Desligar só muda a chave. Religar em outro mês fecha o antigo aberto só se ele tem lançamento e
     * pula os meses desligados: eles não podem gerar custos no caixa.
     */
    suspend fun setEnabled(enabled: Boolean, today: LocalDate, now: Instant = Instant.now()) = db.withTransaction<Unit> {
        val settings = dao.settings()
        val current = YearMonth.from(today)
        when {
            settings == null -> if (enabled) create(current)
            settings.enabled == enabled -> Unit
            enabled && settings.openMonth < current -> {
                if (!isEmpty(settings.openMonth)) close(listOf(settings.openMonth), now)
                dao.upsertSettings(settings.copy(enabled = true, openMonth = current))
            }
            else -> dao.upsertSettings(settings.copy(enabled = enabled))
        }
    }

    private suspend fun create(openMonth: YearMonth) {
        val plan = BusinessPlan()
        val settings = BusinessSettingsEntity(
            enabled = true,
            openMonth = openMonth,
            openingCash = 0,
            currency = plan.currency,
            plannedIncome = plan.plannedIncome,
            plannedRate = plan.plannedRate,
            taxBasisPointsOfNotes = plan.taxBasisPointsOfNotes,
            grossProLabore = plan.grossProLabore,
            inssBasisPointsOfProLabore = plan.inssBasisPointsOfProLabore,
            titheEnabled = plan.titheEnabled,
        )
        dao.upsertSettings(settings)
    }

    /** Grava o snapshot do plano atual para cada mês (usar dentro de transação). */
    private suspend fun close(months: List<YearMonth>, now: Instant) {
        val planJson = encodeBusinessPlan(currentPlan())
        dao.upsertClosedMonths(months.map { BusinessClosedMonthEntity(it, planJson, now.toEpochMilli()) })
    }

    private suspend fun isEmpty(month: YearMonth): Boolean =
        dao.entryCount(month, month.atDay(1), month.atEndOfMonth()) == 0

    // ---------- Escrita: mês aberto ou fechado; nunca futuro ----------

    private suspend fun requireSettings(): BusinessSettingsEntity =
        dao.settings() ?: throw NotEditableException("A PJ ainda não foi ligada.")

    private suspend fun requireEditable(month: YearMonth): BusinessSettingsEntity {
        val settings = requireSettings()
        val open = settings.openMonth
        if (month.isAfter(open)) throw NotEditableException("Ainda não dá para lançar em $month: o mês aberto é $open.")
        if (month != open && dao.closedMonth(month) == null) throw NotEditableException("O mês $month não existe no app.")
        return settings
    }

    private fun requireInMonth(month: YearMonth, date: LocalDate) {
        val period = MonthPeriod.calendar(month)
        if (date !in period) throw DateOutsidePeriodException(period)
    }

    suspend fun saveIncomeEntry(month: YearMonth, entry: BusinessIncomeEntry) = db.withTransaction<Unit> {
        requireEditable(month)
        requireInMonth(month, entry.date)
        dao.upsertIncomeEntries(listOf(entry.toEntity()))
    }

    suspend fun deleteIncomeEntry(id: String) = dao.deleteIncomeEntry(id)

    suspend fun setIncomeComplete(month: YearMonth, complete: Boolean) = db.withTransaction<Unit> {
        requireEditable(month)
        dao.upsertMonthStatuses(listOf(BusinessMonthStatusEntity(month, complete)))
    }

    suspend fun saveWithdrawal(month: YearMonth, withdrawal: BusinessWithdrawal) = db.withTransaction<Unit> {
        requireEditable(month)
        requireInMonth(month, withdrawal.date)
        dao.upsertWithdrawals(listOf(withdrawal.toEntity()))
    }

    suspend fun deleteWithdrawal(id: String) = dao.deleteWithdrawal(id)

    /** Aceita datas até o fim do 2º mês seguinte: o imposto vence depois do mês a que se refere. Apaga a dispensa, se houver. */
    suspend fun pay(payment: BusinessPayment) = db.withTransaction<Unit> {
        requireEditable(payment.month)
        val first = payment.month.atDay(1)
        val last = payment.month.plusMonths(2).atEndOfMonth()
        if (payment.date < first || payment.date > last) {
            throw NotEditableException("A data precisa estar entre ${first.dayAndMonth()} e ${last.dayAndMonth()}.")
        }
        dao.upsertPayments(listOf(payment.toEntity()))
        dao.deleteSkip(payment.month, payment.costId)
    }

    suspend fun undoPayment(month: YearMonth, costId: String) = dao.deletePayment(month, costId)

    /** Dispensa (ou volta a cobrar) um custo só em [month]. Dispensar apaga o pagamento do mês, se houver. */
    suspend fun setCostSkipped(month: YearMonth, costId: String, skipped: Boolean) = db.withTransaction<Unit> {
        requireEditable(month)
        if (costId == TITHE_ID) throw NotEditableException("O dízimo não se dispensa: desligue no Plano.")
        if (skipped) {
            dao.deletePayment(month, costId)
            dao.upsertSkips(listOf(BusinessSkip(month, costId).toEntity()))
        } else {
            dao.deleteSkip(month, costId)
        }
    }

    /**
     * Mês aberto: altera o plano atual, que vale também para os próximos. Mês fechado: altera só o
     * snapshot dele. A moeda só muda por [changeCurrency].
     */
    suspend fun updatePlan(month: YearMonth, change: (BusinessPlan) -> BusinessPlan) = db.withTransaction<Unit> {
        val settings = requireEditable(month)
        val closed = if (month == settings.openMonth) null else dao.closedMonth(month)
        val before = closed?.let { decodeBusinessPlan(it.planJson) } ?: currentPlan()
        val after = change(before)
        if (after.currency != before.currency) throw NotEditableException("A moeda não muda por aqui.")
        if (closed != null) {
            dao.upsertClosedMonths(listOf(closed.copy(planJson = encodeBusinessPlan(after))))
        } else {
            replacePlan(settings, after)
        }
        // Custo removido não pode deixar pagamento nem dispensa órfãos no mês editado; os outros meses não mudam.
        val kept = (after.operationalCosts + after.electiveCosts).map { it.id }
        (before.operationalCosts + before.electiveCosts)
            .filter { it.id !in kept }
            .forEach {
                dao.deletePayment(month, it.id)
                dao.deleteSkip(month, it.id)
            }
    }

    /** Troca a moeda principal (só com o mês aberto sem lançamentos) e zera o caixa inicial. */
    suspend fun changeCurrency(new: BusinessCurrency) = db.withTransaction<Unit> {
        val settings = requireSettings()
        val plan = currentPlan()
        if (new != plan.currency) {
            val open = settings.openMonth
            if (!isEmpty(open)) {
                throw NotEditableException(
                    "Troque a moeda num mês sem lançamentos: o mês aberto já tem entradas, retiradas ou pagamentos.",
                )
            }
            // Mês sem lançamentos: a cotação de referência é a prevista.
            val rate = referenceRate(plan, BusinessMonthData(open))
            val hasForeignValues = plan.plannedIncome > 0 ||
                (plan.operationalCosts + plan.electiveCosts).any { !it.inBrl && it.amount > 0 }
            if (rate <= 0 && plan.isForeign && new == BusinessCurrency.BRL && hasForeignValues) {
                throw NotEditableException("Informe a cotação prevista antes de trocar para real: ela converte os valores.")
            }
            replacePlan(settings.copy(openingCash = 0), plan.withCurrency(new, rate))
        }
    }

    suspend fun setOpeningCash(amount: Long) = db.withTransaction<Unit> {
        dao.upsertSettings(requireSettings().copy(openingCash = amount))
    }

    private suspend fun replacePlan(settings: BusinessSettingsEntity, plan: BusinessPlan) {
        dao.upsertSettings(settings.withPlan(plan))
        dao.deleteCosts()
        dao.insertCosts(plan.costEntities())
    }

    private suspend fun currentPlan(): BusinessPlan = businessPlanOf(dao.settings()!!, dao.costs())
}

private fun LocalDate.dayAndMonth() = "%02d/%02d".format(dayOfMonth, monthValue)

// ---------- Backup (chamado pelo BudgetRepository, dentro da transação dele) ----------

/** Nulo se a PJ nunca foi ligada. */
internal suspend fun exportBusiness(dao: BusinessDao): BusinessBackupDto? {
    val settings = dao.settings() ?: return null
    return BusinessBackupDto(
        enabled = settings.enabled,
        openMonth = settings.openMonth.toString(),
        openingCash = settings.openingCash,
        plan = businessPlanOf(settings, dao.costs()).toDto(),
        incomeEntries = dao.allIncomeEntries().map { it.toDomain().toDto() },
        withdrawals = dao.allWithdrawals().map { it.toDomain().toDto() },
        payments = dao.allPayments().map { it.toDomain().toDto() },
        skips = dao.allSkips().map { it.toDomain().toDto() },
        monthStatuses = dao.allMonthStatuses().map { MonthStatusDto(it.month.toString(), it.incomeComplete) },
        closedMonths = dao.closedMonths().map {
            BusinessClosedMonthDto(
                it.month.toString(),
                decodeBusinessPlan(it.planJson).toDto(),
                Instant.ofEpochMilli(it.closedAtEpochMillis).toString(),
            )
        },
    )
}

/**
 * Plano, chave e caixa inicial vêm do arquivo; o resto é mesclado. Vale o mês aberto mais recente: com a PJ desligada
 * o do aparelho fica parado, e mantê-lo descartaria os meses fechados do arquivo.
 */
internal suspend fun importBusiness(dao: BusinessDao, backup: BusinessBackupDto) {
    val fileOpen = YearMonth.parse(backup.openMonth)
    val current = dao.settings()
    val open = current?.let { maxOf(it.openMonth, fileOpen) } ?: fileOpen
    // O mês aberto do aparelho ficou para trás: fecha com o plano daqui (o do arquivo, se houver, substitui abaixo).
    if (current != null && current.openMonth < open) {
        val old = current.openMonth
        if (dao.entryCount(old, old.atDay(1), old.atEndOfMonth()) > 0) {
            val planJson = encodeBusinessPlan(businessPlanOf(current, dao.costs()))
            dao.upsertClosedMonths(listOf(BusinessClosedMonthEntity(old, planJson, Instant.now().toEpochMilli())))
        }
    }
    val plan = backup.plan.toDomain()
    dao.upsertSettings(
        BusinessSettingsEntity(
            enabled = backup.enabled,
            openMonth = open,
            openingCash = backup.openingCash,
            currency = plan.currency,
            plannedIncome = plan.plannedIncome,
            plannedRate = plan.plannedRate,
            taxBasisPointsOfNotes = plan.taxBasisPointsOfNotes,
            grossProLabore = plan.grossProLabore,
            inssBasisPointsOfProLabore = plan.inssBasisPointsOfProLabore,
            titheEnabled = plan.titheEnabled,
        ),
    )
    dao.deleteCosts()
    dao.insertCosts(plan.costEntities())
    dao.upsertIncomeEntries(backup.incomeEntries.map { it.toDomain().toEntity() })
    dao.upsertWithdrawals(backup.withdrawals.map { it.toDomain().toEntity() })
    dao.upsertPayments(backup.payments.map { it.toDomain().toEntity() })
    dao.upsertSkips(backup.skips.map { it.toDomain().toEntity() })
    dao.deletePaidSkips()
    dao.upsertMonthStatuses(backup.monthStatuses.map { BusinessMonthStatusEntity(YearMonth.parse(it.month), it.incomeComplete) })
    dao.upsertClosedMonths(
        backup.closedMonths
            .map {
                BusinessClosedMonthEntity(
                    YearMonth.parse(it.month),
                    encodeBusinessPlan(it.plan.toDomain()),
                    Instant.parse(it.closedAt).toEpochMilli(),
                )
            }
            .filter { it.month.isBefore(open) },
    )
    // O mês aberto do arquivo já passou neste aparelho: fecha com o plano do arquivo, ou os lançamentos sumiriam.
    val hasEntries = dao.entryCount(fileOpen, fileOpen.atDay(1), fileOpen.atEndOfMonth()) > 0
    if (fileOpen < open && hasEntries && dao.closedMonth(fileOpen) == null) {
        dao.upsertClosedMonths(listOf(BusinessClosedMonthEntity(fileOpen, encodeBusinessPlan(plan), Instant.now().toEpochMilli())))
    }
}
