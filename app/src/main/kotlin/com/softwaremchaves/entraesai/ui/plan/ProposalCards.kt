package com.softwaremchaves.entraesai.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppTextField
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.DividedList
import com.softwaremchaves.entraesai.ui.components.FieldLabel
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.Pill
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.components.Tone
import com.softwaremchaves.entraesai.ui.components.WarnNote
import com.softwaremchaves.entraesai.ui.sync.SharingViewModel
import com.softwaremchaves.entraesai.ui.sync.StatusTone
import com.softwaremchaves.entraesai.ui.sync.syncStatusLine
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import kotlinx.coroutines.delay

enum class FixedKind { BANK, CARD }

/** Atalho para a tela Compartilhamento, com o status do sync em uma linha. */
@Composable
fun SharingCard(sharing: SharingViewModel, onOpen: () -> Unit) {
    val status by sharing.status.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val line = syncStatusLine(status, now)
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("Compartilhamento", Modifier.padding(bottom = 4.dp))
                Text(
                    line.text,
                    fontSize = 14.sp,
                    color = when (line.tone) {
                        StatusTone.ERROR -> AppTheme.colors.bad
                        StatusTone.OK -> AppTheme.colors.accent
                        StatusTone.NEUTRAL -> AppTheme.colors.muted
                    },
                )
            }
            Spacer(Modifier.width(12.dp))
            GhostButton("Abrir", onOpen, Modifier.width(96.dp), small = true)
        }
    }
}

/** Dono: propostas de membros esperando decisão. */
@Composable
fun PendingProposalsCard(items: List<PlanViewModel.ProposalItem>, onApprove: (String) -> Unit, onReject: (String) -> Unit) {
    AppCard {
        CardTitle("Propostas pendentes (${items.size})", Modifier.padding(bottom = 10.dp))
        DividedList(items) { p ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(p.description, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Muted("Proposto por ${p.proposer}")
                if (p.stale) WarnNote("O item mudou depois da proposta. Confira antes de aprovar.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Aprovar", { onApprove(p.key) }, Modifier.weight(1f), small = true)
                    GhostButton("Recusar", { onReject(p.key) }, Modifier.weight(1f), small = true)
                }
            }
        }
    }
}

/** Membro: as propostas deste aparelho. "Cancelar" nas pendentes e "OK" nas decididas apagam a proposta. */
@Composable
fun MyProposalsCard(items: List<PlanViewModel.ProposalItem>, onDismiss: (String) -> Unit) {
    AppCard {
        CardTitle("Suas propostas", Modifier.padding(bottom = 10.dp))
        DividedList(items) { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.description, fontSize = 15.sp)
                    when (p.status) {
                        ProposalStatus.PENDING -> Pill("aguardando", Tone.WARN)
                        ProposalStatus.APPROVED -> Pill("aprovada", Tone.OK)
                        ProposalStatus.REJECTED -> Pill("recusada", Tone.BAD)
                    }
                }
                GhostButton(
                    if (p.status == ProposalStatus.PENDING) "Cancelar" else "OK",
                    { onDismiss(p.key) },
                    Modifier.width(96.dp),
                    small = true,
                )
            }
        }
    }
}

/** Membro: nome e valor do fixo novo (ele só vira item do plano depois que o dono aprovar). */
@Composable
fun AddFixedDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, amount: String) -> Unit,
    extra: @Composable () -> Unit = {},
) {
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Muted("Vira uma proposta para o dono aprovar.", Modifier.padding(bottom = 12.dp))
                FieldLabel("Nome")
                AppTextField(name, { name = it }, placeholder = "Ex.: Internet")
                FieldLabel("Valor por mês", Modifier.padding(top = 12.dp))
                AppTextField(amount, { amount = it }, placeholder = "0,00")
                extra()
            }
        },
        confirmButton = { TextButton({ onConfirm(name, amount) }) { Text("Propor") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

/** Compartilhamento e propostas juntos, para o Plano da PJ: a lista é uma só e vale para os dois perfis. */
@Composable
fun SharingSection(viewModel: PlanViewModel, sharing: SharingViewModel, onOpenSharing: () -> Unit) {
    val pending by viewModel.pendingProposals.collectAsStateWithLifecycle()
    val mine by viewModel.myProposals.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        error?.let { Message(it, error = true) }
        SharingCard(sharing, onOpenSharing)
        if (pending.isNotEmpty()) PendingProposalsCard(pending, viewModel::approve, viewModel::reject)
        if (mine.isNotEmpty()) MyProposalsCard(mine, viewModel::dismiss)
    }
}
