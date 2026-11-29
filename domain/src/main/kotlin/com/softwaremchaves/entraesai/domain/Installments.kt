package com.softwaremchaves.entraesai.domain

import java.time.YearMonth

const val MAX_INSTALLMENT_COUNT = 98

/**
 * Compra parcelada lançada em [month] (aberto ou fechado). [currentNumber] é "a parcela deste mês":
 * ≥ 1 começou há (currentNumber − 1) meses; 0 começa no mês seguinte.
 */
fun newInstallment(
    id: String,
    name: String,
    amount: Long,
    totalCount: Int,
    currentNumber: Int,
    month: YearMonth,
): Installment {
    require(amount > 0) { "Digite o valor da parcela." }
    require(totalCount in 1..MAX_INSTALLMENT_COUNT) { "Informe o total de parcelas, de 1 a $MAX_INSTALLMENT_COUNT." }
    require(currentNumber in 0..totalCount) { "A parcela deste mês deve ficar entre 0 e $totalCount." }
    val firstMonth = if (currentNumber >= 1) {
        month.minusMonths(currentNumber - 1L)
    } else {
        month.plusMonths(1)
    }
    return Installment(id, name.trim().ifEmpty { "Compra parcelada" }, amount, firstMonth, totalCount)
}

/**
 * Meses cujo plano recebe uma parcela cadastrada em [source]. Cada mês fechado tem o próprio
 * snapshot e o aberto usa o plano atual (que vale para os futuros), então cadastrar no passado
 * propaga: [source] sempre recebe (a parcela aparece onde foi lançada); os fechados seguintes,
 * só se ela cobra neles; o aberto, se ela ainda não terminou. [months] = meses existentes no app.
 */
fun installmentAddMonths(installment: Installment, source: YearMonth, months: List<YearMonth>, openMonth: YearMonth): List<YearMonth> =
    months.filter { m ->
        when {
            m < source || m > openMonth -> false
            m == source -> true
            m == openMonth -> installment.lastMonth.let { it == null || it >= openMonth }
            else -> installment.isActiveIn(m)
        }
    }.distinct().sorted()

/** Remover a partir de [source] tira a parcela dele e de todos os seguintes, incluindo o plano atual. */
fun installmentRemoveMonths(source: YearMonth, months: List<YearMonth>, openMonth: YearMonth): List<YearMonth> =
    months.filter { it >= source && it <= openMonth }.distinct().sorted()

/** Inclui a parcela no plano (troca se o id já existe). */
fun Plan.withInstallment(installment: Installment): Plan =
    copy(installments = installments.filterNot { it.id == installment.id } + installment)

fun Plan.withoutInstallment(id: String): Plan = copy(installments = installments.filterNot { it.id == id })

/** Parcelas que ainda faltam cobrar a partir de [month], contando ele. Nulo = sem fim. */
fun Installment.remainingCount(month: YearMonth): Int? =
    totalCount?.let { total -> (total - indexIn(month).coerceAtLeast(0)).toInt().coerceAtLeast(0) }

/** "Ainda a pagar nas parcelas com fim definido", a partir de [month]. */
fun remainingCommitment(installments: List<Installment>, month: YearMonth): Long =
    installments.sumOf { p -> p.remainingCount(month)?.let { p.amount * it } ?: 0L }

/**
 * Edição pelo Plano, como no protótipo ("quantas restam, contando o mês aberto"): ajusta o total
 * mantendo o primeiro mês. [remaining] nulo = sem fim. Parcela que ainda não começou: total = restantes.
 */
fun Installment.withRemaining(month: YearMonth, remaining: Int?): Installment {
    if (remaining == null) return copy(totalCount = null)
    require(remaining >= 0) { "Meses restantes não pode ser negativo." }
    val paidBefore = indexIn(month).coerceAtLeast(0).toInt()
    return copy(totalCount = paidBefore + remaining)
}
