package com.iptvapp.tv.data.sync

import com.iptvapp.tv.data.diag.EventLog as Log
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
import com.iptvapp.tv.i18n.tr

/**
 * Sincronizzazione tramite la share oppure Google Drive: impostazioni e punti di visione.
 * Una esclude l'altro: chi ha la share usa solo quella, che fa anche le registrazioni.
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
        /** Altre TV che usano la stessa cartella, la più recente per prima. */
        val devices: List<Device> = emptyList(),
        /** TV i cui file non si possono decifrare (hanno un'altra chiave). */
        val warning: String? = null,
        /** Ultima volta che si sono lette le altre TV e che si sono scritti i file di questa. */
        val lastRead: Long = 0,
        val lastWrite: Long = 0,
    )
    enum class State { OFF, SYNCING, OK, ERROR }

    /** Un'altra TV vista nella cartella: [lastSeen] è l'ultima volta che ha scritto i suoi file. */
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

    /**
     * Una cartella collegata, pronta all'uso. [previousId]: codice con cui questa TV ci ha scritto l'ultima volta.
     * Finché non è [deviceId] la TV non si è ancora unita: prima di scrivere legge anche i propri file di un tempo
     * (app reinstallata), altrimenti li coprirebbe con impostazioni vuote.
     */
    private abstract class Target(val deviceId: String, val previousId: String, val label: String) {
        val joined get() = previousId == deviceId
        val mine get() = setOf(deviceId, previousId)
        abstract suspend fun join()
        abstract suspend fun <T> use(block: SyncFolder.() -> T): T
    }

    private val share = Place(sealProgress = false, mismatch = { tr("quella TV usa utente o password diversi per la share") }) {
        val cfg = app.shareConfig.current()
        val id = app.tv.id()
        if (!cfg.active) null else object : Target(id, cfg.deviceId, cfg.location.toString()) {
            // Solo se nel frattempo la share non è cambiata.
            override suspend fun join() = app.shareConfig.update { if (it == cfg) it.copy(deviceId = deviceId) else it }
            override suspend fun <T> use(block: SyncFolder.() -> T): T = SmbStore(cfg).use { SmbSyncFolder(cfg, this).block() }
        }
    }
    // Su Drive anche i punti di visione sono cifrati: raccontano che cosa si guarda.
    private val drive = Place(sealProgress = true, mismatch = { tr("su quella TV scollega e ricollega Google Drive") }) {
        val cfg = app.driveConfig.current()
        val id = app.tv.id()
        if (!cfg.active || !app.googleAuth.available || app.shareConfig.current().active) null else object : Target(id, cfg.deviceId, "Google Drive") {
            override suspend fun join() = app.driveConfig.update { if (it == cfg) it.copy(deviceId = deviceId) else it }
            override suspend fun <T> use(block: SyncFolder.() -> T): T = driveStore(cfg.refreshToken).use(block)
        }
    }
    private var openDrive: Pair<String, DriveStore>? = null
    private fun driveStore(refresh: String): DriveStore = openDrive?.takeIf { it.first == refresh }?.second
        ?: DriveStore(app.http) { renew -> app.googleAuth.accessToken(refresh, renew) }.also { openDrive = refresh to it }

    val status: StateFlow<Status> = share.status
    val driveStatus: StateFlow<Status> = drive.status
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

    /** Legge le altre TV, applica le novità e pubblica lo stato di questa. Delle due cartelle lavora solo quella in uso. */
    suspend fun syncNow() { share.syncNow(); drive.syncNow() }
    suspend fun syncShare(): Result<Unit> = share.syncNow()
    suspend fun syncDrive(): Result<Unit> = drive.syncNow()
    /** Dimentica una TV, oppure tutte le altre, nella cartella in uso. */
    suspend fun forgetOthers(id: String? = null): Result<Int> = (if (onDrive()) drive else share).forgetOthers(id)
    suspend fun active(): Boolean = app.shareConfig.current().active || onDrive()
    /** Le TV si allineano con Drive e non con la share: niente registrazioni. */
    suspend fun onDrive(): Boolean = app.driveConfig.current().active && !app.shareConfig.current().active

    /** Pubblica subito lo stato di questa TV (es. quando l'app va in secondo piano). */
    suspend fun push(settings: Boolean = true, progress: Boolean = true) { share.push(settings, progress); drive.push(settings, progress) }

    private inner class Place(private val sealProgress: Boolean, private val mismatch: () -> String, private val target: suspend () -> Target?) {
        private val _status = MutableStateFlow(Status())
        val status: StateFlow<Status> = _status
        private val mutex = Mutex()
        /** Perché l'ultima lettura delle altre TV è fallita: pubblicare i propri file non basta a dire che va tutto bene. */
        private var readError: String? = null

        suspend fun syncNow(): Result<Unit> = mutex.withLock {
            val cfg = target() ?: run { _status.value = Status(); return Result.success(Unit) }
            _status.value = _status.value.copy(state = State.SYNCING)
            var warning: String? = null
            var oldName: String? = null
            val days = app.settings.current().forgetDays
            runCatching {
                cfg.use {
                    var names = list()
                    // Le TV che non si fanno vive da troppo tempo vengono dimenticate prima di leggere il resto.
                    if (days > 0) {
                        val gone = forget(names, cfg.mine, System.currentTimeMillis() - days * DAY)
                        if (gone.isNotEmpty()) {
                            Log.i(TAG, "Dimenticate ${gone.size} TV non usate da $days giorni: ${gone.joinToString { it.name }}")
                            names = list()
                        }
                    }
                    // I propri file non servono, tranne la prima volta.
                    if (cfg.joined) names = names.filter { deviceIdOf(it) != cfg.deviceId }
                    val unreadable = mutableListOf<String>()
                    val secureFiles = names.filter { it.startsWith(SECURE_PREFIX) && it.endsWith(".json") }
                        .mapNotNull { n -> read(n)?.let { b -> runCatching { json.decodeFromString<SecureSettingsFile>(b.decodeToString()) }.getOrNull() } }
                    val secure = secureFiles
                        .mapNotNull { f ->
                            runCatching { json.decodeFromString<SettingsFile>(open(f.sealed).decodeToString()) }
                                .onFailure { Log.w(TAG, "Impostazioni di ${f.deviceName} non decifrabili: ${it.javaClass.simpleName}") }
                                .getOrElse { if (f.deviceId !in cfg.mine) unreadable += f.deviceName; null }
                        }
                    // TV con una versione precedente: file in chiaro, letto finché non si aggiorna.
                    val legacy = names.filter { it.startsWith("settings-") && it.endsWith(".json") }
                        .mapNotNull { n -> read(n)?.let { b -> runCatching { json.decodeFromString<SettingsFile>(b.decodeToString()) }.getOrNull() } }
                        .filter { l -> secure.none { it.deviceId == l.deviceId } }
                    warning = unreadable.takeIf { it.isNotEmpty() }?.let {
                        tr("Impostazioni di {0} non leggibili: {1}", it.joinToString(), mismatch())
                    }
                    val others = secure + legacy
                    val remoteProgress = names.filter { it.startsWith("progress-") && it.endsWith(".json") }
                        .mapNotNull { n -> read(n)?.let { b -> progressOf(b) } }
                    val devices = devicesOf(
                        secureFiles.map { Triple(it.deviceId, it.deviceName, it.updatedAt) } + legacy.map { Triple(it.deviceId, it.deviceName, it.updatedAt) },
                        remoteProgress,
                    ).filter { it.id !in cfg.mine }
                    if (!cfg.joined) oldName = secureFiles.firstOrNull { it.deviceId == cfg.deviceId }?.deviceName
                    Triple(others, remoteProgress, devices)
                }.let { (others, remoteProgress, devices) ->
                    applySettings(others.map { it.settings })
                    applyProgress(remoteProgress.flatMap { it.items })
                    _status.value = _status.value.copy(devices = devices, warning = warning, lastRead = System.currentTimeMillis())
                }
                oldName?.let { app.tv.recoverName(it) }
                writeOwn(cfg, settings = true, progress = true)
                if (!cfg.joined) {
                    // Da qui la TV usa il codice nuovo: i file con quello vecchio la farebbero comparire due volte.
                    cfg.use { list().filter { deviceIdOf(it) == cfg.previousId }.forEach { delete(it) } }
                    cfg.join()
                }
            }.onSuccess {
                readError = null
                _status.value = _status.value.copy(state = State.OK, message = null, lastSync = System.currentTimeMillis())
            }.onFailure { e ->
                readError = e.message ?: tr("Errore sconosciuto")
                Log.w(TAG, "Sincronizzazione non riuscita: ${e.message}")
                _status.value = _status.value.copy(state = State.ERROR, message = readError)
            }
        }

        /**
         * Dimentica subito una TV ([id]) o tutte le altre: se ne cancellano i file. Quelle ancora in uso
         * ricompaiono alla loro prossima sincronizzazione senza perdere nulla (riscrivono tutto ciò che hanno).
         */
        suspend fun forgetOthers(id: String?): Result<Int> = mutex.withLock {
            val cfg = target() ?: return@withLock Result.success(0)
            runCatching {
                cfg.use { forget(list().filter { id == null || deviceIdOf(it) == id }, cfg.mine, Long.MAX_VALUE) }.size
            }.onSuccess { n ->
                Log.i(TAG, "Dimenticate a mano $n TV")
                _status.value = _status.value.copy(devices = if (id == null) emptyList() else _status.value.devices.filter { it.id != id }, warning = null)
            }
        }

        /**
         * Cancella i file delle altre TV viste l'ultima volta prima di [before]. I file illeggibili (rovinati)
         * si giudicano dalla data in cui sono stati scritti.
         */
        private fun SyncFolder.forget(names: List<String>, mine: Set<String>, before: Long): List<Device> {
            val byId = names.mapNotNull { n -> deviceIdOf(n)?.let { it to n } }.filter { it.first !in mine }.groupBy({ it.first }, { it.second })
            val gone = mutableListOf<Device>()
            for ((id, files) in byId) {
                var name = id.take(8)
                var last = 0L
                for (f in files) {
                    val bytes = read(f) ?: continue
                    val text = bytes.decodeToString()
                    val meta = runCatching { json.decodeFromString<FileMeta>(text) }.getOrNull()
                    meta?.deviceName?.let { name = it }
                    last = maxOf(last, meta?.updatedAt ?: modified(f))
                }
                if (last < before) {
                    files.forEach { delete(it) }
                    gone += Device(id, name, last)
                }
            }
            return gone
        }

        suspend fun push(settings: Boolean, progress: Boolean) {
            val t = target() ?: return
            if (t.joined) publish(settings, progress) else syncNow() // la prima volta si legge prima di scrivere
        }

        private suspend fun publish(settings: Boolean, progress: Boolean) = mutex.withLock {
            val cfg = target()?.takeIf { it.joined } ?: return@withLock
            runCatching { writeOwn(cfg, settings, progress) }
                .onSuccess {
                    val failed = readError
                    _status.value = if (failed == null) _status.value.copy(state = State.OK, message = null, lastSync = System.currentTimeMillis())
                    else _status.value.copy(state = State.ERROR, message = tr("Le novità delle altre TV non sono arrivate: {0}", failed))
                }
                .onFailure { e ->
                    Log.w(TAG, "Pubblicazione non riuscita: ${e.message}")
                    _status.value = _status.value.copy(state = State.ERROR, message = e.message)
                }
        }

        /** Punti di visione di una TV, in chiaro o cifrati; null se il file è rovinato o ha un'altra chiave. */
        private fun SyncFolder.progressOf(b: ByteArray): ProgressFile? {
            val text = b.decodeToString()
            return runCatching { json.decodeFromString<ProgressFile>(text) }.getOrNull()
                ?: runCatching { json.decodeFromString<ProgressFile>(open(json.decodeFromString<SecureSettingsFile>(text).sealed).decodeToString()) }.getOrNull()
        }

        private suspend fun writeOwn(cfg: Target, settings: Boolean, progress: Boolean) {
            val now = System.currentTimeMillis()
            val name = app.tv.currentName()
            val s = if (settings) json.encodeToString(SettingsFile(cfg.deviceId, name, now, app.settings.current())).encodeToByteArray() else null
            val p = if (progress) json.encodeToString(ProgressFile(cfg.deviceId, now, app.userDb.user().recentProgress(MAX_ITEMS).map { it.toItem() })).encodeToByteArray() else null
            cfg.use {
                fun sealed(b: ByteArray) = json.encodeToString(SecureSettingsFile(cfg.deviceId, name, now, seal(b))).encodeToByteArray()
                s?.let {
                    write("$SECURE_PREFIX${cfg.deviceId}.json", sealed(it))
                    // Il file in chiaro delle versioni precedenti non deve restare sulla share.
                    delete("settings-${cfg.deviceId}.json")
                }
                p?.let { write("progress-${cfg.deviceId}.json", if (sealProgress) sealed(it) else it) }
            }
            _status.value = _status.value.copy(lastWrite = System.currentTimeMillis())
            Log.i(TAG, "Pubblicato su ${cfg.label}: ${listOfNotNull(s?.let { "impostazioni" }, p?.let { "punti di visione" }).joinToString(" e ")}")
        }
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
        val local = newest.keys.chunked(500).flatMap { dao.progressFor(it) } // fino ad Android 10 SQLite accetta 999 valori per volta
            .associateBy { it.itemId }
        var n = 0
        for ((id, item) in newest) {
            val l = local[id]
            if (l == null || item.updatedAt > l.updatedAt) { dao.upsertProgress(item.toEntity()); n++ }
        }
        if (n > 0) Log.i(TAG, "Punti di visione aggiornati da altre TV: $n")
        com.iptvapp.tv.data.watch.localProgress(app, dao.recentProgress(MAX_ITEMS))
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
            "favoriteGroups" to { a, b -> a.copy(favoriteGroups = b.favoriteGroups) },
            "watchlist" to { a, b -> a.copy(watchlist = b.watchlist) },
            "groupOrder" to { a, b -> a.copy(groupOrder = b.groupOrder) },
            "channelOrder" to { a, b -> a.copy(channelOrder = b.channelOrder) },
            "guideAllFirst" to { a, b -> a.copy(guideAllFirst = b.guideAllFirst) },
            "guideHidden" to { a, b -> a.copy(guideHidden = b.guideHidden) },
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
            "themeMode" to { a, b -> a.copy(themeMode = b.themeMode) },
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
