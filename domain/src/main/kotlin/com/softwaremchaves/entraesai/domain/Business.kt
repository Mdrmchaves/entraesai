package com.softwaremchaves.entraesai.domain

import com.softwaremchaves.entraesai.domain.sync.Hlc
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// PJ (decisão 10 em docs/dominio.md). A conta tem uma moeda principal; imposto e INSS nascem em real.
// Valores em centavos (Long). Cotação = reais por 1 unidade da moeda, em décimos de milésimo (6,0500 = 60.500).

const val RATE_SCALE = 10_000L
const val TITHE_BASIS_POINTS = 1_000

/** Cotação do mês aberto enquanto não há digitada nem transação em real (6,0000). */
const val INITIAL_RATE = 60_000L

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
    /**
     * Cotação prevista; ignorada em conta em real. No plano gravado é a digitada (0 = automática); no mês aberto
     * entregue em [BusinessBooks], a vigente ([currentRate]); no mês fechado, a guardada no fechamento.
     */
    val plannedRate: Long = 0,
    /** Quando [plannedRate] foi digitada (ms); 0 = nunca, ou valor de antes desta regra. Só tem sentido no plano atual. */
    val plannedRateSetAt: Long = 0,
    /** Alíquota efetiva sobre o total das notas em real (600 = 6%). */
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

    /**
     * Cotação de toda estimativa: a prevista, que no mês aberto acompanha retiradas e pagamentos ([currentRate]).
     * A cotação da nota vale só para o imposto dela.
     */
    val estimateRate: Long get() = if (isForeign) plannedRate else RATE_SCALE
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

/**
 * Tudo da PJ. [months] do mais antigo ao aberto (o último). [openingCash] na moeda do plano aberto.
 * [rate]: cotação vigente, a mesma do plano aberto; nula em conta em real.
 */
data class BusinessBooks(
    val enabled: Boolean,
    val openingCash: Long,
    val months: List<BusinessMonth>,
    val rate: CurrentRate? = null,
) {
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
    /** Há valor em real sem cotação prevista para converter: os totais estão incompletos. */
    val rateMissing: Boolean,
    val operational: List<BusinessItem>,
    val operationalTotal: Long,
    /** Há conta em real sem pagar, ou imposto calculado sobre a receita prevista: o total ainda muda. */
    val operationalEstimated: Boolean,
    val afterOperational: Long,
    /** Nulo com o dízimo desligado. */
    val tithe: BusinessItem?,
    /** Dízimo sem pagar enquanto a receita não está completa ou falta pagar algum operacional. */
    val titheEstimated: Boolean,
    val afterTithe: Long,
    val elective: List<BusinessItem>,
    val electiveTotal: Long,
    val electiveEstimated: Boolean,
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

/** Retirada ou pagamento em real que informa uma cotação. [recorded] é o hlc da linha e [key], a chave dela. */
data class RateConversion(val date: LocalDate, val recorded: Hlc, val key: String, val rate: Long, val kind: RateSource)

/** De onde veio a cotação vigente. */
enum class RateSource { INITIAL, TYPED, WITHDRAWAL, PAYMENT }

/** Cotação vigente. [date]: a da retirada ou do pagamento; nula nas outras fontes. */
data class CurrentRate(val rate: Long, val source: RateSource, val date: LocalDate? = null)

/**
 * Cotação vigente do mês aberto: a da transação de data mais recente (na mesma data, a gravada por último).
 * A digitada vale até a próxima transação: só a superam as de data igual ou posterior a [typedDate] e gravadas depois
 * de [typedAt]. Digitada sem data de digitação ([typedAt] 0) perde para qualquer transação.
 */
fun currentRate(typed: Long, typedAt: Long, typedDate: LocalDate?, conversions: List<RateConversion>): CurrentRate {
    val candidates = when {
        typed <= 0 || typedAt <= 0 || typedDate == null -> conversions
        else -> conversions.filter { it.date >= typedDate && it.recorded.wallMillis > typedAt }
    }
    val latest = candidates.filter { it.rate > 0 }
        .maxWithOrNull(compareBy<RateConversion> { it.date }.thenBy { it.recorded }.thenBy { it.key })
    return when {
        latest != null -> CurrentRate(latest.rate, latest.kind, latest.date)
        typed > 0 -> CurrentRate(typed, RateSource.TYPED)
        else -> CurrentRate(INITIAL_RATE, RateSource.INITIAL)
    }
}

/** A cotação [new] difere mais de 10% da [current]? Falso se faltar uma delas. */
fun isUnusualRate(new: Long, current: Long): Boolean = new > 0 && current > 0 && abs(new - current) * 10 > current

/** "6,0500" ou "6.0500" → 60.500. Aqui o ponto sozinho é sempre decimal. Inválido = 0. */
fun parseRate(text: String): Long {
    var s = text.trim()
    if (',' in s) s = s.replace(".", "").replace(',', '.')
    val number = s.toBigDecimalOrNull() ?: return 0
    if (number <= BigDecimal.ZERO || number >= BigDecimal(100_000)) return 0
    return number.movePointRight(4).setScale(0, RoundingMode.HALF_UP).toLong()
}

private fun share(amount: Long, basisPoints: Int): Long = Math.floorDiv(amount * basisPoints + 5_000, 10_000L)

/**
 * Cascata do mês: entradas − operacionais (com imposto e INSS) − dízimo − eletivos = disponível.
 * Mês aberto usa a receita prevista até "receita completa" (com alguma entrada). Mês FECHADO usa sempre
 * a soma das entradas: o caixa não pode crescer com dinheiro que não entrou.
 */
fun calculateBusinessMonth(m: BusinessMonth): BusinessResult {
    val confirmed = !m.isOpen || (m.data.incomeComplete && m.data.incomeEntries.isNotEmpty())
    return cascade(m.plan, m.data, confirmed)
}

/** Mês futuro: só o plano. */
private fun plannedBusinessMonth(plan: BusinessPlan, month: YearMonth): BusinessResult =
    cascade(plan, BusinessMonthData(month), confirmed = false)

private fun cascade(plan: BusinessPlan, data: BusinessMonthData, confirmed: Boolean): BusinessResult {
    val rate = plan.estimateRate
    fun entryRate(r: Long) = if (plan.isForeign) r else RATE_SCALE
    val income = if (confirmed) data.incomeEntries.sumOf { it.amount } else plan.plannedIncome
    val notesBrl = if (confirmed) {
        data.incomeEntries.sumOf { accountToBrl(it.amount, entryRate(it.noteRate)) }
    } else {
        accountToBrl(plan.plannedIncome, rate)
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
    fun BusinessItem.isPending() = payment == null && !skipped && (brlAmount ?: amount) > 0

    return BusinessResult(
        month = data.month,
        incomeConfirmed = confirmed,
        income = income,
        notesBrl = notesBrl,
        rateMissing = plan.isForeign && rate <= 0 &&
            ((operational + elective).any { it.isPending() && it.brlAmount != null } ||
                (!confirmed && plan.plannedIncome > 0 && plan.taxBasisPointsOfNotes > 0 && !data.isSkipped(TAX_ID))),
        operational = operational,
        operationalTotal = operationalTotal,
        operationalEstimated = operational.any { it.isPending() && (it.brlAmount != null || (it.id == TAX_ID && !confirmed)) },
        afterOperational = afterOperational,
        tithe = tithe,
        titheEstimated = tithe != null && tithe.payment == null && (!confirmed || operational.any { it.isPending() }),
        afterTithe = afterTithe,
        elective = elective,
        electiveTotal = electiveTotal,
        electiveEstimated = elective.any { it.isPending() && it.brlAmount != null },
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
    val results = books.sameCurrencyMonths().filterNot { it.isOpen }.map { TimelineKind.CLOSED to calculateBusinessMonth(it) } +
        (TimelineKind.OPEN to calculateBusinessMonth(open)) +
        (1 until months).map {
            TimelineKind.PLANNED to plannedBusinessMonth(open.plan, open.month.plusMonths(it.toLong()))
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
 * Troca a moeda principal. Para real, converte pela cotação prevista.
 * De real para outra moeda, os custos continuam em real e a receita prevista precisa ser informada de novo.
 * Entre moedas estrangeiras, os números ficam e o usuário revisa.
 */
fun BusinessPlan.withCurrency(new: BusinessCurrency): BusinessPlan = when {
    new == currency -> this
    new == BusinessCurrency.BRL -> {
        fun BusinessCost.toBrl() = if (inBrl) this else copy(amount = accountToBrl(amount, plannedRate), inBrl = true)
        copy(
            currency = new, plannedIncome = accountToBrl(plannedIncome, plannedRate), plannedRate = 0, plannedRateSetAt = 0,
            operationalCosts = operationalCosts.map { it.toBrl() }, electiveCosts = electiveCosts.map { it.toBrl() },
        )
    }
    !isForeign -> copy(
        currency = new, plannedIncome = 0, plannedRate = 0, plannedRateSetAt = 0,
        operationalCosts = operationalCosts.map { it.copy(inBrl = true) }, electiveCosts = electiveCosts.map { it.copy(inBrl = true) },
    )
    else -> copy(currency = new, plannedRate = 0, plannedRateSetAt = 0)
}
