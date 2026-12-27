package com.softwaremchaves.entraesai.ui.business

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.BusinessItem
import com.softwaremchaves.entraesai.domain.INITIAL_RATE
import com.softwaremchaves.entraesai.domain.INSS_ID
import com.softwaremchaves.entraesai.domain.TAX_ID
import com.softwaremchaves.entraesai.domain.TITHE_BASIS_POINTS
import com.softwaremchaves.entraesai.domain.TITHE_ID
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
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.components.SpaceRow
import com.softwaremchaves.entraesai.ui.components.WarnNote
import com.softwaremchaves.entraesai.ui.components.defaultDateIn
import com.softwaremchaves.entraesai.ui.dayMonth
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.month.ConflictBanner
import com.softwaremchaves.entraesai.ui.percent
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.rateText
import com.softwaremchaves.entraesai.ui.symbol
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import java.time.LocalDate

/** Tela Mês da PJ. Só exibe: os números vêm do BusinessMonthViewModel (regras no :domain). */
@Composable
fun BusinessMonthScreen(
    viewModel: BusinessMonthViewModel,
    conflictCount: Int,
    onGoToPlan: () -> Unit,
    onOpenConflicts: () -> Unit,
    contentPadding: PaddingValues,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val flash by viewModel.flash.collectAsStateWithLifecycle()
    val s = state ?: return
    fun flashOf(target: BusinessMonthFlash.Target) = flash?.takeIf { it.target == target }

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (conflictCount > 0) item { ConflictBanner(conflictCount, onOpenConflicts) }
        item { DistributableCard(s, onGoToPlan) }
        if (s.carriedCash != null && s.endCash != null) {
            item { CompanyCashCard(s, s.carriedCash, s.endCash) }
        }
        item { SplitCard(s) }
        item { BusinessIncomeCard(s, flashOf(BusinessMonthFlash.Target.INCOME), viewModel) }
        item {
            CostsCard(
                "Custos operacionais", s.result.operationalTotal, s.result.operationalEstimated, s.operational, s,
                flashOf(BusinessMonthFlash.Target.OPERATIONAL), viewModel,
            )
        }
        s.tithe?.let { tithe ->
            item {
                CostsCard(
                    "Dízimo", tithe.item.effective, s.result.titheEstimated, listOf(tithe), s,
                    flashOf(BusinessMonthFlash.Target.TITHE), viewModel,
                )
            }
        }
        item {
            CostsCard(
                "Custos eletivos", s.result.electiveTotal, s.result.electiveEstimated, s.elective, s,
                flashOf(BusinessMonthFlash.Target.ELECTIVE), viewModel,
            )
        }
        item { WithdrawalsCard(s, flashOf(BusinessMonthFlash.Target.WITHDRAWALS), viewModel) }
    }
}

/** Pontos-base → "11%" ou "2,50%". */
private fun shortPercent(basisPoints: Int): String = percent(basisPoints.toLong()).replace(",00%", "%")

@Composable
private fun DistributableCard(s: BusinessMonthUiState, onGoToPlan: () -> Unit) {
    val currency = s.plan.currency
    val r = s.result
    AppCard {
        CardTitle(if (s.isOpen) "Ainda dá para distribuir" else "Sobrou do mês", Modifier.padding(bottom = 10.dp))
        Money(money(s.distributable, currency), fontSize = 38.sp, fontWeight = FontWeight.Medium)
        s.distributableBrl?.let { Muted("Cerca de ${brl(it)} na cotação ${rateText(s.plan.plannedRate)}") }
        MiniBar(s.withdrawnFraction, over = s.cashShortfall != null, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
        Muted("Já retirado ${money(r.withdrawn, currency)} de ${money(s.monthAvailable, currency)} do mês")
        if (r.rateMissing) {
            WarnNote("Falta a cotação prevista no Plano: custos em real não entraram na conta.", Modifier.padding(top = 12.dp))
            LinkButton("Abrir o Plano", onGoToPlan)
        }
        if (s.initialRate) {
            WarnNote(
                "Usando a cotação inicial de ${rateText(INITIAL_RATE)}. Ajuste no Plano, se precisar.",
                Modifier.padding(top = 12.dp),
            )
            LinkButton("Abrir o Plano", onGoToPlan)
        }
        if (s.isOpen && !r.incomeConfirmed) {
            WarnNote("Estimativa: a receita do mês ainda não está completa.", Modifier.padding(top = 12.dp))
        }
        if (r.remaining < 0) {
            val shortfall = s.cashShortfall
            if (shortfall != null) {
                Message(
                    "Faltam ${money(shortfall, currency)}: o caixa não cobre os custos e as retiradas.",
                    error = true,
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else {
                WarnNote("Este mês usa ${money(-r.remaining, currency)} do caixa.", Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
private fun CompanyCashCard(s: BusinessMonthUiState, carried: Long, end: Long) {
    val c = AppTheme.colors
    val currency = s.plan.currency
    AppCard {
        CardTitle("Caixa da empresa", Modifier.padding(bottom = 10.dp))
        CashLine("Vindo dos meses anteriores", money(carried, currency))
        HorizontalDivider(color = c.line, thickness = 1.dp)
        CashLine(
            if (s.result.remaining < 0) "Usado neste mês" else "Ainda não distribuído neste mês",
            money(s.result.remaining, currency),
        )
        HorizontalDivider(color = c.line, thickness = 1.dp)
        CashLine(
            if (s.isOpen) "Caixa previsto no fim do mês" else "Caixa no fim do mês",
            money(end, currency),
            FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CashLine(label: String, value: String, weight: FontWeight = FontWeight.Normal) {
    SpaceRow(Modifier.padding(vertical = 7.dp)) {
        Text(label, Modifier.weight(1f), fontWeight = weight)
        Money(value, fontWeight = weight)
    }
}

@Composable
private fun SplitCard(s: BusinessMonthUiState) {
    val c = AppTheme.colors
    val r = s.result
    val colors = listOf(c.seg1, c.warn, c.seg2, c.accent)
    AppCard {
        CardHeader("Para onde vai a entrada") {
            Money(money(r.income, s.plan.currency), fontSize = 13.sp, color = c.muted)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val barWidth = maxWidth
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.line)) {
                s.split.forEachIndexed { i, fraction ->
                    val f by animateFloatAsState(fraction, label = "seg")
                    Box(Modifier.fillMaxHeight().width(barWidth * f).background(colors[i]))
                }
            }
        }
        Column(Modifier.padding(top = 10.dp)) {
            SplitLine(s, colors[0], "Custos operacionais", r.operationalTotal, r.afterOperational)
            r.tithe?.let {
                HorizontalDivider(color = c.line, thickness = 1.dp)
                SplitLine(s, colors[1], "Dízimo", it.effective, r.afterTithe)
            }
            HorizontalDivider(color = c.line, thickness = 1.dp)
            SplitLine(s, colors[2], "Custos eletivos", r.electiveTotal, r.available)
            HorizontalDivider(color = c.line, thickness = 1.dp)
            SplitLine(s, colors[3], "Disponível para distribuir", r.available, null)
        }
    }
}

@Composable
private fun SplitLine(s: BusinessMonthUiState, color: Color, label: String, value: Long, left: Long?) {
    Column(Modifier.padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LegendDot(color)
            Text(label, Modifier.weight(1f).padding(start = 8.dp))
            Money(money(value, s.plan.currency))
        }
        if (left != null) {
            SpaceRow(Modifier.padding(start = 18.dp)) {
                Muted("resta", Modifier.weight(1f))
                Money(money(left, s.plan.currency), fontSize = 13.sp, color = AppTheme.colors.muted)
            }
        }
    }
}

@Composable
private fun BusinessIncomeCard(s: BusinessMonthUiState, flash: BusinessMonthFlash?, viewModel: BusinessMonthViewModel) {
    val c = AppTheme.colors
    val currency = s.plan.currency
    var formOpen by rememberSaveable(s.month) { mutableStateOf(false) }
    var armed by remember(s.month) { mutableStateOf<String?>(null) }
    val planned = money(s.plan.plannedIncome, currency)
    AppCard {
        CardHeader("Entradas do mês") {
            Muted("Receita ")
            Money(money(s.result.income, currency), fontSize = 13.sp, color = c.muted)
        }
        if (s.incomeLines.isEmpty()) {
            Muted(
                if (s.isOpen) "Nenhuma entrada lançada. O mês usa a receita prevista no Plano, $planned."
                else "Nenhuma entrada lançada neste mês.",
                small = false,
            )
        } else {
            DividedList(s.incomeLines) { line ->
                val e = line.entry
                val note = line.noteBrl?.let { " · nota ${brl(it)} a ${rateText(e.noteRate)}" }.orEmpty()
                DeletableLine(e.name, money(e.amount, currency), dayMonth(e.date) + note, armed == e.id) {
                    if (armed == e.id) {
                        viewModel.deleteIncome(e)
                        armed = null
                    } else {
                        armed = e.id
                    }
                }
            }
            val diff = s.incomeDifference
            val diffText = when {
                diff > 0 -> " · acima em ${money(diff, currency)}"
                diff < 0 -> " · abaixo em ${money(-diff, currency)}"
                else -> ""
            }
            Muted("Previsto no Plano: $planned$diffText", Modifier.padding(top = 10.dp))
            // Mês fechado usa sempre a soma das entradas: não há o que marcar.
            if (s.isOpen) {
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
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
        if (formOpen) {
            BusinessIncomeForm(
                s,
                onSave = { name, value, rate, date -> if (viewModel.addIncome(name, value, rate, date)) formOpen = false },
                onCancel = { formOpen = false; viewModel.clearFlash() },
            )
        } else {
            GhostButton("Adicionar entrada", { formOpen = true; viewModel.clearFlash() }, Modifier.padding(top = 12.dp), small = true)
        }
    }
}

/** Entrada ou retirada: nome e valor, detalhe embaixo e exclusão armada. */
@Composable
private fun DeletableLine(name: String, value: String, detail: String, armed: Boolean, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SpaceRow {
                Text(name, Modifier.weight(1f))
                Money(value)
            }
            Muted(detail)
        }
        Spacer(Modifier.width(12.dp))
        ArmedDeleteButton(armed, onDelete)
    }
}

@Composable
private fun BusinessIncomeForm(
    s: BusinessMonthUiState,
    onSave: (String, String, String, LocalDate) -> Unit,
    onCancel: () -> Unit,
) {
    val symbol = s.plan.currency.symbol
    var name by rememberSaveable(s.month) { mutableStateOf("") }
    var value by rememberSaveable(s.month) { mutableStateOf("") }
    var rate by rememberSaveable(s.month) {
        mutableStateOf(if (s.plan.plannedRate > 0) rateText(s.plan.plannedRate) else "")
    }
    var date by rememberSaveable(s.month) { mutableStateOf(defaultDateIn(s.period)) }
    Column(Modifier.padding(top = 12.dp)) {
        FieldLabel("Nome")
        AppTextField(name, { name = it }, placeholder = "Ex.: Contrato A")
        FieldLabel("Valor ($symbol)", Modifier.padding(top = 14.dp))
        AppTextField(value, { value = it }, placeholder = "0,00", money = true)
        if (s.plan.isForeign) {
            FieldLabel("Cotação da nota (R$ por $symbol)", Modifier.padding(top = 14.dp))
            AppTextField(rate, { rate = it }, placeholder = "0,0000", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        FieldLabel("Data", Modifier.padding(top = 14.dp))
        MonthDateField(date, s.period, { date = it })
        PrimaryButton("Salvar entrada", { onSave(name, value, rate, date) }, Modifier.padding(top = 18.dp))
        GhostButton("Cancelar", onCancel, Modifier.padding(top = 8.dp))
    }
}

/** Operacionais, dízimo ou eletivos, com pagamento item a item. [estimated]: o total ainda pode mudar. */
@Composable
private fun CostsCard(
    title: String,
    total: Long,
    estimated: Boolean,
    lines: List<BusinessItemLine>,
    s: BusinessMonthUiState,
    flash: BusinessMonthFlash?,
    viewModel: BusinessMonthViewModel,
) {
    var payOpen by rememberSaveable(s.month) { mutableStateOf<String?>(null) }
    var armedUndo by remember(s.month) { mutableStateOf<String?>(null) }
    AppCard {
        CardHeader(title) {
            if (estimated) Muted("estimado ")
            Money(money(total, s.plan.currency), fontSize = 13.sp, color = AppTheme.colors.muted)
        }
        if (lines.isEmpty()) {
            Muted("Nenhum custo.", small = false)
        } else {
            DividedList(lines) { line ->
                val id = line.item.id
                Column {
                    CostRow(line, s, undoArmed = armedUndo == id) {
                        viewModel.clearFlash()
                        when {
                            line.item.payment == null && !line.item.skipped -> {
                                armedUndo = null
                                payOpen = if (payOpen == id) null else id
                            }
                            armedUndo != id -> armedUndo = id
                            line.item.skipped -> {
                                viewModel.setSkipped(line.item, false)
                                armedUndo = null
                            }
                            else -> {
                                viewModel.undoPayment(id)
                                armedUndo = null
                            }
                        }
                    }
                    if (payOpen == id && line.item.payment == null && !line.item.skipped) {
                        BusinessPayPanel(
                            line.item,
                            s,
                            onPay = { brlText, amountText, date ->
                                if (viewModel.pay(line.item, brlText, amountText, date)) payOpen = null
                            },
                            // O dízimo não se dispensa: ele se desliga no Plano.
                            onSkip = if (id == TITHE_ID) null else {
                                { viewModel.setSkipped(line.item, true); payOpen = null }
                            },
                            onCancel = { payOpen = null; viewModel.clearFlash() },
                        )
                    }
                    val suggested = s.suggestedTax
                    if (id == TAX_ID && suggested != null) {
                        TaxSuggestion(suggested, s.plan.taxBasisPointsOfNotes, viewModel::applySuggestedTax)
                    }
                }
            }
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun CostRow(line: BusinessItemLine, s: BusinessMonthUiState, undoArmed: Boolean, onTick: () -> Unit) {
    val c = AppTheme.colors
    val item = line.item
    val payment = item.payment
    val paid = payment != null
    val done = paid || item.skipped
    val sub = when {
        undoArmed && item.skipped -> "Toque de novo para voltar a cobrar este mês"
        undoArmed -> "Toque de novo para desfazer o pagamento"
        item.skipped -> "dispensado este mês"
        payment != null -> "pago em ${dayMonth(payment.date)}" +
            (line.paidBrl?.let { brlPaid -> " · ${brl(brlPaid)}" + line.paidRate?.let { " a ${rateText(it)}" }.orEmpty() }.orEmpty())
        else -> {
            when (item.id) {
                TAX_ID -> "${shortPercent(s.plan.taxBasisPointsOfNotes)} das notas"
                INSS_ID -> "${shortPercent(s.plan.inssBasisPointsOfProLabore)} do pró-labore"
                TITHE_ID -> "${shortPercent(TITHE_BASIS_POINTS)} depois dos operacionais"
                else -> item.day?.let { "dia $it" } ?: "sem dia"
            }
        }
    }
    val tickLabel = when {
        item.skipped -> "Voltar a cobrar ${item.name} este mês"
        paid -> "Desfazer pagamento de ${item.name}"
        else -> "Registrar pagamento de ${item.name}"
    }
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
                            paid -> Modifier.background(c.accent)
                            item.skipped -> Modifier.background(c.seg2)
                            else -> Modifier.border(2.dp, c.seg2, CircleShape)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (paid) Icon(AppIcons.Check, null, Modifier.size(16.dp), tint = c.onAccent)
                if (item.skipped) Icon(AppIcons.Skip, null, Modifier.size(16.dp), tint = c.ink)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = if (done) c.muted else c.ink,
                textDecoration = if (item.skipped) TextDecoration.LineThrough else null,
            )
            Text(sub, fontSize = 13.sp, color = if (undoArmed) c.bad else c.muted)
        }
        Spacer(Modifier.width(8.dp))
        // Conta em real sem pagar: o valor certo é o real; o que vai sair da conta é só uma estimativa.
        // Dispensado mostra o previsto riscado, como no PF; nas somas ele vale zero.
        val unpaidBrl = item.brlAmount.takeIf { !paid }
        val color = if (done) c.muted else c.ink
        when {
            unpaidBrl == null ->
                Money(money(if (item.skipped) item.amount else item.effective, s.plan.currency), color = color, strike = item.skipped)
            item.skipped -> Money(brl(unpaidBrl), color = color, strike = true)
            else -> Column(horizontalAlignment = Alignment.End) {
                Money(brl(unpaidBrl))
                if (item.amount > 0) Muted("cerca de ${money(item.amount, s.plan.currency)}")
            }
        }
    }
}

@Composable
private fun BusinessPayPanel(
    item: BusinessItem,
    s: BusinessMonthUiState,
    onPay: (String, String, LocalDate) -> Unit,
    onSkip: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val c = AppTheme.colors
    val symbol = s.plan.currency.symbol
    val inBrl = item.brlAmount != null
    var brlValue by rememberSaveable(s.month, item.id) { mutableStateOf(item.brlAmount?.let(::plainNumber).orEmpty()) }
    var typed by rememberSaveable(s.month, item.id) { mutableStateOf(if (inBrl) "" else plainNumber(item.amount)) }
    var edited by rememberSaveable(s.month, item.id) { mutableStateOf(false) }
    var date by rememberSaveable(s.month, item.id) { mutableStateOf(defaultDateIn(s.period)) }
    // Conta em real: o que saiu acompanha o valor da conta até ser digitado.
    val amount = if (inBrl && !edited) estimatedAccountText(brlValue, s.plan.plannedRate) else typed
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Column(
        Modifier.padding(top = 6.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (inBrl) {
                Column(Modifier.weight(1f)) {
                    FieldLabel("Valor da conta (R$)")
                    AppTextField(brlValue, { brlValue = it }, background = c.surface, keyboard = decimal)
                }
            }
            Column(Modifier.weight(1f)) {
                FieldLabel(if (inBrl) "Saiu da conta ($symbol)" else "Valor pago")
                AppTextField(amount, { if (it != amount) { typed = it; edited = true } }, background = c.surface, keyboard = decimal)
            }
            if (!inBrl) {
                Column(Modifier.weight(1f)) {
                    FieldLabel("Data")
                    MonthDateField(date, s.paymentPeriod, { date = it }, background = c.surface)
                }
            }
        }
        if (inBrl) {
            val rate = typedRate(brlValue, amount)
            Muted(
                if (rate == null) "Preencha os dois valores."
                else "Cotação que saiu: ${rateText(rate)}" + if (edited) "" else " (estimada)",
            )
            unusualPaymentRate(brlValue, amount, s.currentRate)?.let { UnusualRateNote(it, s.currentRate) }
            Column {
                FieldLabel("Data")
                MonthDateField(date, s.paymentPeriod, { date = it }, background = c.surface)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Confirmar", { onPay(brlValue, amount, date) }, Modifier.weight(1f), small = true)
            GhostButton("Cancelar", onCancel, Modifier.weight(1f), small = true)
        }
        onSkip?.let { GhostButton("Dispensar este mês", it, Modifier.fillMaxWidth(), small = true) }
    }
}

/** O imposto pago não bate com a alíquota do Plano: oferece atualizar. */
@Composable
private fun TaxSuggestion(suggested: Int, planned: Int, onApply: () -> Unit) {
    Column(Modifier.padding(top = 6.dp)) {
        Message("O valor pago dá ${shortPercent(suggested)} das notas. O Plano usa ${shortPercent(planned)}.")
        GhostButton("Atualizar o Plano para ${shortPercent(suggested)}", onApply, Modifier.padding(top = 8.dp), small = true)
    }
}

@Composable
private fun WithdrawalsCard(s: BusinessMonthUiState, flash: BusinessMonthFlash?, viewModel: BusinessMonthViewModel) {
    val currency = s.plan.currency
    var armed by remember(s.month) { mutableStateOf<String?>(null) }
    AppCard {
        CardHeader("Distribuição de lucros") {
            Money(money(s.result.withdrawn, currency), fontSize = 13.sp, color = AppTheme.colors.muted)
        }
        if (s.withdrawalLines.isEmpty()) {
            Muted("Nenhuma retirada neste mês.", small = false)
        } else {
            DividedList(s.withdrawalLines) { line ->
                val w = line.withdrawal
                val conversion = line.rate?.let { " · ${brl(w.brlAmount)} a ${rateText(it)}" }.orEmpty()
                DeletableLine(w.name, money(w.amount, currency), dayMonth(w.date) + conversion, armed == w.id) {
                    if (armed == w.id) {
                        viewModel.deleteWithdrawal(w.id)
                        armed = null
                    } else {
                        armed = w.id
                    }
                }
            }
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
    }
}
