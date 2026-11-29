package com.softwaremchaves.entraesai.ui.add

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.LEISURE_CATEGORY_ID
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppTextField
import com.softwaremchaves.entraesai.ui.components.ArmedDeleteButton
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.ChipGroup
import com.softwaremchaves.entraesai.ui.components.DividedList
import com.softwaremchaves.entraesai.ui.components.FieldLabel
import com.softwaremchaves.entraesai.ui.components.GhostButton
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
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import kotlinx.coroutines.launch

@Composable
fun AddScreen(viewModel: AddViewModel, startWithInstallment: Boolean, contentPadding: PaddingValues) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val flash by viewModel.flash.collectAsStateWithLifecycle()
    var installmentMode by rememberSaveable(startWithInstallment) { mutableStateOf(startWithInstallment) }
    // Lançamento carregado no formulário para edição (id); nulo = formulário de gasto novo.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val s = state ?: return
    // Sumiu (apagado ou trocou de mês): volta para gasto novo.
    val editing = s.expenses.firstOrNull { it.id == editingId }
    LaunchedEffect(editingId, editing) { if (editingId != null && editing == null) editingId = null }

    LazyColumn(state = listState, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Segmented(
                listOf(false to "Gasto", true to "Parcelado"),
                installmentMode,
                { installmentMode = it; editingId = null; viewModel.clearFlash() },
            )
        }
        if (!installmentMode) {
            item { ExpenseForm(s, editing, { editingId = null }, flash, viewModel) }
            item {
                ExpenseList(s, editingId, viewModel) { e ->
                    editingId = e.id
                    viewModel.clearFlash()
                    scope.launch { listState.animateScrollToItem(0) }
                }
            }
        } else {
            item { InstallmentForm(s.isOpen, flash, viewModel) }
            item { InstallmentList(s, viewModel) }
        }
    }
}

@Composable
private fun ExpenseForm(
    s: AddViewModel.UiState,
    editing: Expense?,
    onDoneEditing: () -> Unit,
    flash: AddViewModel.Flash?,
    viewModel: AddViewModel,
) {
    var amount by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(s.plan.variableCategories.firstOrNull()?.id ?: LEISURE_CATEGORY_ID) }
    var method by rememberSaveable { mutableStateOf(PaymentMethod.CARD) }
    var date by remember(s.period) { mutableStateOf(defaultDateIn(s.period)) }
    // Id carregado nos campos; nome carregado não dispara a sugestão de categoria.
    var loadedId by rememberSaveable { mutableStateOf<String?>(null) }
    var loadedName by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(editing?.id) {
        if (editing != null) {
            if (loadedId != editing.id) {
                amount = plainNumber(editing.amount)
                name = editing.name
                category = editing.categoryId
                method = editing.method
                date = editing.date
                loadedName = editing.name
            }
        } else if (loadedId != null) {
            // Saiu da edição: formulário volta ao padrão de gasto novo.
            amount = ""; name = ""; loadedName = null
            category = s.plan.variableCategories.firstOrNull()?.id ?: LEISURE_CATEGORY_ID
            method = PaymentMethod.CARD
            date = defaultDateIn(s.period)
        }
        loadedId = editing?.id
    }

    // Nome repetido sugere a categoria da última vez.
    LaunchedEffect(name) {
        if (name == loadedName) return@LaunchedEffect
        viewModel.suggestedCategory(name)?.let { category = it }
    }

    AppCard {
        CardTitle(if (editing != null) "Editar gasto" else "Novo gasto variável", Modifier.padding(bottom = 10.dp))
        FieldLabel("Valor")
        AppTextField(amount, { amount = it }, placeholder = "0,00", money = true)
        FieldLabel("Nome do gasto", Modifier.padding(top = 14.dp))
        AppTextField(name, { name = it }, placeholder = "Ex.: Mercado Atacadão")
        // Equivalente ao <datalist>: nomes já usados que começam com o que foi digitado.
        val query = name.trim()
        val hints = if (query.isEmpty()) emptyList() else
            s.knownNames.filter { it.startsWith(query, ignoreCase = true) && !it.equals(query, ignoreCase = true) }.take(4)
        hints.forEach { hint ->
            Text(
                hint,
                Modifier.fillMaxWidth().clickable(role = Role.Button) { name = hint }.padding(horizontal = 12.dp, vertical = 10.dp),
                color = AppTheme.colors.accent,
            )
        }
        FieldLabel("Categoria", Modifier.padding(top = 14.dp))
        ChipGroup(
            s.plan.variableCategories.map { it.id to it.name } + (LEISURE_CATEGORY_ID to "Desfrute"),
            category,
            { category = it },
        )
        FieldLabel("Pago com", Modifier.padding(top = 14.dp))
        Segmented(listOf(PaymentMethod.CARD to "Cartão", PaymentMethod.CASH to "Dinheiro ou Pix"), method, { method = it })
        FieldLabel("Data", Modifier.padding(top = 14.dp))
        MonthDateField(date, s.period, { date = it })
        PrimaryButton(
            if (editing != null) "Salvar alteração" else "Lançar gasto",
            {
                if (viewModel.saveExpense(amount, name, category, method, date, editing?.id)) {
                    if (editing != null) {
                        onDoneEditing() // o LaunchedEffect limpa os campos
                    } else {
                        amount = ""
                        name = ""
                    }
                }
            },
            Modifier.padding(top = 18.dp),
        )
        if (editing != null) {
            GhostButton("Cancelar", { viewModel.clearFlash(); onDoneEditing() }, Modifier.padding(top = 10.dp))
        }
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun ExpenseList(s: AddViewModel.UiState, editingId: String?, viewModel: AddViewModel, onEdit: (Expense) -> Unit) {
    var armed by remember { mutableStateOf<String?>(null) }
    AppCard {
        CardTitle("Lançamentos de ${monthTitle(s.month)}", Modifier.padding(bottom = 10.dp))
        if (s.expenses.isEmpty()) {
            Muted("Nenhum lançamento neste mês.", small = false)
        } else {
            Muted("Toque num lançamento para editar.", Modifier.padding(bottom = 6.dp))
            DividedList(s.expenses) { e ->
                ExpenseRow(e, s, armed == e.id, editingId == e.id, { onEdit(e) }) {
                    if (armed == e.id) { viewModel.deleteExpense(e); armed = null } else armed = e.id
                }
            }
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, s: AddViewModel.UiState, armed: Boolean, editing: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Editar", onClick = onEdit)) {
            SpaceRow {
                Text(e.name, Modifier.weight(1f), color = if (editing) AppTheme.colors.accent else AppTheme.colors.ink)
                Money(brl(e.amount))
            }
            val method = if (e.method == PaymentMethod.CARD) "Cartão" else "Dinheiro ou Pix"
            Muted("${categoryName(s.plan, e.categoryId)} · ${dayMonth(e.date)} · $method" + if (editing) " · editando" else "")
        }
        Spacer(Modifier.width(12.dp))
        ArmedDeleteButton(armed, onDelete)
    }
}

@Composable
private fun InstallmentForm(isOpen: Boolean, flash: AddViewModel.Flash?, viewModel: AddViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }
    var current by rememberSaveable { mutableStateOf("1") }
    AppCard {
        CardTitle("Compra parcelada", Modifier.padding(bottom = 10.dp))
        FieldLabel("O que foi comprado")
        AppTextField(name, { name = it }, placeholder = "Ex.: Notebook")
        FieldLabel("Valor da parcela", Modifier.padding(top = 14.dp))
        AppTextField(amount, { amount = it }, placeholder = "0,00", money = true)
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("Total de parcelas")
                AppTextField(total, { total = it.filter(Char::isDigit) }, placeholder = "10", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("Parcela deste mês")
                AppTextField(current, { current = it.filter(Char::isDigit) }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }
        Muted(
            "Use 1 se a primeira parcela cobra neste mês e 0 se ela só vem no mês que vem. Para uma compra antiga, informe em qual parcela você está.",
            Modifier.padding(top = 8.dp),
        )
        if (!isOpen) {
            WarnNote(
                "Mês fechado: a parcela também entra nos meses seguintes em que ainda cobra e no plano atual, " +
                    "mudando o mês aberto e a projeção.",
                Modifier.padding(top = 12.dp),
            )
        }
        PrimaryButton(
            "Cadastrar parcelas",
            {
                if (viewModel.addInstallment(name, amount, total, current)) {
                    name = ""; amount = ""; total = ""; current = "1"
                }
            },
            Modifier.padding(top = 18.dp),
        )
        flash?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
    }
}

@Composable
private fun InstallmentList(s: AddViewModel.UiState, viewModel: AddViewModel) {
    var armed by remember { mutableStateOf<String?>(null) }
    AppCard {
        CardTitle("Parcelas cadastradas", Modifier.padding(bottom = 10.dp))
        if (!s.isOpen && s.installments.isNotEmpty()) {
            WarnNote("Remover aqui tira a parcela deste mês e de todos os seguintes, incluindo o mês aberto.", Modifier.padding(bottom = 10.dp))
        }
        if (s.installments.isEmpty()) {
            Muted("Nenhuma parcela cadastrada.", small = false)
        } else {
            DividedList(s.installments) { row ->
                val id = row.installment.id
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SpaceRow {
                            Text(row.installment.name, Modifier.weight(1f))
                            Money(brl(row.installment.amount), color = if (row.activeNow) AppTheme.colors.ink else AppTheme.colors.muted)
                        }
                        Muted(row.info)
                    }
                    Spacer(Modifier.width(12.dp))
                    ArmedDeleteButton(armed == id, { if (armed == id) { viewModel.removeInstallment(id); armed = null } else armed = id }, label = "Remover")
                }
            }
            Text(
                "Ainda a pagar nas parcelas com fim definido: ${brl(s.commitment)}",
                Modifier.padding(top = 12.dp),
                color = AppTheme.colors.muted,
                fontSize = 13.sp,
            )
        }
    }
}
