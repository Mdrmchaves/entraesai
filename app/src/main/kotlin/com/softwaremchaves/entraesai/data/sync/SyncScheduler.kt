package com.softwaremchaves.entraesai.data.sync

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.softwaremchaves.entraesai.EntraESaiApplication
import java.util.concurrent.TimeUnit

/**
 * Agenda o sync (WorkManager). Só agenda se este aparelho está pareado ([isPaired]); sem pareamento
 * nada é enfileirado e o app não toca na rede.
 */
class SyncScheduler(private val context: Context, private val isPaired: () -> Boolean) {
    private val work get() = WorkManager.getInstance(context)
    private val needsNetwork = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** A cada 15 min (mínimo do WorkManager), com rede. */
    fun ensurePeriodic() {
        if (!isPaired()) return
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(needsNetwork)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Agora (ao abrir o app). Expedited quando possível; antes do Android 12 o expedited exigiria notificação, então fica normal. */
    fun syncNow() {
        if (!isPaired()) return
        val builder = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(needsNetwork)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, builder.build())
    }

    /** Depois de uma edição local: espera 5 s (cada nova edição reinicia a contagem) e sincroniza. */
    fun onLocalChange() {
        if (!isPaired()) return
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(needsNetwork).setInitialDelay(DEBOUNCE_SECONDS, TimeUnit.SECONDS).build()
        work.enqueueUniqueWork(DEBOUNCED, ExistingWorkPolicy.REPLACE, request)
    }

    /** Ao desparear: cancela tudo o que estava na fila. */
    fun cancelAll() {
        work.cancelUniqueWork(PERIODIC)
        work.cancelUniqueWork(NOW)
        work.cancelUniqueWork(DEBOUNCED)
    }

    private companion object {
        const val PERIODIC = "sync-periodic"
        const val NOW = "sync-now"
        const val DEBOUNCED = "sync-debounced"
        const val DEBOUNCE_SECONDS = 5L
    }
}

/** O motor registra o resultado (e os erros) em SyncStatus/lastError; o worker nunca falha por causa da rede. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val engine = (applicationContext as EntraESaiApplication).syncEngine
        engine.refreshStatus()
        engine.sync()
        return Result.success()
    }
}
