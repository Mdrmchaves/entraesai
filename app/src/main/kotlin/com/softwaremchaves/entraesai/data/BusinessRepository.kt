package com.softwaremchaves.entraesai.data

import com.softwaremchaves.entraesai.data.backup.BusinessBackupDto
import com.softwaremchaves.entraesai.data.backup.BusinessClosedMonthDto
import com.softwaremchaves.entraesai.data.backup.MonthStatusDto
import com.softwaremchaves.entraesai.data.backup.toDomain
import com.softwaremchaves.entraesai.data.backup.toDto
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.BusinessClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.BusinessCostEntity
import com.softwaremchaves.entraesai.data.db.BusinessMonthStatusEntity
import com.softwaremchaves.entraesai.data.db.BusinessPaymentEntity
import com.softwaremchaves.entraesai.data.db.BusinessPlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.BusinessStateEntity
import com.softwaremchaves.entraesai.data.db.BusinessWithdrawalEntity
import com.softwaremchaves.entraesai.data.db.SCOPE_CURRENT
import com.softwaremchaves.entraesai.data.db.SyncMeta
import com.softwaremchaves.entraesai.data.db.businessPlanOf
import com.softwaremchaves.entraesai.data.db.costEntities
import com.softwaremchaves.entraesai.data.db.settingsEntity
import com.softwaremchaves.entraesai.data.db.toDomain
import com.softwaremchaves.entraesai.data.db.toEntity
import com.softwaremchaves.entraesai.data.sync.RowKey
import com.softwaremchaves.entraesai.data.sync.SyncCodec
import com.softwaremchaves.entraesai.domain.BusinessBooks
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessIncomeEntry
import com.softwaremchaves.entraesai.domain.BusinessMonth
import com.softwaremchaves.entraesai.domain.BusinessMonthData
import com.softwaremchaves.entraesai.domain.BusinessPayment
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.domain.BusinessSkip
import com.softwaremchaves.entraesai.domain.BusinessWithdrawal
import com.softwaremchaves.entraesai.domain.CurrentRate
import com.softwaremchaves.entraesai.domain.INSS_ID
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.domain.RateConversion
import com.softwaremchaves.entraesai.domain.RateSource
import com.softwaremchaves.entraesai.domain.TAX_ID
import com.softwaremchaves.entraesai.domain.TITHE_ID
import com.softwaremchaves.entraesai.domain.currentRate
import com.softwaremchaves.entraesai.domain.effectiveRate
import com.softwaremchaves.entraesai.domain.rollover
import com.softwaremchaves.entraesai.domain.withCurrency
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Porta de entrada para os dados da PJ. Mês da PJ é o mês do calendário. Escritas aceitam o mês
 * aberto e os fechados; o resto lança NotEditableException. O plano e os lançamentos sincronizam pelas mesmas regras
 * do PF; a chave liga/desliga e o mês aberto (business_state) são de cada aparelho.
 */
class BusinessRepository(db: AppDatabase, onLocalChange: () -> Unit = {}) : SyncedRepository(db, onLocalChange) {
    private val dao = db.businessDao()

    // ---------- Leitura ----------

    private data class Structure(
        val state: BusinessStateEntity?,
        val settings: Map<String, BusinessPlanSettingsEntity>,
        val costs: Map<String, List<BusinessCostEntity>>,
        val closed: List<YearMonth>,
    ) {
        fun closedPlan(month: YearMonth): BusinessPlan? =
            settings[month.toString()]?.let { businessPlanOf(it, costs[month.toString()].orEmpty()) }

        /** Sem linha de configuração (PJ recém-ligada), valem os padrões; os custos podem já existir. */
        val current: BusinessPlan
            get() = businessPlanOf(settings[SCOPE_CURRENT] ?: defaultSettings, costs[SCOPE_CURRENT].orEmpty())
    }

    private val structure: Flow<Structure> = combine(
        dao.observeState(),
        dao.observePlanSettings(),
        dao.observeCosts(),
        dao.observeClosedMonths(),
    ) { state, settings, costs, closed ->
        Structure(state, settings.associateBy { it.scope }, costs.groupBy { it.scope }, closed.map { it.month })
    }

    /** Lançamentos por mês e as cotações que eles informam. */
    private data class Ledger(val months: List<BusinessMonthData>, val conversions: List<Conversion>)

    /** [month]: o mês do lançamento, que decide se ele é da moeda atual. */
    private data class Conversion(val month: YearMonth, val rate: RateConversion)

    private val ledger: Flow<Ledger> = combine(
        dao.observeIncomeEntries(),
        dao.observeWithdrawals(),
        dao.observePayments(),
        dao.observeSkips(),
        dao.observeMonthStatuses(),
    ) { income, withdrawals, payments, skips, statuses ->
        val conversions = conversionsOf(withdrawals, payments)
        val incomeByMonth = income.map { it.toDomain() }.groupBy { YearMonth.from(it.date) }
        val withdrawalsByMonth = withdrawals.map { it.toDomain() }.groupBy { YearMonth.from(it.date) }
        val paymentsByMonth = payments.map { it.toDomain() }.groupBy { it.month }
        val skipsByMonth = skips.map { it.toDomain() }.groupBy { it.month }
        val complete = statuses.associate { it.month to it.incomeComplete }
        val months = (incomeByMonth.keys + withdrawalsByMonth.keys + paymentsByMonth.keys + skipsByMonth.keys + complete.keys).map { month ->
            BusinessMonthData(
                month = month,
                incomeEntries = incomeByMonth[month].orEmpty(),
                incomeComplete = complete[month] ?: false,
                withdrawals = withdrawalsByMonth[month].orEmpty(),
                payments = paymentsByMonth[month].orEmpty(),
                skips = skipsByMonth[month].orEmpty(),
            )
        }
        Ledger(months, conversions)
    }

    /** Nulo até a PJ ser ligada neste aparelho pela primeira vez. */
    val books: Flow<BusinessBooks?> = combine(structure, ledger) { s, ledger ->
        val state = s.state ?: return@combine null
        val byMonth = ledger.months.associateBy { it.month }
        fun dataOf(month: YearMonth) = byMonth[month] ?: BusinessMonthData(month)
        // Meses fechados por outro aparelho podem chegar antes da virada daqui, ou antes do plano deles.
        val closed = s.closed.filter { it < state.openMonth }.mapNotNull { month ->
            s.closedPlan(month)?.let { BusinessMonth(it, dataOf(month), isOpen = false) }
        }
        val plan = s.current
        val currencies = closed.map { it.month to it.plan.currency } + (state.openMonth to plan.currency)
        val rate = rateOf(plan, currencies, ledger.conversions)
        val open = BusinessMonth(plan.copy(plannedRate = rate?.rate ?: plan.plannedRate), dataOf(state.openMonth), isOpen = true)
        BusinessBooks(state.enabled, s.settings[SCOPE_CURRENT]?.openingCash ?: 0, closed + open, rate)
    }.distinctUntilChanged()

    val enabled: Flow<Boolean> = dao.observeState().map { it?.enabled ?: false }.distinctUntilChanged()

    // ---------- Cotação vigente (a mesma conta para a tela e para as escritas) ----------

    /** Retiradas e pagamentos em real; a cotação da nota não participa. */
    private fun conversionsOf(withdrawals: List<BusinessWithdrawalEntity>, payments: List<BusinessPaymentEntity>): List<Conversion> =
        withdrawals.mapNotNull {
            val rate = effectiveRate(it.brlAmount, it.amount) ?: return@mapNotNull null
            val conversion = RateConversion(it.date, it.sync.hlc, SyncCodec.keyOf(it), rate, RateSource.WITHDRAWAL)
            Conversion(YearMonth.from(it.date), conversion)
        } + payments.mapNotNull {
            val rate = it.brlAmount?.let { brl -> effectiveRate(brl, it.amount) } ?: return@mapNotNull null
            Conversion(it.month, RateConversion(it.date, it.sync.hlc, SyncCodec.keyOf(it), rate, RateSource.PAYMENT))
        }

    /**
     * Cotação vigente do plano atual [plan]; nula em conta em real. [months]: a moeda de cada mês, do mais antigo ao
     * aberto. Só participam os meses seguidos, terminando no aberto, com a moeda atual.
     */
    private fun rateOf(plan: BusinessPlan, months: List<Pair<YearMonth, BusinessCurrency>>, conversions: List<Conversion>): CurrentRate? {
        if (!plan.isForeign) return null
        val same = months.takeLastWhile { it.second == plan.currency }.map { it.first }.toSet()
        val setAt = plan.plannedRateSetAt
        val typedDate = if (setAt > 0) Instant.ofEpochMilli(setAt).atZone(ZoneId.systemDefault()).toLocalDate() else null
        return currentRate(plan.plannedRate, setAt, typedDate, conversions.filter { it.month in same }.map { it.rate })
    }

    /** [rateOf] lida do banco. [closing]: mês que está sendo fechado agora, com a moeda de [plan]. */
    private suspend fun rateNow(plan: BusinessPlan, closing: YearMonth? = null): CurrentRate? {
        val open = requireState().openMonth
        val closed = (dao.allClosedMonths().map { it.month } + listOfNotNull(closing)).filter { it < open }.distinct().sorted()
        val currencies = closed.mapNotNull { month ->
            val currency = if (month == closing) plan.currency else dao.planSettings(month.toString())?.currency
            currency?.let { month to it }
        } + (open to plan.currency)
        return rateOf(plan, currencies, conversionsOf(dao.allWithdrawals(), dao.allPayments()))
    }

    /** O plano como fica guardado no mês fechado: com a cotação vigente. */
    private suspend fun frozen(plan: BusinessPlan, closing: YearMonth? = null): BusinessPlan =
        plan.copy(plannedRate = rateNow(plan, closing)?.rate ?: plan.plannedRate, plannedRateSetAt = 0)

    // ---------- Ligar, desligar e virada ----------

    /** Virada de mês; não faz nada se a PJ está desligada ou nunca foi ligada. */
    suspend fun start(today: LocalDate, now: Instant = Instant.now()) = write {
        val state = dao.state()
        if (state != null && state.enabled) {
            val turn = rollover(state.openMonth, today, null)
            if (turn.monthsToClose.isNotEmpty()) {
                val plan = frozen(currentPlan())
                turn.monthsToClose.forEach { close(it, plan, now.toEpochMilli()) }
                dao.upsertState(state.copy(openMonth = turn.openMonth))
            }
        }
    }

    /**
     * Desligar só muda a chave deste aparelho. Religar em outro mês fecha o antigo aberto só se ele tem lançamento e
     * pula os meses desligados: eles não podem gerar custos no caixa.
     */
    suspend fun setEnabled(enabled: Boolean, today: LocalDate, now: Instant = Instant.now()) = write {
        val state = dao.state()
        val current = YearMonth.from(today)
        when {
            state == null -> if (enabled) dao.upsertState(BusinessStateEntity(enabled = true, openMonth = current))
            state.enabled == enabled -> Unit
            enabled && state.openMonth < current -> {
                if (!isEmpty(state.openMonth)) close(state.openMonth, frozen(currentPlan()), now.toEpochMilli())
                dao.upsertState(state.copy(enabled = true, openMonth = current))
            }
            else -> dao.upsertState(state.copy(enabled = enabled))
        }
    }

    /**
     * Copia [plan] para o escopo do mês e o marca como fechado. Com hlc mínimo, como no PF: não vence nem apaga o
     * fechamento que outro aparelho já tenha feito.
     */
    private suspend fun close(month: YearMonth, plan: BusinessPlan, closedAtMillis: Long) {
        val copy = insertOnly(dirty = true)
        writePlan(month.toString(), plan, copy)
        put(copy, dao.closedMonthRow(month), BusinessClosedMonthEntity(month, closedAtMillis, SyncMeta.NONE)) { dao.upsertClosedMonths(it) }
    }

    private suspend fun isEmpty(month: YearMonth): Boolean =
        dao.entryCount(month, month.atDay(1), month.atEndOfMonth()) == 0

    // ---------- Escrita: mês aberto ou fechado; nunca futuro ----------

    private suspend fun requireState(): BusinessStateEntity =
        dao.state() ?: throw NotEditableException("A PJ ainda não foi ligada.")

    private suspend fun requireEditable(month: YearMonth): BusinessStateEntity {
        val state = requireState()
        val open = state.openMonth
        if (month.isAfter(open)) throw NotEditableException("Ainda não dá para lançar em $month: o mês aberto é $open.")
        if (month != open && closedPlan(month) == null) throw NotEditableException("O mês $month não existe no app.")
        return state
    }

    private fun requireInMonth(month: YearMonth, date: LocalDate) {
        val period = MonthPeriod.calendar(month)
        if (date !in period) throw DateOutsidePeriodException(period)
    }

    suspend fun saveIncomeEntry(month: YearMonth, entry: BusinessIncomeEntry) = write {
        requireEditable(month)
        requireInMonth(month, entry.date)
        put(edit, dao.incomeEntryRow(entry.id), entry.toEntity()) { dao.upsertIncomeEntries(it) }
    }

    suspend fun deleteIncomeEntry(id: String) = write { drop(edit, dao.incomeEntryRow(id)) { dao.upsertIncomeEntries(it) } }

    suspend fun setIncomeComplete(month: YearMonth, complete: Boolean) = write {
        requireEditable(month)
        put(edit, dao.monthStatusRow(month), BusinessMonthStatusEntity(month, complete, SyncMeta.NONE)) { dao.upsertMonthStatuses(it) }
    }

    suspend fun saveWithdrawal(month: YearMonth, withdrawal: BusinessWithdrawal) = write {
        requireEditable(month)
        requireInMonth(month, withdrawal.date)
        put(edit, dao.withdrawalRow(withdrawal.id), withdrawal.toEntity()) { dao.upsertWithdrawals(it) }
    }

    suspend fun deleteWithdrawal(id: String) = write { drop(edit, dao.withdrawalRow(id)) { dao.upsertWithdrawals(it) } }

    /** Aceita datas até o fim do 2º mês seguinte: o imposto vence depois do mês a que se refere. Apaga a dispensa, se houver. */
    suspend fun pay(payment: BusinessPayment) = write {
        requireEditable(payment.month)
        val first = payment.month.atDay(1)
        val last = payment.month.plusMonths(2).atEndOfMonth()
        if (payment.date < first || payment.date > last) {
            throw NotEditableException("A data precisa estar entre ${first.dayAndMonth()} e ${last.dayAndMonth()}.")
        }
        put(edit, dao.paymentRow(payment.month, payment.costId), payment.toEntity()) { dao.upsertPayments(it) }
        dropSkip(payment.month, payment.costId)
    }

    /** Dispensa (ou volta a cobrar) um custo só em [month]. Dispensar apaga o pagamento do mês, se houver. */
    suspend fun setCostSkipped(month: YearMonth, costId: String, skipped: Boolean) = write {
        requireEditable(month)
        if (costId == TITHE_ID) throw NotEditableException("O dízimo não se dispensa: desligue no Plano.")
        if (skipped) {
            dropPayment(month, costId)
            put(edit, dao.skipRow(month, costId), BusinessSkip(month, costId).toEntity()) { dao.upsertSkips(it) }
        } else {
            dropSkip(month, costId)
        }
    }

    suspend fun undoPayment(month: YearMonth, costId: String) = write { dropPayment(month, costId) }

    private suspend fun dropPayment(month: YearMonth, costId: String) =
        drop(edit, dao.paymentRow(month, costId)) { dao.upsertPayments(it) }

    private suspend fun dropSkip(month: YearMonth, costId: String) =
        drop(edit, dao.skipRow(month, costId)) { dao.upsertSkips(it) }

    private suspend fun dropPaymentAndSkip(month: YearMonth, costId: String) {
        dropPayment(month, costId)
        dropSkip(month, costId)
    }

    /**
     * Mês aberto: altera o plano atual, que vale também para os próximos. Mês fechado: altera só o
     * snapshot dele. A moeda só muda por [changeCurrency]. Num aparelho membro nada é gravado no plano:
     * devolve quantas propostas foram criadas (0 se nada mudou).
     */
    suspend fun updatePlan(month: YearMonth, change: (BusinessPlan) -> BusinessPlan): Int = write {
        val isOpen = month == requireEditable(month).openMonth
        val before = if (isOpen) currentPlan() else closedPlan(month)!!
        val after = change(before)
        if (after.currency != before.currency) throw NotEditableException("A moeda não muda por aqui.")
        // Custo removido não pode deixar pagamento nem dispensa órfãos no mês editado; os outros meses não mudam.
        // No membro a remoção é só proposta: eles saem quando o dono aprovar (ver dropEntriesOf).
        if (!isMember()) {
            val kept = (after.operationalCosts + after.electiveCosts).map { it.id }
            (before.operationalCosts + before.electiveCosts).filter { it.id !in kept }.forEach { dropPaymentAndSkip(month, it.id) }
        }
        writePlan(if (isOpen) SCOPE_CURRENT else month.toString(), after, edit)
    }

    /** O dono aprovou a remoção de um custo: apaga o pagamento e a dispensa dele no mês daquele plano. Dentro da transação de quem chama. */
    internal suspend fun dropEntriesOf(cost: RowKey.BusinessCost) {
        val month = if (cost.scope == SCOPE_CURRENT) dao.state()?.openMonth else YearMonth.parse(cost.scope)
        if (month != null) dropPaymentAndSkip(month, cost.id)
    }

    /**
     * Cotação digitada no Plano. No mês aberto vale até a próxima retirada ou pagamento em real; 0 volta ao automático.
     * No mês fechado corrige a guardada. Igual à vigente, não grava nada. Devolve as propostas, como [updatePlan].
     */
    suspend fun setPlannedRate(month: YearMonth, rate: Long, nowMillis: Long = System.currentTimeMillis()): Int = write {
        val isOpen = month == requireEditable(month).openMonth
        val before = if (isOpen) currentPlan() else closedPlan(month)!!
        val new = rate.coerceAtLeast(0)
        val shown = if (isOpen) rateNow(before)?.rate ?: before.plannedRate else before.plannedRate
        if (new == shown) return@write 0
        val after = before.copy(plannedRate = new, plannedRateSetAt = if (isOpen && new > 0) nowMillis else 0)
        writePlan(if (isOpen) SCOPE_CURRENT else month.toString(), after, edit)
    }

    /**
     * Troca a moeda principal (só com o mês aberto sem lançamentos) e zera o caixa inicial. Só o dono: a troca mexe em
     * vários itens de uma vez, e aprovar metade das propostas misturaria moedas.
     */
    suspend fun changeCurrency(new: BusinessCurrency) = write {
        val open = requireState().openMonth
        val plan = currentPlan()
        if (new != plan.currency) {
            if (isMember()) throw NotEditableException("Só o dono do orçamento troca a moeda da conta.")
            if (!isEmpty(open)) {
                throw NotEditableException(
                    "Troque a moeda num mês sem lançamentos: o mês aberto já tem entradas, retiradas ou pagamentos.",
                )
            }
            val current = plan.copy(plannedRate = rateNow(plan)?.rate ?: plan.plannedRate)
            writePlan(SCOPE_CURRENT, current.withCurrency(new), edit, openingCash = 0)
        }
    }

    /** Devolve quantas propostas foram criadas, como [updatePlan]. */
    suspend fun setOpeningCash(amount: Long): Int = write {
        requireState()
        writePlan(SCOPE_CURRENT, currentPlan(), edit, openingCash = amount)
    }

    /**
     * Grava o plano de um escopo item a item. [openingCash] nulo mantém o atual. Devolve quantas propostas criou (membro).
     * O plano atual que ainda não existe aqui e continua com os valores padrão não é gravado: viraria uma edição capaz de
     * vencer o plano de outro aparelho.
     */
    private suspend fun writePlan(scope: String, plan: BusinessPlan, policy: WritePolicy, openingCash: Long? = null): Int {
        val planPolicy = planPolicy(policy)
        val existing = dao.planSettingsRow(scope)
        val settings = plan.settingsEntity(scope, openingCash ?: existing?.openingCash ?: 0)
        if (existing != null || scope != SCOPE_CURRENT || settings != defaultSettings) {
            put(planPolicy, existing, settings) { dao.upsertPlanSettings(it) }
        }
        putList(planPolicy, dao.costsOfScope(scope), plan.costEntities(scope), { it.id }) { dao.upsertCosts(it) }
        return (planPolicy as? ProposePolicy)?.created ?: 0
    }

    private suspend fun planOfScope(scope: String): BusinessPlan? = dao.planSettings(scope)?.let { businessPlanOf(it, dao.costs(scope)) }

    private suspend fun currentPlan(): BusinessPlan =
        businessPlanOf(dao.planSettings(SCOPE_CURRENT) ?: defaultSettings, dao.costs(SCOPE_CURRENT))

    /** Plano do mês fechado; nulo se o mês não está fechado (ou ainda sem plano). */
    private suspend fun closedPlan(month: YearMonth): BusinessPlan? =
        if (dao.closedMonth(month) == null) null else planOfScope(month.toString())

    // ---------- Para o BudgetRepository: descrições do sync e backup (dentro da transação dele) ----------

    /** Moeda atual da conta, para escrever valores em propostas e conflitos. */
    internal suspend fun currency(): BusinessCurrency = currentPlan().currency

    /** Nomes dos itens da PJ pelo id, para descrever pagamentos. */
    internal suspend fun costNames(): Map<String, String> = currentPlan().let { plan ->
        (plan.operationalCosts + plan.electiveCosts).associate { it.id to it.name } +
            mapOf(TAX_ID to "Imposto", INSS_ID to "INSS", TITHE_ID to "Dízimo")
    }

    /** Nulo se a PJ nunca foi ligada neste aparelho. */
    internal suspend fun exportBackup(): BusinessBackupDto? {
        val state = dao.state() ?: return null
        return BusinessBackupDto(
            enabled = state.enabled,
            openMonth = state.openMonth.toString(),
            openingCash = dao.planSettings(SCOPE_CURRENT)?.openingCash ?: 0,
            plan = currentPlan().toDto(),
            incomeEntries = dao.allIncomeEntries().map { it.toDomain().toDto() },
            withdrawals = dao.allWithdrawals().map { it.toDomain().toDto() },
            payments = dao.allPayments().map { it.toDomain().toDto() },
            skips = dao.allSkips().map { it.toDomain().toDto() },
            monthStatuses = dao.allMonthStatuses().map { MonthStatusDto(it.month.toString(), it.incomeComplete) },
            closedMonths = dao.allClosedMonths().mapNotNull {
                planOfScope(it.month.toString())?.let { plan ->
                    BusinessClosedMonthDto(it.month.toString(), plan.toDto(), Instant.ofEpochMilli(it.closedAtEpochMillis).toString())
                }
            },
        )
    }

    /**
     * Plano, chave e caixa inicial vêm do arquivo; o resto é mesclado. Vale o mês aberto mais recente: com a PJ desligada
     * o do aparelho fica parado, e mantê-lo descartaria os meses fechados do arquivo.
     */
    internal suspend fun importBackup(backup: BusinessBackupDto) {
        val fileOpen = YearMonth.parse(backup.openMonth)
        val current = dao.state()?.openMonth
        val open = if (current == null) fileOpen else maxOf(current, fileOpen)
        // O mês aberto do aparelho ficou para trás: fecha com o plano daqui (o do arquivo, se houver, substitui abaixo).
        if (current != null && current < open && !isEmpty(current)) close(current, frozen(currentPlan()), Instant.now().toEpochMilli())
        val plan = backup.plan.toDomain()
        dao.upsertState(BusinessStateEntity(enabled = backup.enabled, openMonth = open))
        writePlan(SCOPE_CURRENT, plan, edit, backup.openingCash)
        backup.incomeEntries.map { it.toDomain() }.forEach {
            put(edit, dao.incomeEntryRow(it.id), it.toEntity()) { rows -> dao.upsertIncomeEntries(rows) }
        }
        backup.withdrawals.map { it.toDomain() }.forEach {
            put(edit, dao.withdrawalRow(it.id), it.toEntity()) { rows -> dao.upsertWithdrawals(rows) }
        }
        backup.payments.map { it.toDomain() }.forEach {
            put(edit, dao.paymentRow(it.month, it.costId), it.toEntity()) { rows -> dao.upsertPayments(rows) }
        }
        backup.skips.map { it.toDomain() }.forEach {
            put(edit, dao.skipRow(it.month, it.costId), it.toEntity()) { rows -> dao.upsertSkips(rows) }
        }
        // Pago vence: a mescla pode juntar o pagamento de um lado com a dispensa do outro.
        val paid = dao.allPayments().map { it.month to it.costId }.toSet()
        dao.allSkips().filter { (it.month to it.costId) in paid }.forEach { dropSkip(it.month, it.costId) }
        backup.monthStatuses.forEach {
            val month = YearMonth.parse(it.month)
            put(edit, dao.monthStatusRow(month), BusinessMonthStatusEntity(month, it.incomeComplete, SyncMeta.NONE)) { rows -> dao.upsertMonthStatuses(rows) }
        }
        // Mês que já existe aqui recebe o plano do arquivo como edição; mês novo entra como um fechamento normal.
        backup.closedMonths.filter { YearMonth.parse(it.month) < open }.forEach {
            val month = YearMonth.parse(it.month)
            if (dao.closedMonth(month) != null) writePlan(month.toString(), it.plan.toDomain(), edit)
            else close(month, it.plan.toDomain(), Instant.parse(it.closedAt).toEpochMilli())
        }
        // O mês aberto do arquivo já passou neste aparelho: fecha com o plano do arquivo, ou os lançamentos sumiriam.
        if (fileOpen < open && !isEmpty(fileOpen) && dao.closedMonth(fileOpen) == null) {
            val filePlan = if (plan.plannedRate > 0) plan.copy(plannedRateSetAt = 0) else frozen(plan, closing = fileOpen)
            close(fileOpen, filePlan, Instant.now().toEpochMilli())
        }
    }
}

/** Plano atual enquanto ninguém configurou nada. */
private val defaultSettings = BusinessPlan().settingsEntity(SCOPE_CURRENT, openingCash = 0)

private fun LocalDate.dayAndMonth() = "%02d/%02d".format(dayOfMonth, monthValue)
