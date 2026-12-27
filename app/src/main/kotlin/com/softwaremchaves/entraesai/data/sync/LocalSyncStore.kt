package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.MergeBatch
import com.softwaremchaves.entraesai.domain.sync.SyncRecord

/** Conta do aparelho já com token e chave abertos (em claro só na memória; no banco vão selados). */
class SyncAccount(
    val serverUrl: String,
    val budgetId: String,
    /** Id do aparelho NO SERVIDOR (não é o deviceId do HLC). */
    val deviceId: String,
    val deviceName: String,
    val role: DeviceRole,
    val token: String,
    val budgetKey: ByteArray,
    val lastSeq: Long,
    val lastSyncAtMillis: Long? = null,
    val lastError: String? = null,
) {
    val auth get() = ApiAuth(serverUrl, token)

    fun copy(role: DeviceRole = this.role, lastSeq: Long = this.lastSeq) =
        SyncAccount(serverUrl, budgetId, deviceId, deviceName, role, token, budgetKey, lastSeq, lastSyncAtMillis, lastError)
}

/** Orçamento do servidor sem plano atual: entrar nele deixaria o aparelho sem plano. */
class EmptyBudgetException : IllegalStateException("O orçamento do servidor ainda está vazio. Peça ao dono para sincronizar e tente de novo.")

/**
 * O que o motor de sync precisa do armazenamento local (o SyncStore real usa Room; os testes usam um fake).
 * Cada função é atômica: ou grava tudo ou nada.
 */
interface LocalSyncStore {
    /** Linhas sujas (inclui lápides). */
    suspend fun pending(): List<SyncRecord>

    suspend fun markPushed(records: List<SyncRecord>)

    /** Mescla o que veio do servidor e grava [lastSeq] na mesma transação (repetir é seguro: a mesclagem é idempotente). */
    suspend fun applyRemote(records: List<SyncRecord>, role: DeviceRole, lastSeq: Long): MergeBatch

    /**
     * Apaga todas as tabelas sincronizáveis (não o mês aberto nem o relógio), aplica [records] como vindos do servidor
     * (dirty = 0) e grava [account], tudo numa transação. Lança [EmptyBudgetException] (sem mudar nada) se não sobrar plano atual.
     */
    suspend fun replaceAllWith(records: List<SyncRecord>, account: SyncAccount)

    /** Conta pareada, ou nulo se não pareado (ou se as credenciais seladas não abrem mais; nesse caso grava lastError). */
    suspend fun account(): SyncAccount?

    /** lastError de uma conta que existe mas não abre (ex.: chave do Keystore sumiu). */
    suspend fun unreadableAccountError(): String?

    /** Grava a conta; com [markAllDirty], marca todas as linhas como sujas na mesma transação. */
    suspend fun saveAccount(account: SyncAccount, markAllDirty: Boolean = false)

    suspend fun clearAccount()

    /** Registra o resultado de uma tentativa. [syncedAtMillis] nulo mantém o último horário de sucesso. */
    suspend fun recordResult(syncedAtMillis: Long?, error: String?)
}
