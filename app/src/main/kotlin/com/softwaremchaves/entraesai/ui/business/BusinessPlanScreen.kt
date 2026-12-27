package com.softwaremchaves.entraesai.ui.business

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.BusinessCost
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.CurrentRate
import com.softwaremchaves.entraesai.domain.RateSource
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.dayMonth
import com.softwaremchaves.entraesai.ui.components.ArmedDeleteButton
import com.softwaremchaves.entraesai.ui.components.CommitField
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.Segmented
import com.softwaremchaves.entraesai.ui.label
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.plan.AddFixedDialog
import com.softwaremchaves.entraesai.ui.plan.BackupCard
import com.softwaremchaves.entraesai.ui.plan.BackupViewModel
import com.softwaremchaves.entraesai.ui.plan.ItemBlock
import com.softwaremchaves.entraesai.ui.plan.ItemList
import com.softwaremchaves.entraesai.ui.plan.Labeled
import com.softwaremchaves.entraesai.ui.plan.MoneyCommit
import com.softwaremchaves.entraesai.ui.plan.Section
import com.softwaremchaves.entraesai.ui.plan.percentText
import com.softwaremchaves.entraesai.ui.rateText
import com.softwaremchaves.entraesai.ui.symbol
import com.softwaremchaves.entraesai.ui.theme.AppTheme

@Composable
fun BusinessPlanScreen(
    viewModel: BusinessPlanViewModel,
    backup: BackupViewModel,
    profiles: @Composable () -> Unit,
    /** Compartilhamento e propostas, os mesmos do Plano do PF. */
    sharing: @Composable () -> Unit,
    contentPadding: PaddingValues,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val isMember by viewModel.isMember.collectAsStateWithLifecycle()
    val proposalSent by viewModel.proposalSent.collectAsStateWithLifecycle()
    val s = state ?: return
    // Membro: o custo novo pede nome, valor e moeda, porque só existe como proposta. O valor é "eletivo?".
    var adding by remember { mutableStateOf<Boolean?>(null) }
    // Um único "armado para remover" na tela inteira, como no Plano do PF.
    var armed by remember { mutableStateOf<String?>(null) }
    // Recria o campo da cotação depois de digitar: apagado, ele volta a mostrar a automática mesmo que ela não mude.
    var rateEdits by remember { mutableIntStateOf(0) }
    fun armedRemove(id: String, remove: () -> Unit) {
        if (armed == id) { remove(); armed = null } else armed = id
    }

    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { sharing() }
        if (proposalSent) item { Message("Proposta enviada ao dono. Vale depois que ele aprovar.") }
        val content = s.content
        if (content == null) {
            item { Message("A PJ não tem dados em ${monthTitle(s.month)}.", error = false) }
        } else {
            val plan = content.plan
            val currency = plan.currency
            if (!content.isOpen) {
                item { Message("Editando o plano de ${monthTitle(s.month)} (mês fechado). O plano atual não muda.", error = false) }
            }
            error?.let { item { Message(it, error = true) } }
            if (content.isOpen) {
                item {
                    Section("Moeda da conta PJ") {
                        Segmented(
                            listOf(BusinessCurrency.EUR to "Euro", BusinessCurrency.USD to "Dólar", BusinessCurrency.BRL to "Real"),
                            currency,
                            viewModel::changeCurrency,
                        )
                        Muted(
                            if (plan.isForeign) "O Mês é mostrado nesta moeda. Nota, imposto e INSS continuam em real."
                            else "Tudo em real, sem cotação.",
                            Modifier.padding(top = 10.dp),
                        )
                        notice?.let { Message(it, modifier = Modifier.padding(top = 12.dp)) }
                    }
                }
            }
            item {
                Section("Faturamento previsto") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Labeled("Entrada por mês (${currency.symbol})", Modifier.weight(1f)) {
                            MoneyCommit(plan.plannedIncome, viewModel::setPlannedIncome)
                        }
                        if (plan.isForeign) {
                            Labeled("Cotação prevista", Modifier.weight(1f)) {
                                key(rateEdits) {
                                    CommitField(
                                        if (plan.plannedRate > 0) rateText(plan.plannedRate) else "",
                                        {
                                            rateEdits++
                                            viewModel.setPlannedRate(it)
                                        },
                                        numeric = true,
                                    )
                                }
                            }
                        }
                    }
                    Muted(
                        "Vale até você marcar a receita do mês como completa, e para toda a Projeção. Com mais de um contrato, use a soma.",
                        Modifier.padding(top = 10.dp),
                    )
                    if (plan.isForeign) {
                        if (content.isOpen) {
                            content.rate?.let { Muted(rateSourceText(it), Modifier.padding(top = 6.dp)) }
                            Muted("Estima o que ainda não foi pago. O que já foi pago não muda.", Modifier.padding(top = 6.dp))
                        } else {
                            Muted("Cotação guardada no fechamento do mês.", Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
            if (content.isOpen) {
                item {
                    Section("Caixa inicial") {
                        Labeled("Valor em ${currency.label}") { MoneyCommit(content.openingCash, viewModel::setOpeningCash) }
                        Muted("O que já estava na conta quando você começou a usar a PJ.", Modifier.padding(top = 10.dp))
                    }
                }
            }
            item {
                Section("Imposto e INSS") {
                    Labeled("Imposto %") {
                        CommitField(percentText(plan.taxBasisPointsOfNotes), viewModel::setTaxPercent, numeric = true)
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Labeled("Pró-labore bruto (R$)", Modifier.weight(1f)) { MoneyCommit(plan.grossProLabore, viewModel::setProLabore) }
                        Labeled("INSS %", Modifier.width(84.dp)) {
                            CommitField(percentText(plan.inssBasisPointsOfProLabore), viewModel::setInssPercent, numeric = true)
                        }
                    }
                    Muted(
                        "Imposto: último DAS dividido pelo total das notas daquele mês, em real. " +
                            "Hoje dá ${brl(content.taxBrl)} de imposto e ${brl(content.inssBrl)} de INSS.",
                        Modifier.padding(top = 10.dp),
                    )
                }
            }
            item {
                Section("Dízimo") {
                    SwitchRow(
                        "Separar dízimo",
                        if (plan.titheEnabled) "10% do que resta depois dos operacionais. Hoje dá ${money(content.tithe, currency)}."
                        else "Desligado. Nada é separado.",
                        plan.titheEnabled,
                        viewModel::setTithe,
                    )
                }
            }
            listOf(false, true).forEach { elective ->
                item {
                    Section(if (elective) "Custos eletivos" else "Custos operacionais") {
                        if (plan.titheEnabled) {
                            Muted(if (elective) "depois do dízimo" else "antes do dízimo", Modifier.padding(bottom = 10.dp))
                        }
                        val costs = if (elective) plan.electiveCosts else plan.operationalCosts
                        ItemList(costs.map { it.id }) { i ->
                            val cost = costs[i]
                            CostBlock(cost, elective, currency, viewModel, armed == cost.id) {
                                armedRemove(cost.id) { viewModel.removeCost(elective, cost.id) }
                            }
                        }
                        GhostButton("Adicionar custo", { if (isMember) adding = elective else viewModel.addCost(elective) }, Modifier.padding(top = 12.dp), small = true)
                    }
                }
            }
        }
        item { profiles() }
        item { BackupCard(backup) }
    }

    adding?.let { elective ->
        val currency = s.content?.plan?.currency ?: return@let
        var inBrl by remember { mutableStateOf(true) }
        AddFixedDialog(
            title = if (elective) "Novo custo eletivo" else "Novo custo operacional",
            onDismiss = { adding = null },
            onConfirm = { name, amount ->
                viewModel.addCost(elective, name, amount, inBrl)
                adding = null
            },
        ) {
            if (currency != BusinessCurrency.BRL) {
                Segmented(
                    listOf(true to "Real (R\$)", false to "${currency.label.replaceFirstChar { it.uppercase() }} (${currency.symbol})"),
                    inBrl,
                    { inBrl = it },
                    Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

private fun rateSourceText(rate: CurrentRate): String = when (rate.source) {
    RateSource.INITIAL -> "Valor inicial. Atualiza sozinha na próxima retirada ou pagamento em real."
    RateSource.TYPED -> "Digitada por você. Vale até a próxima retirada ou pagamento em real."
    RateSource.WITHDRAWAL -> "Da retirada de ${rate.date?.let(::dayMonth)}."
    RateSource.PAYMENT -> "Do pagamento de ${rate.date?.let(::dayMonth)}."
}

/** Nome; moeda, valor e dia; "Remover" numa linha própria para o valor não ficar espremido. */
@Composable
private fun CostBlock(
    cost: BusinessCost,
    elective: Boolean,
    currency: BusinessCurrency,
    viewModel: BusinessPlanViewModel,
    armed: Boolean,
    onRemove: () -> Unit,
) {
    ItemBlock(cost.name, { viewModel.renameCost(elective, cost.id, it) }) {
        if (currency != BusinessCurrency.BRL) {
            val coin = if (cost.inBrl) BusinessCurrency.BRL else currency
            val description = "Moeda de ${cost.name}: ${coin.label}. Trocar"
            OutlinedButton(
                { viewModel.toggleCostCurrency(elective, cost.id) },
                Modifier.width(52.dp).height(40.dp).semantics { contentDescription = description },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, AppTheme.colors.line),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppTheme.colors.ink),
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(coin.symbol, fontSize = 13.sp)
            }
        }
        Labeled("Valor", Modifier.weight(1f)) { MoneyCommit(cost.amount) { viewModel.setCostAmount(elective, cost.id, it) } }
        Labeled("Dia", Modifier.width(64.dp)) {
            CommitField(
                cost.day?.toString() ?: "",
                { viewModel.setCostDay(elective, cost.id, it) },
                numeric = true,
                keyboardType = KeyboardType.Number,
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArmedDeleteButton(armed, onRemove, label = "Remover")
    }
}
