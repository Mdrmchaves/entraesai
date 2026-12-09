package com.softwaremchaves.entraesai.ui.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.softwaremchaves.entraesai.data.sync.DeviceInfo
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppTextField
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.DividedList
import com.softwaremchaves.entraesai.ui.components.FieldLabel
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.LinkButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.components.Pill
import com.softwaremchaves.entraesai.ui.components.PrimaryButton
import com.softwaremchaves.entraesai.ui.components.Tone
import com.softwaremchaves.entraesai.ui.components.WarnNote
import com.softwaremchaves.entraesai.ui.plan.BackupViewModel
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import com.softwaremchaves.entraesai.ui.theme.NumberStyle
import java.time.LocalDate
import kotlinx.coroutines.delay

private enum class Mode { NONE, CREATE, JOIN, RECOVER }

/** Tela Compartilhamento (decisão 8): criar, entrar, recuperar, convidar, aparelhos e sair. */
@Composable
fun SharingScreen(vm: SharingViewModel, backup: BackupViewModel, onBack: () -> Unit, contentPadding: PaddingValues) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val codeShown = ui.recoveryCode != null
    // Com o código na tela só se sai depois de marcar "Guardei o código".
    BackHandler(enabled = codeShown) {}
    // O convite leva a chave do orçamento: não fica guardado depois que a tela fecha.
    DisposableEffect(Unit) { onDispose { vm.clearInvite() } }

    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!codeShown) item { LinkButton("‹ Voltar", onBack) }
        ui.error?.let { item { Message(it, error = true) } }
        ui.busy?.let { item { Busy(it) } }
        when {
            codeShown -> item { RecoveryCodeCard(ui.recoveryCode!!, vm::recoveryCodeSaved) }
            !status.paired -> {
                status.lastError?.let { item { Message(it, error = true) } }
                unpairedItems(vm, backup, ui.busy != null)
            }
            else -> pairedItems(vm, ui, status.role ?: DeviceRole.MEMBER, status.lastError, status.syncing, status.lastSyncAtMillis)
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
        Text(text, fontSize = 15.sp)
    }
}

private fun Context.copySensitive(label: String, text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    clipboard.setPrimaryClip(clip)
}

@Composable
private fun RecoveryCodeCard(code: String, onSaved: () -> Unit) {
    val context = LocalContext.current
    var saved by rememberSaveable { mutableStateOf(false) }
    var copied by rememberSaveable { mutableStateOf(false) }
    AppCard {
        CardTitle("Código de recuperação", Modifier.padding(bottom = 10.dp))
        Text(code, style = NumberStyle.copy(fontSize = 20.sp, lineHeight = 30.sp), color = AppTheme.colors.ink)
        PrimaryButton(if (copied) "Copiado" else "Copiar", { context.copySensitive("Código de recuperação", code); copied = true }, Modifier.padding(top = 12.dp), small = true)
        Muted(
            "Guarde no seu gerenciador de senhas. Com ele você recupera o orçamento como dono se perder este celular. Não mostramos de novo.",
            Modifier.padding(top = 12.dp),
        )
        Row(
            Modifier.padding(top = 8.dp).clickable(role = Role.Checkbox) { saved = !saved },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(saved, { saved = it })
            Text("Guardei o código", fontSize = 15.sp)
        }
        if (saved) PrimaryButton("Continuar", onSaved, Modifier.padding(top = 8.dp))
    }
}

// ---------- Não pareado ----------

private fun androidx.compose.foundation.lazy.LazyListScope.unpairedItems(vm: SharingViewModel, backup: BackupViewModel, busy: Boolean) {
    item { UnpairedCard(vm, backup, busy) }
}

@Composable
private fun UnpairedCard(vm: SharingViewModel, backup: BackupViewModel, busy: Boolean) {
    var mode by rememberSaveable { mutableStateOf(Mode.NONE) }
    var name by rememberSaveable { mutableStateOf(vm.defaultName) }
    var link by rememberSaveable { mutableStateOf("") }
    var recoveryCode by rememberSaveable { mutableStateOf("") }
    var confirmJoin by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val resolver = context.contentResolver
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) backup.exportTo(uri, resolver)
    }
    val backupMessage by backup.message.collectAsStateWithLifecycle()

    AppCard {
        when (mode) {
            Mode.NONE -> {
                CardTitle("Compartilhar o orçamento", Modifier.padding(bottom = 10.dp))
                Muted(
                    "Use o mesmo orçamento em dois celulares. Os dados ficam no celular e vão cifrados para o servidor; ele não consegue lê-los.",
                    Modifier.padding(bottom = 12.dp),
                )
                PrimaryButton("Criar orçamento compartilhado", { mode = Mode.CREATE })
                GhostButton("Entrar em um orçamento", { mode = Mode.JOIN }, Modifier.padding(top = 8.dp))
                GhostButton("Recuperar como dono", { mode = Mode.RECOVER }, Modifier.padding(top = 8.dp))
            }
            Mode.CREATE -> {
                CardTitle("Criar orçamento compartilhado", Modifier.padding(bottom = 10.dp))
                Muted("Este celular vira o dono do orçamento: só ele convida e remove aparelhos e aprova mudanças no plano.", Modifier.padding(bottom = 12.dp))
                FieldLabel("Nome deste aparelho")
                AppTextField(name, { name = it })
                PrimaryButton("Criar", { if (!busy) vm.createBudget(name) }, Modifier.padding(top = 12.dp))
                GhostButton("Voltar", { mode = Mode.NONE }, Modifier.padding(top = 8.dp), small = true)
            }
            Mode.JOIN -> {
                CardTitle("Entrar em um orçamento", Modifier.padding(bottom = 10.dp))
                WarnNote("Os dados deste celular serão SUBSTITUÍDOS pelos do orçamento e não voltam. Se precisar deles, exporte um backup antes.")
                GhostButton(
                    "Exportar backup agora",
                    { exportLauncher.launch("entraesai-backup-${LocalDate.now()}.json") },
                    Modifier.padding(top = 8.dp),
                    small = true,
                )
                backupMessage?.let { Message(it.text, it.error, Modifier.padding(top = 8.dp)) }
                PrimaryButton(
                    "Escanear QR do convite",
                    { scanQr(context, onResult = { link = it; vm.clearError() }, onError = { vm.setError(it) }) },
                    Modifier.padding(top = 12.dp),
                )
                FieldLabel("Ou cole o link do convite", Modifier.padding(top = 12.dp))
                AppTextField(link, { link = it })
                FieldLabel("Nome deste aparelho", Modifier.padding(top = 12.dp))
                AppTextField(name, { name = it })
                if (link.isNotBlank()) PrimaryButton("Entrar", { confirmJoin = true }, Modifier.padding(top = 12.dp))
                GhostButton("Voltar", { mode = Mode.NONE }, Modifier.padding(top = 8.dp), small = true)
            }
            Mode.RECOVER -> {
                CardTitle("Recuperar como dono", Modifier.padding(bottom = 10.dp))
                Muted(
                    "Use o código de recuperação guardado quando o orçamento foi criado. Este celular vira o dono e o aparelho antigo é desligado.",
                    Modifier.padding(bottom = 12.dp),
                )
                FieldLabel("Código de recuperação")
                AppTextField(recoveryCode, { recoveryCode = it })
                FieldLabel("Nome deste aparelho", Modifier.padding(top = 12.dp))
                AppTextField(name, { name = it })
                PrimaryButton("Recuperar", { if (!busy) vm.recover(recoveryCode, name) }, Modifier.padding(top = 12.dp))
                GhostButton("Voltar", { mode = Mode.NONE }, Modifier.padding(top = 8.dp), small = true)
            }
        }
    }

    if (confirmJoin) {
        AlertDialog(
            onDismissRequest = { confirmJoin = false },
            title = { Text("Substituir os dados deste celular?") },
            text = { Text("Tudo o que está aqui será trocado pelo conteúdo do orçamento. Isso não pode ser desfeito.") },
            confirmButton = { TextButton({ confirmJoin = false; if (!busy) vm.join(link, name) }) { Text("Substituir e entrar") } },
            dismissButton = { TextButton({ confirmJoin = false }) { Text("Cancelar") } },
        )
    }
}

/** Leitor de QR do Google Play services: não pede permissão de câmera. */
private fun scanQr(context: Context, onResult: (String) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode -> barcode.rawValue?.let(onResult) }
        .addOnFailureListener { onError("Não foi possível abrir o leitor de QR neste celular. Cole o link do convite.") }
}

// ---------- Pareado ----------

private fun androidx.compose.foundation.lazy.LazyListScope.pairedItems(
    vm: SharingViewModel,
    ui: SharingUiState,
    role: DeviceRole,
    lastError: String?,
    syncing: Boolean,
    lastSyncAt: Long?,
) {
    item { StatusCard(vm, role, lastError, syncing, lastSyncAt) }
    if (role == DeviceRole.OWNER) item { InviteCard(vm, ui.invite) }
    item { DevicesCard(vm, ui, role) }
    if (role == DeviceRole.MEMBER) item { LeaveCard(vm) }
}

@Composable
private fun StatusCard(vm: SharingViewModel, role: DeviceRole, lastError: String?, syncing: Boolean, lastSyncAt: Long?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val status by vm.status.collectAsStateWithLifecycle()
    val line = syncStatusLine(status, now)
    AppCard {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Sincronização", Modifier.weight(1f))
            Pill(if (role == DeviceRole.OWNER) "Dono" else "Membro")
        }
        Text(
            line.text,
            fontSize = 15.sp,
            color = if (line.tone == StatusTone.ERROR) AppTheme.colors.bad else AppTheme.colors.ink,
        )
        if (role == DeviceRole.MEMBER) {
            Muted("Mudanças no plano que você fizer viram propostas para o dono aprovar.", Modifier.padding(top = 6.dp))
        }
        PrimaryButton(if (syncing) "Sincronizando…" else "Sincronizar agora", { if (!syncing) vm.syncNow() }, Modifier.padding(top = 12.dp), small = true)
    }
}

@Composable
private fun InviteCard(vm: SharingViewModel, invite: InviteUi?) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(invite) {
        while (invite != null) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    AppCard {
        CardTitle("Convidar aparelho", Modifier.padding(bottom = 10.dp))
        val remaining = invite?.let { it.expiresAtMillis - now } ?: 0
        if (invite != null && remaining > 0) {
            QrCode(invite.link, Modifier.padding(horizontal = 24.dp))
            Text(
                "Expira em ${countdownText(remaining)}",
                Modifier.padding(top = 10.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        } else if (invite != null) {
            Message("O convite expirou.", error = true)
        }
        Muted(
            "Peça para o outro celular abrir Entra&Sai › Plano › Compartilhamento › Entrar em um orçamento e escanear. " +
                "O convite vale uma vez e leva a chave do orçamento: mostre só a quem estiver ao seu lado.",
            Modifier.padding(top = 10.dp),
        )
        if (invite == null) {
            PrimaryButton("Convidar aparelho", vm::createInvite, Modifier.padding(top = 12.dp), small = true)
        } else {
            GhostButton("Novo convite", vm::createInvite, Modifier.padding(top = 12.dp), small = true)
            GhostButton("Fechar convite", vm::clearInvite, Modifier.padding(top = 8.dp), small = true)
        }
    }
}

@Composable
private fun DevicesCard(vm: SharingViewModel, ui: SharingUiState, role: DeviceRole) {
    var confirmRemove by remember { mutableStateOf<DeviceInfo?>(null) }
    var confirmOwner by remember { mutableStateOf<DeviceInfo?>(null) }
    LaunchedEffect(Unit) { vm.loadDevices() }
    AppCard {
        CardTitle("Aparelhos", Modifier.padding(bottom = 10.dp))
        val devices = ui.devices
        when {
            devices != null -> DividedList(devices) { d ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(d.name, Modifier.weight(1f, fill = false), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Pill(if (d.role == "owner") "Dono" else "Membro", if (d.role == "owner") Tone.OK else Tone.WARN)
                    }
                    if (d.me) Muted("este aparelho")
                    if (role == DeviceRole.OWNER && !d.me) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostButton("Tornar dono", { confirmOwner = d }, Modifier.weight(1f), small = true)
                            GhostButton("Remover", { confirmRemove = d }, Modifier.weight(1f), small = true)
                        }
                    }
                }
            }
            ui.devicesError != null -> Message(ui.devicesError, error = true)
            else -> Muted("Carregando…")
        }
    }
    confirmRemove?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remover ${d.name}?") },
            text = { Text("O aparelho perde o acesso ao orçamento. Os dados que ele já tem continuam nele, mas deixam de sincronizar.") },
            confirmButton = { TextButton({ confirmRemove = null; vm.removeDevice(d.id) }) { Text("Remover") } },
            dismissButton = { TextButton({ confirmRemove = null }) { Text("Cancelar") } },
        )
    }
    confirmOwner?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmOwner = null },
            title = { Text("Tornar ${d.name} o dono?") },
            text = { Text("${d.name} passa a ser o dono do orçamento e este aparelho vira membro: as mudanças no plano feitas aqui passam a precisar de aprovação.") },
            confirmButton = { TextButton({ confirmOwner = null; vm.transferOwnership(d.id) }) { Text("Tornar dono") } },
            dismissButton = { TextButton({ confirmOwner = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LeaveCard(vm: SharingViewModel) {
    var confirm by remember { mutableStateOf(false) }
    AppCard {
        CardTitle("Sair do orçamento", Modifier.padding(bottom = 10.dp))
        Muted("Os dados continuam neste celular, mas ele deixa de sincronizar.")
        GhostButton("Sair do orçamento", { confirm = true }, Modifier.padding(top = 12.dp), small = true)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Sair do orçamento?") },
            text = { Text("Os dados ficam neste celular, mas ele para de sincronizar. Para voltar, precisa de um novo convite do dono.") },
            confirmButton = { TextButton({ confirm = false; vm.leave() }) { Text("Sair") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } },
        )
    }
}
