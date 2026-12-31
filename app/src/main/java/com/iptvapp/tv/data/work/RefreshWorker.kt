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
import com.iptvapp.tv.i18n.tr

/** Scarica di nuovo la playlist della sorgente attiva e poi la sua guida TV. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val source = app.settings.current().activeSource ?: return Result.success()
        val report: (String) -> Unit = { msg -> setProgressAsync(workDataOf(KEY_MSG to msg)) }
        // Copia lasciata sulla share da un'altra TV: va bene se è recente quanto l'intervallo di
        // aggiornamento; chiesto a mano ("Aggiorna ora"), solo se ha al massimo mezz'ora.
        val hours = app.settings.current().refreshHours
        val shareMaxAge = if (inputData.getBoolean(KEY_MANUAL, false)) 30 * 60_000L
            else TimeUnit.HOURS.toMillis((if (hours > 0) hours else 24).toLong())
        if (!inputData.getBoolean(KEY_EPG_ONLY, false)) {
            // Solo per le prove (intent di sviluppo): usa la copia sulla share anche se questa TV è aggiornata.
            val test = inputData.getBoolean(KEY_TEST_SHARE, false)
            val res = app.importer.refresh(source, report, shareMaxAge, ignoreLocal = test)
            if (res.isFailure) {
                return if (runAttemptCount < 2) Result.retry()
                else Result.failure(workDataOf(KEY_MSG to (res.exceptionOrNull()?.message ?: tr("Errore"))))
            }
        }
        runCatching { com.iptvapp.tv.data.source.LegacyIds.repair(app) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        // La guida è un di più: se fallisce, la playlist resta valida (l'errore si vede nelle impostazioni).
        app.epgUrlFor(source)?.let { url ->
            app.epgImporter.refresh(source.id, url, source.userAgent, guideChannels(source.id), report, shareMaxAge, ignoreLocal = inputData.getBoolean(KEY_TEST_SHARE, false))
        }
        // Guida nuova: nuovi passaggi delle serie da registrare.
        runCatching { app.recordings.expandSeries() }
        return Result.success()
    }

    /**
     * Canali per cui tenere la guida: quelli visibili, più quelli con una serie da registrare.
     * I nascosti non pesano sul database; se si fanno ricomparire la guida si riscarica (vedi IptvApp).
     */
    private suspend fun guideChannels(sourceId: String): List<com.iptvapp.tv.data.db.ChannelEntity> {
        val app = applicationContext.app
        val s = app.settings.current()
        val series = app.recordings.state.value.series.mapTo(HashSet()) { it.channelId }
        return app.db.content().allChannels(sourceId).filter { ch ->
            ch.id in series || !(s.isGroupHidden(com.iptvapp.tv.data.db.ContentKind.LIVE, ch.groupName) || s.isChannelHidden(ch.id))
        }
    }

    companion object {
        const val KEY_MSG = "msg"
        const val KEY_EPG_ONLY = "epgOnly"
        const val KEY_MANUAL = "manual"
        const val KEY_TEST_SHARE = "testShare"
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

    /**
     * [queue]: se un aggiornamento è già in corso parte dopo, invece di sostituirlo.
     * [manual]: chiesto dall'utente, che vuole i dati freschi dal fornitore (la copia sulla share
     * si usa solo se ha al massimo mezz'ora).
     */
    fun runNow(context: Context, epgOnly: Boolean = false, queue: Boolean = false, manual: Boolean = false, testShare: Boolean = false) {
        // Richiesta dall'utente (o all'avvio): niente vincoli di rete, che con standby/VPN possono
        // lasciarla in coda all'infinito; se la rete manca davvero, il worker fallisce e riprova.
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(RefreshWorker.KEY_EPG_ONLY to epgOnly, RefreshWorker.KEY_MANUAL to manual, RefreshWorker.KEY_TEST_SHARE to testShare)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, if (queue) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, req)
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
