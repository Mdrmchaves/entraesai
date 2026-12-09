package com.softwaremchaves.entraesai.data.sync.crypto

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HKDF-SHA256 (RFC 5869) sobre javax.crypto.Mac: sem dependência nova e testável na JVM. */
object Hkdf {
    private const val ALGORITHM = "HmacSHA256"
    private const val HASH_LENGTH = 32

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        // HMAC com chave vazia não é aceita pelo SecretKeySpec; a RFC manda usar HashLen zeros (equivalente).
        val k = if (key.isEmpty()) ByteArray(HASH_LENGTH) else key
        return Mac.getInstance(ALGORITHM).run {
            init(SecretKeySpec(k, ALGORITHM))
            doFinal(data)
        }
    }

    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray = hmac(salt, ikm)

    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..255 * HASH_LENGTH) { "tamanho inválido" }
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            t = hmac(prk, t + info + byteArrayOf(counter.toByte()))
            out.write(t)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }

    fun derive(ikm: ByteArray, salt: ByteArray, info: String, length: Int): ByteArray =
        expand(extract(salt, ikm), info.toByteArray(Charsets.UTF_8), length)
}
