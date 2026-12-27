package com.softwaremchaves.entraesai.ui

import com.softwaremchaves.entraesai.domain.BusinessCurrency
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

val PT_BR: Locale = Locale.forLanguageTag("pt-BR")

/** Centavos → "R$ 1.234,56". Só na UI. */
fun brl(cents: Long): String = NumberFormat.getCurrencyInstance(PT_BR).format(BigDecimal.valueOf(cents, 2))

/** Pontos-base → "75,24%". */
fun percent(basisPoints: Long): String = NumberFormat.getNumberInstance(PT_BR).apply {
    minimumFractionDigits = 2
    maximumFractionDigits = 2
}.format(BigDecimal.valueOf(basisPoints, 2)) + "%"

private val SHORT_MONTHS = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")

/** "mai/27", como o mlabel do protótipo. */
fun shortMonth(month: YearMonth): String = SHORT_MONTHS[month.monthValue - 1] + "/" + (month.year % 100).toString().padStart(2, '0')

/** "05/10" */
fun dayMonth(date: java.time.LocalDate): String =
    date.dayOfMonth.toString().padStart(2, '0') + "/" + date.monthValue.toString().padStart(2, '0')

/** Centavos → "1.234,56" (sem "R$"), para preencher campos de valor. */
fun plainNumber(cents: Long): String = NumberFormat.getNumberInstance(PT_BR).apply {
    minimumFractionDigits = 2
    maximumFractionDigits = 2
}.format(BigDecimal.valueOf(cents, 2))

/** Pontos-base → "79,8" (uma casa, como no cartão do protótipo). */
fun percentOneDecimal(basisPoints: Long): String =
    NumberFormat.getNumberInstance(PT_BR).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }.format(BigDecimal.valueOf(basisPoints, 2).setScale(1, java.math.RoundingMode.HALF_UP))

/** Rótulo curto do gráfico, como o compact do protótipo: "870", "1,7k", "−2,3k". Só inteiros. */
fun compact(cents: Long): String {
    val sign = if (cents < 0) "−" else ""
    val abs = kotlin.math.abs(cents)
    return if (abs >= 100_000) {
        val tenths = (abs + 5_000) / 10_000 // décimos de milhar de reais
        sign + (tenths / 10) + "," + (tenths % 10) + "k"
    } else {
        sign + (abs + 50) / 100
    }
}

/** "Outubro 2026". */
fun monthTitle(month: YearMonth): String =
    month.month.getDisplayName(TextStyle.FULL_STANDALONE, PT_BR).replaceFirstChar { it.titlecase(PT_BR) } + " " + month.year

/** Símbolo da moeda principal da PJ. */
val BusinessCurrency.symbol: String
    get() = when (this) {
        BusinessCurrency.EUR -> "€"
        BusinessCurrency.USD -> "US$"
        BusinessCurrency.BRL -> "R$"
    }

/** "euro", "dólar", "real". */
val BusinessCurrency.label: String
    get() = when (this) {
        BusinessCurrency.EUR -> "euro"
        BusinessCurrency.USD -> "dólar"
        BusinessCurrency.BRL -> "real"
    }

/** Centavos na moeda da conta → "€ 1.234,56". */
fun money(cents: Long, currency: BusinessCurrency): String =
    (if (cents < 0) "−" else "") + currency.symbol + " " + plainNumber(kotlin.math.abs(cents))

/** Cotação (60.500) → "6,0500". */
fun rateText(rate: Long): String = NumberFormat.getNumberInstance(PT_BR).apply {
    minimumFractionDigits = 4
    maximumFractionDigits = 4
}.format(BigDecimal.valueOf(rate, 4))
