package com.softwaremchaves.entraesai.data.sync.crypto

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID

/** Link de convite inválido ou inseguro. A mensagem é pronta para a tela. */
class InvalidInviteException(message: String) : IllegalArgumentException(message)

/** Conteúdo do QR de convite: onde está o servidor, qual orçamento, o convite de uso único e a chave K. */
class Invite(val serverUrl: String, val budgetId: String, val inviteCode: String, val budgetKey: ByteArray)

/** Só HTTPS; HTTP apenas para 127.0.0.1 e localhost (testes com `adb reverse`). */
fun isAllowedServerUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val host = uri.host ?: return false
    if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return false
    return uri.scheme == "https" || (uri.scheme == "http" && (host == "127.0.0.1" || host == "localhost"))
}

private val base64Url = Base64.getUrlEncoder().withoutPadding()
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

/** `entraesai://join?v=1&u=<url>&b=<budgetId>&i=<convite>&k=<K base64url>` */
fun formatInvite(invite: Invite): String {
    require(isAllowedServerUrl(invite.serverUrl)) { "servidor não permitido" }
    return "entraesai://join?v=1&u=${enc(invite.serverUrl)}&b=${enc(invite.budgetId)}&i=${enc(invite.inviteCode)}&k=${base64Url.encodeToString(invite.budgetKey)}"
}

fun parseInvite(text: String): Invite {
    val bad = InvalidInviteException("Convite inválido.")
    val trimmed = text.trim()
    val prefix = "entraesai://join?"
    if (!trimmed.startsWith(prefix) || trimmed.length > 2000) throw bad
    val params = trimmed.removePrefix(prefix).split('&').associate {
        val i = it.indexOf('=')
        if (i < 0) throw bad
        try {
            URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        } catch (e: IllegalArgumentException) {
            throw bad
        }
    }
    if (params["v"] != "1") throw InvalidInviteException("Convite de uma versão que este app não entende.")
    val url = params["u"]?.trimEnd('/') ?: throw bad
    if (!isAllowedServerUrl(url)) throw InvalidInviteException("Convite com endereço de servidor não permitido (só HTTPS).")
    val budgetId = params["b"]?.takeIf { runCatching { UUID.fromString(it) }.isSuccess } ?: throw bad
    val code = params["i"]?.takeIf { it.length in 1..100 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } } ?: throw bad
    val key = try {
        Base64.getUrlDecoder().decode(params["k"] ?: throw bad)
    } catch (e: IllegalArgumentException) {
        throw bad
    }
    if (key.size != RecordCipher.KEY_BYTES) throw bad
    return Invite(url, budgetId, code, key)
}
