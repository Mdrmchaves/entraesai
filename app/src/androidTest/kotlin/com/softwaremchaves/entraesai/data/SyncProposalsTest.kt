package com.softwaremchaves.entraesai.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.db.SyncAccountEntity
import com.softwaremchaves.entraesai.data.sync.SyncStore
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

// Roda no celular, com bancos em memória: propostas do membro, aprovação do dono e desfazer conflito (fase 5).
@RunWith(AndroidJUnit4::class)
class SyncProposalsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databases = mutableListOf<AppDatabase>()

    private inner class Device(private val role: DeviceRole?, private val name: String = "Celular") {
        val db = AppDatabase.inMemory(context).also { databases += it }
        val repo = BudgetRepository(db)
        val store = SyncStore(db)

        suspend fun pair() {
            val r = role ?: return
            db.budgetDao().upsertSyncAccount(
                SyncAccountEntity(
                    serverUrl = "https://example.invalid", budgetId = "b", deviceId = "srv-$name", deviceName = name, role = r,
                    sealedToken = "x", sealedKey = "x", lastSeq = 0, lastSyncAtMillis = null, lastError = null,
                ),
            )
        }
    }

    private val oct = YearMonth.of(2026, 10)
    private val oct31 = LocalDate.of(2026, 10, 31)

    @After fun closeDatabases() = databases.forEach { it.close() }

    @Test
    fun membroEditandoOPlanoGeraPropostaENaoMudaOPlano() = runBlocking<Unit> {
        val member = Device(DeviceRole.MEMBER, "Celular da Ana")
        member.repo.start(oct31)
        member.pair()
        val official = member.repo.plan.first()

        assertEquals(1, member.repo.updatePlan(oct) { it.copy(savings = 123_000) })
        assertEquals(official, member.repo.plan.first()) // o plano oficial não mudou

        val first = member.repo.proposals.first().single()
        assertEquals(ProposalStatus.PENDING, first.proposal.status)
        assertEquals("Celular da Ana", first.proposal.proposerName)
        assertTrue(first.mine)
        assertFalse(first.isStale)

        // Editar de novo o mesmo item substitui a pendente.
        assertEquals(1, member.repo.updatePlan(oct) { it.copy(savings = 130_000) })
        val second = member.repo.proposals.first().single()
        assertEquals(first.proposal.key, second.proposal.key)
        assertTrue(second.proposal.payload!!.contains("130000"))

        // Mesmo conteúdo do plano oficial: nada a propor. Excluir um fixo vira proposta de exclusão.
        assertEquals(0, member.repo.updatePlan(oct) { it })
        val bank = official.bankFixedCosts.first()
        assertEquals(1, member.repo.updatePlan(oct) { p -> p.copy(bankFixedCosts = p.bankFixedCosts.filterNot { it.id == bank.id }) })
        assertEquals(official, member.repo.plan.first())
        assertTrue(member.repo.proposals.first().any { it.proposal.proposalDeleted && it.proposal.targetKey.endsWith(bank.id) })

        // Aprovar e recusar são só do dono.
        assertFailsWith<NotEditableException> { member.repo.approveProposal(second.proposal.key) }
    }

    @Test
    fun donoAprovaEOPlanoMudaNosDoisAparelhos() = runBlocking<Unit> {
        val owner = Device(DeviceRole.OWNER, "Celular do João")
        val member = Device(DeviceRole.MEMBER, "Celular da Ana")
        owner.repo.start(oct31)
        member.repo.start(oct31)
        owner.pair()
        member.pair()

        member.repo.updatePlan(oct) { it.copy(savings = 123_000) }
        owner.store.applyRemote(member.store.pending(), DeviceRole.OWNER)

        val view = owner.repo.proposals.first().single { it.proposal.status == ProposalStatus.PENDING }
        assertFalse(view.mine)
        assertFalse(view.isStale)
        assertTrue(owner.repo.plan.first().savings != 123_000L)

        owner.repo.approveProposal(view.proposal.key)
        assertEquals(123_000, owner.repo.plan.first().savings)
        assertEquals(ProposalStatus.APPROVED, owner.repo.proposals.first().single().proposal.status)

        // Volta para o membro: o plano oficial dele muda e a proposta aparece como aprovada.
        member.store.applyRemote(owner.store.pending(), DeviceRole.MEMBER)
        assertEquals(123_000, member.repo.plan.first().savings)
        val mine = member.repo.proposals.first().single()
        assertEquals(ProposalStatus.APPROVED, mine.proposal.status)

        // "OK" apaga a proposta decidida.
        member.repo.dismissProposal(mine.proposal.key)
        assertTrue(member.repo.proposals.first().isEmpty())
    }

    @Test
    fun donoRecusaEOPlanoNaoMuda() = runBlocking<Unit> {
        val owner = Device(DeviceRole.OWNER)
        val member = Device(DeviceRole.MEMBER)
        owner.repo.start(oct31)
        member.repo.start(oct31)
        owner.pair()
        member.pair()
        val before = owner.repo.plan.first()

        member.repo.updatePlan(oct) { it.copy(leisure = 99_999) }
        owner.store.applyRemote(member.store.pending(), DeviceRole.OWNER)
        owner.repo.rejectProposal(owner.repo.proposals.first().single().proposal.key)

        assertEquals(before, owner.repo.plan.first())
        assertEquals(ProposalStatus.REJECTED, owner.repo.proposals.first().single().proposal.status)
        assertEquals(0, owner.repo.pendingProposalCount.first())
    }

    @Test
    fun desfazerConflitoGravaAVersaoQuePerdeuEResolveOAviso() = runBlocking<Unit> {
        val a = Device(DeviceRole.OWNER, "A")
        val b = Device(DeviceRole.OWNER, "B")
        a.repo.start(oct31)
        b.repo.start(oct31)
        val seeded = Seed.expenses[2]

        // A exclui o lançamento do seed; B edita o mesmo, sem ver nada de A.
        a.repo.deleteExpense(seeded)
        b.repo.saveExpense(oct, seeded.copy(amount = 9_999))
        val fromA = a.store.pending()
        val fromB = b.store.pending()
        b.store.applyRemote(fromA, DeviceRole.OWNER)
        a.store.applyRemote(fromB, DeviceRole.OWNER)

        assertEquals(1, a.repo.unresolvedConflictCount.first())
        val conflict = a.repo.conflicts.first().single()
        assertTrue(conflict.canUndo)
        val winnerHadDeletedIt = conflict.notice.winnerDeleted

        assertTrue(a.repo.undoConflict(conflict.notice.key))
        assertEquals(0, a.repo.unresolvedConflictCount.first())
        assertTrue(a.repo.conflicts.first().isEmpty())
        val expenses = a.repo.monthState(oct).first { it != null }!!.data.expenses
        if (winnerHadDeletedIt) {
            assertEquals(9_999, expenses.single { it.id == seeded.id }.amount) // voltou a edição de B
        } else {
            assertNull(expenses.firstOrNull { it.id == seeded.id }) // voltou a exclusão de A
        }
        // O aviso resolvido sobe como edição local, para o outro aparelho também parar de mostrá-lo.
        val resolved = a.store.pending().first { it.key == conflict.notice.key }
        assertNotNull(resolved.payload)
        assertTrue(resolved.payload!!.contains("\"resolved\":true"))

        // Já resolvido: não dá para desfazer de novo, e dispensar não faz nada.
        assertFalse(a.repo.undoConflict(conflict.notice.key))
        a.repo.dismissConflict(conflict.notice.key)
    }

    @Test
    fun dispensarMarcaOAvisoComoResolvidoSemMexerNoRegistro() = runBlocking<Unit> {
        val a = Device(DeviceRole.OWNER)
        val b = Device(DeviceRole.OWNER)
        a.repo.start(oct31)
        b.repo.start(oct31)
        val seeded = Seed.expenses[2]
        a.repo.saveExpense(oct, seeded.copy(amount = 1_111))
        b.repo.saveExpense(oct, seeded.copy(amount = 2_222))
        b.store.applyRemote(a.store.pending(), DeviceRole.OWNER)
        a.store.applyRemote(b.store.pending(), DeviceRole.OWNER)

        val keep = a.repo.monthState(oct).first { it != null }!!.data.expenses.single { it.id == seeded.id }.amount
        a.repo.dismissConflict(a.repo.conflicts.first().single().notice.key)
        assertEquals(0, a.repo.unresolvedConflictCount.first())
        assertEquals(keep, a.repo.monthState(oct).first { it != null }!!.data.expenses.single { it.id == seeded.id }.amount)
    }
}
