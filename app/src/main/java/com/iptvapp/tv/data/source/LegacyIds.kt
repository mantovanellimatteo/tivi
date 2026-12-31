package com.iptvapp.tv.data.source

import android.content.Context
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.diag.EventLog
import com.iptvapp.tv.data.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException

/**
 * Fino alla 0.9b3 un link Xtream scaricato come playlist M3U (ripiego quando i dati del server non rispondono) dava ai
 * canali un codice ricavato da nome e indirizzo, diverso dal numero del server usato di solito: preferiti, nascosti,
 * ordine e recenti salvati in quel momento non trovavano più i canali. Qui si riportano sul numero del server.
 */
object LegacyIds {
    private const val TAG = "IptvImport"
    private val mutex = Mutex()

    /** Codice che un canale M3U aveva (e ha ancora, se il server non è Xtream). */
    fun channelCode(name: String, url: String) = "m" + Integer.toHexString("$name|$url".hashCode())

    /** Le impostazioni con i codici sostituiti, più i nomi dei campi cambiati. */
    fun replace(s: AppSettings, map: Map<String, String>): Pair<AppSettings, List<String>> {
        fun fix(l: List<String>) = l.map { map[it] ?: it }.distinct()
        val out = s.copy(
            favorites = fix(s.favorites), hiddenChannels = s.hiddenChannels.mapTo(LinkedHashSet()) { map[it] ?: it },
            channelOrder = s.channelOrder.mapValues { fix(it.value) },
        )
        return out to buildList {
            if (out.favorites != s.favorites) add("favorites")
            if (out.hiddenChannels != s.hiddenChannels) add("hiddenChannels")
            if (out.channelOrder != s.channelOrder) add("channelOrder")
        }
    }

    /**
     * I canali salvati hanno ancora i codici di una volta: vanno riscaricati, o i preferiti già convertiti da un'altra TV
     * non si troverebbero. Una volta sola: in una playlist qualche canale può restare senza numero.
     */
    suspend fun needsRefresh(app: IptvApp, src: com.iptvapp.tv.data.settings.Source): Boolean {
        if (src.kind != com.iptvapp.tv.data.settings.SourceKind.M3U || SourceUrls.detectXtream(src.url) == null) return false
        val prefs = app.getSharedPreferences("codici", Context.MODE_PRIVATE)
        if (prefs.getBoolean("letti:${src.id}", false)) return false
        prefs.edit().putBoolean("letti:${src.id}", true).apply()
        return app.db.content().oldCodes(src.id)
    }

    /**
     * Cerca i codici vecchi della sorgente attiva e li sostituisce. La corrispondenza si ricava dalla playlist M3U, che
     * si legge al volo solo se ce ne sono, fermandosi appena trovati tutti; quelli senza riscontro non si ricercano più.
     */
    suspend fun repair(app: IptvApp) = withContext(Dispatchers.IO) {
        if (mutex.isLocked) return@withContext
        mutex.withLock {
            val s = app.settings.current()
            val src = s.activeSource ?: return@withLock
            val login = (if (src.kind == com.iptvapp.tv.data.settings.SourceKind.M3U) SourceUrls.detectXtream(src.url) else null) ?: return@withLock
            val dao = app.db.content()
            if (dao.firstChannels(src.id, 1).isEmpty()) return@withLock
            val user = app.userDb.user()
            val history = user.history(1000)
            val rec = app.recordings.state.value
            val start = "${src.id}:L:"
            val used = s.favorites + s.hiddenChannels + s.channelOrder.values.flatten() + history.map { it.channelId } +
                rec.items.map { it.channelId } + rec.series.map { it.channelId } + app.reminders.items.value.map { it.channelId }
            val old = used.filterTo(HashSet()) { it.startsWith(start + "m") }
            old -= dao.channelsByAnyIds(old.toList()).map { it.id }.toSet()
            val prefs = app.getSharedPreferences("codici", Context.MODE_PRIVATE)
            old -= prefs.getStringSet(src.id, null).orEmpty()
            if (old.isEmpty()) return@withLock

            val found = HashMap<String, String>()
            // Se i canali salvati vengono dalla stessa playlist, basta ricalcolare il codice che avevano.
            dao.allChannels(src.id).forEach { c -> (start + channelCode(c.name, c.url)).let { if (it in old) found[it] = c.id } }
            if (found.size < old.size) try {
                val req = Request.Builder().url(src.url.trim()).apply { if (src.userAgent.isNotBlank()) header("User-Agent", src.userAgent) }.build()
                app.http.newCall(req).await().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    find(resp.body.charStream().buffered(), login, start, old, found)
                }
            } catch (e: IOException) {
                EventLog.w(TAG, "Codici dei canali non recuperati: la playlist non si legge (${e.javaClass.simpleName})")
                return@withLock // si riprova al prossimo aggiornamento
            }
            // Solo verso canali che ci sono davvero.
            val here = dao.channelsByAnyIds(found.values.distinct()).mapTo(HashSet()) { it.id }
            val map = found.filterValues { it in here }
            // Tutto o niente: il cambio dei preferiti fa ripartire chi ci ha chiamato, e fermerebbe il resto a metà.
            withContext(NonCancellable) {
                if (map.isNotEmpty()) {
                    val fields = replace(app.settings.current(), map).second
                    if (fields.isNotEmpty()) app.settings.update(*fields.toTypedArray()) { replace(it, map).first }
                    history.forEach { h ->
                        val id = map[h.channelId] ?: return@forEach
                        if (history.none { it.channelId == id && it.watchedAt >= h.watchedAt }) user.upsertHistory(h.copy(channelId = id))
                        user.removeHistory(h.channelId)
                    }
                    app.recordings.update { r ->
                        r.copy(items = r.items.map { it.copy(channelId = map[it.channelId] ?: it.channelId) }, series = r.series.map { it.copy(channelId = map[it.channelId] ?: it.channelId) })
                    }
                    app.reminders.rename(map)
                }
                prefs.edit().putStringSet(src.id, prefs.getStringSet(src.id, null).orEmpty() + (old - map.keys)).apply()
                EventLog.i(TAG, "Codici dei canali recuperati: ${map.size} su ${old.size}")
            }
        }
    }

    /** Legge la playlist finché non ha trovato tutti i codici in [old]: per ognuno mette in [found] quello nuovo. */
    internal suspend fun find(reader: java.io.BufferedReader, login: SourceUrls.XtreamLogin, start: String, old: Set<String>, found: MutableMap<String, String>) {
        var n = 0
        M3uParser.parse(reader, onHeader = {}, onEntry = { e ->
            if (++n % 1000 == 0) currentCoroutineContext().ensureActive()
            if (ContentClassifier.classify(e) == 0) {
                val code = start + channelCode(e.channelName, e.url)
                val id = if (code in old) SourceUrls.streamId(e.url, login) else null
                if (id != null) { found[code] = start + id; if (found.size == old.size) return }
            }
        })
    }
}
