package com.softwaremchaves.entraesai.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

// PJ (decisão 10 em docs/dominio.md). A conta tem uma moeda principal; imposto e INSS nascem em real.
// Valores em centavos (Long). Cotação = reais por 1 unidade da moeda, em décimos de milésimo (6,0500 = 60.500).

const val RATE_SCALE = 10_000L
const val TITHE_BASIS_POINTS = 1_000

/** Ids fixos dos itens calculados, usados em [BusinessPayment.costId]. */
const val TAX_ID = "tax"
const val INSS_ID = "inss"
const val TITHE_ID = "tithe"

enum class BusinessCurrency { EUR, USD, BRL }

/** Custo mensal. [inBrl]: valor em real; senão, na moeda principal da conta (em conta em real, tanto faz). */
data class BusinessCost(val id: String, val name: String, val amount: Long, val inBrl: Boolean, val day: Int? = null) {
    init {
        require(day == null || day in 1..31) { "day deve estar entre 1 e 31" }
    }
}

/** Plano da PJ: vale para o mês aberto e os futuros; cada mês fechado guarda o seu. */
data class BusinessPlan(
    val currency: BusinessCurrency = BusinessCurrency.EUR,
    /** Soma prevista das entradas do mês, na moeda principal. */
    val plannedIncome: Long = 0,
    /** Cotação prevista; ignorada em conta em real. 0 = ainda não informada. */
    val plannedRate: Long = 0,
    /** Alíquota efetiva sobre o total das notas em real (391 = 3,91%). */
    val taxBasisPointsOfNotes: Int = 0,
    /** Pró-labore bruto, em real. */
    val grossProLabore: Long = 0,
    val inssBasisPointsOfProLabore: Int = 1_100,
    /** Separa 10% do que resta depois dos custos operacionais. */
    val titheEnabled: Boolean = true,
    val operationalCosts: List<BusinessCost> = emptyList(),
    val electiveCosts: List<BusinessCost> = emptyList(),
) {
    val isForeign: Boolean get() = currency != BusinessCurrency.BRL
}

/** Entrada na moeda principal. [noteRate]: cotação da nota (RATE_SCALE em conta em real); só serve para o imposto. */
data class BusinessIncomeEntry(val id: String, val name: String, val amount: Long, val noteRate: Long, val date: LocalDate)

/** Distribuição de lucros: [amount] saiu da conta e virou [brlAmount]. */
data class BusinessWithdrawal(val id: String, val name: String, val amount: Long, val brlAmount: Long, val date: LocalDate)

/** Pagamento por (mês, item): [amount] saiu da conta; [brlAmount] é o valor da conta quando ela é em real. */
data class BusinessPayment(val month: YearMonth, val costId: String, val amount: Long, val brlAmount: Long?, val date: LocalDate)

/** Custo dispensado no mês: vale zero só nele e continua no plano. Vale para operacionais (com imposto e INSS) e eletivos. */
data class BusinessSkip(val month: YearMonth, val costId: String)

data class BusinessMonthData(
    val month: YearMonth,
    val incomeEntries: List<BusinessIncomeEntry> = emptyList(),
    val incomeComplete: Boolean = false,
    val withdrawals: List<BusinessWithdrawal> = emptyList(),
    val payments: List<BusinessPayment> = emptyList(),
    val skips: List<BusinessSkip> = emptyList(),
) {
    /** Só lançamentos contam: um mês que só tem dispensas continua vazio. */
    val isEmpty: Boolean get() = incomeEntries.isEmpty() && withdrawals.isEmpty() && payments.isEmpty()

    /** Pagamento vence a dispensa, como no PF. O dízimo não se dispensa: ele se desliga no plano. */
    fun isSkipped(costId: String): Boolean = costId != TITHE_ID &&
        payments.none { it.month == month && it.costId == costId } && skips.any { it.month == month && it.costId == costId }
}

data class BusinessMonth(val plan: BusinessPlan, val data: BusinessMonthData, val isOpen: Boolean) {
    val month: YearMonth get() = data.month
}

/** Tudo da PJ. [months] do mais antigo ao aberto (o último). [openingCash] na moeda do plano aberto. */
data class BusinessBooks(val enabled: Boolean, val openingCash: Long, val months: List<BusinessMonth>) {
    val open: BusinessMonth get() = months.last()
    fun month(month: YearMonth): BusinessMonth? = months.firstOrNull { it.month == month }
}

/** Linha de custo calculada. [amount] é o previsto na moeda principal; [brlAmount], o previsto em real se o item é em real. */
data class BusinessItem(
    val id: String,
    val name: String,
    val amount: Long,
    val brlAmount: Long?,
    val day: Int?,
    val payment: BusinessPayment?,
    /** Dispensado neste mês: não está pago nem pendente. */
    val skipped: Boolean = false,
) {
    /** Pago vence o previsto; dispensado vale zero. */
    val effective: Long get() = payment?.amount ?: if (skipped) 0 else amount
}

data class BusinessResult(
    val month: YearMonth,
    /** Falso enquanto o mês aberto usa a receita prevista. */
    val incomeConfirmed: Boolean,
    val income: Long,
    /** Total das notas em real: base do imposto. */
    val notesBrl: Long,
    /** Cotação usada para estimar o que ainda não foi pago ou convertido. 0 = desconhecida. */
    val referenceRate: Long,
    /** Há custo em real sem cotação para converter: os totais estão incompletos. */
    val rateMissing: Boolean,
    val operational: List<BusinessItem>,
    val operationalTotal: Long,
    val afterOperational: Long,
    /** Nulo com o dízimo desligado. */
    val tithe: BusinessItem?,
    val afterTithe: Long,
    val elective: List<BusinessItem>,
    val electiveTotal: Long,
    /** Disponível para distribuir no mês, antes das retiradas. */
    val available: Long,
    val withdrawn: Long,
    /** available − withdrawn: o que vai para o caixa (negativo = sai do caixa). */
    val remaining: Long,
)

/** Real → moeda da conta, meio para cima. Sem cotação, 0 (ver [BusinessResult.rateMissing]). */
fun brlToAccount(brl: Long, rate: Long): Long = if (rate <= 0) 0 else Math.floorDiv(brl * RATE_SCALE * 2 + rate, 2 * rate)

/** Moeda da conta → real, meio para cima. */
fun accountToBrl(amount: Long, rate: Long): Long = Math.floorDiv(amount * rate + RATE_SCALE / 2, RATE_SCALE)

/** Cotação que saiu de uma conversão real. Nula se faltar um dos valores. */
fun effectiveRate(brl: Long, amount: Long): Long? =
    if (brl <= 0 || amount <= 0) null else Math.floorDiv(brl * RATE_SCALE * 2 + amount, 2 * amount)

/** "6,0500" ou "6.0500" → 60.500. Aqui o ponto sozinho é sempre decimal. Inválido = 0. */
fun parseRate(text: String): Long {
    var s = text.trim()
    if (',' in s) s = s.replace(".", "").replace(',', '.')
    val number = s.toBigDecimalOrNull() ?: return 0
    if (number <= BigDecimal.ZERO || number >= BigDecimal(100_000)) return 0
    return number.movePointRight(4).setScale(0, RoundingMode.HALF_UP).toLong()
}

private fun share(amount: Long, basisPoints: Int): Long = Math.floorDiv(amount * basisPoints + 5_000, 10_000L)

/** Última cotação informada no mês (na mesma data, conversão vence nota); sem nenhuma, a prevista. */
fun referenceRate(plan: BusinessPlan, data: BusinessMonthData): Long {
    if (!plan.isForeign) return RATE_SCALE
    val notes = data.incomeEntries.map { it.date to it.noteRate }
    val conversions = data.withdrawals.mapNotNull { w -> effectiveRate(w.brlAmount, w.amount)?.let { w.date to it } } +
        data.payments.mapNotNull { p -> p.brlAmount?.let { effectiveRate(it, p.amount) }?.let { p.date to it } }
    // maxBy devolve o primeiro dos empates: conversões vêm antes.
    return (conversions + notes).filter { it.second > 0 }.maxByOrNull { it.first }?.second ?: plan.plannedRate
}

/**
 * Cascata do mês: entradas − operacionais (com imposto e INSS) − dízimo − eletivos = disponível.
 * Mês aberto usa a receita prevista até "receita completa" (com alguma entrada). Mês FECHADO usa sempre
 * a soma das entradas: o caixa não pode crescer com dinheiro que não entrou.
 */
fun calculateBusinessMonth(m: BusinessMonth): BusinessResult {
    val confirmed = !m.isOpen || (m.data.incomeComplete && m.data.incomeEntries.isNotEmpty())
    return cascade(m.plan, m.data, confirmed, referenceRate(m.plan, m.data))
}

/** Mês futuro: só o plano, com a última cotação do mês aberto para os custos em real. */
private fun plannedBusinessMonth(plan: BusinessPlan, month: YearMonth, rate: Long): BusinessResult =
    cascade(plan, BusinessMonthData(month), confirmed = false, rate = rate)

private fun cascade(plan: BusinessPlan, data: BusinessMonthData, confirmed: Boolean, rate: Long): BusinessResult {
    fun entryRate(r: Long) = if (plan.isForeign) r else RATE_SCALE
    val income = if (confirmed) data.incomeEntries.sumOf { it.amount } else plan.plannedIncome
    val notesBrl = if (confirmed) {
        data.incomeEntries.sumOf { accountToBrl(it.amount, entryRate(it.noteRate)) }
    } else {
        accountToBrl(plan.plannedIncome, entryRate(plan.plannedRate))
    }

    fun item(id: String, name: String, amount: Long, inBrl: Boolean, day: Int?): BusinessItem {
        val brl = plan.isForeign && inBrl
        return BusinessItem(
            id, name,
            amount = if (brl) brlToAccount(amount, rate) else amount,
            brlAmount = if (brl) amount else null,
            day = day,
            payment = data.payments.firstOrNull { it.month == data.month && it.costId == id },
            skipped = data.isSkipped(id),
        )
    }
    fun BusinessCost.toItem() = item(id, name, amount, inBrl, day)

    val operational = listOf(
        item(TAX_ID, "Imposto", share(notesBrl, plan.taxBasisPointsOfNotes), inBrl = true, day = null),
        item(INSS_ID, "INSS", share(plan.grossProLabore, plan.inssBasisPointsOfProLabore), inBrl = true, day = null),
    ) + plan.operationalCosts.map { it.toItem() }
    val operationalTotal = operational.sumOf { it.effective }
    val afterOperational = income - operationalTotal
    val tithe = if (plan.titheEnabled) {
        item(TITHE_ID, "Dízimo", share(afterOperational.coerceAtLeast(0), TITHE_BASIS_POINTS), inBrl = false, day = null)
    } else {
        null
    }
    val afterTithe = afterOperational - (tithe?.effective ?: 0)
    val elective = plan.electiveCosts.map { it.toItem() }
    val electiveTotal = elective.sumOf { it.effective }
    val available = afterTithe - electiveTotal
    val withdrawn = data.withdrawals.sumOf { it.amount }

    return BusinessResult(
        month = data.month,
        incomeConfirmed = confirmed,
        income = income,
        notesBrl = notesBrl,
        referenceRate = rate,
        rateMissing = plan.isForeign &&
            ((rate <= 0 && (operational + elective).any { it.payment == null && !it.skipped && (it.brlAmount ?: 0) > 0 }) ||
                (!confirmed && plan.plannedRate <= 0 && plan.plannedIncome > 0 && plan.taxBasisPointsOfNotes > 0 && !data.isSkipped(TAX_ID))),
        operational = operational,
        operationalTotal = operationalTotal,
        afterOperational = afterOperational,
        tithe = tithe,
        afterTithe = afterTithe,
        elective = elective,
        electiveTotal = electiveTotal,
        available = available,
        withdrawn = withdrawn,
        remaining = available - withdrawn,
    )
}

/** Meses seguidos, terminando no aberto, com a moeda atual: caixa e gráfico não misturam moedas. */
private fun BusinessBooks.sameCurrencyMonths(): List<BusinessMonth> =
    months.takeLastWhile { it.plan.currency == open.plan.currency }

/** Caixa trazido para [month]: inicial + o que sobrou antes dele. Nulo se o mês é de outra moeda ou não existe. */
fun carriedCash(books: BusinessBooks, month: YearMonth): Long? {
    val months = books.sameCurrencyMonths()
    if (months.none { it.month == month }) return null
    return books.openingCash + months.filter { it.month < month }.sumOf { calculateBusinessMonth(it).remaining }
}

enum class TimelineKind { CLOSED, OPEN, PLANNED }

/** [cash]: caixa no fim do mês. Nos meses futuros supõe que nada mais é distribuído. */
data class BusinessTimelineRow(val month: YearMonth, val kind: TimelineKind, val income: Long, val available: Long, val cash: Long)

/** Fechados na moeda atual, o aberto e os próximos, com [months] meses contando o aberto. */
fun businessTimeline(books: BusinessBooks, months: Int = 12): List<BusinessTimelineRow> {
    val open = books.open
    val openResult = calculateBusinessMonth(open)
    val results = books.sameCurrencyMonths().filterNot { it.isOpen }.map { TimelineKind.CLOSED to calculateBusinessMonth(it) } +
        (TimelineKind.OPEN to openResult) +
        (1 until months).map {
            TimelineKind.PLANNED to plannedBusinessMonth(open.plan, open.month.plusMonths(it.toLong()), openResult.referenceRate)
        }
    var cash = books.openingCash
    return results.map { (kind, r) ->
        cash += r.remaining
        BusinessTimelineRow(r.month, kind, r.income, r.available, cash)
    }
}

/** Alíquota que o imposto pago em real representa sobre as notas, se for diferente da do plano. */
fun suggestedTaxBasisPoints(plan: BusinessPlan, result: BusinessResult): Int? {
    val tax = result.operational.first { it.id == TAX_ID }.payment ?: return null
    val paidBrl = if (plan.isForeign) tax.brlAmount ?: return null else tax.amount
    if (!result.incomeConfirmed || result.notesBrl <= 0) return null
    val basisPoints = Math.floorDiv(paidBrl * 20_000 + result.notesBrl, 2 * result.notesBrl)
    return basisPoints.coerceAtMost(10_000).toInt().takeIf { it != plan.taxBasisPointsOfNotes }
}

/**
 * Troca a moeda principal. [rate] é a última cotação da moeda antiga. Para real, converte por ela.
 * De real para outra moeda, os custos continuam em real e a receita prevista precisa ser informada de novo.
 * Entre moedas estrangeiras, os números ficam e o usuário revisa.
 */
fun BusinessPlan.withCurrency(new: BusinessCurrency, rate: Long): BusinessPlan = when {
    new == currency -> this
    new == BusinessCurrency.BRL -> {
        fun BusinessCost.toBrl() = if (inBrl) this else copy(amount = accountToBrl(amount, rate), inBrl = true)
        copy(
            currency = new, plannedIncome = accountToBrl(plannedIncome, rate), plannedRate = 0,
            operationalCosts = operationalCosts.map { it.toBrl() }, electiveCosts = electiveCosts.map { it.toBrl() },
        )
    }
    !isForeign -> copy(
        currency = new, plannedIncome = 0, plannedRate = 0,
        operationalCosts = operationalCosts.map { it.copy(inBrl = true) }, electiveCosts = electiveCosts.map { it.copy(inBrl = true) },
    )
    else -> copy(currency = new, plannedRate = 0)
}
