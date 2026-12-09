package com.softwaremchaves.entraesai.ui.sync

import com.softwaremchaves.entraesai.data.sync.SyncApiException
import com.softwaremchaves.entraesai.data.sync.SyncStatus
import com.softwaremchaves.entraesai.data.sync.crypto.InvalidInviteException
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncTextTest {
    private val now = 10_000_000L
    private fun paired(lastSync: Long? = null, error: String? = null, syncing: Boolean = false) =
        SyncStatus(true, DeviceRole.OWNER, "b", "https://x", lastSync, error, syncing)

    @Test
    fun `linha de status`() {
        assertEquals(StatusLine("Não compartilhado", StatusTone.NEUTRAL), syncStatusLine(SyncStatus(), now))
        assertEquals(StatusLine("Este aparelho foi removido do orçamento", StatusTone.ERROR), syncStatusLine(SyncStatus(lastError = "Este aparelho foi removido do orçamento"), now))
        assertEquals(StatusLine("Sincronizando…", StatusTone.NEUTRAL), syncStatusLine(paired(now, syncing = true), now))
        assertEquals(StatusLine("Sem conexão", StatusTone.ERROR), syncStatusLine(paired(now, error = "Sem conexão"), now))
        assertEquals(StatusLine("Aguardando a primeira sincronização", StatusTone.NEUTRAL), syncStatusLine(paired(), now))
        assertEquals(StatusLine("Sincronizado há 3 min", StatusTone.OK), syncStatusLine(paired(now - 3 * 60_000 - 5_000), now))
        assertEquals(StatusLine("Sincronizado agora", StatusTone.OK), syncStatusLine(paired(now - 20_000), now))
    }

    @Test
    fun `tempo decorrido`() {
        assertEquals("há 59 min", agoText(59 * 60_000L))
        assertEquals("há 1 h", agoText(60 * 60_000L))
        assertEquals("há 1 dia", agoText(24 * 60 * 60_000L))
        assertEquals("há 3 dias", agoText(3 * 24 * 60 * 60_000L))
        assertEquals("agora", agoText(-5))
    }

    @Test
    fun `contagem regressiva`() {
        assertEquals("10:00", countdownText(INVITE_TTL_MILLIS))
        assertEquals("9:41", countdownText(9 * 60_000L + 41_000))
        assertEquals("0:01", countdownText(1))
        assertEquals("0:00", countdownText(-50))
    }

    @Test
    fun `nome padrao do aparelho`() {
        assertEquals("Samsung SM-S918B", defaultDeviceName("samsung", "SM-S918B"))
        assertEquals("Pixel 8", defaultDeviceName("Google", "Pixel 8").removePrefix("Google "))
        assertEquals("Xiaomi 2201", defaultDeviceName("Xiaomi", "Xiaomi 2201"))
        assertEquals("Meu celular", defaultDeviceName(null, ""))
    }

    @Test
    fun `erros amigaveis`() {
        assertEquals("Convite inválido.", friendlyError(InvalidInviteException("Convite inválido.")))
        assertEquals("Sem conexão com o servidor. Verifique a internet e tente de novo.", friendlyError(IOException("x")))
        assertEquals("Muitas tentativas. Espere um pouco e tente de novo.", friendlyError(SyncApiException(429, "rate", "x")))
        assertEquals("O servidor está com problema. Tente de novo mais tarde.", friendlyError(SyncApiException(500, "boom", "x")))
    }
}
