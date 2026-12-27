package com.softwaremchaves.entraesai.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Um aparelho na v4 ignora os registros da PJ que chegam do servidor, mas anda com o lastSeq. Ao atualizar, ele baixa
 * tudo de novo para não perder esses registros; aplicar outra vez o que já tem não muda nada.
 */
class ResyncForBusiness : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL("UPDATE sync_account SET lastSeq = 0")
}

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
        BusinessMonthStatusEntity::class,
        BusinessClosedMonthEntity::class,
    ],
    version = 5,
    exportSchema = true,
    // v2: plan_settings.closingDay. v3: tabela bill_skip. O Room gera as migrações comparando os esquemas em app/schemas.
    // v4 (sync): metadados de sync, lápides, plano com escopo, conta do aparelho e tabelas novas; migração manual em Migrations.kt.
    // v5: tabelas business_* (PJ), com sync desde o começo.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 4, to = 5, spec = ResyncForBusiness::class)],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun budgetDao(): BudgetDao
    abstract fun businessDao(): BusinessDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "entraesai.db")
                .addMigrations(MIGRATION_3_4)
                .build()

        /** Banco em memória, para testes. */
        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }
}
