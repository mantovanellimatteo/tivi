package com.iptvapp.tv.data.home

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.meta.TitleCleaner
import com.iptvapp.tv.data.settings.LauncherValue
import com.iptvapp.tv.ui.main.favoriteChannels
import com.iptvapp.tv.ui.main.visibleRecentVod
import com.iptvapp.tv.ui.theme.Palettes
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import com.iptvapp.tv.data.home.Suite.LAUNCHER
import com.iptvapp.tv.data.home.Suite.LAUNCHER_KEY

/**
 * Ciò che TiVì condivide con TiVì Launcher: tema, canali preferiti con il programma in onda, ultime aggiunte
 * (per il salvaschermo) e la share, su cui il launcher replica le proprie impostazioni senza conoscerne l'indirizzo
 * né la password. Mai gli indirizzi dei flussi, che contengono le credenziali: solo collegamenti tivi://.
 */
object Suite {
    const val AUTHORITY = "com.iptvapp.tv.suite"
    private val SETTINGS: Uri = Uri.parse("content://$AUTHORITY/settings")
    private val CHANNELS: Uri = Uri.parse("content://$AUTHORITY/channels")

    const val LAUNCHER = "com.iptvapp.launcher"
    /** SHA-256 del certificato con cui è firmato TiVì Launcher. */
    internal val LAUNCHER_KEY = "6A9774BDB6236D69995DD75055803A4C992DEA74FEB40FCE0FE7F4FCE2A1D9F7".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun isLauncherKey(certificate: ByteArray) = MessageDigest.getInstance("SHA-256").digest(certificate).contentEquals(LAUNCHER_KEY)

    fun start(app: IptvApp) {
        fun notify(uri: Uri) = app.contentResolver.notifyChange(uri, null)
        app.appScope.launch {
            combine(app.settings.settings, app.palette) { s, p -> listOf(s.theme, s.themeMode, p.isLight, s.launcher) }.distinctUntilChanged().drop(1).collect { notify(SETTINGS) }
        }
        app.appScope.launch {
            app.settings.settings.map { listOf(it.favorites, it.hiddenGroups, it.hiddenChannels, it.activeSourceId) }.distinctUntilChanged().drop(1).collect { notify(CHANNELS) }
        }
    }
}

class SuiteProvider : ContentProvider() {
    private val app get() = context!!.applicationContext as IptvApp
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!fromLauncher()) throw SecurityException("Riservato a TiVì Launcher")
        val id = Binder.clearCallingIdentity()
        try {
            return runBlocking {
                when (method) {
                    "state" -> state()
                    "theme" -> {
                        if (Palettes.all.any { it.id == arg } && app.settings.current().theme != arg) app.settings.setTheme(arg!!)
                        state()
                    }
                    // Chiaro, scuro o automatico: vale per il tema in uso, anche se è salvato con un id vecchio.
                    "themeMode" -> {
                        val s = app.settings.current()
                        if (arg in Palettes.MODES && arg != Palettes.modeOf(s)) app.settings.setThemeMode(Palettes.idOf(s.theme), arg!!)
                        state()
                    }
                    "merge" -> {
                        app.settings.mergeLauncher(json.decodeFromString<Map<String, LauncherValue>>(arg ?: "{}"))
                        state()
                    }
                    // Dentro la chiamata: finita quella, il sistema può congelare il processo a metà del lavoro.
                    "sync" -> {
                        if (app.sync.active()) withTimeoutOrNull(60_000) { app.sync.syncNow() }
                        state()
                    }
                    "channels" -> Bundle().apply { putString("items", channels().toString()) }
                    "recent" -> Bundle().apply { putString("items", recent().toString()) }
                    else -> null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "$method non riuscito: ${e.javaClass.simpleName}")
            return null
        } finally {
            Binder.restoreCallingIdentity(id)
        }
    }

    private suspend fun state(): Bundle {
        val s = app.settings.current()
        return Bundle().apply {
            putInt("api", 1)
            putString("theme", Palettes.idOf(s.theme))
            // Temi Material: modo scelto e versione mostrata adesso (in automatico cambia col sole).
            putString("themeMode", Palettes.modeOf(s))
            putBoolean("themeLight", Palettes.now(s).isLight)
            // Temi che questa versione conosce: il launcher offre solo questi.
            putString("themes", Palettes.all.joinToString(",") { it.id })
            putBoolean("share", app.sync.active()) // anche con Google Drive: le impostazioni passano da una TV all'altra
            putString("launcher", json.encodeToString(s.launcher))
        }
    }

    /** Preferiti nell'ordine scelto; senza preferiti, gli ultimi canali visti. */
    private suspend fun channels(): JSONArray {
        // Come per la riga della Home: i contenuti per adulti non escono mai dall'app.
        val s = app.settings.current().copy(hideAdult = true)
        val src = s.activeSource ?: return JSONArray()
        val dao = app.db.content()
        fun shown(c: ChannelEntity) = c.sourceId == src.id && !s.isGroupHidden(ContentKind.LIVE, c.groupName) && s.isChannelVisible(c.id, c.name)
        val list = dao.favoriteChannels(s).filter(::shown).ifEmpty {
            val seen = app.userDb.user().history(30).map { it.channelId }
            val byId = dao.channelsByIds(seen).associateBy { it.id }
            seen.mapNotNull { byId[it] }.filter(::shown)
        }.take(MAX_CHANNELS)
        val now = System.currentTimeMillis()
        val onAir = if (list.isEmpty()) emptyMap() else app.epgDb.epg().current(list.map { it.id }, now).associateBy { it.channelId }
        return JSONArray(list.map { c ->
            val p = onAir[c.id]
            JSONObject().put("link", HomeLink(true, c.id).uri).put("name", c.name).put("logo", HomeRow.safeImage(c.logo, src))
                .put("title", p?.title).put("start", p?.start ?: 0L).put("stop", p?.stop ?: 0L)
        })
    }

    /** Ultime aggiunte, film e serie alternati, come nel salvaschermo di TiVì. */
    private suspend fun recent(): JSONArray {
        val s = app.settings.current().copy(hideAdult = true)
        val src = s.activeSource ?: return JSONArray()
        val dao = app.db.content()
        val films = dao.visibleRecentVod(src.id, ContentKind.MOVIE, MAX_RECENT, s) { !it.poster.isNullOrBlank() }
        val series = dao.visibleRecentVod(src.id, ContentKind.SERIES, MAX_RECENT, s) { !it.poster.isNullOrBlank() }
        val items = (0 until maxOf(films.size, series.size)).flatMap { listOfNotNull(films.getOrNull(it), series.getOrNull(it)) }
        // Le schede che mancano si cercano per pochi secondi: le altre arriveranno alla prossima richiesta.
        withTimeoutOrNull(6_000) { items.forEach { if (app.meta.cached(it.id) == null) runCatching { app.meta.forVod(it) } } }
        return JSONArray(items.map { describe(it, app.meta.cached(it.id), src) })
    }

    private fun describe(v: VodEntity, m: com.iptvapp.tv.data.meta.MetaEntity?, src: com.iptvapp.tv.data.settings.Source) = JSONObject()
        .put("series", v.kind == ContentKind.SERIES)
        .put("title", m?.title ?: TitleCleaner.display(v.name))
        .put("rating", (m?.tmdbRating?.takeIf { it > 0 } ?: v.rating?.takeIf { it > 0 })?.toDouble())
        .put("year", m?.year ?: v.year)
        .put("seasons", m?.seasons).put("minutes", m?.runtimeMin)
        .put("genres", m?.genres?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", "))
        .put("tagline", m?.tagline)
        .put("backdrop", HomeRow.safeImage(m?.backdrop, src))
        .put("poster", HomeRow.safeImage(m?.poster, src) ?: HomeRow.safeImage(v.poster, src))

    /** Chi chiama è TiVì Launcher, firmato con la sua chiave: il solo nome del pacchetto si potrebbe imitare. */
    private fun fromLauncher(): Boolean {
        val pm = context!!.packageManager
        if (pm.getPackagesForUid(Binder.getCallingUid())?.contains(LAUNCHER) != true) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pm.hasSigningCertificate(LAUNCHER, LAUNCHER_KEY, PackageManager.CERT_INPUT_SHA256)
            else @Suppress("DEPRECATION") pm.getPackageInfo(LAUNCHER, PackageManager.GET_SIGNATURES).signatures.orEmpty()
                .let { it.size == 1 && Suite.isLauncherKey(it[0].toByteArray()) }
        } catch (e: PackageManager.NameNotFoundException) { false }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    private companion object {
        const val TAG = "IptvSuite"
        const val MAX_CHANNELS = 12
        const val MAX_RECENT = 12
    }
}
