package com.softwaremchaves.entraesai.data.sync

import com.softwaremchaves.entraesai.data.db.AllocationMarkEntity
import com.softwaremchaves.entraesai.data.db.BankFixedCostEntity
import com.softwaremchaves.entraesai.data.db.BillPaymentEntity
import com.softwaremchaves.entraesai.data.db.BillSkipEntity
import com.softwaremchaves.entraesai.data.db.BudgetDao
import com.softwaremchaves.entraesai.data.db.BusinessClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.BusinessCostEntity
import com.softwaremchaves.entraesai.data.db.BusinessDao
import com.softwaremchaves.entraesai.data.db.BusinessIncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.BusinessMonthStatusEntity
import com.softwaremchaves.entraesai.data.db.BusinessPaymentEntity
import com.softwaremchaves.entraesai.data.db.BusinessPlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.BusinessSkipEntity
import com.softwaremchaves.entraesai.data.db.BusinessWithdrawalEntity
import com.softwaremchaves.entraesai.data.db.CardFixedCostEntity
import com.softwaremchaves.entraesai.data.db.ClosedMonthEntity
import com.softwaremchaves.entraesai.data.db.ConflictNoticeEntity
import com.softwaremchaves.entraesai.data.db.ExpenseEntity
import com.softwaremchaves.entraesai.data.db.IncomeEntryEntity
import com.softwaremchaves.entraesai.data.db.InstallmentEntity
import com.softwaremchaves.entraesai.data.db.MonthStatusEntity
import com.softwaremchaves.entraesai.data.db.PlanSettingsEntity
import com.softwaremchaves.entraesai.data.db.ProposalEntity
import com.softwaremchaves.entraesai.data.db.SyncedRow
import com.softwaremchaves.entraesai.data.db.VariableCategoryEntity
import com.softwaremchaves.entraesai.domain.sync.SyncRecord

/**
 * Leitura e gravação de uma linha qualquer pela chave de sync (a chave diz a tabela). Usado pelo [SyncStore] (mesclagem)
 * e pelo repositório (aprovar proposta, desfazer conflito). Chamar dentro de transação quando houver mais de um passo.
 */
class RowAccess(private val dao: BudgetDao, private val business: BusinessDao) {

    /** Linha local da chave, incluindo lápide; nulo se não existe (ou a chave é desconhecida). */
    suspend fun row(key: String): SyncedRow<*>? = when (val k = SyncCodec.parseKey(key)) {
        is RowKey.PlanSettings -> dao.planSettingsRow(k.scope)
        is RowKey.Bank -> dao.bankFixedCostRow(k.scope, k.id)
        is RowKey.Card -> dao.cardFixedCostRow(k.scope, k.id)
        is RowKey.Category -> dao.variableCategoryRow(k.scope, k.id)
        is RowKey.Installment -> dao.installmentRow(k.scope, k.id)
        is RowKey.ClosedMonth -> dao.closedMonthRow(k.month)
        is RowKey.Income -> dao.incomeEntryRow(k.id)
        is RowKey.Expense -> dao.expenseRow(k.id)
        is RowKey.BillPayment -> dao.billPaymentRow(k.month, k.fixedCostId)
        is RowKey.BillSkip -> dao.billSkipRow(k.month, k.fixedCostId)
        is RowKey.AllocationMark -> dao.allocationMarkRow(k.month, k.allocation)
        is RowKey.MonthStatus -> dao.monthStatusRow(k.month)
        is RowKey.BusinessSettings -> business.planSettingsRow(k.scope)
        is RowKey.BusinessCost -> business.costRow(k.scope, k.id)
        is RowKey.BusinessClosedMonth -> business.closedMonthRow(k.month)
        is RowKey.BusinessIncome -> business.incomeEntryRow(k.id)
        is RowKey.BusinessWithdrawal -> business.withdrawalRow(k.id)
        is RowKey.BusinessPayment -> business.paymentRow(k.month, k.costId)
        is RowKey.BusinessSkip -> business.skipRow(k.month, k.costId)
        is RowKey.BusinessMonthStatus -> business.monthStatusRow(k.month)
        is RowKey.Proposal -> dao.proposalRow(k.key)
        is RowKey.ConflictNotice -> dao.conflictNoticeRow(k.key)
        null -> null
    }

    suspend fun record(key: String): SyncRecord? = row(key)?.let(::recordOf)

    suspend fun write(row: SyncedRow<*>) {
        when (row) {
            is PlanSettingsEntity -> dao.upsertPlanSettings(listOf(row))
            is BankFixedCostEntity -> dao.upsertBankFixedCosts(listOf(row))
            is CardFixedCostEntity -> dao.upsertCardFixedCosts(listOf(row))
            is VariableCategoryEntity -> dao.upsertVariableCategories(listOf(row))
            is InstallmentEntity -> dao.upsertInstallments(listOf(row))
            is ClosedMonthEntity -> dao.upsertClosedMonths(listOf(row))
            is IncomeEntryEntity -> dao.upsertIncomeEntries(listOf(row))
            is ExpenseEntity -> dao.upsertExpenses(listOf(row))
            is BillPaymentEntity -> dao.upsertBillPayments(listOf(row))
            is BillSkipEntity -> dao.upsertBillSkips(listOf(row))
            is AllocationMarkEntity -> dao.upsertAllocationMarks(listOf(row))
            is MonthStatusEntity -> dao.upsertMonthStatuses(listOf(row))
            is BusinessPlanSettingsEntity -> business.upsertPlanSettings(listOf(row))
            is BusinessCostEntity -> business.upsertCosts(listOf(row))
            is BusinessClosedMonthEntity -> business.upsertClosedMonths(listOf(row))
            is BusinessIncomeEntryEntity -> business.upsertIncomeEntries(listOf(row))
            is BusinessWithdrawalEntity -> business.upsertWithdrawals(listOf(row))
            is BusinessPaymentEntity -> business.upsertPayments(listOf(row))
            is BusinessSkipEntity -> business.upsertSkips(listOf(row))
            is BusinessMonthStatusEntity -> business.upsertMonthStatuses(listOf(row))
            is ProposalEntity -> dao.upsertProposals(listOf(row))
            is ConflictNoticeEntity -> dao.upsertConflictNotices(listOf(row))
            else -> error("Linha de tipo desconhecido: ${row::class}")
        }
    }

    companion object {
        fun recordOf(row: SyncedRow<*>): SyncRecord = when (row) {
            is PlanSettingsEntity -> SyncCodec.record(row)
            is BankFixedCostEntity -> SyncCodec.record(row)
            is CardFixedCostEntity -> SyncCodec.record(row)
            is VariableCategoryEntity -> SyncCodec.record(row)
            is InstallmentEntity -> SyncCodec.record(row)
            is ClosedMonthEntity -> SyncCodec.record(row)
            is IncomeEntryEntity -> SyncCodec.record(row)
            is ExpenseEntity -> SyncCodec.record(row)
            is BillPaymentEntity -> SyncCodec.record(row)
            is BillSkipEntity -> SyncCodec.record(row)
            is AllocationMarkEntity -> SyncCodec.record(row)
            is MonthStatusEntity -> SyncCodec.record(row)
            is BusinessPlanSettingsEntity -> SyncCodec.record(row)
            is BusinessCostEntity -> SyncCodec.record(row)
            is BusinessClosedMonthEntity -> SyncCodec.record(row)
            is BusinessIncomeEntryEntity -> SyncCodec.record(row)
            is BusinessWithdrawalEntity -> SyncCodec.record(row)
            is BusinessPaymentEntity -> SyncCodec.record(row)
            is BusinessSkipEntity -> SyncCodec.record(row)
            is BusinessMonthStatusEntity -> SyncCodec.record(row)
            is ProposalEntity -> SyncCodec.record(row)
            is ConflictNoticeEntity -> SyncCodec.record(row)
            else -> error("Linha de tipo desconhecido: ${row::class}")
        }
    }
}
