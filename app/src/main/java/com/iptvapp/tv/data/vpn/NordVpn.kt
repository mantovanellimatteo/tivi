package com.iptvapp.tv.data.vpn

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.IptvApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import java.io.IOException
import com.iptvapp.tv.i18n.tr

enum class VpnStatus {
    /** Opzione spenta. */ OFF,
    /** La VPN non c'è ancora: le richieste aspettano. */ WAITING,
    /** Il traffico di TiVì passa da una VPN. */ ON,
    /** Non è arrivata in tempo: le richieste falliscono. */ FAILED,
    /** L'utente ha scelto di continuare senza, fino alla prossima apertura. */ BYPASS,
}

/** Regole senza Android, per i test. Tempi in ms, orologio qualsiasi purché monotono. */
object VpnRules {
    const val WAIT_MS = 45_000L
    /** Assenza più breve di così: è la stessa apertura (per esempio il passaggio dall'app di NordVPN). */
    const val SAME_OPENING_MS = 5 * 60_000L

    fun status(enabled: Boolean, vpn: Boolean, bypass: Boolean, waitingSince: Long, now: Long): VpnStatus = when {
        !enabled -> VpnStatus.OFF
        vpn -> VpnStatus.ON
        bypass -> VpnStatus.BYPASS
        now - waitingSince >= WAIT_MS -> VpnStatus.FAILED
        else -> VpnStatus.WAITING
    }

    /** La VPN è caduta poco dopo che l'utente ha chiesto di scollegarla: non si insiste. */
    fun isWanted(disconnectAt: Long?, now: Long) = disconnectAt != null && now - disconnectAt < 2 * WAIT_MS

    fun isNewOpening(stoppedAt: Long?, now: Long) = stoppedAt == null || now - stoppedAt >= SAME_OPENING_MS
}

/**
 * Avvia la VPN dell'app NordVPN installata sulla TV e aspetta che sia attiva. Non gestisce account né tunnel:
 * apre il link interno `nordvpn://connect` (non documentato da Nord) e guarda se la rete di TiVì passa da una VPN.
 */
class NordVpn(private val app: IptvApp) {
    enum class Launch { /** Link di collegamento. */ CONNECT, /** Solo l'app: il collegamento lo preme l'utente. */ APP, MISSING }

    // Vale per questa TV: non si sincronizza con le altre, che possono non avere NordVPN.
    private val prefs = app.getSharedPreferences("nordvpn", Context.MODE_PRIVATE)
    private val cm = app.getSystemService(ConnectivityManager::class.java)

    private var enabled = prefs.getBoolean("enabled", false)
    private var bypass = false
    private var vpn = runCatching { isVpn(cm.getNetworkCapabilities(cm.activeNetwork)) }.getOrDefault(false)
    private var waitingSince = SystemClock.elapsedRealtime()
    private var stoppedAt: Long? = null
    private var timer: Job? = null
    /** NordVPN aperta da qui: appena la VPN è attiva si torna su TiVì. */
    private var launchedAt: Long? = null

    private val _status = MutableStateFlow(VpnStatus.OFF)
    val status: StateFlow<VpnStatus> = _status
    private val _connected = MutableStateFlow(vpn)
    /** Il traffico di TiVì passa da una VPN, anche con l'avvio automatico spento. */
    val connected: StateFlow<Boolean> = _connected
    /** L'utente ha chiesto di scollegare da TiVì: se la VPN cade ora, l'ha voluto lui. */
    private var disconnectAt: Long? = null

    init {
        update()
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) = onVpn(isVpn(c))
                override fun onLost(network: Network) = onVpn(false)
            })
        }.onFailure { Log.w(TAG, "Stato della rete non disponibile: ${it.javaClass.simpleName}") }
    }

    private fun isVpn(c: NetworkCapabilities?) = c?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    private fun onVpn(on: Boolean) {
        synchronized(this) {
            if (on == vpn) return
            vpn = on
            val now = SystemClock.elapsedRealtime()
            if (!on) {
                waitingSince = now // caduta: NordVPN di solito si ricollega da sola
                bypass = VpnRules.isWanted(disconnectAt, now)
            }
            disconnectAt = null
            Log.i(TAG, if (on) "VPN attiva" else "VPN non attiva")
            update()
            _connected.value = on
        }
        // Le connessioni libere aperte prima passavano dall'altra rete.
        if (_status.value != VpnStatus.OFF) app.http.connectionPool.evictAll()
    }

    @Synchronized private fun update() {
        timer?.cancel()
        val now = SystemClock.elapsedRealtime()
        _status.value = VpnRules.status(enabled, vpn, bypass, waitingSince, now)
        if (_status.value == VpnStatus.WAITING) {
            val left = waitingSince + VpnRules.WAIT_MS - now
            timer = app.appScope.launch { delay(left + 50); update() }
        }
    }

    @Synchronized fun setEnabled(on: Boolean) {
        enabled = on
        bypass = false
        waitingSince = SystemClock.elapsedRealtime()
        launchedAt = null
        prefs.edit().putBoolean("enabled", on).apply()
        update()
    }

    /** TiVì torna in primo piano. true = è una nuova apertura e la VPN va avviata. */
    @Synchronized fun onOpen(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val fresh = VpnRules.isNewOpening(stoppedAt, now)
        stoppedAt = now // vale come "già aperta" finché onClose non lo aggiorna
        if (!enabled || !fresh) return false
        bypass = false
        waitingSince = now
        update()
        return _status.value == VpnStatus.WAITING
    }

    @Synchronized fun onClose() { stoppedAt = SystemClock.elapsedRealtime() }

    @Synchronized fun continueWithout() { bypass = true; launchedAt = null; update() }

    /** true una volta sola, se la VPN è arrivata poco dopo aver aperto NordVPN da TiVì. */
    @Synchronized fun takeReturn(): Boolean {
        val at = launchedAt ?: return false
        launchedAt = null
        return SystemClock.elapsedRealtime() - at < 2 * VpnRules.WAIT_MS
    }

    /** Apre NordVPN chiedendole di collegarsi; il conto alla rovescia riparte. */
    fun launch(from: Activity): Launch {
        val how = when {
            linkIntent("connect")?.let { start(from, it) } == true -> Launch.CONNECT
            appIntent()?.let { start(from, it) } == true -> Launch.APP
            else -> Launch.MISSING
        }
        Log.i(TAG, "Avvio di NordVPN: $how")
        synchronized(this) {
            launchedAt = if (how == Launch.MISSING) null else SystemClock.elapsedRealtime()
            // Se NordVPN non c'è, aspettare non serve: si avvisa subito.
            waitingSince = SystemClock.elapsedRealtime() - if (how == Launch.MISSING) VpnRules.WAIT_MS else 0
            bypass = false
            disconnectAt = null
            update()
        }
        return how
    }

    /**
     * Scollega la VPN. Nord riserva il link di disconnessione alle proprie app: se questa versione non lo
     * concede si apre NordVPN, e lì si preme «Disconnetti». true = NordVPN aperta.
     */
    fun disconnect(from: Activity): Boolean {
        synchronized(this) { launchedAt = SystemClock.elapsedRealtime(); disconnectAt = launchedAt }
        val link = linkIntent("disconnect")
        val ok = (link != null && start(from, link)) || openApp(from)
        Log.i(TAG, "Disconnessione: ${if (!ok) "NordVPN non trovata" else if (link != null) "link" else "app"}")
        return ok
    }

    fun openApp(from: Activity): Boolean = appIntent()?.let { start(from, it) } == true

    fun installed(): Boolean = appIntent() != null || linkIntent("connect") != null

    /** NordVPN è rimasta aperta sotto TiVì: uscendo si va alla Home della TV, altrimenti ricomparirebbe lei. */
    @Volatile var behind = false

    private fun start(from: Activity, i: Intent) =
        runCatching { from.startActivity(NordLaunchActivity.intent(from, i)); behind = true }.onFailure { Log.w(TAG, "NordVPN non aperta: ${it.javaClass.simpleName}") }.isSuccess

    /** Link interno di Nord aperto anche alle altre app. Solo verso le app di Nord: chiunque potrebbe dichiararlo. */
    private fun linkIntent(host: String): Intent? {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("nordvpn://$host"))
        val a = app.packageManager.queryIntentActivities(i, 0).map { it.activityInfo }
            .firstOrNull { it.exported && it.permission == null && it.packageName in PACKAGES } ?: return null
        return i.setComponent(ComponentName(a.packageName, a.name))
    }

    private fun appIntent(): Intent? = PACKAGES.firstNotNullOfOrNull {
        app.packageManager.getLeanbackLaunchIntentForPackage(it) ?: app.packageManager.getLaunchIntentForPackage(it)
    }

    /**
     * Nel client HTTP dell'app: con l'opzione accesa ogni richiesta (flussi compresi) aspetta la VPN,
     * e se non arriva fallisce invece di uscire senza.
     */
    val gate = Interceptor { chain ->
        while (true) {
            when (_status.value) {
                VpnStatus.OFF, VpnStatus.ON, VpnStatus.BYPASS -> break
                VpnStatus.FAILED -> throw IOException(tr("NordVPN non è attiva"))
                VpnStatus.WAITING -> {
                    if (chain.call().isCanceled()) throw IOException("Canceled")
                    Thread.sleep(150)
                }
            }
        }
        chain.proceed(chain.request())
    }

    companion object {
        internal const val TAG = "TiViNord"
        private val PACKAGES = listOf("com.nordvpn.android", "com.nordvpn.android.tv")
    }
}
