package com.softwaremchaves.entraesai.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import com.softwaremchaves.entraesai.ui.theme.NumberStyle

/** .card: superfície branca, borda fina, cantos de 14dp. */
@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = AppTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .border(1.dp, c.line, RoundedCornerShape(14.dp))
            .padding(16.dp),
        content = content,
    )
}

/** .card h2: título curto em caixa alta. */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier,
        color = AppTheme.colors.muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.26.sp,
    )
}

/** Título à esquerda e um complemento à direita (.row com h2). */
@Composable
fun CardHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CardTitle(title, Modifier.weight(1f))
        trailing()
    }
}

/** .row: texto à esquerda e valor à direita, alinhados pela base. */
@Composable
fun SpaceRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom,
        content = content,
    )
}

@Composable
fun Money(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colors.ink,
    fontSize: androidx.compose.ui.unit.TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.Normal,
    strike: Boolean = false,
) {
    Text(
        text,
        modifier,
        style = NumberStyle.copy(
            fontSize = fontSize,
            fontWeight = fontWeight,
            textDecoration = if (strike) TextDecoration.LineThrough else null,
        ),
        color = color,
        maxLines = 1,
    )
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, small: Boolean = true) {
    Text(text, modifier, color = AppTheme.colors.muted, fontSize = if (small) 13.sp else 15.sp, lineHeight = if (small) 18.sp else 22.sp)
}

enum class Tone { OK, WARN, BAD }

/** .pill */
@Composable
fun Pill(text: String, tone: Tone = Tone.OK, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val (bg, fg) = when (tone) {
        Tone.OK -> c.accentSoft to c.accent
        Tone.WARN -> c.warnSoft to c.warn
        Tone.BAD -> c.badSoft to c.bad
    }
    Text(
        text,
        modifier.clip(RoundedCornerShape(999.dp)).background(bg).padding(horizontal = 10.dp, vertical = 3.dp),
        color = fg,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    )
}

/** .mini: barra fina de progresso; vermelha quando passou do limite. */
@Composable
fun MiniBar(fraction: Float, over: Boolean = false, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "mini")
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.line)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(animated).clip(RoundedCornerShape(4.dp))
                .background(if (over) c.bad else c.accent),
        )
    }
}

@Composable
fun LegendDot(color: Color) {
    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
}

/** .list: itens separados por linha fina. */
@Composable
fun <T> DividedList(items: List<T>, modifier: Modifier = Modifier, item: @Composable (T) -> Unit) {
    Column(modifier) {
        items.forEachIndexed { i, it ->
            if (i > 0) HorizontalDivider(color = AppTheme.colors.line, thickness = 1.dp)
            Box(Modifier.padding(top = if (i == 0) 0.dp else 10.dp, bottom = if (i == items.lastIndex) 0.dp else 10.dp)) {
                item(it)
            }
        }
    }
}

/** .btn */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    Button(
        onClick,
        modifier.fillMaxWidth().height(if (small) 40.dp else 50.dp),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (small) 14.sp else 15.sp)
    }
}

/** .btn.ghost */
@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val c = AppTheme.colors
    OutlinedButton(
        onClick,
        modifier.fillMaxWidth().height(if (small) 40.dp else 44.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, c.line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.ink),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Text(text, fontWeight = FontWeight.Medium, fontSize = if (small) 14.sp else 15.sp)
    }
}

/** .del: botão pequeno que pede um segundo toque ("Confirmar") antes de apagar. */
@Composable
fun ArmedDeleteButton(armed: Boolean, onClick: () -> Unit, label: String = "Excluir", contentDescription: String? = null) {
    val c = AppTheme.colors
    OutlinedButton(
        onClick,
        Modifier.height(36.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (armed) c.bad else c.line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (armed) c.bad else c.muted),
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        Text(if (armed) "Confirmar" else label, fontSize = 13.sp)
    }
}

/** .link */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier, contentPadding = PaddingValues(0.dp)) {
        Text(text, color = AppTheme.colors.accent, textDecoration = TextDecoration.Underline)
    }
}

/** .msg: aviso de confirmação ou erro. */
@Composable
fun Message(text: String, error: Boolean = false, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Text(
        text,
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (error) c.badSoft else c.accentSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        color = if (error) c.bad else c.accent,
        fontSize = 14.sp,
    )
}

/** Aviso em laranja, antes de uma ação que mexe em mais coisa do que parece. */
@Composable
fun WarnNote(text: String, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Text(
        text,
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.warnSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        color = c.warn,
        fontSize = 14.sp,
    )
}

/** Cartão provisório para telas das próximas etapas. */
@Composable
fun UpcomingCard(title: String, text: String) {
    AppCard {
        CardTitle(title, Modifier.padding(bottom = 10.dp))
        Muted(text, small = false)
    }
}

/** label.lbl */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(bottom = 6.dp), color = AppTheme.colors.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
}

/** .field / .field.money */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    money: Boolean = false,
    background: Color = AppTheme.colors.bg,
    keyboard: KeyboardOptions? = null,
) {
    val c = AppTheme.colors
    val style: TextStyle = if (money) NumberStyle.copy(fontSize = 26.sp) else TextStyle(fontSize = 16.sp)
    OutlinedTextField(
        value,
        onValueChange,
        modifier.fillMaxWidth(),
        textStyle = style.copy(color = c.ink),
        placeholder = { Text(placeholder, style = style, color = c.muted) },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = keyboard ?: if (money) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = background,
            unfocusedContainerColor = background,
            unfocusedBorderColor = c.line,
            focusedBorderColor = c.accent,
        ),
    )
}
