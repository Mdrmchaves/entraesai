package com.softwaremchaves.entraesai.domain

/*
 * Revisão das categorias de variáveis (decisão 9 em docs/dominio.md). As categorias são fixas (só o
 * previsto de cada uma é editável). Em 09/12/2026: "Variáveis" sai e "Reembolsáveis" entra.
 * Os ids vêm do :app (UUIDs determinísticos do seed); aqui fica só a regra, usada pela migração do banco,
 * pela importação de backups antigos e pelos snapshots de meses fechados.
 */
data class CategoryRevision(
    /** Categoria que sai ("Variáveis"). */
    val removedId: String,
    /** Para onde vão os lançamentos e o previsto dela ("Genérico"). */
    val targetId: String,
    val targetName: String,
    /** Categoria nova ("Reembolsáveis"), com previsto 0. */
    val added: VariableCategory,
) {
    /**
     * Tira a categoria removida, soma o previsto dela no destino (a projeção não muda) e acrescenta a nova
     * no fim. Idempotente: aplicar de novo não muda nada.
     */
    fun apply(plan: Plan): Plan {
        val removed = plan.variableCategories.firstOrNull { it.id == removedId }
        var categories = plan.variableCategories.filter { it.id != removedId }
        if (removed != null) {
            categories = if (categories.any { it.id == targetId }) {
                categories.map { if (it.id == targetId) it.copy(planned = it.planned + removed.planned) else it }
            } else {
                categories + VariableCategory(targetId, targetName, removed.planned)
            }
        }
        if (categories.none { it.id == added.id }) categories = categories + added.copy(planned = 0)
        return plan.copy(variableCategories = categories)
    }

    /** Lançamento da categoria removida passa para o destino. */
    fun apply(expense: Expense): Expense =
        if (expense.categoryId == removedId) expense.copy(categoryId = targetId) else expense
}
