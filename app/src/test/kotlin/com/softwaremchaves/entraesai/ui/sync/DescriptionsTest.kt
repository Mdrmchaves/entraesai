package com.softwaremchaves.entraesai.ui.sync

import com.softwaremchaves.entraesai.domain.BusinessCurrency
import com.softwaremchaves.entraesai.ui.brl
import com.softwaremchaves.entraesai.ui.money
import com.softwaremchaves.entraesai.ui.shortMonth
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class DescriptionsTest {

    private fun bank(name: String, amount: Long, day: Int? = null, position: Int = 0) =
        """{"name":"$name","amount":$amount,"day":${day ?: "null"},"position":$position}"""

    private fun card(name: String, amount: Long) = """{"name":"$name","amount":$amount,"position":0}"""

    private fun settings(income: Long = 900_000, bp: Int = 200, savings: Long = 50_000, leisure: Long = 30_000, cash: Long = 20_000, closing: Int? = 2) =
        """{"plannedIncomeName":"Salário","plannedIncome":$income,"offeringBasisPointsOfIncome":$bp,"savings":$savings,"leisure":$leisure,"cashReserve":$cash,"closingDay":${closing ?: "null"}}"""

    @Test
    fun `valor de um fixo no extrato`() {
        assertEquals(
            "Água: ${brl(12_000)} → ${brl(13_500)}",
            describeProposal("plan/current/bank/b1", bank("Água", 12_000), bank("Água", 13_500)),
        )
    }

    @Test
    fun `novo fixo no extrato e no cartao`() {
        assertEquals("Novo fixo no extrato: Internet, ${brl(10_000)}", describeProposal("plan/current/bank/b9", null, bank("Internet", 10_000)))
        assertEquals("Novo fixo no cartão: Streaming, ${brl(3_990)}", describeProposal("plan/current/card/c9", null, card("Streaming", 3_990)))
    }

    @Test
    fun `remover fixo`() {
        assertEquals("Remover fixo no cartão: Academia", describeProposal("plan/current/card/c1", card("Academia", 12_000), null))
        assertEquals("Remover fixo no extrato: Água", describeProposal("plan/current/bank/b1", bank("Água", 12_000), null))
    }

    @Test
    fun `varias mudancas no mesmo fixo`() {
        assertEquals(
            "Água: novo nome Luz; ${brl(12_000)} → ${brl(13_500)}; dia 5 → dia 10",
            describeProposal("plan/current/bank/b1", bank("Água", 12_000, 5), bank("Luz", 13_500, 10)),
        )
        assertEquals(
            "Água: dia 5 → sem dia",
            describeProposal("plan/current/bank/b1", bank("Água", 12_000, 5), bank("Água", 12_000, null)),
        )
    }

    @Test
    fun `plano - receita e dia de fechamento`() {
        assertEquals(
            "Receita prevista: ${brl(900_000)} → ${brl(950_000)}",
            describeProposal("plan/current/settings", settings(), settings(income = 950_000)),
        )
        assertEquals("Dia de fechamento: 2 → 5", describeProposal("plan/current/settings", settings(), settings(closing = 5)))
        assertEquals("Dia de fechamento: fim do mês → 5", describeProposal("plan/current/settings", settings(closing = null), settings(closing = 5)))
        assertEquals("Oferta: 2,00% → 3,00% da receita", describeProposal("plan/current/settings", settings(), settings(bp = 300)))
    }

    @Test
    fun `previsto de categoria`() {
        assertEquals(
            "Previsto de Combustível: ${brl(30_000)} → ${brl(35_000)}",
            describeProposal("plan/current/category/v1", """{"name":"Combustível","planned":30000,"position":1}""", """{"name":"Combustível","planned":35000,"position":1}"""),
        )
    }

    @Test
    fun `mes fechado ganha sufixo`() {
        assertEquals(
            "Água: ${brl(12_000)} → ${brl(13_500)} (só em novembro/2026)",
            describeProposal("plan/2026-11/bank/b1", bank("Água", 12_000), bank("Água", 13_500)),
        )
        assertEquals(
            "Dia de fechamento: 2 → 5 (só em outubro/2026)",
            describeProposal("plan/2026-10/settings", settings(), settings(closing = 5)),
        )
    }

    @Test
    fun `payload ilegivel ou chave desconhecida nao quebra`() {
        assertEquals("Mudança no plano", describeProposal("coisa/estranha", "{}", "{}"))
        assertEquals("Mudança no plano", describeProposal("plan/current/settings", "lixo", "lixo"))
        assertEquals("conteúdo desconhecido", describeContent("expense/l1", "lixo"))
    }

    @Test
    fun `conteudo de cada tipo e apagado`() {
        assertEquals("apagado", describeContent("expense/l1", null))
        assertEquals(
            "Mercado, ${brl(25_000)}, 05/12, cartão",
            describeContent("expense/l1", """{"name":"Mercado","amount":25000,"date":"2026-12-05","categoryId":"v1","method":"CARD"}"""),
        )
        assertEquals(
            "Feira, ${brl(1_000)}, 06/12, dinheiro ou Pix",
            describeContent("expense/l2", """{"name":"Feira","amount":1000,"date":"2026-12-06","categoryId":"v1","method":"CASH"}"""),
        )
        assertEquals("Salário, ${brl(900_000)}, 01/12", describeContent("income/e1", """{"name":"Salário","amount":900000,"date":"2026-12-01"}"""))
        assertEquals("pago ${brl(13_500)} em 10/12", describeContent("bill_payment/2026-12/b1", """{"amount":13500,"date":"2026-12-10"}"""))
        assertEquals("dispensada neste mês", describeContent("bill_skip/2026-12/b1", "{}"))
        assertEquals("receita do mês completa", describeContent("month_status/2026-12", """{"incomeComplete":true}"""))
        assertEquals("Água, ${brl(12_000)}, dia 5", describeContent("plan/current/bank/b1", bank("Água", 12_000, 5)))
    }

    @Test
    fun `titulo do conflito`() {
        val expense = """{"name":"Mercado","amount":25000,"date":"2026-12-05","categoryId":"v1","method":"CARD"}"""
        assertEquals("Lançamento Mercado, 05/12", describeConflictTitle("expense/l1", expense, null))
        // Vencedor apagado: o nome vem da versão que perdeu.
        assertEquals("Lançamento Mercado, 05/12", describeConflictTitle("expense/l1", null, expense))
        assertEquals("Pagamento de Água, dez/26", describeConflictTitle("bill_payment/2026-12/b1", """{"amount":1,"date":"2026-12-10"}""", null) { if (it == "b1") "Água" else null })
        assertEquals("Marcação de Oferta, dez/26", describeConflictTitle("allocation_mark/2026-12/OFFERING", "{}", null))
        assertEquals("Fixo no extrato Água (só em novembro/2026)", describeConflictTitle("plan/2026-11/bank/b1", bank("Água", 1), null))
    }

    @Test
    fun `propostas e conflitos da pj`() {
        fun cost(amount: Long, inBrl: Boolean) = """{"name":"Internet","amount":$amount,"inBrl":$inBrl,"day":null,"elective":false,"position":0}"""
        val usd = BusinessCurrency.USD
        assertEquals("PJ: Novo custo operacional: Internet, ${brl(12_100)}", describeProposal("business/plan/current/cost/k1", null, cost(12_100, true), usd))
        assertEquals(
            "PJ: Internet: ${brl(12_100)} → ${money(2_000, usd)}",
            describeProposal("business/plan/current/cost/k1", cost(12_100, true), cost(2_000, false), usd),
        )
        assertEquals("PJ: Remover custo operacional: Internet", describeProposal("business/plan/current/cost/k1", cost(1, true), null, usd))
        fun settings(rate: Long, tithe: Boolean) = """{"openingCash":0,"currency":"EUR","plannedIncome":0,"plannedRate":$rate,""" +
            """"taxBasisPointsOfNotes":0,"grossProLabore":0,"inssBasisPointsOfProLabore":1100,"titheEnabled":$tithe}"""
        assertEquals(
            "PJ: Cotação prevista: não informada → 6,0500; Desligar o dízimo",
            describeProposal("business/plan/current/settings", null, settings(60_500, false)),
        )
        assertEquals(
            "pago ${money(2_000, usd)} (${brl(12_100)}) em 05/12",
            describeContent("business/payment/2026-12/k1", """{"amount":2000,"brlAmount":12100,"date":"2026-12-05"}""", usd),
        )
        assertEquals(
            "Contrato, ${money(500_000, usd)}, nota a 6,0500, 05/12",
            describeContent("business/income/e1", """{"name":"Contrato","amount":500000,"noteRate":60500,"date":"2026-12-05"}""", usd),
        )
        assertEquals(
            "PJ: pagamento de Internet, ${shortMonth(YearMonth.of(2026, 12))}",
            describeConflictTitle("business/payment/2026-12/k1", null, null) { "Internet" },
        )
        assertEquals("PJ: custo dispensado: Internet, dez/26", describeConflictTitle("business/skip/2026-12/k1", "{}", null) { "Internet" })
        assertEquals("dispensado neste mês", describeContent("business/skip/2026-12/k1", "{}"))
    }
}
