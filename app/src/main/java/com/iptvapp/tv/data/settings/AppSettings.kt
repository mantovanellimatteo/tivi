package com.iptvapp.tv.data.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class SourceKind { M3U, XTREAM }

/** Località del meteo, già risolta in coordinate (nome da mostrare, es. "Bologna, Emilia-Romagna"). */
@Serializable
data class WeatherPlace(val name: String, val lat: Double, val lon: Double)

@Serializable
data class Source(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: SourceKind,
    /** M3U: URL completo della playlist. Xtream: URL del server (es. http://host:8080). */
    val url: String,
    val username: String = "",
    val password: String = "",
    /** Guida TV XMLTV. Vuoto = usa quella indicata dalla playlist / dal server. */
    val epgUrl: String = "",
    val userAgent: String = "",
)

/**
 * Tutte le impostazioni condivisibili. Ogni modifica registra in [stamps] quando è avvenuta
 * per campo: serve a unire le modifiche fatte da TV diverse sulla share.
 */
@Serializable
data class AppSettings(
    val sources: List<Source> = emptyList(),
    val activeSourceId: String? = null,
    /** Aggiornamento automatico di playlist e guida, in ore. 0 = disattivato. */
    val refreshHours: Int = 12,
    /** Gruppi nascosti, come "tipo:nome" (tipo = ContentKind: 0 live, 1 film, 2 serie). */
    val hiddenGroups: Set<String> = emptySet(),
    /** Id dei canali nascosti. */
    val hiddenChannels: Set<String> = emptySet(),
    /** Chiave TMDB (copertine, trame, cast, trailer) e OMDb (voti IMDb/Rotten Tomatoes), facoltative. */
    val tmdbKey: String = "",
    val omdbKey: String = "",
    /** Canali live preferiti, nell'ordine scelto (gruppo "Preferiti", mostrato per primo). */
    val favorites: List<String> = emptyList(),
    /** Gruppi di canali e categorie di film e serie preferiti, come "tipo:nome": restano gruppi, ma stanno in testa alla loro sezione e all'elenco canali del lettore (non nella guida). */
    val favoriteGroups: List<String> = emptyList(),
    /** Film e serie "da guardare" (id dei contenuti), dal più vecchio al più recente. */
    val watchlist: List<String> = emptyList(),
    /** Ordine scelto dei gruppi: tipo (ContentKind, come testo) → nomi. I gruppi non elencati seguono nell'ordine della playlist. */
    val groupOrder: Map<String, List<String>> = emptyMap(),
    /** Ordine scelto dei canali live: nome del gruppo → id dei canali. */
    val channelOrder: Map<String, List<String>> = emptyMap(),
    /** Guida TV: «Tutti i canali» prima di «Preferiti» (di norma il contrario). */
    val guideAllFirst: Boolean = false,
    /** Guida TV: capsule spente fra [GUIDE_ALL] e [GUIDE_FAVORITES]; restano in fila, grigie. */
    val guideHidden: Set<String> = emptySet(),
    /** Nasconde i canali il cui nome inizia con un trattino (molte liste li usano come separatori). */
    val hideDashChannels: Boolean = false,
    /** Nasconde i gruppi per adulti (nome con XXX, adult, porn, 18+…) di canali, film e serie. */
    val hideAdult: Boolean = true,
    /** Tema (id di Palettes; le versioni vecchie ne avevano altri, vedi Palettes.idOf). */
    val theme: String = "viola",
    /** Temi Material: "light", "dark" o "auto" (chiaro col sole). Vuoto = mai scelto. */
    val themeMode: String = "",
    /** All'apertura dell'app (e dopo lo standby) si riparte dall'ultimo canale live visto. */
    val openLastChannel: Boolean = true,
    /** Salvaschermo nei menu dopo questi minuti senza usare il telecomando. 0 = mai. */
    val screensaverMinutes: Int = 5,
    /** Località per il meteo del salvaschermo (vuota = niente meteo). */
    val weather: WeatherPlace? = null,
    /** Flussi che l'abbonamento permette insieme (visione + registrazioni). */
    val recConnections: Int = 1,
    /** Margini delle registrazioni programmate, in minuti: prima dell'inizio e dopo la fine. */
    val recBefore: Int = 2,
    val recAfter: Int = 5,
    /** Le altre TV che non si collegano alla share da questi giorni vengono dimenticate (file cancellati). */
    val forgetDays: Int = 60,
    /** Lingua audio preferita: "it", "en" oppure "orig" (quella indicata dal flusso). */
    val audioLang: String = "it",
    /** Sottotitoli: "off" (solo quelli forzati), "it", "en" (dalla 1.0: le versioni prima lo leggono come "it"), "it_en" (italiano, altrimenti inglese). */
    val subtitles: String = "it",
    // ── Solo su questa TV (non sincronizzati: dipendono dalla sua connessione) ──
    /** Buffer del player: "auto", "short", "normal", "large". */
    val bufferMode: String = "auto",
    /** Ultima misura della connessione verso il server dei flussi. */
    val netResult: com.iptvapp.tv.data.net.NetResult? = null,
    /** Fino a quando il buffer automatico resta ampio dopo blocchi ripetuti durante la visione. */
    val bufferBoostUntil: Long = 0,
    /** Guida TV: anteprima in diretta del canale a fuoco (da spegnere sulle TV lente) e con audio. */
    val guidePreview: Boolean = true,
    val guidePreviewAudio: Boolean = false,
    /** Ultimo canale, film e serie iniziati nella riga "Continua a guardare" della schermata Home della TV. */
    val homeRow: Boolean = true,
    // ── TiVì Launcher (sincronizzate) ──
    /** Impostazioni di TiVì Launcher, che usa la share attraverso quest'app (vedi SuiteProvider). Qui non si interpretano. */
    val launcher: Map<String, LauncherValue> = emptyMap(),
    val stamps: Map<String, Long> = emptyMap(),
) {
    val activeSource: Source? get() = sources.firstOrNull { it.id == activeSourceId } ?: sources.firstOrNull()

    fun isGroupHidden(kind: Int, name: String) = groupKey(kind, name) in hiddenGroups || isAdultGroup(name)
    /** Gruppo escluso dal filtro "contenuti per adulti". */
    fun isAdultGroup(name: String) = hideAdult && ADULT.containsMatchIn(name)
    fun isChannelHidden(id: String) = id in hiddenChannels
    fun isFavorite(id: String) = id in favorites
    fun isGroupFavorite(kind: Int, name: String) = groupKey(kind, name) in favoriteGroups
    /** Canale escluso dal filtro "inizia con un trattino". */
    fun isDashChannel(name: String) = hideDashChannels && name.trimStart().startsWith("-")
    /** Visibile come singolo canale (il gruppo nascosto si controlla a parte). */
    fun isChannelVisible(id: String, name: String) = !isChannelHidden(id) && !isDashChannel(name)

    /**
     * Gruppi nell'ordine scelto; quelli mai spostati seguono nell'ordine originale.
     * [favoritesFirst]: quelli preferiti in testa (non dove si sceglie l'ordine).
     */
    fun <T> sortGroups(kind: Int, list: List<T>, favoritesFirst: Boolean = true, name: (T) -> String): List<T> {
        val pos = groupOrder[kind.toString()].orEmpty().withIndex().associate { (i, n) -> n to i }
        val sorted = if (pos.isEmpty()) list else list.sortedBy { pos[name(it)] ?: Int.MAX_VALUE }
        return if (favoritesFirst && favoriteGroups.isNotEmpty()) sorted.sortedByDescending { isGroupFavorite(kind, name(it)) } else sorted
    }

    /** Canali nell'ordine scelto: prima per gruppo (ordine dei gruppi live), poi dentro al gruppo. */
    fun <T> sortChannels(list: List<T>, id: (T) -> String, group: (T) -> String): List<T> {
        if (channelOrder.isEmpty() && groupOrder[LIVE_KEY].isNullOrEmpty()) return list
        val gPos = groupOrder[LIVE_KEY].orEmpty().withIndex().associate { (i, n) -> n to i }
        val cPos = HashMap<String, Map<String, Int>>()
        fun posIn(g: String) = cPos.getOrPut(g) { channelOrder[g].orEmpty().withIndex().associate { (i, c) -> c to i } }
        return list.withIndex().sortedWith(
            compareBy<IndexedValue<T>> { gPos[group(it.value)] ?: Int.MAX_VALUE }
                .thenBy { posIn(group(it.value))[id(it.value)] ?: Int.MAX_VALUE }
                .thenBy { it.index },
        ).map { it.value }
    }

    /** Preferiti nell'ordine scelto. */
    fun <T> sortFavorites(list: List<T>, id: (T) -> String): List<T> {
        val pos = favorites.withIndex().associate { (i, c) -> c to i }
        return list.filter { id(it) in pos }.sortedBy { pos[id(it)] }
    }

    companion object {
        fun groupKey(kind: Int, name: String) = "$kind:$name"
        private val ADULT = Regex("""(?i)\b(xxx|adult[oi]?|adults|porn\w*|erotic\w*|hentai)\b|\b18\s*\+|\+\s*18\b""")
        private const val LIVE_KEY = "0"
        const val GUIDE_ALL = "all"
        const val GUIDE_FAVORITES = "favorites"
    }
}

/** Valore di un'impostazione del launcher (nel suo formato; null = tolta) e quando è stato scelto. */
@Serializable
data class LauncherValue(val value: String? = null, val at: Long = 0)

/** Per ogni impostazione del launcher vince la scelta più recente. */
fun mergeLauncher(local: Map<String, LauncherValue>, remote: Map<String, LauncherValue>): Map<String, LauncherValue> {
    val newer = remote.filter { (k, v) -> v.at > (local[k]?.at ?: 0L) }
    return if (newer.isEmpty()) local else local + newer
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

private object SettingsSerializer : Serializer<AppSettings> {
    override val defaultValue = AppSettings()
    override suspend fun readFrom(input: InputStream): AppSettings = try {
        json.decodeFromString(AppSettings.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("Impostazioni illeggibili", e)
    }
    override suspend fun writeTo(t: AppSettings, output: OutputStream) {
        output.write(json.encodeToString(AppSettings.serializer(), t).encodeToByteArray())
    }
}

class SettingsRepository(context: Context) {
    private val store: DataStore<AppSettings> = DataStoreFactory.create(
        serializer = SettingsSerializer,
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { AppSettings() },
        produceFile = { File(context.filesDir, "settings.json") },
    )

    val settings: Flow<AppSettings> = store.data

    suspend fun current(): AppSettings = store.data.first()

    /** Modifica uno o più campi registrando l'ora di modifica per ciascuno. */
    suspend fun update(vararg fields: String, transform: (AppSettings) -> AppSettings) {
        store.updateData { old ->
            val now = System.currentTimeMillis()
            transform(old).let { it.copy(stamps = it.stamps + fields.associateWith { now }) }
        }
    }

    /** Unisce le impostazioni arrivate da TiVì Launcher e restituisce il risultato. */
    suspend fun mergeLauncher(values: Map<String, LauncherValue>): Map<String, LauncherValue> =
        store.updateData { it.copy(launcher = mergeLauncher(it.launcher, values)) }.launcher

    /** Applica impostazioni già unite con quelle di altre TV, senza toccare le ore di modifica. */
    suspend fun replaceFromSync(merged: AppSettings) { store.updateData { merged } }

    suspend fun upsertSource(source: Source, makeActive: Boolean) = update("sources", "activeSourceId") { s ->
        val list = if (s.sources.any { it.id == source.id }) s.sources.map { if (it.id == source.id) source else it } else s.sources + source
        s.copy(sources = list, activeSourceId = if (makeActive || s.activeSourceId == null) source.id else s.activeSourceId)
    }

    suspend fun setGroupHidden(kind: Int, name: String, hidden: Boolean) = update("hiddenGroups") { s ->
        val k = AppSettings.groupKey(kind, name)
        s.copy(hiddenGroups = if (hidden) s.hiddenGroups + k else s.hiddenGroups - k)
    }

    suspend fun setChannelHidden(id: String, hidden: Boolean) = update("hiddenChannels") { s ->
        s.copy(hiddenChannels = if (hidden) s.hiddenChannels + id else s.hiddenChannels - id)
    }

    suspend fun setFavorite(id: String, favorite: Boolean) = update("favorites") { s ->
        s.copy(favorites = if (favorite) (s.favorites - id) + id else s.favorites - id)
    }
    /** Tutti i canali di un gruppo insieme: quelli nuovi in fondo, nel loro ordine; chi c'era già resta dov'è. */
    suspend fun setFavorites(ids: List<String>, favorite: Boolean) = update("favorites") { s ->
        val set = (if (favorite) s.favorites else ids).toSet()
        s.copy(favorites = if (favorite) s.favorites + ids.filterNot { it in set } else s.favorites.filterNot { it in set })
    }
    suspend fun setGroupFavorite(kind: Int, name: String, favorite: Boolean) = update("favoriteGroups") { s ->
        val k = AppSettings.groupKey(kind, name)
        s.copy(favoriteGroups = if (favorite) (s.favoriteGroups - k) + k else s.favoriteGroups - k)
    }
    suspend fun setFavorites(ids: List<String>) = update("favorites") { it.copy(favorites = ids) }
    suspend fun addToWatchlist(id: String) = update("watchlist") { s -> s.copy(watchlist = (s.watchlist - id) + id) }
    /** Toglie tutti gli id dello stesso titolo (vedi Watchlist.idsFor). */
    suspend fun removeFromWatchlist(ids: Set<String>) = update("watchlist") { s -> s.copy(watchlist = s.watchlist - ids) }
    suspend fun setGroupOrder(kind: Int, names: List<String>) = update("groupOrder") { it.copy(groupOrder = it.groupOrder + (kind.toString() to names)) }
    suspend fun setChannelOrder(group: String, ids: List<String>) = update("channelOrder") { it.copy(channelOrder = it.channelOrder + (group to ids)) }
    suspend fun setGuideAllFirst(first: Boolean) = update("guideAllFirst") { it.copy(guideAllFirst = first) }
    suspend fun setGuideHidden(key: String, hidden: Boolean) = update("guideHidden") { s ->
        s.copy(guideHidden = if (hidden) s.guideHidden + key else s.guideHidden - key)
    }
    suspend fun setHideDashChannels(hide: Boolean) = update("hideDashChannels") { it.copy(hideDashChannels = hide) }
    suspend fun setHideAdult(hide: Boolean) = update("hideAdult") { it.copy(hideAdult = hide) }
    /** Scegliendo il modo, un tema tolto diventa per sempre quello che lo sostituisce ([id]). */
    suspend fun setThemeMode(id: String, mode: String) = update("theme", "themeMode") { it.copy(theme = id, themeMode = mode) }
    /** Chi viene da «Chiaro e azzurro» (tolto) era sul chiaro senza averlo scelto a parte: ci resta. */
    suspend fun setTheme(id: String) = if (current().theme == "azzurro") setThemeMode(id, "light") else update("theme") { it.copy(theme = id) }
    suspend fun setOpenLastChannel(on: Boolean) = update("openLastChannel") { it.copy(openLastChannel = on) }
    suspend fun setScreensaverMinutes(min: Int) = update("screensaverMinutes") { it.copy(screensaverMinutes = min) }
    suspend fun setWeather(place: WeatherPlace?) = update("weather") { it.copy(weather = place) }
    suspend fun setRecConnections(n: Int) = update("recConnections") { it.copy(recConnections = n) }
    suspend fun setAudioLang(lang: String) = update("audioLang") { it.copy(audioLang = lang) }
    suspend fun setSubtitles(mode: String) = update("subtitles") { it.copy(subtitles = mode) }
    suspend fun setBufferMode(mode: String) = update("bufferMode") { it.copy(bufferMode = mode) }
    suspend fun setNetResult(r: com.iptvapp.tv.data.net.NetResult) = update("netResult") { it.copy(netResult = r) }
    suspend fun setBufferBoostUntil(t: Long) = update("bufferBoostUntil") { it.copy(bufferBoostUntil = t) }
    suspend fun setGuidePreview(on: Boolean) = update("guidePreview") { it.copy(guidePreview = on) }
    suspend fun setGuidePreviewAudio(on: Boolean) = update("guidePreviewAudio") { it.copy(guidePreviewAudio = on) }
    suspend fun setHomeRow(on: Boolean) = update("homeRow") { it.copy(homeRow = on) }
    suspend fun setForgetDays(days: Int) = update("forgetDays") { it.copy(forgetDays = days) }
    suspend fun setRecMargins(before: Int, after: Int) = update("recBefore", "recAfter") { it.copy(recBefore = before, recAfter = after) }

    suspend fun removeSource(id: String) = update("sources", "activeSourceId") { s ->
        val list = s.sources.filterNot { it.id == id }
        s.copy(sources = list, activeSourceId = if (s.activeSourceId == id) list.firstOrNull()?.id else s.activeSourceId)
    }
}
