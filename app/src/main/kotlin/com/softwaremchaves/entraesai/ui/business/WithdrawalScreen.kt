package com.softwaremchaves.entraesai.ui.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppTextField
import com.softwaremchaves.entraesai.ui.components.ArmedDeleteButton
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.DividedList
import com.softwaremchaves.entraesai.ui.components.FieldLabel
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Money
import com.softwaremchaves.entraesai.ui.components.MonthDateField
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.components.Segmented
import com.softwaremchaves.entraesai.ui.components.SpaceRow
import com.softwaremchaves.entraesai.ui.components.WarnNote
import com.softwaremchaves.entraesai.ui.components.defaultDateIn
import com.softwaremchaves.entraesai.ui.dayMonth
import com.softwaremchaves.entraesai.ui.label
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.rateText
import com.softwaremchaves.entraesai.ui.symbol
import java.time.YearMonth

@Composable
fun WithdrawalScreen(viewModel: WithdrawalViewModel, contentPadding: PaddingValues) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val flash by viewModel.flash.collectAsStateWithLifecycle()
    val s = state ?: return

    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val content = s.content
        if (content == null) {
            item { Message("A PJ não tem dados em ${monthTitle(s.month)}.", error = false) }
        } else {
            item { WithdrawalForm(s.month, content, flash, viewModel) }
            item { WithdrawalList(content, viewModel) }
        }
    }
}

@Composable
private fun WithdrawalForm(
    month: YearMonth,
    content: WithdrawalViewModel.Content,
    flash: WithdrawalViewModel.Flash?,
    viewModel: WithdrawalViewModel,
) {
    val currency = content.currency
    val foreign = currency != BusinessCurrency.BRL
    val period = MonthPeriod.calendar(month)
    var amount by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var inBrl by rememberSaveable(currency) { mutableStateOf(false) }
    // Uma retirada ou pagamento muda a cotação vigente: o campo acompanha.
    var rate by rememberSaveable(month, currency, content.plannedRate) {
        mutableStateOf(if (content.plannedRate > 0) rateText(content.plannedRate) else "")
    }
    var date by remember(month) { mutableStateOf(defaultDateIn(period)) }

    AppCard {
        CardTitle("Nova retirada", Modifier.padding(bottom = 10.dp))
        Muted(
            "Do mês: ${money(content.fromMonth, currency)}" +
                (content.withCash?.let { " · com o caixa: ${money(it, currency)}" } ?: ""),
            small = false,
        )
        if (foreign) {
            Segmented(
                listOf(false to "Em ${currency.label}", true to "Em real"),
                inBrl,
                { inBrl = it },
                Modifier.padding(top = 12.dp),
            )
        }
        FieldLabel(
            when {
                !foreign -> "Valor"
                inBrl -> "Quanto chega em real"
                else -> "Quanto sai em ${currency.label}"
            },
            Modifier.padding(top = 14.dp),
        )
        AppTextField(amount, { amount = it }, placeholder = "0,00", money = true)
        if (foreign) {
            FieldLabel("Cotação da conversão (R$ por ${currency.symbol})", Modifier.padding(top = 14.dp))
            AppTextField(rate, { rate = it }, placeholder = "0,0000", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            viewModel.unusualRate(rate, content.currentRate)?.let {
                UnusualRateNote(it, content.currentRate, Modifier.padding(top = 8.dp))
            }
            viewModel.convert(amount, rate, inBrl, currency)?.let {
                Message(
                    if (inBrl) "Saem ${money(it.amount, currency)}" else "Chegam ${brl(it.brlAmount)}",
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        FieldLabel("Nome", Modifier.padding(top = 14.dp))
        AppTextField(name, { name = it }, placeholder = "Distribuição de lucros")
        FieldLabel("Data", Modifier.padding(top = 14.dp))
        MonthDateField(date, period, { date = it })
        PrimaryButton(
            "Salvar retirada",
            {
                if (viewModel.save(amount, rate, inBrl, name, date)) {
                    amount = ""
                    name = ""
                }
            },
            Modifier.padding(top = 18.dp),
        )
        flash?.let {
            if (it.warn) WarnNote(it.text, Modifier.padding(top = 12.dp))
            else Message(it.text, it.error, Modifier.padding(top = 12.dp))
        }
    }
}

/** Aviso de cotação fora do comum, usado na retirada e no pagamento. Não impede salvar. */
@Composable
internal fun UnusualRateNote(rate: Long, current: Long, modifier: Modifier = Modifier) {
    WarnNote("Cotação de ${rateText(rate)}, bem diferente da atual (${rateText(current)}). Confere?", modifier)
}

@Composable
private fun WithdrawalList(content: WithdrawalViewModel.Content, viewModel: WithdrawalViewModel) {
    var armed by remember { mutableStateOf<String?>(null) }
    AppCard {
        CardTitle("Distribuição de lucros", Modifier.padding(bottom = 10.dp))
        if (content.withdrawals.isEmpty()) {
            Muted("Nenhuma retirada ainda.", small = false)
        } else {
            DividedList(content.withdrawals) { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SpaceRow {
                            Text(w.name, Modifier.weight(1f))
                            Money(money(w.amount, content.currency))
                        }
                        Muted(dayMonth(w.date) + (w.rate?.let { " · ${brl(w.brlAmount)} a ${rateText(it)}" } ?: ""))
                    }
                    Spacer(Modifier.width(12.dp))
                    ArmedDeleteButton(armed == w.id, { if (armed == w.id) { viewModel.delete(w.id); armed = null } else armed = w.id })
                }
            }
        }
    }
}
