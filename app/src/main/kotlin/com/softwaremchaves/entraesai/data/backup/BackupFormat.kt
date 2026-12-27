package com.softwaremchaves.entraesai.data.backup

import com.softwaremchaves.entraesai.domain.AllocationKind
import com.softwaremchaves.entraesai.domain.AllocationMark
import com.softwaremchaves.entraesai.domain.BankFixedCost
import com.softwaremchaves.entraesai.domain.BillPayment
import com.softwaremchaves.entraesai.domain.BillSkip
import com.softwaremchaves.entraesai.domain.CardFixedCost
import com.softwaremchaves.entraesai.domain.Expense
import com.softwaremchaves.entraesai.domain.IncomeEntry
import com.softwaremchaves.entraesai.domain.Installment
import com.softwaremchaves.entraesai.domain.PaymentMethod
import com.softwaremchaves.entraesai.domain.Plan
import com.softwaremchaves.entraesai.domain.VariableCategory
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Formato do arquivo de backup (e do snapshot de mês fechado). Contrato estável: mudar um campo
 * exige subir BACKUP_SCHEMA_VERSION e saber ler as versões anteriores. Dinheiro em centavos,
 * datas ISO ("2026-10-31"), meses "2026-10". @Serializable faz o plugin gerar o (de)serializador.
 */

// v2: plan.closingDay (dia de fechamento). v3: billSkips (contas dispensadas). v4: business (PJ).
// v5: business.skips (custos da PJ dispensados). v6: plannedRateSetAt no plano da PJ. Arquivos v1 a v5 continuam sendo aceitos.
const val BACKUP_SCHEMA_VERSION = 6

val backupJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true // backup de versão compatível com campos extras não quebra a importação
    encodeDefaults = true
}

@Serializable
data class BackupFile(
    val schemaVersion: Int,
    val app: String = "entraesai",
    val exportedAt: String,
    val openMonth: String,
    val plan: PlanDto,
    val incomeEntries: List<IncomeEntryDto> = emptyList(),
    val expenses: List<ExpenseDto> = emptyList(),
    val billPayments: List<BillPaymentDto> = emptyList(),
    val billSkips: List<BillSkipDto> = emptyList(),
    val allocationMarks: List<AllocationMarkDto> = emptyList(),
    val monthStatuses: List<MonthStatusDto> = emptyList(),
    val closedMonths: List<ClosedMonthDto> = emptyList(),
    /** Nulo se a PJ nunca foi ligada (e em arquivos até a v3). */
    val business: BusinessBackupDto? = null,
)

@Serializable
data class PlanDto(
    val plannedIncomeName: String,
    val plannedIncome: Long,
    val offeringBasisPointsOfIncome: Int,
    val savings: Long,
    val leisure: Long,
    val cashReserve: Long,
    val closingDay: Int? = null,
    val bankFixedCosts: List<BankFixedCostDto>,
    val cardFixedCosts: List<CardFixedCostDto>,
    val installments: List<InstallmentDto>,
    val variableCategories: List<VariableCategoryDto>,
)

@Serializable data class BankFixedCostDto(val id: String, val name: String, val amount: Long, val day: Int? = null)
@Serializable data class CardFixedCostDto(val id: String, val name: String, val amount: Long)
@Serializable data class InstallmentDto(val id: String, val name: String, val amount: Long, val firstMonth: String, val totalCount: Int? = null)
@Serializable data class VariableCategoryDto(val id: String, val name: String, val planned: Long)
@Serializable data class IncomeEntryDto(val id: String, val name: String, val amount: Long, val date: String)
@Serializable data class ExpenseDto(
    val id: String,
    val name: String,
    val amount: Long,
    val date: String,
    val categoryId: String,
    val method: String,
)
@Serializable data class BillPaymentDto(val month: String, val fixedCostId: String, val amount: Long, val date: String)
@Serializable data class BillSkipDto(val month: String, val fixedCostId: String)
@Serializable data class AllocationMarkDto(val month: String, val kind: String)
@Serializable data class MonthStatusDto(val month: String, val incomeComplete: Boolean)
@Serializable data class ClosedMonthDto(val month: String, val plan: PlanDto, val closedAt: String)

// ---- Domínio ↔ DTO ----

fun Plan.toDto() = PlanDto(
    plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve, closingDay,
    bankFixedCosts.map { BankFixedCostDto(it.id, it.name, it.amount, it.day) },
    cardFixedCosts.map { CardFixedCostDto(it.id, it.name, it.amount) },
    installments.map { InstallmentDto(it.id, it.name, it.amount, it.firstMonth.toString(), it.totalCount) },
    variableCategories.map { VariableCategoryDto(it.id, it.name, it.planned) },
)

fun PlanDto.toDomain() = Plan(
    plannedIncomeName, plannedIncome, offeringBasisPointsOfIncome, savings, leisure, cashReserve, closingDay,
    bankFixedCosts.map { BankFixedCost(it.id, it.name, it.amount, it.day) },
    cardFixedCosts.map { CardFixedCost(it.id, it.name, it.amount) },
    installments.map { Installment(it.id, it.name, it.amount, YearMonth.parse(it.firstMonth), it.totalCount) },
    variableCategories.map { VariableCategory(it.id, it.name, it.planned) },
)

fun IncomeEntry.toDto() = IncomeEntryDto(id, name, amount, date.toString())
fun IncomeEntryDto.toDomain() = IncomeEntry(id, name, amount, LocalDate.parse(date))
fun Expense.toDto() = ExpenseDto(id, name, amount, date.toString(), categoryId, method.name)
fun ExpenseDto.toDomain() = Expense(id, name, amount, LocalDate.parse(date), categoryId, PaymentMethod.valueOf(method))
fun BillPayment.toDto() = BillPaymentDto(month.toString(), fixedCostId, amount, date.toString())
fun BillPaymentDto.toDomain() = BillPayment(YearMonth.parse(month), fixedCostId, amount, LocalDate.parse(date))
fun BillSkip.toDto() = BillSkipDto(month.toString(), fixedCostId)
fun BillSkipDto.toDomain() = BillSkip(YearMonth.parse(month), fixedCostId)
fun AllocationMark.toDto() = AllocationMarkDto(month.toString(), kind.name)
fun AllocationMarkDto.toDomain() = AllocationMark(YearMonth.parse(month), AllocationKind.valueOf(kind))

fun encodePlan(plan: Plan): String = backupJson.encodeToString(PlanDto.serializer(), plan.toDto())
fun decodePlan(json: String): Plan = backupJson.decodeFromString(PlanDto.serializer(), json).toDomain()

class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Lê e valida o arquivo. Mensagens em pt-BR porque vão direto para a tela. */
fun decodeBackup(text: String): BackupFile {
    val file = try {
        backupJson.decodeFromString(BackupFile.serializer(), text)
    } catch (e: IllegalArgumentException) { // inclui SerializationException
        throw BackupFormatException("Arquivo não é um backup válido do Entra&Sai.", e)
    }
    if (file.schemaVersion > BACKUP_SCHEMA_VERSION) {
        throw BackupFormatException("Backup de uma versão mais nova do app (formato ${file.schemaVersion}). Atualize o app.")
    }
    if (file.schemaVersion < 1) throw BackupFormatException("Versão de backup desconhecida: ${file.schemaVersion}.")
    try {
        // Valida datas, meses e enums agora, para não importar pela metade.
        file.plan.toDomain()
        file.incomeEntries.forEach { it.toDomain() }
        file.expenses.forEach { it.toDomain() }
        file.billPayments.forEach { it.toDomain() }
        file.billSkips.forEach { it.toDomain() }
        file.allocationMarks.forEach { it.toDomain() }
        file.monthStatuses.forEach { YearMonth.parse(it.month) }
        file.closedMonths.forEach { YearMonth.parse(it.month); it.plan.toDomain(); java.time.Instant.parse(it.closedAt) }
        YearMonth.parse(file.openMonth)
        file.business?.validate()
    } catch (e: RuntimeException) {
        throw BackupFormatException("Backup com dado inválido: ${e.message}", e)
    }
    return file
}

fun encodeBackup(file: BackupFile): String = backupJson.encodeToString(BackupFile.serializer(), file)
