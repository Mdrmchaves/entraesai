package com.softwaremchaves.entraesai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import com.softwaremchaves.entraesai.ui.theme.NumberStyle

/** .chips: seleção única entre opções. */
@Composable
fun <T> ChipGroup(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (on) c.accent else c.bg)
                    .border(1.dp, if (on) c.accent else c.line, RoundedCornerShape(999.dp))
                    .selectable(on, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) c.onAccent else c.ink, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}

/** .seg: duas ou mais opções lado a lado. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, c.line, RoundedCornerShape(10.dp))) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).height(44.dp).background(if (on) c.accent else c.bg)
                    .selectable(on, role = Role.Tab) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) c.onAccent else c.ink, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}

/**
 * Campo do Plano (.item .field): edita localmente e só grava ao sair do campo ou tocar em "OK" no teclado,
 * como o evento change do protótipo. [format] reescreve o valor salvo (ex.: "1.500" → "1.500,00").
 */
@Composable
fun CommitField(
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    keyboardType: KeyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
    contentDescription: String? = null,
) {
    val c = AppTheme.colors
    var text by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    // Valor salvo mudou por fora (outra edição, importação): atualiza se o usuário não está digitando.
    LaunchedEffect(value) { if (!focused) text = value }
    val focus = LocalFocusManager.current
    val style: TextStyle = (if (numeric) NumberStyle else TextStyle()).copy(fontSize = 15.sp, color = c.ink)
    BasicTextField(
        text,
        { text = it },
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.bg)
            .border(1.dp, if (focused) c.accent else c.line, RoundedCornerShape(10.dp))
            .onFocusChanged {
                if (focused && !it.isFocused && text != value) onCommit(text)
                focused = it.isFocused
            }
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        textStyle = style,
        singleLine = true,
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { inner() }
        },
    )
}

