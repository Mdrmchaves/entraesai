package com.softwaremchaves.entraesai.data.sync.crypto

import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import com.softwaremchaves.entraesai.domain.sync.SyncRecord
import com.softwaremchaves.entraesai.domain.sync.deletedAt
import com.softwaremchaves.entraesai.domain.sync.edited
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CryptoTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val key = RecordCipher.newBudgetKey()
    private val hlc = Hlc(1_765_300_000_000, 3, "devA")
    private val record = SyncRecord.created("expense/x", RecordKind.DATA, hlc, """{"name":"Mercado"}""")

    // ---- HKDF (RFC 5869, vetor de teste 1) ----

    @Test
    fun hkdfVetor1DaRfc() {
        val ikm = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = hex("000102030405060708090a0b0c")
        val info = hex("f0f1f2f3f4f5f6f7f8f9")
        val prk = Hkdf.extract(salt, ikm)
        assertContentEquals(hex("077709362c2e32df0ddc3f0dc47bba6390b6c73bb50f9c3122ec844ad7c2b3e5"), prk)
        assertContentEquals(
            hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            Hkdf.expand(prk, info, 42),
        )
    }

    // ---- Registro cifrado ----

    @Test
    fun idaEVolta() {
        for (r in listOf(record, record.edited(Hlc(hlc.wallMillis + 1, 0, "devB"), "{}"), record.deletedAt(Hlc(hlc.wallMillis + 2, 0, "devA")))) {
            val wire = RecordCipher.encrypt(key, r)
            assertEquals(r.key, wire.key)
            assertEquals(RecordCipher.wireKind(r.kind), wire.kind)
            assertEquals(r.hlc.encode(), wire.hlc)
            assertEquals(r, RecordCipher.decrypt(key, wire))
        }
        // baseline (deviceId vazio) também volta inteiro
        val baseline = SyncRecord.baseline("plan/current/settings", RecordKind.PLAN, "{}")
        assertEquals(baseline, RecordCipher.decrypt(key, RecordCipher.encrypt(key, baseline)))
    }

    @Test
    fun blobTemVersaoENonceNovoACadaVez() {
        val a = Base64.getDecoder().decode(RecordCipher.encrypt(key, record).blob)
        val b = Base64.getDecoder().decode(RecordCipher.encrypt(key, record).blob)
        assertEquals(1, a[0].toInt())
        assertNotEquals(a.copyOfRange(1, 13).toList(), b.copyOfRange(1, 13).toList())
    }

    @Test
    fun adulteracaoFalha() {
        val wire = RecordCipher.encrypt(key, record)
        // aad: chave, tipo e hlc em aberto
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, wire.copy(key = "expense/y")) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, wire.copy(kind = "plan")) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, wire.copy(hlc = Hlc(hlc.wallMillis, 4, "devA").encode())) }
        // tag / conteúdo / versão
        val raw = Base64.getDecoder().decode(wire.blob)
        fun withByte(i: Int) = wire.copy(blob = Base64.getEncoder().encodeToString(raw.copyOf().also { it[i] = (it[i] + 1).toByte() }))
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, withByte(raw.size - 1)) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, withByte(20)) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, withByte(0)) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, wire.copy(blob = "AAAA")) }
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(key, wire.copy(blob = "%%%")) }
        // chave errada
        assertFailsWith<RecordDecryptException> { RecordCipher.decrypt(RecordCipher.newBudgetKey(), wire) }
    }

    // ---- Código de recuperação ----

    @Test
    fun codigoDeRecuperacaoIdaEVolta() {
        val id = UUID.randomUUID().toString()
        val secret = RecoveryCodes.newSecret()
        val text = RecoveryCodes.format(id, secret)
        assertTrue(text.startsWith("ES1-"))
        assertTrue(text.split('-').drop(1).dropLast(1).all { it.length == 4 })
        val parsed = RecoveryCodes.parse(text)
        assertEquals(id, parsed.budgetId)
        assertContentEquals(secret, parsed.secret)
        assertContentEquals(RecoveryCodes.budgetKey(secret), parsed.budgetKey)
        assertEquals(RecoveryCodes.verifier(secret), parsed.verifier)
        assertEquals(43, parsed.verifier.length)
        assertNotEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(parsed.budgetKey), parsed.verifier)
    }

    @Test
    fun codigoToleraFormatacao() {
        val id = UUID.randomUUID().toString()
        val secret = RecoveryCodes.newSecret()
        val text = RecoveryCodes.format(id, secret)
        for (variant in listOf(text.lowercase(), text.replace("-", ""), text.replace("-", " "), "  $text\n", text.lowercase().replace("-", " - "))) {
            assertContentEquals(secret, RecoveryCodes.parse(variant).secret, variant)
        }
    }

    @Test
    fun codigoInvalidoFalha() {
        val text = RecoveryCodes.format(UUID.randomUUID().toString(), RecoveryCodes.newSecret())
        for (bad in listOf("", "ES1-", "XX1-ABCD", text.dropLast(8), text + "AAAA", text.replace(text[6], '1'), text.replace("ES1", "ES2"), text.replace(text[8], '!'))) {
            assertFailsWith<InvalidRecoveryCodeException>(bad) { RecoveryCodes.parse(bad) }
        }
    }

    // ---- Link de convite ----

    private val budgetId = UUID.randomUUID().toString()
    private fun invite(url: String = "https://entraesai-sync.example.workers.dev") = Invite(url, budgetId, "AbC-123_xyz", key)

    @Test
    fun conviteIdaEVolta() {
        val link = formatInvite(invite())
        assertTrue(link.startsWith("entraesai://join?v=1&u=https%3A%2F%2F"))
        val parsed = parseInvite(link)
        assertEquals("https://entraesai-sync.example.workers.dev", parsed.serverUrl)
        assertEquals(budgetId, parsed.budgetId)
        assertEquals("AbC-123_xyz", parsed.inviteCode)
        assertContentEquals(key, parsed.budgetKey)
        assertEquals(budgetId, parseInvite("  $link \n").budgetId)
    }

    @Test
    fun httpSoParaLocal() {
        for (url in listOf("http://127.0.0.1:8787", "http://localhost:8787")) assertEquals(url, parseInvite(formatInvite(invite(url))).serverUrl)
        assertFailsWith<IllegalArgumentException> { formatInvite(invite("http://example.com")) }
        val link = formatInvite(invite("http://127.0.0.1:8787"))
        for (bad in listOf("http://example.com", "http://192.168.0.5:8787", "ftp://example.com", "https://", "https://a.com?x=1", "https://u:p@a.com")) {
            val enc = java.net.URLEncoder.encode(bad, "UTF-8")
            assertFailsWith<InvalidInviteException>(bad) { parseInvite(link.replace(java.net.URLEncoder.encode("http://127.0.0.1:8787", "UTF-8"), enc)) }
        }
    }

    @Test
    fun conviteInvalidoFalha() {
        val link = formatInvite(invite())
        val k = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
        val shortKey = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))
        for (bad in listOf(
            "", "https://x", link.replace("entraesai://", "other://"), link.replace("v=1", "v=2"), link.replace("v=1&", ""),
            link.replace(budgetId, "nao-uuid"), link.replace("i=AbC-123_xyz", "i="), link.replace("i=AbC-123_xyz", "i=a%20b"),
            link.replace(k, shortKey), link.replace(k, "***"), link.replace("&k=$k", ""), link + "x".repeat(2000),
        )) {
            assertFailsWith<InvalidInviteException>(bad.take(60)) { parseInvite(bad) }
        }
    }
}
