package com.softwaremchaves.entraesai.data.sync.crypto

import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Registro como trafega pelo servidor: só chave, tipo e HLC em aberto; o resto está no [blob]. */
@Serializable
data class WireRecord(val key: String, val kind: String, val hlc: String, val blob: String)

/** Registro que não deu para decifrar (chave errada, blob adulterado ou movido de lugar). O motor pula e anota. */
class RecordDecryptException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Serializable
private data class Plain(val baseHlc: String?, val deleted: Boolean, val payload: String?)

/**
 * AES-256-GCM por registro. O AAD amarra o conteúdo à chave, ao tipo e ao HLC em aberto: o servidor
 * não consegue trocar um blob de lugar nem rebaixar/alterar o tipo ou a versão sem a tag falhar.
 * blob = base64( 0x01 || nonce(12) || ciphertext+tag ).
 */
object RecordCipher {
    const val KEY_BYTES = 32
    private const val VERSION: Byte = 1
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()
    private val json = Json { prettyPrint = false; encodeDefaults = true }

    fun newBudgetKey(): ByteArray = ByteArray(KEY_BYTES).also(random::nextBytes)

    fun wireKind(kind: RecordKind) = kind.name.lowercase()

    private fun aad(key: String, kind: String, hlc: String) = "v1\n$key\n$kind\n$hlc".toByteArray(Charsets.UTF_8)

    fun encrypt(budgetKey: ByteArray, record: SyncRecord): WireRecord {
        require(budgetKey.size == KEY_BYTES) { "chave inválida" }
        val kind = wireKind(record.kind)
        val hlc = record.hlc.encode()
        val plain = json.encodeToString(Plain.serializer(), Plain(record.baseHlc?.encode(), record.deleted, record.payload))
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(budgetKey, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(aad(record.key, kind, hlc))
        }
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val blob = Base64.getEncoder().encodeToString(byteArrayOf(VERSION) + nonce + sealed)
        return WireRecord(record.key, kind, hlc, blob)
    }

    fun decrypt(budgetKey: ByteArray, wire: WireRecord): SyncRecord {
        try {
            val raw = Base64.getDecoder().decode(wire.blob)
            if (raw.size < 1 + NONCE_BYTES + TAG_BITS / 8) throw RecordDecryptException("blob curto demais")
            if (raw[0] != VERSION) throw RecordDecryptException("versão de blob desconhecida: ${raw[0]}")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(budgetKey, "AES"), GCMParameterSpec(TAG_BITS, raw.copyOfRange(1, 1 + NONCE_BYTES)))
                updateAAD(aad(wire.key, wire.kind, wire.hlc))
            }
            val plain = json.decodeFromString(Plain.serializer(), String(cipher.doFinal(raw, 1 + NONCE_BYTES, raw.size - 1 - NONCE_BYTES), Charsets.UTF_8))
            val kind = RecordKind.entries.firstOrNull { wireKind(it) == wire.kind } ?: throw RecordDecryptException("tipo desconhecido: ${wire.kind}")
            return SyncRecord(wire.key, kind, Hlc.parse(wire.hlc), plain.baseHlc?.let(Hlc::parse), plain.deleted, plain.payload)
        } catch (e: RecordDecryptException) {
            throw e
        } catch (e: GeneralSecurityException) {
            throw RecordDecryptException("falha ao decifrar ${wire.key}", e)
        } catch (e: IllegalArgumentException) {
            throw RecordDecryptException("registro ilegível ${wire.key}", e)
        } catch (e: kotlinx.serialization.SerializationException) {
            throw RecordDecryptException("conteúdo ilegível ${wire.key}", e)
        }
    }
}
