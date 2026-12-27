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
        BusinessSettingsEntity::class,
        BusinessCostEntity::class,
        BusinessIncomeEntryEntity::class,
        BusinessWithdrawalEntity::class,
        BusinessPaymentEntity::class,
        BusinessMonthStatusEntity::class,
        BusinessClosedMonthEntity::class,
    ],
    version = 4,
    exportSchema = true,
    // v2: plan_settings.closingDay. v3: tabela bill_skip. v4: tabelas business_* (PJ).
    // O Room gera as migrações comparando os esquemas em app/schemas.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun budgetDao(): BudgetDao
    abstract fun businessDao(): BusinessDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "entraesai.db").build()

        /** Banco em memória, para testes. */
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }
}
