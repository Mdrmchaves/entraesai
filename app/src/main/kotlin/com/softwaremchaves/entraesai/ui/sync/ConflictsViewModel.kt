package com.softwaremchaves.entraesai.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Avisos de conflito resolvidos pelo sync (decisão 8): o que ficou, o que perdeu e como desfazer. */
class ConflictsViewModel(private val repository: BudgetRepository) : ViewModel() {

    data class Item(val key: String, val title: String, val kept: String, val lost: String, val canUndo: Boolean)

    val items: StateFlow<List<Item>?> = repository.conflicts.map { list ->
        val names = repository.fixedCostNames()
        list.map { v ->
            val n = v.notice
            Item(
                n.key,
                describeConflictTitle(n.recordKey, n.winnerPayload, n.loserPayload) { names[it] },
                describeContent(n.recordKey, n.winnerPayload, v.businessCurrency),
                describeContent(n.recordKey, n.loserPayload, v.businessCurrency),
                v.canUndo,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun undo(key: String) {
        viewModelScope.launch {
            _message.value = if (repository.undoConflict(key)) null else "Não dá mais para desfazer: o item foi editado depois."
        }
    }

    fun dismiss(key: String) {
        _message.value = null
        viewModelScope.launch { repository.dismissConflict(key) }
    }
}
