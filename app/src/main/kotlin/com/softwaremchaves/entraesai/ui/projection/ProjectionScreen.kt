package com.softwaremchaves.entraesai.ui.projection

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.domain.MonthResult
import com.softwaremchaves.entraesai.domain.TimelineKind
import com.softwaremchaves.entraesai.domain.calculateMonth
import com.softwaremchaves.entraesai.domain.projection
import com.softwaremchaves.entraesai.ui.components.LinkButton
import com.softwaremchaves.entraesai.ui.components.Muted
import com.softwaremchaves.entraesai.ui.plainNumber
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class ProjectionViewModel(repository: BudgetRepository) : ViewModel() {
    data class UiState(val rows: List<TimelineRow>, val plannedVariablesTotal: Long)

    val state: StateFlow<UiState?> = combine(repository.closedMonthStates, repository.openMonthState) { closed, open ->
        val past = closed.filter { it.month < open.month }.sortedBy { it.month }
            .map { row(calculateMonth(it.plan, it.data), TimelineKind.CLOSED) }
        val ahead = projection(open.plan, open.data)
            .mapIndexed { k, result -> row(result, if (k == 0) TimelineKind.OPEN else TimelineKind.PLANNED) }
        UiState(past + ahead, open.plan.variableCategories.sumOf { it.planned })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun row(result: MonthResult, kind: TimelineKind) = TimelineRow(
        month = result.month,
        kind = kind,
        value = result.freeMargin,
        cells = listOf(plainNumber(result.installments), plainNumber(result.freeMargin)),
        negativeCells = if (result.freeMargin < 0) setOf(1) else emptySet(),
    )
}

@Composable
fun ProjectionScreen(viewModel: ProjectionViewModel, onGoToPlan: () -> Unit, contentPadding: PaddingValues) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    LazyColumn(contentPadding = contentPadding) {
        item {
            Timeline(
                title = "Margem livre por mês",
                unit = "em real",
                rows = s.rows,
                headers = listOf("Mês", "Parcelas", "Margem livre"),
                note = "Cinza: meses fechados, com o que aconteceu. Verde cheio: mês aberto. Verde claro: previsto pelo Plano.",
            ) {
                if (s.plannedVariablesTotal == 0L) {
                    Muted(
                        "Os variáveis dos meses futuros estão em R$ 0, como na planilha, então as barras mostram o valor disponível antes deles.",
                        Modifier.padding(top = 12.dp),
                    )
                    LinkButton("Defina o previsto no Plano", onGoToPlan)
                }
            }
        }
    }
}
