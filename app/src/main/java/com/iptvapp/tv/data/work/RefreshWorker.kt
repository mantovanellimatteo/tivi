package com.iptvapp.tv.data.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.iptvapp.tv.app
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/** Scarica di nuovo la playlist della sorgente attiva e poi la sua guida TV. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val source = app.settings.current().activeSource ?: return Result.success()
        val report: (String) -> Unit = { msg -> setProgressAsync(workDataOf(KEY_MSG to msg)) }
        if (!inputData.getBoolean(KEY_EPG_ONLY, false)) {
            val res = app.importer.refresh(source, report)
            if (res.isFailure) {
                return if (runAttemptCount < 2) Result.retry()
                else Result.failure(workDataOf(KEY_MSG to (res.exceptionOrNull()?.message ?: "Errore")))
            }
        }
        // La guida è un di più: se fallisce, la playlist resta valida (l'errore si vede nelle impostazioni).
        app.epgUrlFor(source)?.let { url ->
            app.epgImporter.refresh(source.id, url, source.userAgent, app.db.content().allChannels(source.id), report)
        }
        // Guida nuova: nuovi passaggi delle serie da registrare.
        runCatching { app.recordings.expandSeries() }
        return Result.success()
    }

    companion object {
        const val KEY_MSG = "msg"
        const val KEY_EPG_ONLY = "epgOnly"
    }
}

data class RefreshStatus(val running: Boolean, val message: String?)

object Refresh {
    private const val PERIODIC = "refresh-periodic"
    private const val NOW = "refresh-now"
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(context: Context, hours: Int) {
        val wm = WorkManager.getInstance(context)
        if (hours <= 0) { wm.cancelUniqueWork(PERIODIC); return }
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(network)
            .setInitialDelay(hours.toLong(), TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(context: Context, epgOnly: Boolean = false) {
        // Richiesta dall'utente (o all'avvio): niente vincoli di rete, che con standby/VPN possono
        // lasciarla in coda all'infinito; se la rete manca davvero, il worker fallisce e riprova.
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(RefreshWorker.KEY_EPG_ONLY to epgOnly)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req)
    }

    /** Stato dell'aggiornamento manuale/all'avvio, per mostrarlo nell'interfaccia. */
    fun observe(context: Context): Flow<RefreshStatus> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW).map { list ->
            val w = list.firstOrNull()
            when (w?.state) {
                WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> RefreshStatus(true, w.progress.getString(RefreshWorker.KEY_MSG))
                WorkInfo.State.FAILED -> RefreshStatus(false, w.outputData.getString(RefreshWorker.KEY_MSG))
                else -> RefreshStatus(false, null)
            }
        }
}
