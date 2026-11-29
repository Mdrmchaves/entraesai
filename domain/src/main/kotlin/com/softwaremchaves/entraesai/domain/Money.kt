package com.softwaremchaves.entraesai.domain

import java.math.BigDecimal
import java.math.RoundingMode

private val THOUSANDS_ONLY = Regex("""^-?\d{1,3}\.\d{3}$""")
// Prefixo numérico válido, como o parseFloat do JS (ignora o que vier depois).
private val NUMBER_PREFIX = Regex("""^-?(\d+\.?\d*|\.\d+)""")

/**
 * Texto digitado → centavos. Aceita "1.234,56", "12,5", "12.50" e "1.500" (= 1500).
 * Com vírgula, pontos são milhar. Sem vírgula, um único ponto seguido de exatamente
 * 3 dígitos (ou vários pontos) também é milhar; senão é decimal. Fora disso, 0.
 * Arredonda para o centavo meio-para-cima.
 */
fun parseMoney(text: String): Long {
    var s = text.filter { it.isDigit() || it == ',' || it == '.' || it == '-' }
    if (s.isEmpty()) return 0
    if (',' in s) {
        s = s.replace(".", "").replaceFirst(',', '.')
    } else if (s.count { it == '.' } > 1 || THOUSANDS_ONLY.matches(s)) {
        s = s.replace(".", "")
    }
    val number = NUMBER_PREFIX.find(s)?.value ?: return 0
    return try {
        BigDecimal(number).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    } catch (e: ArithmeticException) {
        0
    }
}

/** Percentual digitado ("2", "2,5") → pontos-base (200, 250). Mesmas regras do parseMoney; negativo vira 0. */
fun parsePercentBasisPoints(text: String): Int = parseMoney(text).coerceIn(0, 1_000_000).toInt()
