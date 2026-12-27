package com.softwaremchaves.entraesai

import android.app.Application
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.db.AppDatabase

// A Application vive enquanto o processo vive: lugar natural para a instância única do banco
// e do repositório (injeção de dependência manual, sem biblioteca).
class EntraESaiApplication : Application() {
    private val database by lazy { AppDatabase.build(this) }
    val repository: BudgetRepository by lazy { BudgetRepository(database) }
    val businessRepository: BusinessRepository by lazy { BusinessRepository(database) }
}
