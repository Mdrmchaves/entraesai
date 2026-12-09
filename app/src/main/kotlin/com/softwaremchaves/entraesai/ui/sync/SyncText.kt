package com.softwaremchaves.entraesai.ui.sync

import com.softwaremchaves.entraesai.data.sync.EmptyBudgetException
import com.softwaremchaves.entraesai.data.sync.SyncApiException
import com.softwaremchaves.entraesai.data.sync.SyncOperationException
import com.softwaremchaves.entraesai.data.sync.SyncStatus
import com.softwaremchaves.entraesai.data.sync.UnauthorizedException
import com.softwaremchaves.entraesai.data.sync.crypto.InvalidInviteException
import com.softwaremchaves.entraesai.data.sync.crypto.InvalidRecoveryCodeException
import java.io.IOException

/** Duração do convite (decisão 8): igual à do servidor. */
const val INVITE_TTL_MILLIS = 10 * 60 * 1000L

enum class StatusTone { NEUTRAL, OK, ERROR }

/** Linha de status do cartão "Compartilhamento" no Plano. */
data class StatusLine(val text: String, val tone: StatusTone)

fun syncStatusLine(status: SyncStatus, nowMillis: Long): StatusLine = when {
    !status.paired -> StatusLine(status.lastError ?: "Não compartilhado", if (status.lastError != null) StatusTone.ERROR else StatusTone.NEUTRAL)
    status.syncing -> StatusLine("Sincronizando…", StatusTone.NEUTRAL)
    status.lastError != null -> StatusLine(status.lastError, StatusTone.ERROR)
    status.lastSyncAtMillis == null -> StatusLine("Aguardando a primeira sincronização", StatusTone.NEUTRAL)
    else -> StatusLine("Sincronizado ${agoText(nowMillis - status.lastSyncAtMillis)}", StatusTone.OK)
}

/** "agora", "há 3 min", "há 2 h", "há 4 dias". */
fun agoText(elapsedMillis: Long): String {
    val minutes = (elapsedMillis.coerceAtLeast(0) / 60_000)
    return when {
        minutes < 1 -> "agora"
        minutes < 60 -> "há $minutes min"
        minutes < 24 * 60 -> "há ${minutes / 60} h"
        else -> "há ${minutes / (24 * 60)} ${if (minutes / (24 * 60) == 1L) "dia" else "dias"}"
    }
}

/** Contagem regressiva do convite: "9:41". Nunca negativa. */
fun countdownText(remainingMillis: Long): String {
    val seconds = (remainingMillis.coerceAtLeast(0) + 999) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** Nome padrão do aparelho: fabricante e modelo, sem repetir o fabricante quando o modelo já o traz. */
fun defaultDeviceName(manufacturer: String?, model: String?): String {
    val make = manufacturer.orEmpty().trim().replaceFirstChar { it.uppercase() }
    val name = model.orEmpty().trim()
    return when {
        name.isEmpty() -> make.ifEmpty { "Meu celular" }
        make.isEmpty() || name.startsWith(make, ignoreCase = true) -> name
        else -> "$make $name"
    }
}

/** Mensagem pronta para a tela a partir de uma falha de pareamento. */
fun friendlyError(e: Throwable): String = when (e) {
    is SyncOperationException, is InvalidInviteException, is InvalidRecoveryCodeException, is EmptyBudgetException ->
        e.message ?: "Não foi possível concluir."
    is UnauthorizedException -> "O servidor não aceitou este aparelho. O convite pode ter expirado ou já foi usado; peça outro ao dono."
    is SyncApiException -> when {
        e.status == 429 -> "Muitas tentativas. Espere um pouco e tente de novo."
        e.status in 400..499 -> "O servidor recusou o pedido. O convite pode ter expirado ou já foi usado; peça outro ao dono."
        else -> "O servidor está com problema. Tente de novo mais tarde."
    }
    is IOException -> "Sem conexão com o servidor. Verifique a internet e tente de novo."
    else -> "Algo deu errado. Tente de novo."
}
