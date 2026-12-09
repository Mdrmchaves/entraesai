package com.softwaremchaves.entraesai.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HlcTest {

    @Test
    fun `ordena por horario, contador e aparelho`() {
        val a = Hlc(1_000, 0, "a")
        assertTrue(Hlc(1_001, 0, "a") > a)
        assertTrue(Hlc(1_000, 1, "a") > a)
        assertTrue(Hlc(1_000, 0, "b") > a)
        assertTrue(Hlc(999, 99, "z") < a)
    }

    @Test
    fun `texto codificado ordena igual ao HLC e volta igual`() {
        val values = listOf(
            Hlc.MIN,
            Hlc(5, 0, "b"),
            Hlc(5, 0, "c"),
            Hlc(5, 10, "a"),
            Hlc(1_765_300_000_000, 2, "6f1c2c1e-1d0a-4c55-9b6e-1f9a3c1b2d3e"),
            Hlc(Hlc.MAX_WALL, Hlc.MAX_COUNTER, "a"),
        )
        assertEquals(values.sorted(), values.sortedBy { it.encode() }.map { Hlc.parse(it.encode()) })
        values.forEach { assertEquals(it, Hlc.parse(it.encode())) }
        assertEquals("000000000000005-000010-a", Hlc(5, 10, "a").encode())
    }

    @Test
    fun `texto invalido e recusado`() {
        assertFailsWith<IllegalArgumentException> { Hlc.parse("123-1-a") }
        assertFailsWith<IllegalArgumentException> { Hlc.parse("lixo") }
    }

    @Test
    fun `tick sempre cresce, mesmo com o relogio parado ou voltando`() {
        var now = 1_000L
        val clock = HlcClock("a", { now })
        val t1 = clock.tick()
        val t2 = clock.tick()
        now = 500 // relógio do celular voltou
        val t3 = clock.tick()
        assertEquals(Hlc(1_000, 0, "a"), t1)
        assertEquals(Hlc(1_000, 1, "a"), t2)
        assertTrue(t2 > t1 && t3 > t2)
        now = 2_000
        assertEquals(Hlc(2_000, 0, "a"), clock.tick())
    }

    @Test
    fun `depois de observar um HLC remoto a proxima edicao local fica depois dele`() {
        val clock = HlcClock("a", { 1_000L })
        val remote = Hlc(9_000, 7, "b") // outro celular com relógio adiantado
        clock.observe(remote)
        val next = clock.tick()
        assertTrue(next > remote)
        assertEquals("a", next.deviceId)
    }

    @Test
    fun `retoma do ultimo HLC gravado`() {
        val clock = HlcClock("a", { 10L }, initial = Hlc(50, 3, "a"))
        assertEquals(Hlc(50, 4, "a"), clock.tick())
    }

    @Test
    fun `baseline e so o horario zero`() {
        assertTrue(Hlc.MIN.isBaseline)
        assertTrue(Hlc(0, 0, "a").isBaseline)
        assertTrue(!Hlc(1, 0, "a").isBaseline)
    }
}
