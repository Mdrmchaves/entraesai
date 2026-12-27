package com.softwaremchaves.entraesai

import android.app.Application
import com.softwaremchaves.entraesai.data.BudgetRepository
import com.softwaremchaves.entraesai.data.BusinessRepository
import com.softwaremchaves.entraesai.data.db.AppDatabase
import com.softwaremchaves.entraesai.data.sync.HttpSyncApi
import com.softwaremchaves.entraesai.data.sync.SyncEngine
import com.softwaremchaves.entraesai.data.sync.SyncScheduler
import com.softwaremchaves.entraesai.data.sync.SyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// A Application vive enquanto o processo vive: lugar natural para a instância única do banco
// e do repositório (injeção de dependência manual, sem biblioteca).
class EntraESaiApplication : Application() {
    private val database: AppDatabase by lazy { AppDatabase.build(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val syncScheduler: SyncScheduler by lazy { SyncScheduler(this) { syncEngine.status.value.paired } }
    val repository: BudgetRepository by lazy { BudgetRepository(database, onLocalChange = syncScheduler::onLocalChange) }
    /** A PJ fica só neste aparelho: não passa pelo sync (decisão 10). */
    val businessRepository: BusinessRepository by lazy { BusinessRepository(database) }
    val syncEngine: SyncEngine by lazy { SyncEngine(HttpSyncApi(), SyncStore(database), BuildConfig.SYNC_SERVER_URL) }

    override fun onCreate() {
        super.onCreate()
        // Sem pareamento isto só lê uma linha (inexistente) do banco; nada vai para a rede nem para a fila.
        appScope.launch {
            syncEngine.refreshStatus()
            syncScheduler.ensurePeriodic()
            syncScheduler.syncNow()
        }
    }
}
