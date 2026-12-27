package com.softwaremchaves.entraesai.ui.projection

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.softwaremchaves.entraesai.domain.TimelineKind
import com.softwaremchaves.entraesai.ui.compact
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.AppIcons
import com.softwaremchaves.entraesai.ui.components.CardHeader
import com.softwaremchaves.entraesai.ui.components.GhostButton
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.shortMonth
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import com.softwaremchaves.entraesai.ui.theme.NumberStyle
import java.time.YearMonth
import kotlinx.coroutines.launch

/** Um mês da linha do tempo: [value] é a barra; [cells], as colunas da tabela depois de "Mês". */
data class TimelineRow(
    val month: YearMonth,
    val kind: TimelineKind,
    val value: Long,
    val cells: List<String>,
    val negativeCells: Set<Int> = emptySet(),
)

/** Meses visíveis de uma vez no gráfico e na tabela. */
private const val WINDOW = 6

private val PLOT_HEIGHT = 108.dp
private val MIN_BAR = 2.dp

/**
 * Gráfico rolável e tabela "Mês a mês" dos mesmos seis meses.
 * [footer] entra no fim do cartão do gráfico.
 */
@Composable
fun Timeline(
    title: String,
    unit: String,
    rows: List<TimelineRow>,
    headers: List<String>,
    note: String,
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val openIndex = rows.indexOfFirst { it.kind == TimelineKind.OPEN }.coerceAtLeast(0)
    val lastStart = (rows.size - WINDOW).coerceAtLeast(0)
    // Abre com o mês anterior ao aberto como primeiro visível.
    val home = (openIndex - 1).coerceIn(0, lastStart)
    // O estado é salvo (rotação) e recriado quando o mês aberto muda.
    val listState = key(rows.getOrNull(openIndex)?.month?.toString()) {
        rememberLazyListState(initialFirstVisibleItemIndex = home)
    }
    val first by remember(listState, lastStart) {
        derivedStateOf {
            val size = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
            val next = if (size > 0 && listState.firstVisibleItemScrollOffset > size / 2) 1 else 0
            (listState.firstVisibleItemIndex + next).coerceIn(0, lastStart)
        }
    }
    val visible = rows.subList(first.coerceAtMost(rows.size), (first + WINDOW).coerceAtMost(rows.size))
    val scope = rememberCoroutineScope()
    fun scrollTo(index: Int) {
        scope.launch { listState.animateScrollToItem(index.coerceIn(0, lastStart)) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppCard {
            CardHeader(title) { Muted(unit) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Arrow(90f, "Meses anteriores", listState.canScrollBackward) { scrollTo(first - WINDOW) }
                Text(
                    if (visible.isEmpty()) "" else "${shortMonth(visible.first().month)} a ${shortMonth(visible.last().month)}",
                    Modifier.weight(1f),
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                Arrow(-90f, "Próximos meses", listState.canScrollForward) { scrollTo(first + WINDOW) }
            }
            Chart(
                rows,
                listState = listState,
                description = "$title, $unit: " +
                    visible.joinToString { "${shortMonth(it.month)} ${plainNumber(it.value)}" },
            )
            // Altura reservada para o cartão não pular quando o botão aparece.
            Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(44.dp)) {
                if (openIndex !in first until first + WINDOW) {
                    GhostButton("Voltar para o mês atual", { scrollTo(home) })
                }
            }
            Muted(note, Modifier.padding(top = 10.dp))
            footer()
        }
        MonthTable(unit, headers, visible)
    }
}

@Composable
private fun Arrow(rotation: Float, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = AppTheme.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.Chevron, null, Modifier.size(22.dp).rotate(rotation), tint = if (enabled) c.accent else c.line)
    }
}

/** Barras roláveis. A escala e o eixo zero são os mesmos para todos os meses, visíveis ou não. */
@Composable
private fun Chart(rows: List<TimelineRow>, listState: LazyListState, description: String) {
    val density = LocalDensity.current
    val max = maxOf(0L, rows.maxOfOrNull { it.value } ?: 0L)
    val min = minOf(0L, rows.minOfOrNull { it.value } ?: 0L)
    val span = (max - min).takeIf { it != 0L } ?: 1L
    val labelHeight = with(density) { 18.sp.toDp() }
    val above = if (max == min) PLOT_HEIGHT else PLOT_HEIGHT * (max.toFloat() / span)
    val below = if (min < 0) PLOT_HEIGHT - above else 0.dp
    val upperHeight = labelHeight + above + MIN_BAR
    val lowerHeight = if (min < 0) labelHeight + below + MIN_BAR else 0.dp
    val height = upperHeight + 1.dp + lowerHeight + 5.dp + labelHeight

    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        // Largura inteira em pixels; a sobra da divisão vira margem no fim para a última janela encaixar.
        val widthPx = constraints.maxWidth
        val itemPx = widthPx / WINDOW
        val itemWidth = with(density) { itemPx.toDp() }
        val rest = with(density) { (widthPx - itemPx * WINDOW).toDp() }
        LazyRow(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = description },
            state = listState,
            contentPadding = PaddingValues(end = rest),
            flingBehavior = rememberSnapFlingBehavior(listState, SnapPosition.Start),
        ) {
            items(rows, key = { it.month.toString() }) { row ->
                Bar(
                    row,
                    fraction = kotlin.math.abs(row.value).toFloat() / span,
                    width = itemWidth,
                    upperHeight = upperHeight,
                    lowerHeight = lowerHeight,
                    labelHeight = labelHeight,
                )
            }
        }
    }
}

@Composable
private fun Bar(row: TimelineRow, fraction: Float, width: Dp, upperHeight: Dp, lowerHeight: Dp, labelHeight: Dp) {
    val c = AppTheme.colors
    val negative = row.value < 0
    val open = row.kind == TimelineKind.OPEN
    val fill = when {
        negative -> c.badSoft
        row.kind == TimelineKind.CLOSED -> c.seg2
        open -> c.accent
        else -> c.accentSoft
    }
    val stroke = when {
        negative -> c.bad
        row.kind == TimelineKind.CLOSED -> c.seg2
        else -> c.accent
    }
    val shape = if (negative) {
        RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
    }
    val bar = Modifier.fillMaxWidth(0.62f).height(maxOf(PLOT_HEIGHT * fraction, MIN_BAR))
        .clip(shape).background(fill).border(1.dp, stroke, shape)
    val value = @Composable {
        Box(Modifier.height(labelHeight), contentAlignment = Alignment.Center) {
            Text(
                compact(row.value),
                style = NumberStyle.copy(fontSize = 12.sp, letterSpacing = (-0.05).em),
                color = c.ink,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    // O leitor de tela usa o resumo do gráfico, não cada barra.
    Column(Modifier.width(width).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.height(upperHeight),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!negative) {
                value()
                Box(bar)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Column(Modifier.height(lowerHeight), horizontalAlignment = Alignment.CenterHorizontally) {
            if (negative) {
                Box(bar)
                value()
            }
        }
        Text(
            shortMonth(row.month).substringBefore('/'),
            Modifier.padding(top = 5.dp),
            color = if (open) c.accent else c.muted,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = if (open) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun MonthTable(unit: String, headers: List<String>, rows: List<TimelineRow>) {
    val c = AppTheme.colors
    // A coluna do mês é mais estreita que as de valor.
    fun columnWeight(column: Int) = if (column == 0) 0.8f else 1f
    AppCard {
        CardHeader("Mês a mês") { Muted(unit) }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            headers.forEachIndexed { i, header ->
                Text(
                    header,
                    Modifier.weight(columnWeight(i)),
                    fontSize = 12.sp,
                    color = c.muted,
                    fontWeight = FontWeight.Medium,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                )
            }
        }
        rows.forEach { row ->
            HorizontalDivider(color = c.line, thickness = 1.dp)
            val fontWeight = if (row.kind == TimelineKind.OPEN) FontWeight.SemiBold else FontWeight.Normal
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(shortMonth(row.month), Modifier.weight(columnWeight(0)), fontSize = 14.sp, fontWeight = fontWeight)
                row.cells.forEachIndexed { i, cell ->
                    Text(
                        cell,
                        Modifier.weight(columnWeight(i + 1)),
                        style = NumberStyle.copy(
                            fontSize = if (row.cells.size > 2) 12.sp else 13.sp,
                            letterSpacing = (-0.04).em,
                            fontWeight = fontWeight,
                        ),
                        color = if (i in row.negativeCells) c.bad else c.ink,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
