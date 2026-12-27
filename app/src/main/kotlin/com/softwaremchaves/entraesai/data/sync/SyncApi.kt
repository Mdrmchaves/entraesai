package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.sync.crypto.WireRecord
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Cliente da API do servidor (pasta server/src). Tipos de resposta iguais aos do servidor.
 * Nunca registrar token, convite nem blob em log.
 */

@Serializable data class CreateBudgetResponse(val budgetId: String, val deviceId: String, val deviceToken: String)
@Serializable data class InviteResponse(val inviteCode: String, val expiresAt: Long)
@Serializable data class JoinResponse(val deviceId: String, val deviceToken: String, val role: String)
@Serializable data class RejectedRecord(val key: String, val reason: String)
@Serializable data class WireRecordSeq(val key: String, val kind: String, val hlc: String, val blob: String, val seq: Long) {
    fun toWire() = WireRecord(key, kind, hlc, blob)
}
@Serializable
data class SyncResponse(
    val accepted: List<String>,
    val rejected: List<RejectedRecord>,
    val records: List<WireRecordSeq>,
    val seq: Long,
    val more: Boolean,
)
@Serializable data class DeviceInfo(val id: String, val name: String, val role: String, val createdAt: Long, val revoked: Boolean, val me: Boolean)
@Serializable data class DevicesResponse(val devices: List<DeviceInfo>)

/** Endereço do servidor e token de um aparelho pareado. */
class ApiAuth(val serverUrl: String, val token: String)

/** Resposta de erro do servidor ({"error","message"}). */
open class SyncApiException(val status: Int, val code: String, message: String) : Exception(message)

/** 401: token desconhecido ou aparelho removido do orçamento. */
class UnauthorizedException(message: String) : SyncApiException(401, "unauthorized", message)

interface SyncApi {
    suspend fun createBudget(serverUrl: String, deviceName: String, verifier: String): CreateBudgetResponse
    suspend fun createInvite(auth: ApiAuth): InviteResponse
    suspend fun join(serverUrl: String, budgetId: String, inviteCode: String, deviceName: String): JoinResponse
    suspend fun recover(serverUrl: String, budgetId: String, verifier: String, deviceName: String): JoinResponse
    suspend fun sync(auth: ApiAuth, since: Long, records: List<WireRecord>): SyncResponse
    suspend fun devices(auth: ApiAuth): List<DeviceInfo>
    suspend fun removeDevice(auth: ApiAuth, id: String)
    suspend fun transferOwnership(auth: ApiAuth, id: String)
}

/** HttpURLConnection + kotlinx.serialization (nenhuma dependência nova). Sempre em Dispatchers.IO. */
class HttpSyncApi : SyncApi {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private suspend fun request(method: String, serverUrl: String, path: String, token: String?, body: String?): String =
        withContext(Dispatchers.IO) {
            val conn = URL(serverUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 10_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("accept", "application/json")
                token?.let { conn.setRequestProperty("authorization", "Bearer $it") }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("content-type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = conn.responseCode
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                if (status in 200..299) return@withContext text
                val err = runCatching { json.decodeFromString<ErrorBody>(text) }.getOrNull()
                val message = err?.message ?: "Erro $status do servidor."
                if (status == 401) throw UnauthorizedException(message)
                throw SyncApiException(status, err?.error ?: "http_$status", message)
            } finally {
                conn.disconnect()
            }
        }

    @Serializable private data class ErrorBody(val error: String? = null, val message: String? = null)
    @Serializable private data class CreateBody(val deviceName: String, val recoveryVerifier: String)
    @Serializable private data class JoinBody(val inviteCode: String, val deviceName: String)
    @Serializable private data class RecoverBody(val recoveryVerifier: String, val deviceName: String)
    @Serializable private data class SyncBody(val since: Long, val records: List<WireRecord>)

    override suspend fun createBudget(serverUrl: String, deviceName: String, verifier: String): CreateBudgetResponse =
        json.decodeFromString(request("POST", serverUrl, "/v1/budgets", null, json.encodeToString(CreateBody(deviceName, verifier))))

    override suspend fun createInvite(auth: ApiAuth): InviteResponse =
        json.decodeFromString(request("POST", auth.serverUrl, "/v1/invites", auth.token, "{}"))

    override suspend fun join(serverUrl: String, budgetId: String, inviteCode: String, deviceName: String): JoinResponse =
        json.decodeFromString(request("POST", serverUrl, "/v1/budgets/$budgetId/join", null, json.encodeToString(JoinBody(inviteCode, deviceName))))

    override suspend fun recover(serverUrl: String, budgetId: String, verifier: String, deviceName: String): JoinResponse =
        json.decodeFromString(request("POST", serverUrl, "/v1/budgets/$budgetId/recover", null, json.encodeToString(RecoverBody(verifier, deviceName))))

    override suspend fun sync(auth: ApiAuth, since: Long, records: List<WireRecord>): SyncResponse {
        val body = json.encodeToString(SyncBody(since, records))
        return json.decodeFromString(request("POST", auth.serverUrl, "/v1/sync", auth.token, body))
    }

    override suspend fun devices(auth: ApiAuth): List<DeviceInfo> =
        json.decodeFromString<DevicesResponse>(request("GET", auth.serverUrl, "/v1/devices", auth.token, null)).devices

    override suspend fun removeDevice(auth: ApiAuth, id: String) {
        request("DELETE", auth.serverUrl, "/v1/devices/$id", auth.token, null)
    }

    override suspend fun transferOwnership(auth: ApiAuth, id: String) {
        request("POST", auth.serverUrl, "/v1/devices/$id/transfer-ownership", auth.token, "{}")
    }
}

/** Mensagem pt-BR para falhas de rede (sem detalhes técnicos na tela). */
fun networkMessage(e: IOException) = when (e) {
    is java.net.UnknownHostException, is java.net.ConnectException -> "Sem conexão com o servidor."
    is java.net.SocketTimeoutException -> "O servidor demorou para responder."
    else -> "Falha de rede ao sincronizar."
}
