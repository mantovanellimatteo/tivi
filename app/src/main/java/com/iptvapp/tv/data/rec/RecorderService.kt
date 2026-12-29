package com.iptvapp.tv.data.rec

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.R
import com.iptvapp.tv.app
import com.iptvapp.tv.data.sync.SmbStore
import com.iptvapp.tv.player.Catchup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.iptvapp.tv.i18n.tr

/**
 * Servizio in primo piano che registra: resta attivo anche con la TV in standby (sveglia esatta,
 * wakelock e Wi-Fi tenuto acceso). Ogni registrazione scrive il flusso così com'è (.ts) sulla share.
 */
class RecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = ConcurrentHashMap<String, RecJob>()
    private val checkLock = Mutex()
    private var waking: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var asking = false
    private var waitingLoop = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        intent?.getStringExtra(EXTRA_STOP)?.let { id -> jobs[id]?.stop() }
        scope.launch { checkLock.withLock { check() } }
        return START_STICKY
    }

    override fun onDestroy() {
        jobs.values.forEach { it.stop() }
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    private suspend fun check() {
        val app = app
        val rec = app.recordings
        val s = app.settings.current()
        val now = System.currentTimeMillis()
        var waiting = false
        for (r in rec.state.value.items) {
            if (jobs.containsKey(r.id)) continue
            when (r.status) {
                // In corso ma senza lavoro: il processo è stato chiuso. Si riprende accodando, se c'è ancora tempo.
                RecStatus.RECORDING ->
                    if (r.type != RecType.CATCHUP && Recordings.endAt(r, s, now) > now) start(r)
                    else if (r.bytes > 0) finishLocal(r.id)
                    else rec.edit(r.id) { it.copy(status = RecStatus.FAILED, message = tr("Interrotta: TiVì è stata chiusa")) }
                RecStatus.PENDING -> {
                    if (Recordings.startAt(r, s) > now) continue
                    if (r.type != RecType.CATCHUP && Recordings.endAt(r, s, now) <= now) {
                        rec.edit(r.id) { it.copy(status = RecStatus.FAILED, message = tr("Non registrata: la TV era spenta o senza rete all'orario previsto")) }
                        continue
                    }
                    val players = rec.playersActive.value
                    val used = jobs.size + if (players > 0) 1 else 0
                    when {
                        used < s.recConnections -> start(r)
                        players > 0 && jobs.size < s.recConnections -> ask(r)
                        else -> {
                            waiting = true
                            if (r.message == null) rec.edit(r.id) { it.copy(message = tr("In attesa di una connessione libera")) }
                        }
                    }
                }
            }
        }
        if (waiting) waitLoop()
        if (jobs.isEmpty() && !asking && !waiting) {
            Log.i(Recordings.TAG, "Niente da registrare: servizio fermo")
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        RecAlarm.arm(app)
    }

    /** Qualcosa aspetta una connessione: si ricontrolla ogni 20 s. */
    private fun waitLoop() {
        if (waitingLoop) return
        waitingLoop = true
        scope.launch {
            delay(20_000)
            waitingLoop = false
            checkLock.withLock { check() }
        }
    }

    /** Si sta guardando la TV e la connessione serve alla registrazione: chiede (30 s, poi registra). */
    private fun ask(r: Recording) {
        if (asking) return
        asking = true
        val rec = app.recordings
        scope.launch {
            val answer = CompletableDeferred<Boolean>()
            rec.prompt.value = StartPrompt(r, System.currentTimeMillis() + 30_000, answer)
            val record = withTimeoutOrNull(31_000) { answer.await() } ?: true
            rec.prompt.value = null
            if (record) {
                // Si aspetta che il player si chiuda e liberi la connessione.
                withTimeoutOrNull(10_000) { rec.playersActive.first { it == 0 } }
                Log.i(Recordings.TAG, "Visione interrotta per registrare ${r.title}")
                checkLock.withLock { start(r) }
            } else {
                rec.edit(r.id) { it.copy(status = RecStatus.FAILED, message = tr("Saltata: stavi guardando la TV")) }
            }
            asking = false
            checkLock.withLock { check() }
        }
    }

    private suspend fun start(r: Recording) {
        val app = app
        val s = app.settings.current()
        val file = r.file ?: Recordings.fileName(r)
        val startedAt = System.currentTimeMillis()
        app.recordings.edit(r.id) { it.copy(status = RecStatus.RECORDING, file = file, message = null) }
        val job = RecJob(app, r.copy(file = file), Recordings.endAt(r, s, startedAt), s.recBefore, s.recAfter)
        jobs[r.id] = job
        holdLocks()
        Log.i(Recordings.TAG, "Inizio: ${r.title} → $file")
        scope.launch(Dispatchers.IO) {
            val result = runCatching { job.run() }.getOrElse { RecJob.Result(job.bytes, it.message ?: it.javaClass.simpleName) }
            jobs.remove(r.id)
            Log.i(Recordings.TAG, "Fine: ${r.title}, ${result.bytes / 1_048_576} MB${result.error?.let { " ($it)" } ?: ""}")
            if (result.bytes > 0) finishLocal(r.id)
            else app.recordings.edit(r.id) { it.copy(status = RecStatus.FAILED, message = result.error ?: tr("Nessun dato ricevuto")) }
            app.recordings.libraryVersion.value++
            checkLock.withLock { check() }
        }
    }

    /** Finita sulla share: la si vede da lì (anche dalle altre TV), qui non serve più. */
    private suspend fun finishLocal(id: String) {
        app.recordings.update { st -> st.copy(items = st.items.filterNot { it.id == id }) }
        app.recordings.expandSeries()
    }

    private fun holdLocks() {
        if (waking == null) waking = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TiVi:rec").apply {
            setReferenceCounted(false); acquire(12 * 3600_000L)
        }
        @Suppress("DEPRECATION")
        if (wifi == null) wifi = applicationContext.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "TiVi:rec")?.apply {
            setReferenceCounted(false); acquire()
        }
    }

    private fun releaseLocks() {
        runCatching { waking?.release() }; waking = null
        runCatching { wifi?.release() }; wifi = null
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Registrazioni"), NotificationManager.IMPORTANCE_LOW))
        val n = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(tr("TiVì sta registrando"))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, n)
    }

    companion object {
        private const val CHANNEL = "rec"
        private const val EXTRA_STOP = "stop"

        /** Avvia il servizio se c'è qualcosa da registrare adesso (o in corso). */
        fun check(app: IptvApp) {
            val s = app.settingsState.value
            val now = System.currentTimeMillis()
            val due = app.recordings.state.value.items.any {
                it.status == RecStatus.RECORDING || (it.status == RecStatus.PENDING && Recordings.startAt(it, s) <= now)
            }
            if (!due) { RecAlarm.arm(app); return }
            runCatching { androidx.core.content.ContextCompat.startForegroundService(app, Intent(app, RecorderService::class.java)) }
                .onFailure { Log.w(Recordings.TAG, "Servizio non avviato: ${it.message}") }
        }

        fun stop(context: Context, id: String) {
            runCatching { androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, RecorderService::class.java).putExtra(EXTRA_STOP, id)) }
        }
    }
}

/**
 * Una registrazione: scarica il flusso e lo accoda al file sulla share. Se la rete o il NAS
 * cadono, riprova accodando finché non è l'ora di finire. Gira su un thread suo (bloccante).
 */
class RecJob(private val app: IptvApp, private val rec: Recording, private val endAt: Long, private val before: Int, private val after: Int) {
    class Result(val bytes: Long, val error: String?)

    @Volatile private var stopped = false
    @Volatile private var call: Call? = null
    @Volatile var bytes = 0L
        private set
    private var lastSave = 0L
    private val client: OkHttpClient = app.http.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()

    fun stop() { stopped = true; call?.cancel() }

    private fun timeUp() = stopped || System.currentTimeMillis() >= endAt

    fun run(): Result {
        val cfg = runBlocking { app.shareConfig.current() }
        if (!cfg.active) return Result(0, if (runBlocking { app.sync.onDrive() }) Recordings.NO_REC_DRIVE else tr("Share di rete non configurata"))
        val store = SmbStore(cfg)
        val file = rec.file!!
        val ch = runBlocking { app.db.content().channel(rec.channelId) } ?: return Result(0, tr("Canale non più presente nella playlist"))
        val ua = runBlocking { app.settings.current() }.sources.firstOrNull { it.id == ch.sourceId }?.userAgent?.takeIf { it.isNotBlank() } ?: "IptvApp/0.1 (Android TV)"
        val url = if (rec.type == RecType.CATCHUP) {
            val from = rec.start - before * 60_000L
            val aligned = from - Math.floorMod(from, 60_000L)
            val tz = runBlocking { app.db.content().state(ch.sourceId)?.serverTimezone }
            Catchup.url(ch, aligned, (((rec.stop - aligned) / 60_000L).toInt() + after).coerceAtLeast(5), tz) ?: return Result(0, tr("Questo canale non permette il catchup"))
        } else ch.url

        bytes = runCatching { store.blocking { size(file) } }.getOrDefault(-1L).coerceAtLeast(0)
        var error: String? = null
        var failures = 0
        var httpOffset = 0L // per il catchup: byte già ricevuti dal server (ripresa con Range)
        while (!timeUp()) {
            try {
                store.blocking {
                    ensure(Recordings.FOLDER)
                    writeInfo(this, complete = false)
                    appendStream(file).buffered(1 shl 20).use { out ->
                        val before = bytes
                        val finished = stream(url, ua, out, if (rec.type == RecType.CATCHUP) httpOffset else 0L) {
                            if (System.currentTimeMillis() - lastSave > 60_000) { lastSave = System.currentTimeMillis(); out.flush(); writeInfo(this, complete = false); save() }
                        }
                        if (rec.type == RecType.CATCHUP) httpOffset += bytes - before
                        out.flush()
                        if (bytes > before) failures = 0
                        if (finished && rec.type == RecType.CATCHUP) stopped = true
                    }
                }
                error = null
            } catch (e: Exception) {
                if (stopped) break
                failures++
                error = e.message ?: e.javaClass.simpleName
                Log.w(Recordings.TAG, "${rec.title}: $error (tentativo $failures)")
                if (rec.type == RecType.CATCHUP && failures > 5) break
                Thread.sleep((2_000L * failures).coerceAtMost(30_000L))
            }
            // Flusso live chiuso dal server prima della fine: si riapre (con una pausa per non martellarlo).
            if (!timeUp()) Thread.sleep(1_000)
        }
        runCatching { store.blocking { writeInfo(this, complete = true, message = error?.takeIf { bytes > 0 }?.let { tr("Possibili interruzioni: {0}", it) }) } }
        save()
        return Result(bytes, error)
    }

    private fun save() = runBlocking { app.recordings.edit(rec.id) { it.copy(bytes = bytes) } }

    private fun writeInfo(f: SmbStore.Folder, complete: Boolean, message: String? = null) {
        val info = RecInfo(
            file = rec.file!!, title = rec.title, subtitle = rec.subtitle, description = rec.description, channelName = rec.channelName,
            logo = rec.logo, start = rec.start, stop = rec.stop, bytes = bytes, complete = complete,
            recordedBy = runBlocking { app.tv.currentName() }, message = message,
        )
        f.write(Recordings.sidecar(rec.file), Recordings.json.encodeToString(RecInfo.serializer(), info).encodeToByteArray())
    }

    /** Scarica [url] in [out]. Restituisce true se il server ha chiuso il flusso (fine del contenuto). */
    private fun stream(url: String, ua: String, out: OutputStream, offset: Long, tick: () -> Unit): Boolean {
        val req = Request.Builder().url(url).header("User-Agent", ua).apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
        val c = client.newCall(req).also { call = it }
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw IOException(tr("Il server risponde {0}", resp.code))
            if (offset > 0 && resp.code != 206) throw IOException(tr("Il server non permette di riprendere il download"))
            val type = resp.header("Content-Type").orEmpty().lowercase()
            if (".m3u8" in resp.request.url.encodedPath || "mpegurl" in type) {
                hls(resp.body.string(), resp.request.url, ua, out, tick)
                return true
            }
            val input = resp.body.byteStream()
            val buf = ByteArray(256 * 1024)
            while (!timeUp()) {
                val n = input.read(buf)
                if (n < 0) return true
                out.write(buf, 0, n)
                bytes += n
                tick()
            }
            return false
        }
    }

    private fun fetch(url: HttpUrl, ua: String): okhttp3.Response {
        val c = client.newCall(Request.Builder().url(url).header("User-Agent", ua).build()).also { call = it }
        val r = c.execute()
        if (!r.isSuccessful) { r.close(); throw IOException(tr("Il server risponde {0}", r.code)) }
        return r
    }

    /** HLS: si segue la playlist e si accodano i segmenti nuovi (solo segmenti TS non cifrati). */
    private fun hls(first: String, firstUrl: HttpUrl, ua: String, out: OutputStream, tick: () -> Unit) {
        var text = first
        var base = firstUrl
        // Playlist principale: si sceglie la qualità più alta.
        if ("#EXT-X-STREAM-INF" in text) {
            val lines = text.lines()
            val best = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }
                .maxByOrNull { Regex("BANDWIDTH=(\\d+)").find(lines[it])?.groupValues?.get(1)?.toLongOrNull() ?: 0 }
                ?.let { i -> lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } }
                ?: throw IOException(tr("Playlist HLS senza flussi"))
            base = base.resolve(best.trim()) ?: throw IOException(tr("Indirizzo HLS non valido"))
            text = fetch(base, ua).use { it.body.string() }
        }
        var lastSeq = -1L
        while (!timeUp()) {
            if ("#EXT-X-MAP" in text) throw IOException(tr("Formato HLS non supportato per la registrazione (fMP4)"))
            if (Regex("#EXT-X-KEY:.*METHOD=(?!NONE)").containsMatchIn(text)) throw IOException(tr("Flusso cifrato: non si può registrare"))
            val lines = text.lines()
            var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0L
            val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }?.substringAfter(':')?.trim()?.toDoubleOrNull() ?: 6.0
            for (l in lines) {
                if (l.isBlank() || l.startsWith("#")) continue
                if (seq > lastSeq) {
                    if (timeUp()) return
                    val u = base.resolve(l.trim()) ?: continue
                    fetch(u, ua).use { r ->
                        val input = r.body.byteStream()
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            bytes += n
                        }
                    }
                    lastSeq = seq
                    tick()
                }
                seq++
            }
            if ("#EXT-X-ENDLIST" in text) return
            Thread.sleep((target * 500).toLong().coerceIn(1_000, 5_000))
            text = fetch(base, ua).use { it.body.string() }
        }
    }
}
