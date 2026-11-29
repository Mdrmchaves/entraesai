package com.softwaremchaves.entraesai.ui.plan

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.backup.BackupFormatException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Exportar e importar o backup JSON (seção do Plano). */
class BackupViewModel(private val repository: BudgetRepository) : ViewModel() {

    data class Result(val text: String, val error: Boolean)

    private val _message = MutableStateFlow<Result?>(null)
    val message: StateFlow<Result?> = _message.asStateFlow()

    fun exportTo(uri: Uri, resolver: ContentResolver) = viewModelScope.launch {
        _message.value = try {
            val json = repository.exportBackup()
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) } ?: throw IOException("sem acesso")
            }
            Result("Backup exportado (${json.length / 1024} KB).", false)
        } catch (e: IOException) {
            Result("Não foi possível gravar o arquivo: ${e.message}", true)
        }
    }

    fun importFrom(uri: Uri, resolver: ContentResolver) = viewModelScope.launch {
        _message.value = try {
            val text = withContext(Dispatchers.IO) {
                resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: throw IOException("sem acesso")
            }
            val s = repository.importBackup(text)
            Result(
                "Backup importado: ${s.expenses} lançamentos, ${s.incomeEntries} entradas, " +
                    "${s.billPayments} pagamentos, ${s.closedMonths} meses fechados.",
                false,
            )
        } catch (e: BackupFormatException) {
            Result(e.message ?: "Backup inválido.", true)
        } catch (e: IOException) {
            Result("Não foi possível ler o arquivo: ${e.message}", true)
        }
    }
}
