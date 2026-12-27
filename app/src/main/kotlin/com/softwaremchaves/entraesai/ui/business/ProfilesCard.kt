package com.softwaremchaves.entraesai.ui.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.theme.AppTheme

/** Liga e desliga a PJ. Aparece no Plano dos dois perfis. */
@Composable
fun ProfilesCard(businessEnabled: Boolean, onChange: (Boolean) -> Unit) {
    AppCard {
        CardTitle("Perfis", Modifier.padding(bottom = 10.dp))
        SwitchRow("Usar PJ", "Desligar esconde a PJ. Nada é apagado. Os dados dela ficam só neste aparelho e no backup.", businessEnabled, onChange)
    }
}

/** .sw: texto com explicação à esquerda e a chave à direita; a linha toda alterna. */
@Composable
internal fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AppTheme.colors.ink)
            Muted(sub)
        }
        Switch(checked, onCheckedChange = null)
    }
}
