package com.softwaremchaves.entraesai.ui.sync

import com.softwaremchaves.entraesai.data.db.SCOPE_CURRENT
import com.softwaremchaves.entraesai.data.sync.BankPayload
import com.softwaremchaves.entraesai.data.sync.BillPaymentPayload
import com.softwaremchaves.entraesai.data.sync.BusinessCostPayload
import com.softwaremchaves.entraesai.data.sync.BusinessIncomePayload
import com.softwaremchaves.entraesai.data.sync.BusinessPaymentPayload
import com.softwaremchaves.entraesai.data.sync.BusinessSettingsPayload
import com.softwaremchaves.entraesai.data.sync.BusinessWithdrawalPayload
import com.softwaremchaves.entraesai.data.sync.CardPayload
import com.softwaremchaves.entraesai.data.sync.CategoryPayload
import com.softwaremchaves.entraesai.data.sync.ExpensePayload
import com.softwaremchaves.entraesai.data.sync.IncomePayload
import com.softwaremchaves.entraesai.data.sync.InstallmentPayload
import com.softwaremchaves.entraesai.data.sync.MonthStatusPayload
import com.softwaremchaves.entraesai.data.sync.PlanSettingsPayload
import com.softwaremchaves.entraesai.data.sync.RowKey
import com.softwaremchaves.entraesai.data.sync.SyncCodec
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.BusinessPlan
import com.softwaremchaves.entraesai.ui.PT_BR
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.dayMonth
import com.softwaremchaves.entraesai.ui.label
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.percent
import com.softwaremchaves.entraesai.ui.rateText
import com.softwaremchaves.entraesai.ui.shortMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

/*
 * Textos humanos para propostas e avisos de conflito (decisão 8). Funções puras: recebem a chave do registro e o
 * payload (JSON do SyncCodec) e devolvem texto em pt-BR. Payload ilegível vira um texto genérico, nunca exceção.
 */

private fun decode(key: RowKey, payload: String?): Any? = payload?.let { SyncCodec.decodePayload(key, it) }

private fun scopeSuffix(scope: String): String {
    if (scope == SCOPE_CURRENT) return ""
    val month = runCatching { YearMonth.parse(scope) }.getOrNull() ?: return ""
    return " (só em ${month.month.getDisplayName(TextStyle.FULL_STANDALONE, PT_BR)}/${month.year})"
}

private fun day(d: Int?) = d?.let { "dia $it" } ?: "sem dia"
private fun arrow(a: String, b: String) = "$a → $b"

/**
 * O que uma proposta quer mudar. [current] é o conteúdo atual do item (nulo se o item não existe) e [proposed] o proposto
 * (nulo = excluir). [accountCurrency] é a moeda da conta PJ, para os valores dela. Ex.: "Água: R$ 120,00 → R$ 135,00", "Novo fixo no extrato: Internet, R$ 100,00".
 */
fun describeProposal(targetKey: String, current: String?, proposed: String?, accountCurrency: BusinessCurrency = BusinessCurrency.EUR): String {
    val key = SyncCodec.parseKey(targetKey) ?: return "Mudança no plano"
    val cur = decode(key, current)
    val new = decode(key, proposed)
    return when (key) {
        is RowKey.PlanSettings -> settingsChange(cur as? PlanSettingsPayload, new as? PlanSettingsPayload) + scopeSuffix(key.scope)
        is RowKey.Bank -> bankChange(cur as? BankPayload, new as? BankPayload) + scopeSuffix(key.scope)
        is RowKey.Card -> cardChange(cur as? CardPayload, new as? CardPayload) + scopeSuffix(key.scope)
        is RowKey.Category -> categoryChange(cur as? CategoryPayload, new as? CategoryPayload) + scopeSuffix(key.scope)
        is RowKey.Installment -> {
            val p = (new ?: cur) as? InstallmentPayload
            "Parcela" + (p?.let { ": ${it.name}" } ?: "") + scopeSuffix(key.scope)
        }
        is RowKey.BusinessSettings ->
            "PJ: " + businessSettingsChange(cur as? BusinessSettingsPayload, new as? BusinessSettingsPayload, accountCurrency) + scopeSuffix(key.scope)
        is RowKey.BusinessCost ->
            "PJ: " + businessCostChange(cur as? BusinessCostPayload, new as? BusinessCostPayload, accountCurrency) + scopeSuffix(key.scope)
        else -> "Mudança no plano"
    }
}

private fun rate(value: Long) = if (value > 0) rateText(value) else "não informada"

/** Cotação prevista da PJ: zero é a que acompanha as retiradas e os pagamentos. */
private fun plannedRate(value: Long) = if (value > 0) rateText(value) else "automática"

private fun businessSettingsChange(old: BusinessSettingsPayload?, new: BusinessSettingsPayload?, currency: BusinessCurrency): String {
    if (new == null) return "Mudança no plano"
    val default = BusinessPlan()
    // Sem configuração ainda, compara com os valores padrão que a tela mostra.
    val cur = old ?: BusinessSettingsPayload(
        0, default.currency.name, default.plannedIncome, default.plannedRate, default.taxBasisPointsOfNotes,
        default.grossProLabore, default.inssBasisPointsOfProLabore, default.titheEnabled,
    )
    fun name(code: String) = runCatching { BusinessCurrency.valueOf(code).label }.getOrDefault(code)
    fun percents(a: Int, b: Int) = arrow(percent(a.toLong()), percent(b.toLong()))
    val parts = buildList {
        if (cur.currency != new.currency) add("Moeda da conta: ${arrow(name(cur.currency), name(new.currency))}")
        if (cur.plannedIncome != new.plannedIncome) {
            add("Entrada prevista: ${arrow(money(cur.plannedIncome, currency), money(new.plannedIncome, currency))}")
        }
        if (cur.plannedRate != new.plannedRate) add("Cotação prevista: ${arrow(plannedRate(cur.plannedRate), plannedRate(new.plannedRate))}")
        if (cur.taxBasisPointsOfNotes != new.taxBasisPointsOfNotes) {
            add("Imposto: ${percents(cur.taxBasisPointsOfNotes, new.taxBasisPointsOfNotes)} das notas")
        }
        if (cur.grossProLabore != new.grossProLabore) add("Pró-labore: ${arrow(brl(cur.grossProLabore), brl(new.grossProLabore))}")
        if (cur.inssBasisPointsOfProLabore != new.inssBasisPointsOfProLabore) {
            add("INSS: ${percents(cur.inssBasisPointsOfProLabore, new.inssBasisPointsOfProLabore)} do pró-labore")
        }
        if (cur.titheEnabled != new.titheEnabled) add(if (new.titheEnabled) "Ligar o dízimo" else "Desligar o dízimo")
        if (cur.openingCash != new.openingCash) add("Caixa inicial: ${arrow(money(cur.openingCash, currency), money(new.openingCash, currency))}")
    }
    return if (parts.isEmpty()) "Mudança no plano" else parts.joinToString("; ")
}

private fun BusinessCostPayload.value(currency: BusinessCurrency) = if (inBrl) brl(amount) else money(amount, currency)
private fun BusinessCostPayload.group() = if (elective) "custo eletivo" else "custo operacional"

private fun businessCostChange(cur: BusinessCostPayload?, new: BusinessCostPayload?, currency: BusinessCurrency): String = when {
    new == null -> "Remover ${cur?.let { "${it.group()}: ${it.name}" } ?: "custo"}"
    cur == null -> "Novo ${new.group()}: ${new.name}, ${new.value(currency)}"
    else -> itemChange(
        cur.name,
        buildList {
            if (cur.name != new.name) add("novo nome ${new.name}")
            if (cur.amount != new.amount || cur.inBrl != new.inBrl) add(arrow(cur.value(currency), new.value(currency)))
            if (cur.day != new.day) add(arrow(day(cur.day), day(new.day)))
        },
    )
}

private fun settingsChange(cur: PlanSettingsPayload?, new: PlanSettingsPayload?): String {
    if (cur == null || new == null) return "Mudança no plano"
    val parts = buildList {
        if (cur.plannedIncome != new.plannedIncome) add("Receita prevista: ${arrow(brl(cur.plannedIncome), brl(new.plannedIncome))}")
        if (cur.plannedIncomeName != new.plannedIncomeName) add("Nome da receita: ${arrow(cur.plannedIncomeName, new.plannedIncomeName)}")
        if (cur.offeringBasisPointsOfIncome != new.offeringBasisPointsOfIncome) {
            add("Oferta: ${arrow(percent(cur.offeringBasisPointsOfIncome.toLong()), percent(new.offeringBasisPointsOfIncome.toLong()))} da receita")
        }
        if (cur.savings != new.savings) add("Reserva: ${arrow(brl(cur.savings), brl(new.savings))}")
        if (cur.leisure != new.leisure) add("Desfrute (limite): ${arrow(brl(cur.leisure), brl(new.leisure))}")
        if (cur.cashReserve != new.cashReserve) add("Capital de giro: ${arrow(brl(cur.cashReserve), brl(new.cashReserve))}")
        if (cur.closingDay != new.closingDay) {
            add("Dia de fechamento: ${arrow(cur.closingDay?.toString() ?: "fim do mês", new.closingDay?.toString() ?: "fim do mês")}")
        }
    }
    return if (parts.isEmpty()) "Mudança no plano" else parts.joinToString("; ")
}

private fun bankChange(cur: BankPayload?, new: BankPayload?): String = when {
    new == null -> "Remover fixo no extrato" + (cur?.let { ": ${it.name}" } ?: "")
    cur == null -> "Novo fixo no extrato: ${new.name}, ${brl(new.amount)}"
    else -> itemChange(
        cur.name,
        buildList {
            if (cur.name != new.name) add("novo nome ${new.name}")
            if (cur.amount != new.amount) add(arrow(brl(cur.amount), brl(new.amount)))
            if (cur.day != new.day) add(arrow(day(cur.day), day(new.day)))
        },
    )
}

private fun cardChange(cur: CardPayload?, new: CardPayload?): String = when {
    new == null -> "Remover fixo no cartão" + (cur?.let { ": ${it.name}" } ?: "")
    cur == null -> "Novo fixo no cartão: ${new.name}, ${brl(new.amount)}"
    else -> itemChange(
        cur.name,
        buildList {
            if (cur.name != new.name) add("novo nome ${new.name}")
            if (cur.amount != new.amount) add(arrow(brl(cur.amount), brl(new.amount)))
        },
    )
}

private fun categoryChange(cur: CategoryPayload?, new: CategoryPayload?): String = when {
    new == null -> "Remover categoria" + (cur?.let { ": ${it.name}" } ?: "")
    cur == null -> "Nova categoria: ${new.name}, previsto ${brl(new.planned)}"
    cur.name == new.name -> if (cur.planned == new.planned) "Previsto de ${cur.name}" else "Previsto de ${cur.name}: ${arrow(brl(cur.planned), brl(new.planned))}"
    else -> itemChange(cur.name, listOf("novo nome ${new.name}") + if (cur.planned != new.planned) listOf(arrow(brl(cur.planned), brl(new.planned))) else emptyList())
}

private fun itemChange(name: String, parts: List<String>) = if (parts.isEmpty()) name else "$name: ${parts.joinToString("; ")}"

/** Conteúdo de uma versão de um registro, para "Ficou:" e "Perdeu:". Nulo = apagado. */
fun describeContent(recordKey: String, payload: String?, accountCurrency: BusinessCurrency = BusinessCurrency.EUR): String {
    if (payload == null) return "apagado"
    val key = SyncCodec.parseKey(recordKey) ?: return "conteúdo desconhecido"
    return when (val p = decode(key, payload)) {
        is ExpensePayload -> "${p.name}, ${brl(p.amount)}, ${date(p.date)}, ${if (p.method == "CARD") "cartão" else "dinheiro ou Pix"}"
        is IncomePayload -> "${p.name}, ${brl(p.amount)}, ${date(p.date)}"
        is BillPaymentPayload -> "pago ${brl(p.amount)} em ${date(p.date)}"
        is MonthStatusPayload -> if (p.incomeComplete) "receita do mês completa" else "receita do mês ainda não completa"
        is BankPayload -> "${p.name}, ${brl(p.amount)}" + (p.day?.let { ", dia $it" } ?: "")
        is CardPayload -> "${p.name}, ${brl(p.amount)}"
        is CategoryPayload -> "${p.name}, previsto ${brl(p.planned)}"
        is InstallmentPayload -> "${p.name}, ${brl(p.amount)}, " + (p.totalCount?.let { "$it parcelas" } ?: "sem fim")
        is PlanSettingsPayload -> "receita ${brl(p.plannedIncome)}, oferta ${percent(p.offeringBasisPointsOfIncome.toLong())}, " +
            "reserva ${brl(p.savings)}, desfrute ${brl(p.leisure)}, capital de giro ${brl(p.cashReserve)}, " +
            "fechamento ${p.closingDay?.let { "dia $it" } ?: "no fim do mês"}"
        is BusinessIncomePayload -> "${p.name}, ${money(p.amount, accountCurrency)}, " +
            (if (accountCurrency == BusinessCurrency.BRL) "" else "nota a ${rate(p.noteRate)}, ") + date(p.date)
        is BusinessWithdrawalPayload -> "${p.name}, ${money(p.amount, accountCurrency)}, " +
            (if (accountCurrency == BusinessCurrency.BRL) "" else "${brl(p.brlAmount)}, ") + date(p.date)
        is BusinessPaymentPayload -> "pago ${money(p.amount, accountCurrency)}" + (p.brlAmount?.let { " (${brl(it)})" } ?: "") + " em ${date(p.date)}"
        is BusinessCostPayload -> "${p.name}, ${p.value(accountCurrency)}" + (p.day?.let { ", dia $it" } ?: "")
        is BusinessSettingsPayload -> "entrada prevista ${money(p.plannedIncome, accountCurrency)}, cotação ${plannedRate(p.plannedRate)}, " +
            "imposto ${percent(p.taxBasisPointsOfNotes.toLong())}, pró-labore ${brl(p.grossProLabore)}, " +
            "INSS ${percent(p.inssBasisPointsOfProLabore.toLong())}, dízimo ${if (p.titheEnabled) "ligado" else "desligado"}, " +
            "caixa inicial ${money(p.openingCash, accountCurrency)}"
        else -> when (key) {
            is RowKey.BillSkip -> "dispensada neste mês"
            is RowKey.BusinessSkip -> "dispensado neste mês"
            is RowKey.AllocationMark -> "marcada como paga"
            is RowKey.ClosedMonth, is RowKey.BusinessClosedMonth -> "mês fechado"
            is RowKey.Proposal -> "proposta de mudança no plano"
            else -> "conteúdo desconhecido"
        }
    }
}

private fun date(iso: String): String = runCatching { dayMonth(LocalDate.parse(iso)) }.getOrDefault(iso)

/**
 * O que é o registro em conflito. [fixedCostName] traduz o id de uma conta fixa para o nome (pagamentos e dispensas).
 * Ex.: "Lançamento Mercado, 05/12".
 */
fun describeConflictTitle(
    recordKey: String,
    winnerPayload: String?,
    loserPayload: String?,
    fixedCostName: (String) -> String? = { null },
): String {
    val key = SyncCodec.parseKey(recordKey) ?: return "Registro"
    val p = decode(key, winnerPayload) ?: decode(key, loserPayload)
    return when (key) {
        is RowKey.Expense -> (p as? ExpensePayload)?.let { "Lançamento ${it.name}, ${date(it.date)}" } ?: "Lançamento"
        is RowKey.Income -> (p as? IncomePayload)?.let { "Entrada ${it.name}, ${date(it.date)}" } ?: "Entrada"
        is RowKey.BillPayment -> "Pagamento de ${fixedCostName(key.fixedCostId) ?: "conta"}, ${shortMonth(key.month)}"
        is RowKey.BillSkip -> "Conta dispensada: ${fixedCostName(key.fixedCostId) ?: "conta"}, ${shortMonth(key.month)}"
        is RowKey.AllocationMark ->
            "Marcação de ${if (key.allocation == AllocationKind.OFFERING) "Oferta" else "Reserva"}, ${shortMonth(key.month)}"
        is RowKey.MonthStatus -> "Receita completa, ${shortMonth(key.month)}"
        is RowKey.Bank -> "Fixo no extrato" + ((p as? BankPayload)?.let { " ${it.name}" } ?: "") + scopeSuffix(key.scope)
        is RowKey.Card -> "Fixo no cartão" + ((p as? CardPayload)?.let { " ${it.name}" } ?: "") + scopeSuffix(key.scope)
        is RowKey.Category -> "Previsto" + ((p as? CategoryPayload)?.let { " de ${it.name}" } ?: "") + scopeSuffix(key.scope)
        is RowKey.Installment -> "Parcela" + ((p as? InstallmentPayload)?.let { " ${it.name}" } ?: "") + scopeSuffix(key.scope)
        is RowKey.PlanSettings -> "Receita e alocações do plano" + scopeSuffix(key.scope)
        is RowKey.ClosedMonth -> "Mês fechado ${shortMonth(key.month)}"
        is RowKey.BusinessIncome -> "PJ: entrada" + ((p as? BusinessIncomePayload)?.let { " ${it.name}, ${date(it.date)}" } ?: "")
        is RowKey.BusinessWithdrawal -> "PJ: retirada" + ((p as? BusinessWithdrawalPayload)?.let { " ${it.name}, ${date(it.date)}" } ?: "")
        is RowKey.BusinessPayment -> "PJ: pagamento de ${fixedCostName(key.costId) ?: "conta"}, ${shortMonth(key.month)}"
        is RowKey.BusinessSkip -> "PJ: custo dispensado: ${fixedCostName(key.costId) ?: "custo"}, ${shortMonth(key.month)}"
        is RowKey.BusinessMonthStatus -> "PJ: receita completa, ${shortMonth(key.month)}"
        is RowKey.BusinessCost -> "PJ: custo" + ((p as? BusinessCostPayload)?.let { " ${it.name}" } ?: "") + scopeSuffix(key.scope)
        is RowKey.BusinessSettings -> "PJ: faturamento, impostos e dízimo do plano" + scopeSuffix(key.scope)
        is RowKey.BusinessClosedMonth -> "PJ: mês fechado ${shortMonth(key.month)}"
        is RowKey.Proposal -> "Proposta de mudança no plano"
        is RowKey.ConflictNotice -> "Aviso"
    }
}
