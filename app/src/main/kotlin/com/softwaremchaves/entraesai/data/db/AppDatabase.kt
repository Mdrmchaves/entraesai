package com.softwaremchaves.entraesai.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        PlanSettingsEntity::class,
        BankFixedCostEntity::class,
        CardFixedCostEntity::class,
        InstallmentEntity::class,
        VariableCategoryEntity::class,
        IncomeEntryEntity::class,
        ExpenseEntity::class,
        BillPaymentEntity::class,
        BillSkipEntity::class,
        AllocationMarkEntity::class,
        MonthStatusEntity::class,
        ClosedMonthEntity::class,
        AppStateEntity::class,
        SyncStateEntity::class,
        ProposalEntity::class,
        ConflictNoticeEntity::class,
        SyncAccountEntity::class,
        BusinessStateEntity::class,
        BusinessPlanSettingsEntity::class,
        BusinessCostEntity::class,
        BusinessIncomeEntryEntity::class,
        BusinessWithdrawalEntity::class,
        BusinessPaymentEntity::class,
        BusinessSkipEntity::class,
        BusinessMonthStatusEntity::class,
        BusinessClosedMonthEntity::class,
    ],
    version = 8,
    exportSchema = true,
    // v2: plan_settings.closingDay. v3: tabela bill_skip. O Room gera as migrações comparando os esquemas em app/schemas.
    // v4 (sync): metadados de sync, lápides, plano com escopo, conta do aparelho e tabelas novas; migração manual em Migrations.kt.
    // v5: tabelas business_* (PJ). v6: business_skip (custo da PJ dispensado no mês).
    // v7: a PJ entra no sync (metadados, plano com escopo, business_state); migração manual em Migrations.kt.
    // v8: business_plan_settings.plannedRateSetAt (quando a cotação da PJ foi digitada).
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 7, to = 8),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun budgetDao(): BudgetDao
    abstract fun businessDao(): BusinessDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "entraesai.db")
                .addMigrations(MIGRATION_3_4, MIGRATION_6_7)
                .build()

        /** Banco em memória, para testes. */
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }
}
