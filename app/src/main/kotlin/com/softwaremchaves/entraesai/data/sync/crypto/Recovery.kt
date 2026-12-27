package com.softwaremchaves.entraesai.data.sync.crypto

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** Código de recuperação inválido (formato, tamanho ou caracteres). */
class InvalidRecoveryCodeException(message: String) : IllegalArgumentException(message)

/** Conteúdo de um código de recuperação: o orçamento ao qual ele pertence e o segredo R. */
class RecoveryCode(val budgetId: String, val secret: ByteArray) {
    /** K (chave do orçamento) e verificador derivados de R. */
    val budgetKey: ByteArray get() = RecoveryCodes.budgetKey(secret)
    val verifier: String get() = RecoveryCodes.verifier(secret)
}

/**
 * R = 20 bytes aleatórios. Texto para o usuário: "ES1-" + base32 de (budgetId 16 bytes || R) em grupos de 4.
 *
 * Derivações com salt VAZIO (não usam o budgetId): o budgetId só existe depois que o servidor cria o orçamento,
 * mas o verificador precisa ir na própria criação. O budgetId continua no código só para o endpoint /recover.
 *   K        = HKDF(R, salt = vazio, info "entraesai/budget-key", 32)
 *   verifier = base64url sem padding de HKDF(R, salt = vazio, info "entraesai/recovery-verifier", 32)
 */
object RecoveryCodes {
    const val SECRET_BYTES = 20
    private const val PREFIX = "ES1-"
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val random = SecureRandom()

    fun newSecret(): ByteArray = ByteArray(SECRET_BYTES).also(random::nextBytes)

    fun budgetKey(secret: ByteArray): ByteArray = Hkdf.derive(secret, ByteArray(0), "entraesai/budget-key", RecordCipher.KEY_BYTES)

    fun verifier(secret: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(Hkdf.derive(secret, ByteArray(0), "entraesai/recovery-verifier", 32))

    fun format(budgetId: String, secret: ByteArray): String {
        require(secret.size == SECRET_BYTES) { "R deve ter $SECRET_BYTES bytes" }
        val uuid = UUID.fromString(budgetId)
        val data = ByteBuffer.allocate(16 + SECRET_BYTES).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).put(secret).array()
        return PREFIX + base32(data).chunked(4).joinToString("-")
    }

    /** Tolera minúsculas, espaços e hífens. */
    fun parse(text: String): RecoveryCode {
        val cleaned = text.filter { !it.isWhitespace() && it != '-' }.uppercase()
        if (!cleaned.startsWith("ES1")) throw InvalidRecoveryCodeException("Código de recuperação inválido.")
        val data = try {
            unbase32(cleaned.removePrefix("ES1"))
        } catch (e: IllegalArgumentException) {
            throw InvalidRecoveryCodeException("Código de recuperação inválido.")
        }
        if (data.size != 16 + SECRET_BYTES) throw InvalidRecoveryCodeException("Código de recuperação incompleto.")
        val buf = ByteBuffer.wrap(data)
        val budgetId = UUID(buf.long, buf.long).toString()
        return RecoveryCode(budgetId, data.copyOfRange(16, data.size))
    }

    private fun base32(data: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    private fun unbase32(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in text) {
            val v = ALPHABET.indexOf(c)
            require(v >= 0) { "caractere inválido" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xFF)
                bits -= 8
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        return out.toByteArray()
    }
}
