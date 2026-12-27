package com.softwaremchaves.entraesai.ui.sync

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.softwaremchaves.entraesai.data.sync.DeviceInfo
import com.softwaremchaves.entraesai.data.sync.SyncEngine
import com.softwaremchaves.entraesai.data.sync.SyncScheduler
import com.softwaremchaves.entraesai.data.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Convite aberto na tela do dono: o QR leva [link]; vale até [expiresAtMillis] (relógio deste aparelho). */
data class InviteUi(val link: String, val expiresAtMillis: Long)

data class SharingUiState(
    /** Texto de progresso de uma operação em andamento ("Baixando orçamento…"). */
    val busy: String? = null,
    val error: String? = null,
    /** Código de recuperação recém-criado. Fica só na memória e só até o usuário confirmar que guardou. */
    val recoveryCode: String? = null,
    val invite: InviteUi? = null,
    /** Aparelhos do orçamento; nulo enquanto não carregou. */
    val devices: List<DeviceInfo>? = null,
    val devicesError: String? = null,
)

/** Tela Compartilhamento e o status do cartão do Plano. Toda regra de sync fica no [SyncEngine]. */
class SharingViewModel(private val engine: SyncEngine, private val scheduler: SyncScheduler) : ViewModel() {

    val status: StateFlow<SyncStatus> = engine.status

    private val _state = MutableStateFlow(SharingUiState())
    val state: StateFlow<SharingUiState> = _state.asStateFlow()

    val defaultName: String get() = defaultDeviceName(Build.MANUFACTURER, Build.MODEL)

    private fun run(busy: String, block: suspend () -> Unit) {
        if (_state.value.busy != null) return
        _state.update { it.copy(busy = busy, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = friendlyError(e)) }
            } finally {
                _state.update { it.copy(busy = null) }
            }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun setError(message: String) = _state.update { it.copy(error = message) }

    /** Cria o orçamento e guarda o código de recuperação para mostrar uma vez. */
    fun createBudget(deviceName: String) = run("Criando orçamento…") {
        val code = engine.createBudget(deviceName.trim().ifEmpty { defaultName })
        _state.update { it.copy(recoveryCode = code) }
        scheduler.ensurePeriodic()
        viewModelScope.launch { engine.sync() } // sobe o orçamento inteiro sem segurar a tela do código
    }

    /** O usuário confirmou que guardou o código: ele some da memória. */
    fun recoveryCodeSaved() = _state.update { it.copy(recoveryCode = null) }

    /** Entra num orçamento (substitui os dados deste aparelho pelos dele). */
    fun join(link: String, deviceName: String) = run("Baixando orçamento…") {
        engine.join(link.trim(), deviceName.trim().ifEmpty { defaultName })
        scheduler.ensurePeriodic()
    }

    fun recover(code: String, deviceName: String) = run("Recuperando orçamento…") {
        engine.recover(code, deviceName.trim().ifEmpty { defaultName })
        scheduler.ensurePeriodic()
    }

    fun syncNow() {
        viewModelScope.launch { engine.sync() }
    }

    fun leave() = run("Saindo do orçamento…") {
        engine.leave()
        scheduler.cancelAll()
        _state.value = SharingUiState()
    }

    fun createInvite() = run("Gerando convite…") {
        val invite = engine.createInvite()
        _state.update { it.copy(invite = InviteUi(invite.link, System.currentTimeMillis() + INVITE_TTL_MILLIS)) }
    }

    fun clearInvite() = _state.update { it.copy(invite = null) }

    fun loadDevices() {
        viewModelScope.launch {
            try {
                val list = engine.devices().filter { !it.revoked }
                _state.update { it.copy(devices = list, devicesError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(devicesError = friendlyError(e)) }
            }
        }
    }

    fun removeDevice(id: String) = run("Removendo aparelho…") {
        engine.removeDevice(id)
        loadDevices()
    }

    /** Passa a posse para outro aparelho; este vira membro. */
    fun transferOwnership(id: String) = run("Transferindo a posse…") {
        engine.transferOwnership(id)
        _state.update { it.copy(invite = null, devices = null) }
    }
}
