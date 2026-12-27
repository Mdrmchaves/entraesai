package com.softwaremchaves.entraesai.ui.plan

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.remainingCount
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.ArmedDeleteButton
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.CommitField
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Money
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.installmentInfo
import com.softwaremchaves.entraesai.ui.monthTitle
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.sync.SharingViewModel
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import java.math.BigDecimal
import java.time.LocalDate

@Composable
fun PlanScreen(
    viewModel: PlanViewModel,
    backup: BackupViewModel,
    profiles: @Composable () -> Unit,
    sharing: SharingViewModel,
    onOpenSharing: () -> Unit,
    contentPadding: PaddingValues,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isMember by viewModel.isMember.collectAsStateWithLifecycle()
    val proposalSent by viewModel.proposalSent.collectAsStateWithLifecycle()
    val pending by viewModel.pendingProposals.collectAsStateWithLifecycle()
    val mine by viewModel.myProposals.collectAsStateWithLifecycle()
    // Membro: "Adicionar fixo" pede nome e valor, porque o item novo só existe como proposta (não aparece na lista até o dono aprovar).
    var addFixed by remember { mutableStateOf<FixedKind?>(null) }
    val error by viewModel.error.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val s = state ?: return
    val plan = s.plan
    // Um único "armado para remover" na tela inteira, como no protótipo.
    var armed by remember { mutableStateOf<String?>(null) }
    fun armedRemove(id: String, remove: () -> Unit) {
        if (armed == id) { remove(); armed = null } else armed = id
    }

    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!s.isOpen) {
            item {
                Message("Editando o plano de ${monthTitle(s.month)} (mês fechado). O plano atual não muda.", error = false)
            }
        }
        error?.let { item { Message(it, error = true) } }
        item { SharingCard(sharing, onOpenSharing) }
        if (pending.isNotEmpty()) item { PendingProposalsCard(pending, viewModel::approve, viewModel::reject) }
        if (proposalSent) item { Message("Proposta enviada ao dono. Vale depois que ele aprovar.") }
        if (mine.isNotEmpty()) item { MyProposalsCard(mine, viewModel::dismiss) }
        item {
            AppCard {
                CardTitle("Resumo", Modifier.padding(bottom = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("Teto do cartão ")
                    Money(brl(s.result.cardCeiling), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("Disponível no cartão ")
                    Money(brl(s.result.cardAvailable), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        item {
            Section("Receita e alocações") {
                Labeled("Receita prevista por mês") { MoneyCommit(plan.plannedIncome, viewModel::setPlannedIncome) }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Labeled("Oferta %", Modifier.width(72.dp)) {
                        CommitField(percentText(plan.offeringBasisPointsOfIncome), viewModel::setOfferingPercent, numeric = true)
                    }
                    Labeled("Reserva", Modifier.weight(1f)) { MoneyCommit(plan.savings, viewModel::setSavings) }
                    Labeled("Desfrute (limite)", Modifier.weight(1f)) { MoneyCommit(plan.leisure, viewModel::setLeisure) }
                }
                Muted("A oferta é % da receita do mês.", Modifier.padding(top = 4.dp))
                Labeled("Capital de giro (dinheiro e Pix)", Modifier.padding(top = 12.dp)) {
                    MoneyCommit(plan.cashReserve, viewModel::setCashReserve)
                }
                if (s.isOpen) {
                    Labeled("Fechamento da fatura (dia)", Modifier.padding(top = 12.dp).width(200.dp)) {
                        CommitField(plan.closingDay?.toString() ?: "", viewModel::setClosingDay, numeric = true, keyboardType = KeyboardType.Number)
                    }
                    Muted(
                        "No dia do fechamento, a partir das 00:00, já começa o mês seguinte (dia 2: Outubro vai de 02/10 a 01/11). " +
                            "Vazio = mês do calendário. Mudar vale daqui para frente; meses fechados mantêm o período deles.",
                        Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        item {
            Section("Fixos no extrato") {
                ItemList(plan.bankFixedCosts.map { it.id }) { i ->
                    val f = plan.bankFixedCosts[i]
                    ItemBlock(f.name, { viewModel.renameBank(f.id, it) }) {
                        Labeled("Valor", Modifier.weight(1f)) { MoneyCommit(f.amount) { viewModel.setBankAmount(f.id, it) } }
                        Labeled("Dia", Modifier.width(64.dp)) {
                            CommitField(f.day?.toString() ?: "", { viewModel.setBankDay(f.id, it) }, numeric = true, keyboardType = KeyboardType.Number)
                        }
                        ArmedDeleteButton(armed == f.id, { armedRemove(f.id) { viewModel.removeBank(f.id) } }, label = "Remover")
                    }
                }
                GhostButton("Adicionar fixo", { if (isMember) addFixed = FixedKind.BANK else viewModel.addBank() }, Modifier.padding(top = 12.dp), small = true)
            }
        }
        item {
            Section("Fixos no cartão") {
                ItemList(plan.cardFixedCosts.map { it.id }) { i ->
                    val f = plan.cardFixedCosts[i]
                    ItemBlock(f.name, { viewModel.renameCard(f.id, it) }) {
                        Labeled("Valor", Modifier.weight(1f)) { MoneyCommit(f.amount) { viewModel.setCardAmount(f.id, it) } }
                        ArmedDeleteButton(armed == f.id, { armedRemove(f.id) { viewModel.removeCard(f.id) } }, label = "Remover")
                    }
                }
                GhostButton("Adicionar fixo", { if (isMember) addFixed = FixedKind.CARD else viewModel.addCard() }, Modifier.padding(top = 12.dp), small = true)
            }
        }
        item {
            Section("Parcelas") {
                Muted(
                    "Compras novas entram em Lançar, na aba Parcelado. Aqui você corrige valores. Restam é quantas parcelas " +
                        "ainda faltam, contando o mês aberto; deixe vazio para sem fim.",
                    Modifier.padding(bottom = 10.dp),
                )
                ItemList(plan.installments.map { it.id }) { i ->
                    val p = plan.installments[i]
                    ItemBlock(p.name, { viewModel.renameInstallment(p.id, it) }) {
                        Labeled("Valor", Modifier.weight(1f)) { MoneyCommit(p.amount) { viewModel.setInstallmentAmount(p.id, it) } }
                        Labeled("Restam", Modifier.width(64.dp)) {
                            CommitField(
                                p.remainingCount(s.month)?.toString() ?: "",
                                { viewModel.setInstallmentRemaining(p.id, it) },
                                numeric = true,
                                keyboardType = KeyboardType.Number,
                            )
                        }
                        ArmedDeleteButton(armed == p.id, { armedRemove(p.id) { viewModel.removeInstallment(p.id) } }, label = "Remover")
                    }
                    Muted(installmentInfo(p, s.month), Modifier.padding(top = 4.dp))
                }
                GhostButton("Adicionar parcela", viewModel::addInstallment, Modifier.padding(top = 12.dp), small = true)
            }
        }
        item {
            Section("Previsto de variáveis por mês") {
                // Reembolsáveis não tem previsto: fica fora da conta (decisão 9).
                val planned = plan.variableCategories.filter { !it.isReimbursable }
                ItemList(planned.map { it.id }) { i ->
                    val v = planned[i]
                    Labeled(v.name) { MoneyCommit(v.planned) { viewModel.setPlannedVariable(v.id, it) } }
                }
                GhostButton("Usar gastos deste mês como previsto", viewModel::useActualAsPlanned, Modifier.padding(top = 12.dp), small = true)
                notice?.let { Message(it, modifier = Modifier.padding(top = 12.dp)) }
            }
        }
        item { profiles() }
        item { BackupCard(backup) }
    }

    addFixed?.let { kind ->
        AddFixedDialog(
            title = if (kind == FixedKind.BANK) "Novo fixo no extrato" else "Novo fixo no cartão",
            onDismiss = { addFixed = null },
            onConfirm = { name, amount ->
                if (kind == FixedKind.BANK) viewModel.addBank(name, amount) else viewModel.addCard(name, amount)
                addFixed = null
            },
        )
    }
}

internal fun percentText(basisPoints: Int): String =
    BigDecimal.valueOf(basisPoints.toLong(), 2).stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    AppCard {
        CardTitle(title, Modifier.padding(bottom = 10.dp))
        content()
    }
}

/** .item small: rótulo pequeno acima do campo. */
@Composable
internal fun Labeled(label: String, modifier: Modifier = Modifier, field: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, fontSize = 12.sp, color = AppTheme.colors.muted, maxLines = 1)
        field()
    }
}

@Composable
internal fun MoneyCommit(cents: Long, onCommit: (String) -> Unit) =
    CommitField(plainNumber(cents), onCommit, numeric = true)

/** Lista com divisores; `key` mantém o estado de cada campo preso ao item certo quando a lista muda. */
@Composable
internal fun ItemList(ids: List<String>, item: @Composable (Int) -> Unit) {
    ids.forEachIndexed { i, id ->
        key(id) {
            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = AppTheme.colors.line, thickness = 1.dp)
            Column { item(i) }
        }
    }
}

/** .item: nome numa linha, valores e "Remover" embaixo. */
@Composable
internal fun ItemBlock(name: String, onRename: (String) -> Unit, sub: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CommitField(name, onRename, contentDescription = "Nome")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom, content = sub)
    }
}

@Composable
internal fun BackupCard(viewModel: BackupViewModel) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    // Seletores de arquivo do sistema (Storage Access Framework): não precisam de permissão.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.exportTo(uri, resolver)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFrom(uri, resolver)
    }
    AppCard {
        CardTitle("Dados", Modifier.padding(bottom = 10.dp))
        Muted(
            "Os dados ficam só neste aparelho: desinstalar o app apaga tudo. Exporte um backup de vez em quando. " +
                "Importar substitui o plano e junta o resto, sem duplicar.",
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Exportar backup", { exportLauncher.launch("entraesai-backup-${LocalDate.now()}.json") }, Modifier.weight(1f), small = true)
            GhostButton(
                "Importar backup",
                { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                Modifier.weight(1f),
                small = true,
            )
        }
        message?.let { Message(it.text, it.error, Modifier.padding(top = 12.dp)) }
    }
}
