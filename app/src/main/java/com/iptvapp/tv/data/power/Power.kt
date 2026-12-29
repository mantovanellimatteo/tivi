package com.iptvapp.tv.data.power

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.iptvapp.tv.data.diag.EventLog as Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

/**
 * Permesso "amministratore del dispositivo" limitato al blocco dello schermo: serve solo a
 * mettere in standby la TV allo scadere del timer (con HDMI-CEC si spegne anche il televisore).
 */
class AdminReceiver : DeviceAdminReceiver()

object PowerControl {
    private const val TAG = "TiViPower"

    fun component(context: Context) = ComponentName(context, AdminReceiver::class.java)
    private fun dpm(context: Context) = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager

    fun canSleep(context: Context): Boolean = dpm(context).isAdminActive(component(context))

    /** Schermata di sistema che chiede di consentire il permesso (null se il dispositivo non la offre). */
    fun requestIntent(context: Context): Intent? =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
            .putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                tr("TiVì usa solo il blocco dello schermo, per mettere in standby la TV allo scadere del timer di spegnimento."),
            )
            .takeIf { it.resolveActivity(context.packageManager) != null }

    fun revoke(context: Context) = runCatching { dpm(context).removeActiveAdmin(component(context)) }

    /** Standby (true se riuscito). */
    fun sleepNow(context: Context): Boolean = runCatching {
        if (!canSleep(context)) return false
        dpm(context).lockNow()
        Log.i(TAG, "Standby dal timer di spegnimento")
        true
    }.getOrElse { Log.w(TAG, "Standby non riuscito", it); false }
}

/** Timer di spegnimento (solo su questa TV, non si sincronizza). */
class SleepTimer(private val context: Context, private val scope: CoroutineScope) {
    /** Scadenza in ora di sistema (System.currentTimeMillis), null = spento. */
    private val _deadline = MutableStateFlow<Long?>(null)
    val deadline: StateFlow<Long?> = _deadline

    /** Scaduto senza permesso di standby: l'interfaccia chiude l'app (il video si ferma). */
    val closeApp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private var job: Job? = null

    fun start(minutes: Int) {
        Log.i("TiViPower", "Timer di spegnimento: $minutes min")
        job?.cancel()
        val end = System.currentTimeMillis() + minutes * 60_000L
        _deadline.value = end
        // Si conta sul tempo di sistema dall'avvio: non risente di cambi d'ora.
        val endElapsed = SystemClock.elapsedRealtime() + minutes * 60_000L
        job = scope.launch {
            while (SystemClock.elapsedRealtime() < endElapsed) delay((endElapsed - SystemClock.elapsedRealtime()).coerceIn(200, 30_000))
            _deadline.value = null
            if (!PowerControl.sleepNow(context)) closeApp.tryEmit(Unit)
        }
    }

    fun extend(minutes: Int) {
        val left = ((_deadline.value ?: return) - System.currentTimeMillis()).coerceAtLeast(0)
        start(((left + 59_999) / 60_000).toInt() + minutes)
    }

    fun cancel() {
        Log.i("TiViPower", "Timer di spegnimento annullato")
        job?.cancel()
        job = null
        _deadline.value = null
    }
}

/** Ultimo uso del telecomando (o del tocco) e stato del salvaschermo. */
class IdleTracker {
    private val _lastInput = MutableStateFlow(SystemClock.elapsedRealtime())
    /** In SystemClock.elapsedRealtime; aggiornato al massimo una volta al secondo. */
    val lastInput: StateFlow<Long> = _lastInput
    val screensaver = MutableStateFlow(false)
    /** Il salvaschermo copre tutto: l'interfaccia sotto può smettere di disegnarsi. */
    val covering = androidx.compose.runtime.mutableStateOf(false)

    /** Rientro in primo piano: si riparte da zero, salvaschermo chiuso. */
    fun reset() {
        _lastInput.value = SystemClock.elapsedRealtime()
        screensaver.value = false
        covering.value = false
    }

    fun touch() {
        val now = SystemClock.elapsedRealtime()
        if (now - _lastInput.value >= 1_000) _lastInput.value = now
    }
}
