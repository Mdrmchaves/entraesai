package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.sync.crypto.Invite
import com.softwaremchaves.entraesai.data.sync.crypto.RecordCipher
import com.softwaremchaves.entraesai.data.sync.crypto.RecordDecryptException
import com.softwaremchaves.entraesai.data.sync.crypto.RecoveryCodes
import com.softwaremchaves.entraesai.data.sync.crypto.formatInvite
import com.softwaremchaves.entraesai.data.sync.crypto.isAllowedServerUrl
import com.softwaremchaves.entraesai.data.sync.crypto.parseInvite
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.canWrite
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Estado para a UI (fase 5). [paired] falso = não pareado; os dados locais continuam funcionando igual. */
data class SyncStatus(
    val paired: Boolean = false,
    val role: DeviceRole? = null,
    val budgetId: String? = null,
    val serverUrl: String? = null,
    val lastSyncAtMillis: Long? = null,
    val lastError: String? = null,
    val syncing: Boolean = false,
)

/** Convite pronto para virar QR. */
class InviteLink(val link: String, val expiresAt: Long)

/** Falha de uma operação de pareamento, com mensagem pronta para a tela. */
class SyncOperationException(message: String, cause: Throwable? = null) : Exception(message, cause)

const val MSG_REMOVED = "Este aparelho foi removido do orçamento"
const val MSG_CLOCK = "Relógio do celular adiantado"
private const val BATCH = 500

/**
 * Motor de sync (decisão 8). Depende só de interfaces (SyncApi, LocalSyncStore), então roda na JVM com fakes.
 * Uma operação por vez (Mutex): sync, pareamento e saída não se atropelam.
 */
class SyncEngine(
    private val api: SyncApi,
    private val store: LocalSyncStore,
    private val defaultServerUrl: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Relê a conta do banco (chamar na abertura do app). */
    suspend fun refreshStatus() {
        val a = store.account()
        _status.update { if (a == null) SyncStatus(lastError = store.unreadableAccountError()) else statusOf(a, it.syncing) }
    }

    private fun statusOf(a: SyncAccount, syncing: Boolean) =
        SyncStatus(true, a.role, a.budgetId, a.serverUrl, a.lastSyncAtMillis, a.lastError, syncing)

    /** Sincroniza agora. Nunca lança por falha de rede ou de servidor: o resultado vai para [status].lastError. */
    suspend fun sync() = mutex.withLock { syncLocked() }

    private suspend fun syncLocked() {
        val account = store.account()
        if (account == null) {
            refreshStatus()
            return
        }
        _status.update { it.copy(syncing = true) }
        try {
            val warning = pushAndPull(account)
            store.recordResult(now(), warning)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            // Aparelho removido: desparea, mas os dados locais ficam.
            store.clearAccount()
            _status.value = SyncStatus(lastError = MSG_REMOVED)
            return
        } catch (e: IOException) {
            store.recordResult(null, networkMessage(e))
        } catch (e: SyncApiException) {
            store.recordResult(null, "O servidor recusou a sincronização (${e.status}).")
        } catch (e: Exception) {
            store.recordResult(null, "Resposta inesperada do servidor.")
        } finally {
            // Sempre desliga o "sincronizando" (refreshStatus preserva o valor anterior de syncing).
            _status.update { it.copy(syncing = false) }
        }
        refreshStatus()
    }

    /** Devolve o aviso (ou nulo) que fica em lastError de um sync que terminou. */
    private suspend fun pushAndPull(account: SyncAccount): String? {
        var lastSeq = account.lastSeq
        var warning: String? = null
        var unreadable = 0
        var more = true

        suspend fun handle(resp: SyncResponse) {
            val records = resp.records.mapNotNull {
                try {
                    RecordCipher.decrypt(account.budgetKey, it.toWire())
                } catch (e: RecordDecryptException) {
                    unreadable++
                    null
                }
            }
            store.applyRemote(records, account.role, resp.seq)
            lastSeq = resp.seq
            more = resp.more
        }

        val pending = store.pending().filter { account.role.canWrite(it.kind) }
        for (batch in pending.chunked(BATCH)) {
            val resp = api.sync(account.auth, lastSeq, batch.map { RecordCipher.encrypt(account.budgetKey, it) })
            val reasons = resp.rejected.associate { it.key to it.reason }
            // stale/forbidden/kind: o servidor tem a versão boa ou nunca vai aceitar; "clock" continua sujo.
            val done = batch.filter { it.key in resp.accepted || reasons[it.key].let { r -> r != null && r != "clock" } }
            store.markPushed(done)
            if (reasons.values.any { it == "clock" }) warning = MSG_CLOCK
            handle(resp)
        }
        while (more) handle(api.sync(account.auth, lastSeq, emptyList()))

        if (unreadable > 0 && warning == null) warning = "$unreadable registro(s) não puderam ser lidos."
        return warning
    }

    // ---------- Pareamento ----------

    private fun requireUnpaired(account: SyncAccount?) {
        if (account != null) throw SyncOperationException("Este aparelho já está pareado a um orçamento.")
    }

    private fun requireAllowedUrl(url: String) {
        if (!isAllowedServerUrl(url)) throw SyncOperationException("Endereço de servidor não permitido (só HTTPS).")
    }

    /**
     * Cria o orçamento no servidor e torna este aparelho o dono. Marca TUDO como sujo (inclusive os baselines do seed):
     * o membro vai substituir os dados dele pelos do servidor. Devolve o código de recuperação, para mostrar UMA vez
     * (R não é guardado em lugar nenhum).
     */
    suspend fun createBudget(deviceName: String, serverUrl: String = defaultServerUrl): String = mutex.withLock {
        requireUnpaired(store.account())
        requireAllowedUrl(serverUrl)
        val secret = RecoveryCodes.newSecret()
        val resp = api.createBudget(serverUrl, deviceName, RecoveryCodes.verifier(secret))
        store.saveAccount(
            SyncAccount(serverUrl, resp.budgetId, resp.deviceId, deviceName, DeviceRole.OWNER, resp.deviceToken, RecoveryCodes.budgetKey(secret), 0),
            markAllDirty = true,
        )
        refreshStatus()
        RecoveryCodes.format(resp.budgetId, secret)
    }

    /** Só o dono. O link vira o QR. */
    suspend fun createInvite(): InviteLink = mutex.withLock {
        val account = store.account() ?: throw SyncOperationException("Este aparelho não está pareado.")
        if (account.role != DeviceRole.OWNER) throw SyncOperationException("Só o dono do orçamento pode convidar.")
        val resp = authed(account) { api.createInvite(account.auth) }
        InviteLink(formatInvite(Invite(account.serverUrl, account.budgetId, resp.inviteCode, account.budgetKey)), resp.expiresAt)
    }

    /**
     * Entra num orçamento por convite: baixa TUDO para a memória, decifra e só então substitui os dados locais
     * numa transação. Se qualquer passo antes disso falhar, nada local muda.
     */
    suspend fun join(link: String, deviceName: String) = mutex.withLock {
        requireUnpaired(store.account())
        val invite = parseInvite(link)
        val resp = api.join(invite.serverUrl, invite.budgetId, invite.inviteCode, deviceName)
        val account = SyncAccount(invite.serverUrl, invite.budgetId, resp.deviceId, deviceName, DeviceRole.MEMBER, resp.deviceToken, invite.budgetKey, 0)
        try {
            val records = ArrayList<SyncRecord>()
            var seq = 0L
            do {
                val page = api.sync(account.auth, seq, emptyList())
                page.records.forEach {
                    try {
                        records += RecordCipher.decrypt(invite.budgetKey, it.toWire())
                    } catch (e: RecordDecryptException) {
                        throw SyncOperationException("Não foi possível ler os dados do orçamento (convite com chave incorreta?).", e)
                    }
                }
                seq = page.seq
            } while (page.more)
            store.replaceAllWith(records, account.copy(lastSeq = seq))
        } catch (e: Throwable) {
            // O aparelho já existe no servidor: tenta não deixá-lo órfão. Nada local mudou.
            if (e !is CancellationException) runCatching { api.removeDevice(account.auth, account.deviceId) }
            throw e
        }
        refreshStatus()
    }

    /** Recupera o dono com o código de recuperação: o aparelho antigo é revogado, a chave volta e os dados mesclam. */
    suspend fun recover(code: String, deviceName: String, serverUrl: String = defaultServerUrl) = mutex.withLock {
        requireUnpaired(store.account())
        requireAllowedUrl(serverUrl)
        val parsed = com.softwaremchaves.entraesai.data.sync.crypto.RecoveryCodes.parse(code)
        val resp = api.recover(serverUrl, parsed.budgetId, parsed.verifier, deviceName)
        store.saveAccount(SyncAccount(serverUrl, parsed.budgetId, resp.deviceId, deviceName, DeviceRole.OWNER, resp.deviceToken, parsed.budgetKey, 0))
        syncLocked()
    }

    /** Sai do orçamento: remove este aparelho no servidor e depois a conta local (os dados ficam). */
    suspend fun leave() = mutex.withLock {
        val account = store.account() ?: return@withLock
        try {
            api.removeDevice(account.auth, account.deviceId)
        } catch (e: UnauthorizedException) {
            // já removido
        }
        store.clearAccount()
        _status.value = SyncStatus()
    }

    suspend fun devices(): List<DeviceInfo> {
        val account = store.account() ?: throw SyncOperationException("Este aparelho não está pareado.")
        return authed(account) { api.devices(account.auth) }
    }

    suspend fun removeDevice(id: String) = mutex.withLock {
        val account = store.account() ?: throw SyncOperationException("Este aparelho não está pareado.")
        authed(account) { api.removeDevice(account.auth, id) }
    }

    /** Passa a posse para [id]; este aparelho vira membro. */
    suspend fun transferOwnership(id: String) = mutex.withLock {
        val account = store.account() ?: throw SyncOperationException("Este aparelho não está pareado.")
        authed(account) { api.transferOwnership(account.auth, id) }
        store.saveAccount(account.copy(role = DeviceRole.MEMBER))
        refreshStatus()
    }

    /** 401 numa operação avulsa também desparea. */
    private suspend fun <T> authed(account: SyncAccount, block: suspend () -> T): T = try {
        block()
    } catch (e: UnauthorizedException) {
        store.clearAccount()
        _status.value = SyncStatus(lastError = MSG_REMOVED)
        throw e
    }
}
