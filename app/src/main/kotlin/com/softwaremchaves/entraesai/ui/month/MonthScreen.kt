package com.softwaremchaves.entraesai.ui.month

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.BillItem
import com.softwaremchaves.entraesai.domain.BillRef
import com.softwaremchaves.entraesai.domain.CardStatus
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppIcons
import com.softwaremchaves.entraesai.ui.components.AppTextField
import com.softwaremchaves.entraesai.ui.components.ArmedDeleteButton
import com.softwaremchaves.entraesai.ui.components.CardHeader
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.DividedList
import com.softwaremchaves.entraesai.ui.components.FieldLabel
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.LegendDot
import com.softwaremchaves.entraesai.ui.components.LinkButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.MiniBar
import com.softwaremchaves.entraesai.ui.components.Money
import com.softwaremchaves.entraesai.ui.components.MonthDateField
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.Pill
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.components.SpaceRow
import com.softwaremchaves.entraesai.ui.components.Tone
import com.softwaremchaves.entraesai.ui.components.defaultDateIn
import com.softwaremchaves.entraesai.ui.dayMonth
import com.softwaremchaves.entraesai.ui.percentOneDecimal
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.theme.AppTheme

/** Tela Mês. Só exibe: todo número vem pronto do MonthViewModel (regras no :domain). */
@Composable
fun MonthScreen(
    viewModel: MonthViewModel,
    onAddInstallment: () -> Unit,
    onGoToPlan: () -> Unit,
    onOpenConflicts: () -> Unit,
    contentPadding: PaddingValues,
) {
    val conflictCount by viewModel.conflictCount.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val flash by viewModel.flash.collectAsStateWithLifecycle()
    val billsExpanded by viewModel.billsExpanded.collectAsStateWithLifecycle()
    val s = state ?: return

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (conflictCount > 0) item { ConflictBanner(conflictCount, onOpenConflicts) }
        item { MarginCard(s) }
        item { CardLimitCard(s) }
        item { CashReserveCard(s) }
        item { LeisureCard(s) }
        item { IncomeCard(s, flash?.takeIf { it.target == Flash.Target.INCOME }, viewModel) }
        item { BillsCard(s, billsExpanded, flash?.takeIf { it.target == Flash.Target.BILLS }, viewModel) }
        item { CardFixedCostsCard(s, onGoToPlan) }
        item { InstallmentsCard(s, onAddInstallment) }
        item { VariablesCard(s) }
        item { LedgerCard(s) }
    }
}

@Composable
internal fun ConflictBanner(count: Int, onOpen: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (count == 1) "1 conflito resolvido na sincronização" else "$count conflitos resolvidos na sincronização",
                Modifier.weight(1f),
                fontSize = 15.sp,
            )
            LinkButton("Ver", onOpen)
        }
    }
}

@Composable
private fun MarginCard(s: MonthUiState) {
    val c = AppTheme.colors
    val margin = s.result.freeMargin
    AppCard {
        CardTitle("Margem livre", Modifier.padding(bottom = 10.dp))
        Money(brl(margin), fontSize = 38.sp, fontWeight = FontWeight.Medium, color = if (margin < 0) c.bad else c.ink)
        Spacer(Modifier.height(6.dp))
        Muted(
            if (margin >= 0) "Ainda cabe no cartão este mês, depois de fixos, parcelas e variáveis."
            else "Os gastos passaram do teto do cartão.",
        )
    }
}

@Composable
private fun CardLimitCard(s: MonthUiState) {
    val c = AppTheme.colors
    val u = s.usage
    val r = s.result
    val (label, tone) = when (u.status) {
        CardStatus.OK -> "Dentro do limite" to Tone.OK
        CardStatus.WARNING -> "Perto do limite" to Tone.WARN
        CardStatus.OVER -> "Limite estourado" to Tone.BAD
    }
    AppCard {
        CardHeader("Limite do cartão", Modifier.padding(bottom = 2.dp)) { Pill(label, tone) }
        SpaceRow(Modifier.padding(bottom = 10.dp)) {
            Money(brl(u.used), fontSize = 20.sp)
            Spacer(Modifier.weight(1f))
            Muted("de ${brl(u.ceiling)} · ${u.basisPoints?.let(::percentOneDecimal) ?: "∞"}%")
        }
        // Barra empilhada: fixos, parcelas e variáveis sobre a escala max(teto, uso).
        val cap = maxOf(u.ceiling, u.used, 1L).toFloat()
        val segments = listOf(r.cardFixedCosts to c.seg1, r.installments to c.seg2, r.variables to c.accent)
        BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
            val barWidth = maxWidth
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.line)) {
                segments.forEach { (value, color) ->
                    val f by animateFloatAsState(value.coerceAtLeast(0) / cap, label = "seg")
                    Box(Modifier.fillMaxHeight().width(barWidth * f).background(color))
                }
            }
            if (u.ceiling > 0) {
                Box(
                    Modifier.offset(x = barWidth * (0.8f * u.ceiling / cap) - 1.dp).width(2.dp).fillMaxHeight()
                        .alpha(0.55f).clip(RoundedCornerShape(1.dp)).background(c.ink)
                        .semantics { contentDescription = "80% do teto" },
                )
            }
        }
        FlowRow(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("Fixos no cartão" to segments[0], "Parcelas" to segments[1], "Variáveis" to segments[2]).forEach { (name, seg) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LegendDot(seg.second)
                    Text(name, fontSize = 13.sp)
                    Money(brl(seg.first), fontSize = 13.sp)
                }
            }
        }
        Muted("A marca no fim da barra é 80% do teto: depois dela o aviso fica laranja.", Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ProgressCard(title: String, spent: Long, limit: Long, note: String? = null) {
    AppCard {
        CardTitle(title, Modifier.padding(bottom = 10.dp))
        SpaceRow(Modifier.padding(bottom = 8.dp)) {
            Money(brl(spent))
            Spacer(Modifier.weight(1f))
            Muted("de ${brl(limit)}")
        }
        MiniBar(if (limit > 0) spent.toFloat() / limit else 0f, over = spent > limit)
        note?.let { Muted(it, Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun CashReserveCard(s: MonthUiState) =
    ProgressCard("Capital de giro (dinheiro e Pix)", s.result.cashSpent, s.plan.cashReserve)

@Composable
private fun LeisureCard(s: MonthUiState) {
    val spent = s.result.leisureSpent
    val limit = s.plan.leisure
    val head = if (spent > limit) "Passou do limite em ${brl(spent - limit)}" else "Restam ${brl(limit - spent)}"
    ProgressCard(
        "Desfrute", spent, limit,
        "$head. Lance em Lançar, na categoria Desfrute. Esses gastos não entram no teto do cartão.",
    )
}

@Composable
private fun IncomeCard(s: MonthUiState, flash: Flash?, viewModel: MonthViewModel) {
    val c = AppTheme.colors
    var formOpen by rememberSaveable { mutableStateOf(false) }
    var armed by remember { mutableStateOf<String?>(null) }
    val planned = s.plan.plannedIncome
    AppCard {
        CardHeader("Entradas do mês") {
            Muted("Receita ")
            Money(brl(s.result.income), fontSize = 13.sp, color = c.muted)
        }
        if (s.incomeEntries.isEmpty()) {
            Muted("Nenhuma entrada lançada. O mês usa a receita prevista no Plano, ${brl(planned)}.", small = false)
        } else {
            DividedList(s.incomeEntries) { e -> IncomeRow(e, armed == e.id) { if (armed == e.id) { viewModel.deleteIncome(e); armed = null } else armed = e.id } }
            val diff = s.incomeEntries.sumOf { it.amount } - planned
            val diffText = when {
                diff > 0 -> " · acima em ${brl(diff)}"
                diff < 0 -> " · abaixo em ${brl(-diff)}"
                else -> ""
            }
            Muted("Previsto no Plano: ${brl(planned)}$diffText", Modifier.padding(top = 10.dp))
            // Decisão 0 (docs/dominio.md): a soma só vale quando o mês é marcado como completo.
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .clickable(role = Role.Switch) { viewModel.setIncomeComplete(!s.incomeComplete) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Receita do mês completa", fontWeight = FontWeight.Medium)
                    Muted(if (s.incomeComplete) "O mês usa a soma das entradas." else "Até marcar, o mês usa a receita prevista.")
                }
                Switch(
                    s.incomeComplete,
                    onCheckedChange = { viewModel.setIncomeComplete(it) },
                    colors = SwitchDefaults.colors(uncheckedTrackColor = c.bg, uncheckedBorderColor = c.seg2, uncheckedThumbColor = c.seg2),
                )
            }
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
        if (formOpen) {
            IncomeForm(s, onSave = { name, value, date -> if (viewModel.addIncome(name, value, date)) formOpen = false }, onCancel = { formOpen = false; viewModel.clearFlash() })
        } else {
            GhostButton("Adicionar entrada", { formOpen = true; viewModel.clearFlash() }, Modifier.padding(top = 12.dp), small = true)
        }
    }
}

@Composable
private fun IncomeRow(e: IncomeEntry, armed: Boolean, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SpaceRow {
                Text(e.name, Modifier.weight(1f))
                Money(brl(e.amount))
            }
            Muted(dayMonth(e.date))
        }
        Spacer(Modifier.width(12.dp))
        ArmedDeleteButton(armed, onDelete)
    }
}

@Composable
private fun IncomeForm(s: MonthUiState, onSave: (String, String, java.time.LocalDate) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var value by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(defaultDateIn(s.period)) }
    Column(Modifier.padding(top = 12.dp)) {
        FieldLabel("Nome")
        AppTextField(name, { name = it }, placeholder = "Ex.: Salário")
        FieldLabel("Valor", Modifier.padding(top = 14.dp))
        AppTextField(value, { value = it }, placeholder = "0,00", money = true)
        FieldLabel("Data", Modifier.padding(top = 14.dp))
        MonthDateField(date, s.period, { date = it })
        PrimaryButton("Salvar entrada", { onSave(name, value, date) }, Modifier.padding(top = 18.dp))
        GhostButton("Cancelar", onCancel, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun BillsCard(s: MonthUiState, expanded: Boolean, flash: Flash?, viewModel: MonthViewModel) {
    val c = AppTheme.colors
    val b = s.bills
    var payOpen by rememberSaveable { mutableStateOf<String?>(null) }
    var armedUndo by remember { mutableStateOf<String?>(null) }
    AppCard {
        // Cabeçalho do acordeão: o resumo fica visível mesmo recolhido.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Recolher contas" else "Mostrar contas") { viewModel.toggleBills() }
                .semantics { stateDescription = if (expanded) "aberto" else "fechado" },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardTitle("Contas do mês", Modifier.weight(1f))
                Muted(
                    "${b.paidCount} de ${b.totalCount} pagas" +
                        if (b.skippedCount > 0) " · ${b.skippedCount} ${if (b.skippedCount == 1) "dispensada" else "dispensadas"}" else "",
                )
                val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "chev")
                Icon(AppIcons.Chevron, null, Modifier.padding(start = 8.dp).size(20.dp).rotate(angle), tint = c.muted)
            }
            val total = b.paidAmount + b.remainingAmount
            MiniBar(if (total > 0) b.paidAmount.toFloat() / total else 0f, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val next = b.next
                Text(
                    if (next == null) "Todas as contas pagas"
                    else "Próxima: ${next.name} · ${next.day?.let { "dia $it" } ?: "sem dia"} · ${brl(next.amount)}",
                    Modifier.weight(1f),
                    fontSize = 13.sp,
                )
                if (b.overdueCount > 0) {
                    Pill("${b.overdueCount} ${if (b.overdueCount == 1) "atrasada" else "atrasadas"}", Tone.WARN, Modifier.padding(start = 8.dp))
                }
            }
            Muted("Falta pagar ${brl(b.remainingAmount)}", Modifier.padding(top = 4.dp))
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
        AnimatedVisibility(expanded) {
            DividedList(b.items, Modifier.padding(top = 12.dp)) { item ->
                val key = item.ref.key()
                BillRow(
                    item = item,
                    undoArmed = armedUndo == key,
                    payOpen = payOpen == key,
                    period = s.period,
                    onTick = {
                        when (val ref = item.ref) {
                            is BillRef.Allocation -> viewModel.setAllocationPaid(ref.kind, !item.paid)
                            is BillRef.Fixed -> when {
                                item.pending -> { payOpen = if (payOpen == key) null else key; viewModel.clearFlash() }
                                armedUndo != key -> armedUndo = key
                                item.skipped -> { viewModel.setBillSkipped(ref.fixedCostId, false); armedUndo = null }
                                else -> { viewModel.undoBill(ref.fixedCostId); armedUndo = null }
                            }
                        }
                    },
                    onPay = { value, date -> if (viewModel.payBill((item.ref as BillRef.Fixed).fixedCostId, value, date)) payOpen = null },
                    onSkip = { viewModel.setBillSkipped((item.ref as BillRef.Fixed).fixedCostId, true); payOpen = null },
                    onCancelPay = { payOpen = null },
                )
            }
        }
    }
}

private fun BillRef.key(): String = when (this) {
    is BillRef.Allocation -> "a-" + kind.name
    is BillRef.Fixed -> fixedCostId
}

@Composable
private fun BillRow(
    item: BillItem,
    undoArmed: Boolean,
    payOpen: Boolean,
    period: MonthPeriod,
    onTick: () -> Unit,
    onPay: (String, java.time.LocalDate) -> Unit,
    onSkip: () -> Unit,
    onCancelPay: () -> Unit,
) {
    val c = AppTheme.colors
    val isFixed = item.ref is BillRef.Fixed
    val sub = when {
        undoArmed && item.skipped -> "Toque de novo para voltar a cobrar este mês"
        undoArmed -> "Toque de novo para desfazer o pagamento"
        item.skipped -> "dispensada este mês"
        item.paid && isFixed -> "pago em ${dayMonth(item.paidDate!!)}" +
            if (item.paidAmount != item.amount) " · previsto ${brl(item.amount)}" else ""
        item.paid -> "pago"
        else -> item.day?.let { "dia $it" } ?: "sem dia"
    }
    val tickLabel = when {
        item.skipped -> "Voltar a cobrar ${item.name} este mês"
        item.paid -> "Desfazer pagamento de ${item.name}"
        else -> "Registrar pagamento de ${item.name}"
    }
    Column {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp, 44.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Checkbox, onClickLabel = tickLabel) { onTick() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape)
                        .then(
                            when {
                                item.paid -> Modifier.background(c.accent)
                                item.skipped -> Modifier.background(c.seg2)
                                else -> Modifier.border(2.dp, c.seg2, CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.paid) Icon(AppIcons.Check, null, Modifier.size(16.dp), tint = c.onAccent)
                    if (item.skipped) Icon(AppIcons.Skip, null, Modifier.size(16.dp), tint = c.ink)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    color = if (item.pending) c.ink else c.muted,
                    textDecoration = if (item.skipped) TextDecoration.LineThrough else null,
                )
                Text(sub, fontSize = 13.sp, color = if (undoArmed) c.bad else c.muted)
            }
            Money(brl(item.paidAmount ?: item.amount), color = if (item.pending) c.ink else c.muted, strike = item.skipped)
        }
        if (payOpen) PayPanel(item, period, onPay, onSkip, onCancelPay)
    }
}

@Composable
private fun PayPanel(
    item: BillItem,
    period: MonthPeriod,
    onPay: (String, java.time.LocalDate) -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = AppTheme.colors
    var value by rememberSaveable { mutableStateOf(plainNumber(item.amount)) }
    var date by remember { mutableStateOf(defaultDateIn(period)) }
    Column(
        Modifier.padding(top = 6.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("Valor pago")
                AppTextField(value, { value = it }, background = c.surface, money = false)
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("Data")
                MonthDateField(date, period, { date = it }, background = c.surface)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Confirmar", { onPay(value, date) }, Modifier.weight(1f), small = true)
            GhostButton("Cancelar", onCancel, Modifier.weight(1f), small = true)
        }
        // Alguém pagou, crédito etc.: a conta vale zero só neste mês e continua no plano.
        GhostButton("Dispensar este mês", onSkip, Modifier.fillMaxWidth(), small = true)
    }
}

/** Fixos no cartão do plano do mês (snapshot se fechado): só consulta; edição no Plano. */
@Composable
private fun CardFixedCostsCard(s: MonthUiState, onGoToPlan: () -> Unit) {
    val c = AppTheme.colors
    val costs = s.plan.cardFixedCosts
    AppCard {
        CardHeader("Fixos no cartão") {
            Muted("Neste mês ")
            Money(brl(s.result.cardFixedCosts), fontSize = 13.sp, color = c.muted)
        }
        if (costs.isEmpty()) {
            Muted("Nenhum fixo no cartão.", small = false)
        } else {
            DividedList(costs) { cost ->
                SpaceRow {
                    Text(cost.name, Modifier.weight(1f))
                    Money(brl(cost.amount))
                }
            }
            Muted("Vêm na fatura e já saem do teto do cartão todo mês.", Modifier.padding(top = 8.dp))
        }
        LinkButton("Editar no Plano", onGoToPlan, Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun InstallmentsCard(s: MonthUiState, onAdd: () -> Unit) {
    val c = AppTheme.colors
    AppCard {
        CardHeader("Parcelas") {
            Muted("Neste mês ")
            Money(brl(s.result.installments), fontSize = 13.sp, color = c.muted)
        }
        if (s.installments.isEmpty()) {
            Muted("Nenhuma parcela cadastrada.", small = false)
        } else {
            DividedList(s.installments) { row ->
                SpaceRow {
                    Column(Modifier.weight(1f)) {
                        Text(row.installment.name)
                        Muted(row.info)
                    }
                    Money(brl(row.installment.amount), color = if (row.activeNow) c.ink else c.muted)
                }
            }
        }
        LinkButton("Cadastrar compra parcelada", onAdd, Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun VariablesCard(s: MonthUiState) {
    val c = AppTheme.colors
    AppCard {
        CardTitle("Variáveis no mês", Modifier.padding(bottom = 10.dp))
        DividedList(s.categories) { cat ->
            Column {
                SpaceRow {
                    Column(Modifier.weight(1f)) {
                        Text(cat.category.name)
                        val count = "${cat.count} ${if (cat.count == 1) "lançamento" else "lançamentos"}"
                        // Reembolsáveis aparece para saber quanto cobrar, mas não entra na conta (decisão 9).
                        Muted(if (cat.category.isReimbursable) "$count · a cobrar, fora da conta" else count)
                    }
                    Money(brl(cat.spent))
                    if (cat.category.planned > 0) Muted("de ${brl(cat.category.planned)}")
                }
                if (cat.category.planned > 0) {
                    MiniBar(cat.spent.toFloat() / cat.category.planned, over = cat.spent > cat.category.planned, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun LedgerCard(s: MonthUiState) {
    val r = s.result
    val lines = listOf(
        Triple("Receita", brl(r.income), LedgerKind.PLAIN),
        Triple("Alocações", "− " + brl(r.allocations), LedgerKind.SUB),
        Triple("Saldo para gastos", brl(r.balanceForSpending), LedgerKind.TOTAL),
        Triple("Gastos fixos no extrato", "− " + brl(r.bankFixedCosts), LedgerKind.SUB),
        Triple("Capital de giro", "− " + brl(r.cashReserve), LedgerKind.SUB),
        Triple("Teto do cartão", brl(r.cardCeiling), LedgerKind.TOTAL),
        Triple("Gastos fixos no cartão", "− " + brl(r.cardFixedCosts), LedgerKind.SUB),
        Triple("Disponível no cartão", brl(r.cardAvailable), LedgerKind.TOTAL),
        Triple("Parcelas", "− " + brl(r.installments), LedgerKind.SUB),
        Triple("Valor disponível para gasto", brl(r.spendableAmount), LedgerKind.TOTAL),
        Triple("Variáveis lançados", "− " + brl(r.variables), LedgerKind.SUB),
        Triple("Margem livre", brl(r.freeMargin), LedgerKind.TOTAL),
    )
    val c = AppTheme.colors
    AppCard {
        CardTitle("Como o número é calculado", Modifier.padding(bottom = 10.dp))
        lines.forEachIndexed { i, (label, value, kind) ->
            if (i > 0) HorizontalDivider(color = c.line, thickness = 1.dp)
            val weight = if (kind == LedgerKind.TOTAL) FontWeight.SemiBold else FontWeight.Normal
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    Modifier.weight(1f).padding(start = if (kind == LedgerKind.SUB) 14.dp else 0.dp),
                    color = if (kind == LedgerKind.SUB) c.muted else c.ink,
                    fontWeight = weight,
                )
                Money(value, fontWeight = weight)
            }
        }
    }
}

private enum class LedgerKind { PLAIN, SUB, TOTAL }
