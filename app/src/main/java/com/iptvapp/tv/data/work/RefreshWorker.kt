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

/** Scarica di nuovo la playlist della sorgente attiva (la guida TV si aggiungerà allo Step 4). */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val source = app.settings.current().activeSource ?: return Result.success()
        val res = app.importer.refresh(source) { msg -> setProgressAsync(workDataOf(KEY_MSG to msg)) }
        return if (res.isSuccess) Result.success()
        else if (runAttemptCount < 2) Result.retry()
        else Result.failure(workDataOf(KEY_MSG to (res.exceptionOrNull()?.message ?: "Errore")))
    }

    companion object { const val KEY_MSG = "msg" }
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

    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(network).build()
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
