package com.iptvapp.tv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.iptvapp.tv.data.db.AppDatabase
import com.iptvapp.tv.data.settings.SettingsRepository
import com.iptvapp.tv.data.source.SourceImporter
import com.iptvapp.tv.data.user.UserDatabase
import com.iptvapp.tv.data.epg.EpgDatabase
import com.iptvapp.tv.data.epg.EpgImporter
import com.iptvapp.tv.data.meta.MetaDatabase
import com.iptvapp.tv.data.sync.ShareConfigRepository
import com.iptvapp.tv.data.sync.SyncManager
import com.iptvapp.tv.data.meta.MetaRepository
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.work.Refresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import com.iptvapp.tv.data.settings.AppSettings
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import okhttp3.OkHttpClient
import com.iptvapp.tv.i18n.Lang
import java.util.concurrent.TimeUnit

/** Contenitore delle dipendenze dell'app (niente framework di DI: è piccola e deve avviarsi veloce). */
class IptvApp : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val nord: com.iptvapp.tv.data.vpn.NordVpn by lazy { com.iptvapp.tv.data.vpn.NordVpn(this) }

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(nord.gate) // con «Avvia NordVPN» acceso, nulla parte prima della VPN
            .build()
    }
    val db: AppDatabase by lazy { AppDatabase.create(this) }
    val userDb: UserDatabase by lazy { UserDatabase.create(this) }
    val epgDb: EpgDatabase by lazy { EpgDatabase.create(this) }
    val tv: com.iptvapp.tv.data.sync.TvIdentity by lazy { com.iptvapp.tv.data.sync.TvIdentity(this) }
    val shareConfig: ShareConfigRepository by lazy { ShareConfigRepository(this) }
    val driveConfig: com.iptvapp.tv.data.sync.DriveConfigRepository by lazy { com.iptvapp.tv.data.sync.DriveConfigRepository(this) }
    val googleAuth: com.iptvapp.tv.data.sync.GoogleAuth by lazy { com.iptvapp.tv.data.sync.GoogleAuth(http, BuildConfig.GOOGLE_CLIENT_ID, BuildConfig.GOOGLE_CLIENT_SECRET) }
    val sync: SyncManager by lazy { SyncManager(this) }
    val updater: com.iptvapp.tv.data.update.Updater by lazy { com.iptvapp.tv.data.update.Updater(this) }
    val whatsNew: com.iptvapp.tv.data.update.WhatsNew by lazy { com.iptvapp.tv.data.update.WhatsNew(this) }
    val launcherInstaller: com.iptvapp.tv.data.update.LauncherInstaller by lazy { com.iptvapp.tv.data.update.LauncherInstaller(this) }
    val metaDb: MetaDatabase by lazy { MetaDatabase.create(this) }
    val meta: MetaRepository by lazy { MetaRepository(this) }
    val epgImporter: EpgImporter by lazy { EpgImporter(epgDb, http, cacheDir, shareCache) }
    val idle = com.iptvapp.tv.data.power.IdleTracker()
    /** Procedura guidata del primo avvio in corso (non si salva: riaprendo l'app con una playlist si va alla Home). */
    val wizardActive = androidx.compose.runtime.mutableStateOf(false)
    val sleepTimer: com.iptvapp.tv.data.power.SleepTimer by lazy { com.iptvapp.tv.data.power.SleepTimer(this, appScope) }
    val recordings: com.iptvapp.tv.data.rec.Recordings by lazy { com.iptvapp.tv.data.rec.Recordings(this) }
    val reminders: com.iptvapp.tv.data.reminder.Reminders by lazy { com.iptvapp.tv.data.reminder.Reminders(this) }
    val weather: com.iptvapp.tv.data.weather.WeatherClient by lazy { com.iptvapp.tv.data.weather.WeatherClient(http) }

    /**
     * Da aprire sull'ultimo canale live: all'avvio dell'app e dopo uno standby (schermo spento),
     * come quando si accende la TV. Lo consuma la navigazione appena l'app è in primo piano.
     */
    val openLiveOnStart = kotlinx.coroutines.flow.MutableStateFlow(true)
    /** Contenuto scelto dalla riga "Continua a guardare" della Home della TV: lo consuma la navigazione. */
    val openFromHome = kotlinx.coroutines.flow.MutableStateFlow<com.iptvapp.tv.data.home.HomeLink?>(null)
    val homeRow: com.iptvapp.tv.data.home.HomeRow by lazy { com.iptvapp.tv.data.home.HomeRow(this) }

    /** URL della guida per una sorgente: quello scelto dall'utente, altrimenti quello indicato dalla playlist/server. */
    suspend fun epgUrlFor(source: Source): String? =
        source.epgUrl.ifBlank { db.content().state(source.id)?.detectedEpgUrl.orEmpty() }.trim().ifBlank { null }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
    val shareCache: com.iptvapp.tv.data.sync.ShareCache by lazy { com.iptvapp.tv.data.sync.ShareCache(this) }
    val importer: SourceImporter by lazy { SourceImporter(db, http, cacheDir, shareCache) }

    /** Ultime impostazioni lette, sempre disponibili in modo sincrono per l'interfaccia. */
    val settingsState: StateFlow<AppSettings> by lazy { settings.settings.stateIn(appScope, SharingStarted.Eagerly, AppSettings()) }
    /** Colori da mostrare: seguono il tema scelto e, in automatico, il sole. */
    val palette: StateFlow<com.iptvapp.tv.ui.theme.Palette> by lazy {
        com.iptvapp.tv.ui.theme.Palettes.flow(settings.settings).stateIn(appScope, SharingStarted.Eagerly, com.iptvapp.tv.ui.theme.Palettes.resolve(settingsState.value, day = false))
    }

    /** Con la scelta «Come la TV» la lingua può cambiare mentre l'app è chiusa o in secondo piano. */
    fun updateLanguage() {
        val changed = Lang.start(this)
        if (changed) languageChanged()
        firstRunLanguages()
    }

    fun setLanguage(choice: String) {
        if (Lang.set(this, choice)) languageChanged()
        firstRunLanguages()
    }

    /** Alla prima installazione audio e sottotitoli seguono la lingua dell'app. Senza ora di modifica: valgono
     *  solo finché non li sceglie qualcuno, qui o su un'altra TV. Chi aggiorna non passa mai di qui. */
    private fun firstRunLanguages() {
        if (!Lang.firstRun) return
        val lang = Lang.code
        appScope.launch {
            val s = settings.current()
            if (s.audioLang != lang && "audioLang" !in s.stamps && "subtitles" !in s.stamps) settings.replaceFromSync(s.copy(audioLang = lang, subtitles = lang))
        }
    }

    private fun languageChanged() {
        whatsNew.languageChanged()
        appScope.launch { meta.clear(); homeRow.publish() } // trame e generi si riscaricano nella lingua nuova
    }

    override fun onCreate() {
        super.onCreate()
        com.iptvapp.tv.data.diag.EventLog.start(this)
        updateLanguage() // prima di tutto ciò che mostra o pubblica testi
        settingsState // inizia subito a leggere le impostazioni
        sync.start() // impostazioni e punti di visione dalla share (se configurata)
        homeRow.start()
        com.iptvapp.tv.data.home.Suite.start(this) // avvisa TiVì Launcher quando cambia ciò che mostra
        // Registrazioni: riprende quelle interrotte e ripunta la sveglia della prossima.
        appScope.launch { recordings.expandSeries(); com.iptvapp.tv.data.rec.RecorderService.check(this@IptvApp) }
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) { openLiveOnStart.value = true }
        }, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF))
        // Ripianifica l'aggiornamento automatico ogni volta che cambia l'intervallo.
        appScope.launch {
            settings.settings.map { it.refreshHours }.distinctUntilChanged().collect { Refresh.schedulePeriodic(this@IptvApp, it) }
        }
        // Canali o gruppi che ricompaiono (anche da un'altra TV): la loro guida non era stata salvata.
        appScope.launch {
            var prev: Triple<Set<String>, Set<String>, Boolean>? = null
            var pending = false
            settings.settings.map { Triple(it.hiddenGroups, it.hiddenChannels, it.hideAdult) }.distinctUntilChanged().collectLatest { cur ->
                val p = prev
                prev = cur
                if (p != null && ((p.first - cur.first).isNotEmpty() || (p.second - cur.second).isNotEmpty() || (p.third && !cur.third))) pending = true
                if (!pending) return@collectLatest
                delay(15_000) // più modifiche di fila: un solo aggiornamento
                pending = false
                val src = settings.current().activeSource ?: return@collectLatest
                if (epgUrlFor(src) != null) Refresh.runNow(this@IptvApp, epgOnly = true, queue = true)
            }
        }
        // Preferiti salvati con i codici di una volta, anche appena arrivati da un'altra TV.
        appScope.launch {
            settings.settings.map { Triple(it.favorites, it.hiddenChannels, it.channelOrder) }.distinctUntilChanged().collectLatest {
                delay(10_000)
                runCatching { com.iptvapp.tv.data.source.LegacyIds.repair(this@IptvApp) }
            }
        }
        // All'avvio, se i dati sono più vecchi dell'intervallo, aggiorna subito in background.
        appScope.launch {
            val s = settings.current()
            val src = s.activeSource ?: return@launch
            val state = db.content().state(src.id)
            val last = state?.lastRefresh ?: 0L
            val maxAge = TimeUnit.HOURS.toMillis(s.refreshHours.coerceAtLeast(1).toLong())
            val now = System.currentTimeMillis()
            // Senza dati (anche dopo un cambio di struttura del database) si scarica comunque,
            // pure con l'aggiornamento automatico spento: altrimenti l'app resterebbe vuota.
            if (state == null || com.iptvapp.tv.data.source.LegacyIds.needsRefresh(this@IptvApp, src) || (s.refreshHours > 0 && now - last > maxAge)) { Refresh.runNow(this@IptvApp); return@launch }
            // Playlist recente ma guida mancante o vecchia: si aggiorna solo la guida.
            val epg = epgDb.epg().state(src.id)
            if (epgUrlFor(src) != null && (epg == null || epg.url != epgUrlFor(src) || now - epg.lastRefresh > maxAge)) Refresh.runNow(this@IptvApp, epgOnly = true)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(200L * 1024 * 1024).build() }
            .crossfade(false)
            .build()
}

val Context.app: IptvApp get() = applicationContext as IptvApp
