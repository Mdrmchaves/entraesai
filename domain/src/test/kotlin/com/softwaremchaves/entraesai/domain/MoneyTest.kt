package com.softwaremchaves.entraesai.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class MoneyTest {

    private fun check(input: String, expected: Long) =
        assertEquals(expected, parseMoney(input), "parseMoney(\"$input\")")

    @Test
    fun `casos de referencia do prototipo`() {
        check("1.234,56", 123_456)
        check("12,5", 1_250)
        check("12.50", 1_250)
        check("1.500", 150_000)
        check("432,10", 43_210)
        check("R$ 10", 1_000)
        check("", 0)
        check("abc", 0)
    }

    @Test
    fun `milhar e decimal com ponto`() {
        check("12.500", 1_250_000) // um ponto + 3 dígitos é milhar (armadilha documentada)
        check("1.234.567", 123_456_700)
        check("1.5", 150)
        check("R$ 1.234,5", 123_450)
        check("0,01", 1)
    }

    @Test
    fun `arredonda para o centavo e ignora sobras como o parseFloat`() {
        check("12,345", 1_235)
        check("1,2,3", 120)
        check("5-3", 500)
        check("-", 0)
        check(".", 0)
        check("99999999999999999999999", 0)
    }
}
