package com.softwaremchaves.entraesai.domain

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class CategoriesTest {

    private val revision = CategoryRevision(
        removedId = "v4",
        targetId = "v5",
        targetName = "Genérico",
        added = VariableCategory("v6", "Reembolsáveis"),
    )

    private val plan = PrototypeSeed.plan.copy(
        variableCategories = PrototypeSeed.plan.variableCategories.map {
            when (it.id) {
                "v4" -> it.copy(planned = 30_000)
                "v5" -> it.copy(planned = 10_000)
                else -> it
            }
        },
    )

    @Test
    fun `tira Variaveis, soma o previsto em Generico e acrescenta Reembolsaveis no fim`() {
        val after = revision.apply(plan)
        assertEquals(listOf("v1", "v2", "v3", "v5", "v6"), after.variableCategories.map { it.id })
        assertEquals(40_000, after.variableCategories.first { it.id == "v5" }.planned)
        assertEquals(VariableCategory("v6", "Reembolsáveis", 0), after.variableCategories.last())
        // O total previsto (e portanto a projeção) não muda.
        assertEquals(plan.variableCategories.sumOf { it.planned }, after.variableCategories.sumOf { it.planned })
    }

    @Test
    fun `aplicar de novo nao muda nada`() {
        val once = revision.apply(plan)
        assertEquals(once, revision.apply(once))
    }

    @Test
    fun `sem Generico, cria Generico com o previsto de Variaveis`() {
        val noGeneric = plan.copy(variableCategories = plan.variableCategories.filter { it.id != "v5" })
        val after = revision.apply(noGeneric)
        assertEquals(VariableCategory("v5", "Genérico", 30_000), after.variableCategories.first { it.id == "v5" })
    }

    @Test
    fun `lancamento de Variaveis vai para Generico e os outros ficam`() {
        val day = LocalDate.of(2026, 10, 10)
        val inVariables = Expense("x", "Farmácia", 5_000, day, "v4", PaymentMethod.CARD)
        val inFood = inVariables.copy(categoryId = "v1")
        assertEquals("v5", revision.apply(inVariables).categoryId)
        assertEquals(inFood, revision.apply(inFood))
    }
}
