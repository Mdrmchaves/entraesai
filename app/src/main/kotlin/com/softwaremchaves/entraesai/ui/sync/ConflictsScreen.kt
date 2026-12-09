package com.softwaremchaves.entraesai.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.LinkButton
import com.softwaremchaves.entraesai.ui.components.Message
import com.softwaremchaves.entraesai.ui.components.Muted

/** Lista dos conflitos resolvidos na sincronização, com "Desfazer" (quando ainda dá) e "Dispensar". */
@Composable
fun ConflictsScreen(viewModel: ConflictsViewModel, onBack: () -> Unit, contentPadding: PaddingValues) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val list = items ?: return

    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { LinkButton("‹ Voltar", onBack) }
        item {
            Muted(
                "Dois aparelhos mudaram o mesmo item sem ver a mudança um do outro. O app manteve a mais recente. " +
                    "Se a outra era a certa, desfaça.",
            )
        }
        message?.let { item { Message(it, error = true) } }
        if (list.isEmpty()) item { Muted("Nenhum conflito pendente.", small = false) }
        items(list, key = { it.key }) { c ->
            AppCard {
                Text(c.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ficou: ${c.kept}", fontSize = 14.sp)
                    Text("Perdeu: ${c.lost}", fontSize = 14.sp)
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c.canUndo) GhostButton("Desfazer", { viewModel.undo(c.key) }, Modifier.weight(1f), small = true)
                    GhostButton("Dispensar", { viewModel.dismiss(c.key) }, Modifier.weight(1f), small = true)
                }
            }
        }
    }
}
