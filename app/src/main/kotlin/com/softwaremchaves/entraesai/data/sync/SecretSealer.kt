package com.softwaremchaves.entraesai.data.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Sela segredos (token e chave do orçamento) antes de irem para o banco. */
interface SecretSealer {
    fun seal(bytes: ByteArray): String

    /** Nulo se não conseguir abrir (ex.: a chave do Keystore sumiu); o app trata como não pareado. */
    fun open(sealed: String): ByteArray?
}

/** AES-GCM com chave no AndroidKeyStore (não sai do aparelho; sem exigir autenticação do usuário). */
class KeystoreSecretSealer(private val alias: String = "entraesai-sync") : SecretSealer {
    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    override fun seal(bytes: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(create = true)) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(bytes))
    }

    override fun open(sealed: String): ByteArray? = try {
        val raw = Base64.getDecoder().decode(sealed)
        val k = key(create = false) ?: return null
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            doFinal(raw, 12, raw.size - 12)
        }
    } catch (e: Exception) {
        null
    }
}
