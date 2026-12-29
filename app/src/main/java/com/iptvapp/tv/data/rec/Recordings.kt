package com.iptvapp.tv.data.rec

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.sync.SmbStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import com.iptvapp.tv.i18n.tr

object RecType {
    /** Il programma in onda, da adesso. */
    const val LIVE = 0
    /** Un programma futuro della guida: parte da solo, con i margini. */
    const val SCHEDULED = 1
    /** Un programma già andato in onda, scaricato dal catchup. */
    const val CATCHUP = 2
}

object RecStatus {
    const val PENDING = 0
    const val RECORDING = 1
    const val DONE = 2
    const val FAILED = 3
}

/** Registrazione programmata o in corso (resta su questa TV: è lei che registra). */
@Serializable
data class Recording(
    val id: String = UUID.randomUUID().toString(),
    val channelId: String,
    val channelName: String,
    val logo: String? = null,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    /** Orari del programma, senza margini. */
    val start: Long,
    val stop: Long,
    val type: Int,
    val status: Int = RecStatus.PENDING,
    /** Regola "tutti gli episodi" che l'ha creata. */
    val seriesId: String? = null,
    /** Percorso del video nella cartella dell'app sulla share. */
    val file: String? = null,
    val bytes: Long = 0,
    val message: String? = null,
    val created: Long = System.currentTimeMillis(),
)

/** "Registra tutti gli episodi": stesso titolo sullo stesso canale. */
@Serializable
data class SeriesRule(
    val id: String = UUID.randomUUID().toString(),
    val channelId: String,
    val channelName: String,
    val logo: String? = null,
    val title: String,
)

@Serializable
data class RecState(val items: List<Recording> = emptyList(), val series: List<SeriesRule> = emptyList())

/** Scheda accanto al video sulla share: così ogni TV collegata vede le registrazioni. */
@Serializable
data class RecInfo(
    val file: String,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val channelName: String,
    val logo: String? = null,
    val start: Long,
    val stop: Long,
    val bytes: Long = 0,
    val complete: Boolean = false,
    val recordedBy: String = "",
    val message: String? = null,
) {
    val id: String get() = Recordings.PLAY_PREFIX + file
}

/** Una registrazione deve partire mentre si guarda la TV e le connessioni non bastano: decide l'utente. */
class StartPrompt(val rec: Recording, val deadline: Long, val answer: CompletableDeferred<Boolean>)

class Recordings(private val app: IptvApp) {
    private val file = File(app.filesDir, "recordings.json")
    private val mutex = Mutex()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<RecState> = _state

    /** Player aperti che usano un flusso del provider (diretta, film, catchup). */
    val playersActive = MutableStateFlow(0)
    val prompt = MutableStateFlow<StartPrompt?>(null)
    /** Cambia quando sulla share compare o sparisce una registrazione. */
    val libraryVersion = MutableStateFlow(0)

    private fun load(): RecState = runCatching { json.decodeFromString(RecState.serializer(), file.readText()) }.getOrDefault(RecState())

    suspend fun update(transform: (RecState) -> RecState): RecState = mutex.withLock {
        val next = transform(_state.value)
        if (next != _state.value) {
            _state.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json.encodeToString(RecState.serializer(), next))
                tmp.renameTo(file)
            }
        }
        next
    }

    suspend fun edit(id: String, transform: (Recording) -> Recording) = update { s -> s.copy(items = s.items.map { if (it.id == id) transform(it) else it }) }

    fun recordingOn(channelId: String): Recording? = state.value.items.firstOrNull { it.channelId == channelId && it.status == RecStatus.RECORDING }
    fun scheduledAt(channelId: String, start: Long): Recording? =
        state.value.items.firstOrNull { it.channelId == channelId && it.start == start && (it.status == RecStatus.PENDING || it.status == RecStatus.RECORDING) }
    fun seriesFor(channelId: String, title: String): SeriesRule? =
        state.value.series.firstOrNull { it.channelId == channelId && it.title.equals(title, ignoreCase = true) }
    val anyRecording: Boolean get() = state.value.items.any { it.status == RecStatus.RECORDING }

    private suspend fun shareReady() = app.shareConfig.current().active
    private suspend fun noShare() = if (app.sync.onDrive()) NO_REC_DRIVE else NO_SHARE

    /** Registra il canale da adesso alla fine del programma in onda (un'ora se la guida non lo dice). */
    suspend fun recordNow(ch: ChannelEntity): String {
        if (!shareReady()) return noShare()
        recordingOn(ch.id)?.let { return tr("Stai già registrando {0}", it.title) }
        val now = System.currentTimeMillis()
        val p = app.epgDb.epg().at(ch.id, now)
        add(Recording(
            channelId = ch.id, channelName = ch.name, logo = ch.logo, title = p?.title ?: ch.name, subtitle = p?.subtitle,
            description = p?.description, start = now, stop = p?.stop?.takeIf { it > now + 60_000 } ?: (now + 3600_000L), type = RecType.LIVE,
        ))
        return tr("Registrazione avviata: {0}", p?.title ?: ch.name) + conflictNote(now, p?.stop ?: (now + 3600_000L))
    }

    /** Programma futuro (o in onda) dalla guida. */
    suspend fun schedule(ch: ChannelEntity, p: ChannelProgramme, seriesId: String? = null): String {
        if (!shareReady()) return noShare()
        if (scheduledAt(ch.id, p.start) != null) return tr("{0} è già in programma", p.title)
        val now = System.currentTimeMillis()
        val live = p.start <= now
        add(Recording(
            channelId = ch.id, channelName = ch.name, logo = ch.logo, title = p.title, subtitle = p.subtitle ?: p.episode,
            description = p.description, start = if (live) now else p.start, stop = p.stop,
            type = if (live) RecType.LIVE else RecType.SCHEDULED, seriesId = seriesId,
        ))
        return (if (live) tr("Registrazione avviata: {0}", p.title) else tr("Registrerò {0} alle {1}", p.title, hhmm(p.start))) + conflictNote(p.start, p.stop)
    }

    /** Programma passato: si scarica dal catchup sulla share. */
    suspend fun download(ch: ChannelEntity, p: ChannelProgramme): String {
        if (!shareReady()) return noShare()
        if (scheduledAt(ch.id, p.start) != null) return tr("{0} è già in download", p.title)
        add(Recording(
            channelId = ch.id, channelName = ch.name, logo = ch.logo, title = p.title, subtitle = p.subtitle ?: p.episode,
            description = p.description, start = p.start, stop = p.stop, type = RecType.CATCHUP,
        ))
        return tr("Download avviato: {0}", p.title) + conflictNote(System.currentTimeMillis(), System.currentTimeMillis() + (p.stop - p.start))
    }

    suspend fun addSeries(ch: ChannelEntity, p: ChannelProgramme): String {
        if (!shareReady()) return noShare()
        if (seriesFor(ch.id, p.title) == null) update { it.copy(series = it.series + SeriesRule(channelId = ch.id, channelName = ch.name, logo = ch.logo, title = p.title)) }
        val added = expandSeries()
        return tr("Registrerò tutti gli episodi di {0} su {1}", p.title, ch.name) + if (added > 0) tr(" ({0} in programma)", added) else ""
    }

    suspend fun removeSeries(ruleId: String) {
        update { s -> s.copy(series = s.series.filterNot { it.id == ruleId }, items = s.items.filterNot { it.seriesId == ruleId && it.status == RecStatus.PENDING }) }
        RecAlarm.arm(app)
    }

    /** Annulla una programmata, ferma una in corso (quanto registrato resta), toglie una non riuscita. */
    suspend fun cancel(id: String) {
        val r = state.value.items.firstOrNull { it.id == id } ?: return
        if (r.status == RecStatus.RECORDING) RecorderService.stop(app, id)
        else update { s -> s.copy(items = s.items.filterNot { it.id == id }) }
        RecAlarm.arm(app)
    }

    /** Ferma tutte le registrazioni in corso (per liberare la connessione e guardare altro). */
    fun stopAll() = state.value.items.filter { it.status == RecStatus.RECORDING }.forEach { RecorderService.stop(app, it.id) }

    /** Dalle regole "tutti gli episodi" aggiunge i passaggi dei prossimi due giorni. Restituisce quanti ne ha aggiunti. */
    suspend fun expandSeries(): Int {
        val rules = state.value.series
        if (rules.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val epg = app.epgDb.epg()
        val dao = app.db.content()
        var added = 0
        for (rule in rules) {
            val ch = dao.channel(rule.channelId) ?: continue
            epg.upcoming(rule.channelId, now, 400)
                .filter { it.title.equals(rule.title, ignoreCase = true) && it.start > now && it.start < now + 2 * DAY }
                .filter { p -> scheduledAt(ch.id, p.start) == null && state.value.items.none { it.channelId == ch.id && it.start == p.start } }
                .forEach { p ->
                    update { s ->
                        s.copy(items = s.items + Recording(
                            channelId = ch.id, channelName = ch.name, logo = ch.logo, title = p.title, subtitle = p.subtitle ?: p.episode,
                            description = p.description, start = p.start, stop = p.stop, type = RecType.SCHEDULED, seriesId = rule.id,
                        ))
                    }
                    added++
                }
        }
        if (added > 0) { Log.i(TAG, "Serie: $added nuovi passaggi in programma"); RecAlarm.arm(app) }
        return added
    }

    private suspend fun add(rec: Recording) {
        update { it.copy(items = it.items + rec) }
        Log.i(TAG, "Aggiunta: ${rec.title} (${rec.channelName}) tipo ${rec.type}")
        if (rec.type == RecType.SCHEDULED && startAt(rec, app.settingsState.value) > System.currentTimeMillis()) RecAlarm.arm(app)
        else RecorderService.check(app)
    }

    /** Avviso se nello stesso intervallo ci sono più flussi di quelli che l'abbonamento permette. */
    private fun conflictNote(from: Long, to: Long): String {
        val limit = app.settingsState.value.recConnections
        val overlapping = state.value.items.filter { (it.status == RecStatus.PENDING || it.status == RecStatus.RECORDING) && it.start < to && it.stop > from }
        return if (overlapping.size > limit) tr(". Attenzione: si sovrappone ad altre registrazioni e le connessioni sono {0}", limit) else ""
    }

    // --- Registrazioni sulla share ---

    suspend fun library(): List<RecInfo> {
        val cfg = app.shareConfig.current()
        if (!cfg.active) return emptyList()
        return SmbStore(cfg).use {
            list(FOLDER).filter { it.endsWith(".json") }.mapNotNull { name ->
                runCatching { read("$FOLDER/$name")?.let { json.decodeFromString(RecInfo.serializer(), it.decodeToString()) } }.getOrNull()
            }
        }.sortedByDescending { it.start }
    }

    suspend fun info(file: String): RecInfo? {
        val cfg = app.shareConfig.current()
        if (!cfg.active) return null
        return SmbStore(cfg).use { read(sidecar(file))?.let { json.decodeFromString(RecInfo.serializer(), it.decodeToString()) } }
    }

    suspend fun deleteFromLibrary(info: RecInfo) {
        if (state.value.items.any { it.file == info.file && it.status == RecStatus.RECORDING }) return
        SmbStore(app.shareConfig.current()).use { delete(info.file); delete(sidecar(info.file)) }
        app.userDb.user().clearProgressItem(info.id)
        libraryVersion.value++
    }

    companion object {
        const val TAG = "TiViRec"
        const val FOLDER = "registrazioni"
        const val PLAY_PREFIX = "rec:"
        const val SCHEME = "tivirec"
        val NO_REC_DRIVE get() = tr("Con Google Drive le registrazioni non sono attive: serve una share di rete al posto di Drive")
        val NO_SHARE get() = tr("Per registrare serve la share di rete: configurala in Impostazioni › Condivisione")
        private const val DAY = 24 * 3600_000L
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun sidecar(file: String) = file.substringBeforeLast('.') + ".json"
        /** Indirizzo per il player: lo legge il DataSource della share. */
        fun uriFor(file: String): String = "$SCHEME:///" + Uri.encode(file, "/")

        fun startAt(r: Recording, s: AppSettings): Long = if (r.type == RecType.SCHEDULED) r.start - s.recBefore * 60_000L else r.created
        /** Fine della registrazione; per il catchup decide il server (fine del flusso), con un tetto. */
        fun endAt(r: Recording, s: AppSettings, startedAt: Long): Long = when (r.type) {
            RecType.CATCHUP -> startedAt + (r.stop - r.start) + (s.recBefore + s.recAfter + 10) * 60_000L
            else -> r.stop + s.recAfter * 60_000L
        }

        fun fileName(r: Recording): String {
            val d = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ITALIAN).format(Date(r.start))
            fun clean(t: String) = t.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").replace(Regex("\\s+"), " ").trim().take(60)
            return "$FOLDER/$d ${clean(r.channelName)} - ${clean(r.title)}.ts"
        }

        private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.ITALIAN).format(Date(t))
    }
}

/** Una sola sveglia: la prossima registrazione da avviare. Il servizio, finito il lavoro, la ripunta. */
object RecAlarm {
    fun arm(app: IptvApp) {
        val s = app.settingsState.value
        val now = System.currentTimeMillis()
        val next = app.recordings.state.value.items
            .filter { it.status == RecStatus.PENDING && it.type == RecType.SCHEDULED }
            .map { Recordings.startAt(it, s) }
            .filter { it > now }
            .minOrNull()
        val am = app.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(app, 0, Intent(app, RecAlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (next == null) { am.cancel(pi); return }
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next - 60_000L, pi)
        Log.i(Recordings.TAG, "Prossima registrazione alle ${SimpleDateFormat("dd/MM HH:mm", Locale.ITALIAN).format(Date(next))}${if (exact) "" else " (sveglia non esatta)"}")
    }
}

/** Sveglia e riavvio della TV: si controlla cosa c'è da registrare. */
class RecAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        Log.i(Recordings.TAG, "Sveglia: ${intent.action ?: "registrazione"}")
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val pending = goAsync()
            app.appScope.launch {
                try { app.recordings.expandSeries(); RecorderService.check(app); RecAlarm.arm(app) } finally { pending.finish() }
            }
        } else RecorderService.check(app)
    }
}
