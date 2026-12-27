package com.iptvapp.tv.data.sync

import android.util.Log
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.settings.mergeLauncher
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.data.work.Refresh
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Sincronizzazione tramite la share: impostazioni e punti di visione.
 *
 * Ogni TV scrive SOLO i propri file (sync/settings-<id>.json, sync/progress-<id>.json) e legge quelli
 * di tutte: due TV non si sovrascrivono mai a vicenda. L'unione è per campo (impostazioni, con l'ora
 * di modifica di ciascun campo) e per contenuto (punti di visione, il più recente vince).
 */
class SyncManager(private val app: IptvApp) {
    data class Status(
        val state: State = State.OFF,
        val message: String? = null,
        val lastSync: Long = 0,
        /** Altre TV che usano la stessa share, la più recente per prima. */
        val devices: List<Device> = emptyList(),
        /** TV i cui file non si possono decifrare (usano altre credenziali per la share). */
        val warning: String? = null,
    )
    enum class State { OFF, SYNCING, OK, ERROR }

    /** Un'altra TV vista sulla share: [lastSeen] è l'ultima volta che ha scritto i suoi file. */
    data class Device(val id: String, val name: String, val lastSeen: Long)

    @Serializable
    data class SettingsFile(val deviceId: String, val deviceName: String, val updatedAt: Long, val settings: AppSettings)

    /** Impostazioni cifrate (contengono playlist, password e chiavi): in chiaro solo chi le ha scritte. */
    @Serializable
    data class SecureSettingsFile(val deviceId: String, val deviceName: String, val updatedAt: Long, val sealed: Sealed)

    /** Solo i campi comuni a tutti i file di una TV: per capire di chi è e quando l'ha scritto. */
    @Serializable
    private data class FileMeta(val deviceId: String? = null, val deviceName: String? = null, val updatedAt: Long? = null)

    @Serializable
    data class ProgressItem(
        val itemId: String, val kind: Int, val title: String, val subtitle: String? = null, val image: String? = null,
        val parentId: String? = null, val positionMs: Long, val durationMs: Long, val updatedAt: Long, val finished: Boolean,
    )

    @Serializable
    data class ProgressFile(val deviceId: String, val updatedAt: Long, val items: List<ProgressItem>)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Segue le modifiche locali e le pubblica (la lettura delle altre TV la avvia MainActivity). */
    @OptIn(FlowPreview::class)
    fun start() {
        // Impostazioni cambiate qui → si pubblicano dopo una breve pausa.
        app.appScope.launch {
            app.settings.settings.map { it.stamps to it.launcher }.distinctUntilChanged().drop(1).debounce(2_000).collect { push(settings = true, progress = false) }
        }
        // Punti di visione: al massimo una scrittura ogni 30 s mentre si guarda.
        app.appScope.launch {
            app.userDb.user().lastProgressUpdate().filterNotNull().distinctUntilChanged().drop(1).conflate().collect {
                delay(30_000)
                push(settings = false, progress = true)
            }
        }
    }

    /** Legge le altre TV, applica le novità e pubblica lo stato di questa. */
    suspend fun syncNow(): Result<Unit> = mutex.withLock {
        val cfg = app.shareConfig.current()
        if (!cfg.active) { _status.value = Status(); return Result.success(Unit) }
        _status.value = _status.value.copy(state = State.SYNCING)
        var warning: String? = null
        val days = app.settings.current().forgetDays
        runCatching {
            SmbStore(cfg).use {
                ensure("sync")
                var names = list("sync")
                // Le TV che non si fanno vive da troppo tempo vengono dimenticate prima di leggere il resto.
                if (days > 0) {
                    val gone = forget(names, cfg.deviceId, System.currentTimeMillis() - days * DAY)
                    if (gone.isNotEmpty()) {
                        Log.i(TAG, "Dimenticate ${gone.size} TV non usate da $days giorni: ${gone.joinToString { it.name }}")
                        names = list("sync")
                    }
                }
                val unreadable = mutableListOf<String>()
                val secureFiles = names.filter { it.startsWith(SECURE_PREFIX) && it.endsWith(".json") && it != "$SECURE_PREFIX${cfg.deviceId}.json" }
                    .mapNotNull { n -> read("sync/$n")?.let { b -> runCatching { json.decodeFromString<SecureSettingsFile>(b.decodeToString()) }.getOrNull() } }
                val secure = secureFiles
                    .mapNotNull { f ->
                        runCatching { json.decodeFromString<SettingsFile>(ShareCrypto.open(cfg, f.sealed).decodeToString()) }
                            .onFailure { Log.w(TAG, "Impostazioni di ${f.deviceName} non decifrabili: ${it.javaClass.simpleName}") }
                            .getOrElse { unreadable += f.deviceName; null }
                    }
                // TV con una versione precedente: file in chiaro, letto finché non si aggiorna.
                val legacy = names.filter { it.startsWith("settings-") && it.endsWith(".json") && it != "settings-${cfg.deviceId}.json" }
                    .mapNotNull { n -> read("sync/$n")?.let { b -> runCatching { json.decodeFromString<SettingsFile>(b.decodeToString()) }.getOrNull() } }
                    .filter { l -> secure.none { it.deviceId == l.deviceId } }
                warning = unreadable.takeIf { it.isNotEmpty() }?.let {
                    "Impostazioni di ${it.joinToString()} non leggibili: quella TV usa utente o password diversi per la share"
                }
                val others = secure + legacy
                val remoteProgress = names.filter { it.startsWith("progress-") && it.endsWith(".json") && it != "progress-${cfg.deviceId}.json" }
                    .mapNotNull { n -> read("sync/$n")?.let { b -> runCatching { json.decodeFromString<ProgressFile>(b.decodeToString()) }.getOrNull() } }
                val devices = devicesOf(
                    secureFiles.map { Triple(it.deviceId, it.deviceName, it.updatedAt) } + legacy.map { Triple(it.deviceId, it.deviceName, it.updatedAt) },
                    remoteProgress,
                )
                Triple(others, remoteProgress, devices)
            }.let { (others, remoteProgress, devices) ->
                applySettings(others.map { it.settings })
                applyProgress(remoteProgress.flatMap { it.items })
                _status.value = _status.value.copy(devices = devices, warning = warning)
            }
            writeOwn(cfg, settings = true, progress = true)
        }.onSuccess {
            _status.value = _status.value.copy(state = State.OK, message = null, lastSync = System.currentTimeMillis())
        }.onFailure { e ->
            Log.w(TAG, "Sincronizzazione non riuscita: ${e.message}")
            _status.value = _status.value.copy(state = State.ERROR, message = e.message ?: "Errore sconosciuto")
        }
    }

    /**
     * Dimentica subito tutte le altre TV: se ne cancellano i file sulla share. Quelle ancora in uso
     * ricompaiono alla loro prossima sincronizzazione senza perdere nulla (riscrivono tutto ciò che hanno).
     */
    suspend fun forgetOthers(): Result<Int> = mutex.withLock {
        val cfg = app.shareConfig.current()
        if (!cfg.active) return@withLock Result.success(0)
        runCatching {
            SmbStore(cfg).use { forget(list("sync"), cfg.deviceId, Long.MAX_VALUE) }.size
        }.onSuccess { n ->
            Log.i(TAG, "Dimenticate a mano $n TV")
            _status.value = _status.value.copy(devices = emptyList(), warning = null)
        }
    }

    /**
     * Cancella i file delle altre TV viste l'ultima volta prima di [before]. I file illeggibili (rovinati)
     * si giudicano dalla data in cui sono stati scritti sulla share.
     */
    private fun SmbStore.Folder.forget(names: List<String>, ownId: String, before: Long): List<Device> {
        val byId = names.mapNotNull { n -> deviceIdOf(n)?.let { it to n } }.filter { it.first != ownId }.groupBy({ it.first }, { it.second })
        val gone = mutableListOf<Device>()
        for ((id, files) in byId) {
            var name = id.take(8)
            var last = 0L
            for (f in files) {
                val bytes = read("sync/$f") ?: continue
                val text = bytes.decodeToString()
                val meta = runCatching { json.decodeFromString<FileMeta>(text) }.getOrNull()
                meta?.deviceName?.let { name = it }
                last = maxOf(last, meta?.updatedAt ?: modified("sync/$f"))
            }
            if (last < before) {
                files.forEach { delete("sync/$it") }
                gone += Device(id, name, last)
            }
        }
        return gone
    }

    /** Pubblica subito lo stato di questa TV (es. quando l'app va in secondo piano). */
    suspend fun push(settings: Boolean = true, progress: Boolean = true) = mutex.withLock {
        val cfg = app.shareConfig.current()
        if (!cfg.active) return@withLock
        runCatching { writeOwn(cfg, settings, progress) }
            .onSuccess { _status.value = _status.value.copy(state = State.OK, message = null, lastSync = System.currentTimeMillis()) }
            .onFailure { e ->
                Log.w(TAG, "Pubblicazione non riuscita: ${e.message}")
                _status.value = _status.value.copy(state = State.ERROR, message = e.message)
            }
    }

    private suspend fun writeOwn(cfg: ShareConfig, settings: Boolean, progress: Boolean) {
        val now = System.currentTimeMillis()
        val s = if (settings) {
            val plain = json.encodeToString(SettingsFile(cfg.deviceId, cfg.deviceName, now, app.settings.current())).encodeToByteArray()
            json.encodeToString(SecureSettingsFile(cfg.deviceId, cfg.deviceName, now, ShareCrypto.seal(cfg, plain)))
        } else null
        val p = if (progress) json.encodeToString(ProgressFile(cfg.deviceId, now, app.userDb.user().recentProgress(MAX_ITEMS).map { it.toItem() })) else null
        SmbStore(cfg).use {
            ensure("sync")
            s?.let {
                write("sync/$SECURE_PREFIX${cfg.deviceId}.json", it.encodeToByteArray())
                // Il file in chiaro delle versioni precedenti non deve restare sulla share.
                delete("sync/settings-${cfg.deviceId}.json")
            }
            p?.let { write("sync/progress-${cfg.deviceId}.json", it.encodeToByteArray()) }
        }
        Log.i(TAG, "Pubblicato su ${cfg.location}: ${listOfNotNull(s?.let { "impostazioni" }, p?.let { "punti di visione" }).joinToString(" e ")}")
    }

    /** Unione per campo: per ciascuno vince la modifica più recente fra questa TV e le altre. */
    private suspend fun applySettings(remote: List<AppSettings>) {
        if (remote.isEmpty()) return
        val local = app.settings.current()
        var merged = local
        for (r in remote) merged = mergeSettings(merged, r)
        if (merged == local) return
        app.settings.replaceFromSync(merged)
        val changed = FIELDS.keys.filter { local.stamps[it] != merged.stamps[it] }
        Log.i(TAG, "Impostazioni aggiornate da un'altra TV: ${changed.joinToString()}")
        // Sorgente attiva diversa (o modificata): si caricano i suoi contenuti.
        if (local.activeSource != merged.activeSource) Refresh.runNow(app)
    }

    private suspend fun applyProgress(remote: List<ProgressItem>) {
        if (remote.isEmpty()) return
        val dao = app.userDb.user()
        val newest = remote.groupBy { it.itemId }.mapValues { (_, l) -> l.maxBy { it.updatedAt } }
        val local = dao.progressFor(newest.keys.toList()).associateBy { it.itemId }
        var n = 0
        for ((id, item) in newest) {
            val l = local[id]
            if (l == null || item.updatedAt > l.updatedAt) { dao.upsertProgress(item.toEntity()); n++ }
        }
        if (n > 0) Log.i(TAG, "Punti di visione aggiornati da altre TV: $n")
    }

    companion object {
        private const val TAG = "IptvSync"
        private const val MAX_ITEMS = 3000
        private const val SECURE_PREFIX = "secure-"
        private const val DAY = 24 * 60 * 60 * 1000L
        /** Prefissi dei file che ogni TV scrive per sé in sync/. */
        private val DEVICE_PREFIXES = listOf(SECURE_PREFIX, "settings-", "progress-")

        fun deviceIdOf(file: String): String? {
            if (!file.endsWith(".json")) return null
            val p = DEVICE_PREFIXES.firstOrNull { file.startsWith(it) } ?: return null
            return file.removePrefix(p).removeSuffix(".json").takeIf { it.isNotEmpty() }
        }

        /** Riassume le altre TV dai loro file: nome dalle impostazioni, ultima volta vista fra tutti i file. */
        fun devicesOf(settings: List<Triple<String, String, Long>>, progress: List<ProgressFile>): List<Device> {
            val names = settings.associate { it.first to it.second }
            val last = HashMap<String, Long>()
            settings.forEach { (id, _, t) -> last[id] = maxOf(last[id] ?: 0, t) }
            progress.forEach { last[it.deviceId] = maxOf(last[it.deviceId] ?: 0, it.updatedAt) }
            return last.map { (id, t) -> Device(id, names[id] ?: "TV ${id.take(8)}", t) }.sortedByDescending { it.lastSeen }
        }

        /** Campi sincronizzati: nome (come in AppSettings.stamps) → copia del valore da un'altra versione. */
        private val FIELDS: Map<String, (AppSettings, AppSettings) -> AppSettings> = mapOf(
            "sources" to { a, b -> a.copy(sources = b.sources) },
            "activeSourceId" to { a, b -> a.copy(activeSourceId = b.activeSourceId) },
            "refreshHours" to { a, b -> a.copy(refreshHours = b.refreshHours) },
            "hiddenGroups" to { a, b -> a.copy(hiddenGroups = b.hiddenGroups) },
            "hiddenChannels" to { a, b -> a.copy(hiddenChannels = b.hiddenChannels) },
            "tmdbKey" to { a, b -> a.copy(tmdbKey = b.tmdbKey) },
            "omdbKey" to { a, b -> a.copy(omdbKey = b.omdbKey) },
            "favorites" to { a, b -> a.copy(favorites = b.favorites) },
            "watchlist" to { a, b -> a.copy(watchlist = b.watchlist) },
            "groupOrder" to { a, b -> a.copy(groupOrder = b.groupOrder) },
            "channelOrder" to { a, b -> a.copy(channelOrder = b.channelOrder) },
            "hideDashChannels" to { a, b -> a.copy(hideDashChannels = b.hideDashChannels) },
            "hideAdult" to { a, b -> a.copy(hideAdult = b.hideAdult) },
            "openLastChannel" to { a, b -> a.copy(openLastChannel = b.openLastChannel) },
            "screensaverMinutes" to { a, b -> a.copy(screensaverMinutes = b.screensaverMinutes) },
            "weather" to { a, b -> a.copy(weather = b.weather) },
            "recConnections" to { a, b -> a.copy(recConnections = b.recConnections) },
            "recBefore" to { a, b -> a.copy(recBefore = b.recBefore) },
            "recAfter" to { a, b -> a.copy(recAfter = b.recAfter) },
            "forgetDays" to { a, b -> a.copy(forgetDays = b.forgetDays) },
            "audioLang" to { a, b -> a.copy(audioLang = b.audioLang) },
            "subtitles" to { a, b -> a.copy(subtitles = b.subtitles) },
            "theme" to { a, b -> a.copy(theme = b.theme) },
        )

        fun mergeSettings(local: AppSettings, remote: AppSettings): AppSettings {
            var out = local
            var stamps = local.stamps
            for ((field, copy) in FIELDS) {
                val r = remote.stamps[field] ?: continue
                val l = local.stamps[field] ?: 0L
                if (r > l) { out = copy(out, remote); stamps = stamps + (field to r) }
            }
            return out.copy(stamps = stamps, launcher = mergeLauncher(local.launcher, remote.launcher))
        }

        private fun ProgressEntity.toItem() = ProgressItem(itemId, kind, title, subtitle, image, parentId, positionMs, durationMs, updatedAt, finished)
        private fun ProgressItem.toEntity() = ProgressEntity(itemId, kind, title, subtitle, image, parentId, positionMs, durationMs, updatedAt, finished)
    }
}
