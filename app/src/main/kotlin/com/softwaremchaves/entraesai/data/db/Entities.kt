package com.softwaremchaves.entraesai.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.sync.DeviceRole
import com.softwaremchaves.entraesai.domain.sync.Hlc
import com.softwaremchaves.entraesai.domain.sync.ProposalStatus
import com.softwaremchaves.entraesai.domain.sync.RecordKind
import java.time.LocalDate
import java.time.YearMonth

// Tabelas do Room. Dinheiro em centavos (Long); datas em texto ISO (ordenam certo no SQLite).
// Enums são gravados pelo nome.
// Desde a versão 4 toda tabela sincronizável carrega os metadados de sync (SyncMeta) e exclusão vira lápide.
// O plano (atual e de meses fechados) é gravado item a item, com `scope`: "current" ou o mês ("2026-11").

const val SCOPE_CURRENT = "current"

/**
 * Metadados de sync de uma linha (decisão 8).
 * @param hlc versão desta linha; @param baseHlc versão de que ela partiu (nulo se nasceu aqui);
 * @param deleted lápide; @param dirty ainda não enviada ao servidor.
 */
data class SyncMeta(
    val hlc: Hlc,
    val baseHlc: Hlc? = null,
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val dirty: Boolean = false,
) {
    companion object {
        /** Marca neutra de conteúdo ainda sem versão (o repositório troca antes de gravar; serve para comparar conteúdo). */
        val NONE = SyncMeta(Hlc.MIN)

        /** Seed: nunca vence uma edição real e não precisa subir. */
        val BASELINE = SyncMeta(Hlc.MIN)
    }
}

/** Linha com metadados de sync; [withSync] troca só os metadados. */
interface SyncedRow<E : SyncedRow<E>> {
    val sync: SyncMeta
    fun withSync(sync: SyncMeta): E
}

@Entity(tableName = "plan_settings", primaryKeys = ["scope"])
data class PlanSettingsEntity(
    val scope: String,
    val plannedIncomeName: String,
    val plannedIncome: Long,
    val offeringBasisPointsOfIncome: Int,
    val savings: Long,
    val leisure: Long,
    val cashReserve: Long,
    /** Desde a versão 2 do banco. Nulo = fim do mês. */
    val closingDay: Int? = null,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<PlanSettingsEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "bank_fixed_cost", primaryKeys = ["scope", "id"])
data class BankFixedCostEntity(
    val scope: String,
    val id: String,
    val name: String,
    val amount: Long,
    val day: Int?,
    val position: Int,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BankFixedCostEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "card_fixed_cost", primaryKeys = ["scope", "id"])
data class CardFixedCostEntity(
    val scope: String,
    val id: String,
    val name: String,
    val amount: Long,
    val position: Int,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<CardFixedCostEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "installment", primaryKeys = ["scope", "id"])
data class InstallmentEntity(
    val scope: String,
    val id: String,
    val name: String,
    val amount: Long,
    val firstMonth: YearMonth,
    val totalCount: Int?,
    val position: Int,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<InstallmentEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "variable_category", primaryKeys = ["scope", "id"])
data class VariableCategoryEntity(
    val scope: String,
    val id: String,
    val name: String,
    val planned: Long,
    val position: Int,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<VariableCategoryEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "income_entry", indices = [Index("date")])
data class IncomeEntryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val date: LocalDate,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<IncomeEntryEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "expense", indices = [Index("date")])
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Long,
    val date: LocalDate,
    val categoryId: String,
    val method: PaymentMethod,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<ExpenseEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "bill_payment", primaryKeys = ["month", "fixedCostId"])
data class BillPaymentEntity(
    val month: YearMonth,
    val fixedCostId: String,
    val amount: Long,
    val date: LocalDate,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BillPaymentEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Conta fixa dispensada no mês (decisão 7). Exclusiva com o pagamento do mesmo (mês, conta). */
@Entity(tableName = "bill_skip", primaryKeys = ["month", "fixedCostId"])
data class BillSkipEntity(
    val month: YearMonth,
    val fixedCostId: String,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<BillSkipEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

@Entity(tableName = "allocation_mark", primaryKeys = ["month", "kind"])
data class AllocationMarkEntity(
    val month: YearMonth,
    val kind: AllocationKind,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<AllocationMarkEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Estado por mês que não é lista: hoje só a marcação "receita do mês completa". */
@Entity(tableName = "month_status")
data class MonthStatusEntity(
    @PrimaryKey val month: YearMonth,
    val incomeComplete: Boolean,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<MonthStatusEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/**
 * Mês fechado. O snapshot do plano são as linhas do plano com scope = mês (desde a versão 4).
 * O horário do fechamento é só local e não sincroniza.
 */
@Entity(tableName = "closed_month")
data class ClosedMonthEntity(
    @PrimaryKey val month: YearMonth,
    val closedAtEpochMillis: Long,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<ClosedMonthEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Local: o mês aberto de cada aparelho não sincroniza. */
@Entity(tableName = "app_state")
data class AppStateEntity(
    @PrimaryKey val id: Int = 1,
    val openMonth: YearMonth,
)

/** Identidade deste aparelho e o último HLC gerado (para o relógio não andar para trás). Local. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String,
    val lastHlc: String,
)

/** Proposta de edição do plano feita por um membro (decisão 8). */
@Entity(tableName = "proposal")
data class ProposalEntity(
    @PrimaryKey val key: String,
    val targetKey: String,
    val proposerDeviceId: String,
    /** Nome do aparelho que propôs, para o dono saber quem foi. */
    val proposerName: String,
    val proposalBaseHlc: Hlc?,
    val proposalDeleted: Boolean,
    val payload: String?,
    val status: ProposalStatus,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<ProposalEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Aviso de conflito resolvido (decisão 8): o que venceu e o que perdeu. */
@Entity(tableName = "conflict_notice")
data class ConflictNoticeEntity(
    @PrimaryKey val key: String,
    val recordKey: String,
    val kind: RecordKind,
    val winnerHlc: Hlc,
    val winnerDeleted: Boolean,
    val winnerPayload: String?,
    val loserHlc: Hlc,
    val loserDeleted: Boolean,
    val loserPayload: String?,
    val resolved: Boolean,
    @Embedded override val sync: SyncMeta,
) : SyncedRow<ConflictNoticeEntity> {
    override fun withSync(sync: SyncMeta) = copy(sync = sync)
}

/** Conta do aparelho no servidor de sync (decisão 8). Local; a linha só existe quando pareado. Token e chave vão selados. */
@Entity(tableName = "sync_account")
data class SyncAccountEntity(
    @PrimaryKey val id: Int = 1,
    val serverUrl: String,
    val budgetId: String,
    /** Id do aparelho NO SERVIDOR (diferente do deviceId do HLC em sync_state). */
    val deviceId: String,
    val deviceName: String,
    val role: DeviceRole,
    val sealedToken: String,
    val sealedKey: String,
    val lastSeq: Long,
    val lastSyncAtMillis: Long?,
    val lastError: String?,
)
