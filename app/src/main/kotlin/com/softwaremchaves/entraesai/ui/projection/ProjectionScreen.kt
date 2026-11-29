package com.softwaremchaves.entraesai.ui.projection

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.domain.MonthResult
import com.softwaremchaves.entraesai.domain.projection
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.compact
import com.softwaremchaves.entraesai.ui.components.AppCard
import com.softwaremchaves.entraesai.ui.components.CardTitle
import com.softwaremchaves.entraesai.ui.components.LinkButton
import com.softwaremchaves.entraesai.ui.components.Money
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.shortMonth
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import com.softwaremchaves.entraesai.ui.theme.NumberStyle
import com.softwaremchaves.entraesai.ui.theme.PlexSans
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class ProjectionViewModel(repository: BudgetRepository) : ViewModel() {
    data class UiState(val rows: List<MonthResult>, val plannedVariablesTotal: Long)

    val state: StateFlow<UiState?> = repository.openMonthState.map { open ->
        UiState(projection(open.plan, open.data), open.plan.variableCategories.sumOf { it.planned })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun ProjectionScreen(viewModel: ProjectionViewModel, onGoToPlan: () -> Unit, contentPadding: PaddingValues) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    LazyColumn(contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard {
                CardTitle("Margem livre, 12 meses a partir do mês aberto", Modifier.padding(bottom = 10.dp))
                MarginChart(s.rows)
                Muted(
                    "Valores em reais (k = mil). Barra cheia é o mês aberto, com o gasto realizado. As demais usam o previsto.",
                    Modifier.padding(top = 8.dp),
                )
                if (s.plannedVariablesTotal == 0L) {
                    Muted(
                        "Os variáveis dos meses futuros estão em R$ 0, como na planilha, então as barras mostram o valor disponível antes deles.",
                        Modifier.padding(top = 12.dp),
                    )
                    LinkButton("Defina o previsto no Plano", onGoToPlan)
                }
            }
        }
        item { MonthTable(s.rows) }
    }
}

/** Gráfico de barras da margem (chartSvg do protótipo): viewBox 360×216, barra de 20, zero como eixo. */
@Composable
private fun MarginChart(rows: List<MonthResult>) {
    val c = AppTheme.colors
    val measurer = rememberTextMeasurer()
    val valueStyle = NumberStyle.copy(fontSize = 9.sp, color = c.ink)
    val monthStyle = TextStyle(fontFamily = PlexSans, fontSize = 10.sp, color = c.muted)
    val description = "Margem livre prevista para os próximos 12 meses: " +
        rows.joinToString { "${shortMonth(it.month)} ${brl(it.freeMargin)}" }

    Canvas(Modifier.fillMaxWidth().aspectRatio(360f / 216f).semantics { contentDescription = description }) {
        val unit = size.width / 360f // escala do viewBox do protótipo
        val top = 24 * unit
        val bottom = 36 * unit
        val step = size.width / rows.size
        val barWidth = 20 * unit
        val values = rows.map { it.freeMargin }
        val max = maxOf(0L, values.max())
        val min = minOf(0L, values.min())
        val span = (max - min).takeIf { it != 0L } ?: 1L
        val plotHeight = size.height - top - bottom
        fun y(v: Long) = top + (max - v).toFloat() / span * plotHeight
        val y0 = y(0)

        drawLine(c.line, Offset(0f, y0), Offset(size.width, y0), strokeWidth = 1 * unit)
        rows.forEachIndexed { k, row ->
            val v = row.freeMargin
            val x = k * step + (step - barWidth) / 2
            val yv = y(v)
            val h = maxOf(kotlin.math.abs(yv - y0), 1 * unit)
            val yy = minOf(yv, y0)
            val corner = CornerRadius(3 * unit)
            when {
                v < 0 -> {
                    drawRoundRect(c.badSoft, Offset(x, yy), Size(barWidth, h), corner)
                    drawRoundRect(c.bad, Offset(x, yy), Size(barWidth, h), corner, style = Stroke(1.2f * unit))
                }
                k == 0 -> drawRoundRect(c.accent, Offset(x, yy), Size(barWidth, h), corner)
                else -> {
                    drawRoundRect(c.accentSoft, Offset(x, yy), Size(barWidth, h), corner)
                    drawRoundRect(c.accent, Offset(x, yy), Size(barWidth, h), corner, style = Stroke(1.2f * unit))
                }
            }
            val cx = x + barWidth / 2
            fun label(text: String, style: TextStyle, baseline: Float) {
                val m = measurer.measure(text, style.copy(textAlign = TextAlign.Center))
                // O protótipo posiciona pela linha de base do texto; aqui convertemos para o topo.
                drawText(m, topLeft = Offset(cx - m.size.width / 2f, baseline - m.firstBaseline))
            }
            label(compact(v), valueStyle, if (v >= 0) yy - 5 * unit else yy + h + 11 * unit)
            label(shortMonth(row.month).substringBefore('/'), monthStyle, size.height - 20 * unit)
            if (k == 0 || row.month.monthValue == 1) label(row.month.year.toString(), monthStyle, size.height - 7 * unit)
        }
    }
}

@Composable
private fun MonthTable(rows: List<MonthResult>) {
    val c = AppTheme.colors
    AppCard {
        CardTitle("Mês a mês", Modifier.padding(bottom = 10.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text("Mês", Modifier.weight(1.1f), fontSize = 12.sp, color = c.muted, fontWeight = FontWeight.Medium)
            Text("Parcelas", Modifier.weight(1f), fontSize = 12.sp, color = c.muted, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
            Text("Margem livre", Modifier.weight(1.1f), fontSize = 12.sp, color = c.muted, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
        }
        rows.forEachIndexed { k, r ->
            HorizontalDivider(color = c.line, thickness = 1.dp)
            val weight = if (k == 0) FontWeight.SemiBold else FontWeight.Normal
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                Text(shortMonth(r.month) + if (k == 0) " · atual" else "", Modifier.weight(1.1f), fontSize = 14.sp, fontWeight = weight)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Money(brl(r.installments), fontSize = 13.sp, fontWeight = weight) }
                Row(Modifier.weight(1.1f), horizontalArrangement = Arrangement.End) {
                    Money(brl(r.freeMargin), fontSize = 13.sp, fontWeight = weight, color = if (r.freeMargin < 0) c.bad else c.ink)
                }
            }
        }
    }
}
