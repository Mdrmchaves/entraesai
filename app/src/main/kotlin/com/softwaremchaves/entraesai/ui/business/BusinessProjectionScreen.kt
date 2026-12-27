package com.softwaremchaves.entraesai.ui.business

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.domain.businessTimeline
import com.softwaremchaves.entraesai.ui.label
import com.softwaremchaves.entraesai.ui.plainNumber
import com.softwaremchaves.entraesai.ui.projection.Timeline
import com.softwaremchaves.entraesai.ui.projection.TimelineRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class BusinessProjectionViewModel(repository: BusinessRepository) : ViewModel() {
    data class UiState(val currency: BusinessCurrency, val rows: List<TimelineRow>)

    /** Nulo enquanto carrega ou se a PJ nunca foi ligada. */
    val state: StateFlow<UiState?> = repository.books.map { books ->
        books?.let {
            UiState(
                currency = it.open.plan.currency,
                rows = businessTimeline(it).map { row ->
                    val values = listOf(row.income, row.available, row.cash)
                    TimelineRow(
                        month = row.month,
                        kind = row.kind,
                        value = row.available,
                        cells = values.map(::plainNumber),
                        negativeCells = values.indices.filter { i -> values[i] < 0 }.toSet(),
                    )
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun BusinessProjectionScreen(viewModel: BusinessProjectionViewModel, contentPadding: PaddingValues) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val rateNote = if (s.currency == BusinessCurrency.BRL) "" else " Custos em real usam a cotação prevista."
    LazyColumn(contentPadding = contentPadding) {
        item {
            Timeline(
                title = "Disponível por mês",
                unit = "em ${s.currency.label}",
                rows = s.rows,
                headers = listOf("Mês", "Entrada", "Disponível", "Caixa"),
                note = "Cinza: meses fechados, com o que aconteceu. Verde cheio: mês aberto. Verde claro: previsto pelo Plano." +
                    rateNote + " O caixa futuro supõe que você não distribui mais nada.",
            )
        }
    }
}
