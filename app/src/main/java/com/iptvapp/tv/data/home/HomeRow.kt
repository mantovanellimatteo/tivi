package com.iptvapp.tv.data.home

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.media.tv.TvContract.WatchNextPrograms as Next
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.MainActivity
import com.iptvapp.tv.R
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.user.ContinueRemoval
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.watch.continueCards
import com.iptvapp.tv.data.watch.loadMissingEpisodes
import com.iptvapp.tv.data.watch.localProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLDecoder
import java.net.URLEncoder
import com.iptvapp.tv.i18n.tr

/** Dove porta una card della Home della TV. Solo l'id: mai l'indirizzo del flusso, che contiene le credenziali. */
data class HomeLink(val live: Boolean, val id: String) {
    val uri: String get() = "$SCHEME://${if (live) "live" else "vod"}/${URLEncoder.encode(id, "UTF-8")}"

    companion object {
        private const val SCHEME = "tivi"
        fun parse(uri: String?): HomeLink? {
            val m = Regex("$SCHEME://(live|vod)/([^/?#]+)").matchEntire(uri ?: return null) ?: return null
            val id = runCatching { URLDecoder.decode(m.groupValues[2], "UTF-8") }.getOrNull() ?: return null
            return HomeLink(m.groupValues[1] == "live", id)
        }
    }
}

/** Una card da pubblicare. [key] resta la stessa per tutta la serie: cambia solo l'episodio. */
data class HomeItem(
    val key: String,
    val link: HomeLink,
    val title: String,
    val subtitle: String?,
    val image: String,
    /** Locandina verticale (2:3); altrimenti immagine 16:9. */
    val portrait: Boolean,
    val episode: Boolean,
    val season: Int?,
    val number: Int?,
    /** Episodio non ancora iniziato, dopo uno finito. */
    val next: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val at: Long,
)

/** Una card già nell'elenco del sistema. [browsable] = false: l'utente l'ha tolta dalla Home. */
data class HomeEntry(val rowId: Long, val key: String, val at: Long, val browsable: Boolean, val image: String?)

/**
 * La riga "Continua a guardare" della Home della TV: un elenco di sistema (Watch Next) in cui ogni app
 * scrive i propri titoli e che i launcher mostrano. Ci vanno l'ultimo canale e i film e le serie a metà.
 */
class HomeRow(private val app: IptvApp) {
    private val lock = Mutex()
    private val noImage = "android.resource://${app.packageName}/${R.drawable.banner}"
    private val asked = HashSet<String>()
    /** Ciò che si è scritto l'ultima volta: durante la visione cambia una card sola, le altre non si riscrivono. */
    private var written = emptyMap<String, HomeItem>()

    fun start() {
        if (!supported(app)) return
        // Canale e interruttore cambiano di rado e chi preme Home vuole vederne subito l'effetto.
        app.appScope.launch {
            combine(app.userDb.user().observeHistory(1), app.settings.settings.map { it.homeRow }.distinctUntilChanged()) { h, on -> h to on }
                .distinctUntilChanged().drop(1).collectLatest { delay(700); publish() }
        }
        app.appScope.launch {
            delay(15_000) // non pesa sull'avvio dell'app
            val user = app.userDb.user()
            combine(
                user.lastProgressUpdate(),
                app.settings.settings.map { listOf(it.activeSource, it.hiddenGroups, it.hiddenChannels, it.hideDashChannels) }.distinctUntilChanged(),
                app.db.content().observeStates(),
            ) { p, s, st -> listOf(p, s, st) }.distinctUntilChanged().conflate().collect {
                publish(fetch = true)
                delay(30_000) // durante la visione il punto si salva spesso: la Home può aspettare
            }
        }
    }

    /** Allinea l'elenco del sistema a ciò che si sta guardando. Mai un errore per l'app: la riga è un di più.
     *  [fetch]: scarica gli sfondi che mancano (non uscendo dall'app: lì conta fare presto). */
    suspend fun publish(fetch: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !supported(app)) return
        withContext(Dispatchers.IO) {
            lock.withLock {
                try { apply(items(fetch)) } catch (e: CancellationException) { throw e } catch (e: Exception) { com.iptvapp.tv.data.diag.EventLog.w(TAG, "Riga della Home non aggiornata: ${e.javaClass.simpleName}") }
            }
        }
    }

    private suspend fun items(fetch: Boolean): List<HomeItem> {
        // I contenuti per adulti non vanno mai sulla Home, nemmeno se nell'app si vedono.
        val s = app.settings.current().copy(hideAdult = true)
        val src = s.activeSource
        if (!s.homeRow || src == null) return emptyList()
        val dao = app.db.content()
        val user = app.userDb.user()
        val live = user.history(1).firstOrNull()?.let { h ->
            val ch = dao.channel(h.channelId)?.takeIf { it.sourceId == src.id && !s.isGroupHidden(ContentKind.LIVE, it.groupName) && s.isChannelVisible(it.id, it.name) } ?: return@let null
            HomeItem(
                // Una card per canale: molti launcher non ridisegnano una card già nota, nemmeno se cambia titolo.
                "live:${ch.id}", HomeLink(true, ch.id), ch.name, tr("Ultimo canale"), safeImage(ch.logo, src) ?: noImage, portrait = false, episode = false,
                season = null, number = null, next = false, positionMs = 0, durationMs = 0, at = h.watchedAt,
            )
        }
        val watched = ContinueRemoval.visible(
            localProgress(app, user.continueWatching(listOf(PlayKind.MOVIE, PlayKind.EPISODE), 400).first()), localProgress(app, user.continueRemoved().first()),
        )
        if (fetch) withTimeoutOrNull(30_000) { loadMissingEpisodes(app, watched) }
        val titles = continueCards(app, watched).mapNotNull { c ->
            val v = dao.vod(c.key)?.takeIf { it.sourceId == src.id && !s.isGroupHidden(it.kind, it.groupName) } ?: return@mapNotNull null
            val next = c.playId != c.p.itemId
            if (!next && !worthResuming(c.p.positionMs, c.p.durationMs)) return@mapNotNull null
            val e = if (v.kind == ContentKind.SERIES) dao.episode(c.playId) else null
            // Le card dei launcher sono larghe: una locandina verticale ne mostrerebbe solo una fetta.
            val poster = v.kind == ContentKind.MOVIE || c.image == null || c.image == v.poster
            val wide = if (poster) backdrop(v, fetch, src) else null
            val image = wide ?: safeImage(c.image, src)
            HomeItem(
                c.key, HomeLink(false, c.playId), c.title, c.nextLabel ?: c.p.subtitle?.takeIf { v.kind == ContentKind.SERIES }, image ?: noImage,
                portrait = image != null && wide == null && poster, episode = v.kind == ContentKind.SERIES, season = e?.season, number = e?.episode, next = next,
                positionMs = if (next) 0 else c.p.positionMs, durationMs = if (next) 0 else c.p.durationMs, at = c.p.updatedAt,
            )
        }.take(MAX_TITLES)
        return listOfNotNull(live) + titles
    }

    /** Sfondo orizzontale della scheda (TMDB o fornitore). Se manca si cerca una volta sola per avvio. */
    private suspend fun backdrop(v: VodEntity, fetch: Boolean, src: Source): String? {
        var m = app.meta.cached(v.id)
        if (m?.backdrop == null && fetch && asked.add(v.id)) m = withTimeoutOrNull(10_000) { runCatching { app.meta.forVod(v) }.getOrNull() }
        return safeImage(m?.backdrop?.replace("/t/p/w1280/", "/t/p/w780/"), src)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun apply(items: List<HomeItem>) {
        val cr = app.contentResolver
        val old = ArrayList<HomeEntry>()
        cr.query(Next.CONTENT_URI, arrayOf(Next._ID, Next.COLUMN_INTERNAL_PROVIDER_ID, Next.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, Next.COLUMN_BROWSABLE, Next.COLUMN_POSTER_ART_URI), null, null, null)?.use { c ->
            while (c.moveToNext()) old += HomeEntry(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getInt(3) != 0, c.getString(4))
        }
        val plan = plan(old, items)
        plan.delete.forEach { cr.delete(TvContract.buildWatchNextProgramUri(it), null, null) }
        val changed = plan.update.filter { (_, item) -> written[item.key] != item }
        changed.forEach { (id, item) -> cr.update(ContentUris.withAppendedId(Next.CONTENT_URI, id), values(item), null, null) }
        plan.insert.forEach { cr.insert(Next.CONTENT_URI, values(it)) }
        written = items.associateBy { it.key }
        if (plan.delete.size + changed.size + plan.insert.size > 0) Log.i(TAG, "Riga della Home: ${plan.insert.size} nuovi, ${changed.size} aggiornati, ${plan.delete.size} tolti (${items.count { !it.link.live && !it.portrait }} titoli su ${items.count { !it.link.live }} con immagine larga)")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun values(i: HomeItem) = ContentValues().apply {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(i.link.uri), app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        put(Next.COLUMN_INTERNAL_PROVIDER_ID, i.key)
        put(Next.COLUMN_CONTENT_ID, i.key)
        put(Next.COLUMN_TYPE, if (i.link.live) Next.TYPE_CHANNEL else if (i.episode) Next.TYPE_TV_EPISODE else Next.TYPE_MOVIE)
        put(Next.COLUMN_WATCH_NEXT_TYPE, if (i.next) Next.WATCH_NEXT_TYPE_NEXT else Next.WATCH_NEXT_TYPE_CONTINUE)
        put(Next.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, i.at)
        put(Next.COLUMN_TITLE, i.title)
        put(Next.COLUMN_SHORT_DESCRIPTION, i.subtitle)
        put(Next.COLUMN_EPISODE_TITLE, if (i.episode) i.subtitle?.substringAfter(" · ", "")?.ifBlank { null } else null)
        put(Next.COLUMN_SEASON_DISPLAY_NUMBER, i.season?.toString())
        put(Next.COLUMN_EPISODE_DISPLAY_NUMBER, i.number?.toString())
        put(Next.COLUMN_LIVE, if (i.link.live) 1 else 0)
        put(Next.COLUMN_POSTER_ART_URI, i.image)
        put(Next.COLUMN_POSTER_ART_ASPECT_RATIO, if (i.portrait) Next.ASPECT_RATIO_2_3 else Next.ASPECT_RATIO_16_9)
        // Si scrivono sempre: aggiornando una card, un valore vecchio (la barra dell'episodio prima) resterebbe.
        put(Next.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, i.positionMs.toInt())
        put(Next.COLUMN_DURATION_MILLIS, i.durationMs.toInt())
        put(Next.COLUMN_INTENT_URI, intent.toUri(Intent.URI_INTENT_SCHEME))
    }

    class Plan(val delete: List<Long>, val update: List<Pair<Long, HomeItem>>, val insert: List<HomeItem>)

    companion object {
        private const val TAG = "IptvHome"
        private const val MAX_TITLES = 10

        /** Android TV da 8.0 in su; su telefoni e box senza questo elenco non si fa nulla. */
        fun supported(context: Context) =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

        /** Un titolo aperto per sbaglio non finisce sulla Home: servono 2 minuti, o il 3% se è corto. */
        fun worthResuming(positionMs: Long, durationMs: Long) = positionMs >= 120_000 || (durationMs > 0 && positionMs >= durationMs * 0.03)

        /** L'immagine la leggono altre app: se nell'indirizzo ci sono le credenziali della playlist, non si pubblica. */
        fun safeImage(url: String?, src: Source): String? {
            if (url == null || !url.startsWith("http")) return null
            val login = Regex("[?&](?:username|password)=([^&]+)").findAll(src.url).map { it.groupValues[1] }
            val secrets = (login + src.username + src.password).filter { it.length >= 3 }
            return url.takeUnless { u -> secrets.any { it in u } || Regex("(?i)[?&](username|password|token)=").containsMatchIn(u) || Regex("://[^/]*@").containsMatchIn(u) }
        }

        /**
         * Cosa cambiare nell'elenco. Una card tolta dall'utente dalla Home resta tolta finché non riguarda
         * quel titolo: riscriverla la farebbe ricomparire.
         */
        fun plan(old: List<HomeEntry>, items: List<HomeItem>): Plan {
            val byKey = old.groupBy { it.key }
            val wanted = items.map { it.key }.toSet()
            val delete = old.filter { it.key !in wanted }.map { it.rowId }.toMutableList()
            val update = ArrayList<Pair<Long, HomeItem>>()
            val insert = ArrayList<HomeItem>()
            for (i in items) {
                val rows = byKey[i.key].orEmpty()
                val row = rows.firstOrNull()
                delete += rows.drop(1).map { it.rowId }
                when {
                    row == null -> insert += i
                    // Come sopra: con un'immagine nuova serve una card nuova.
                    row.browsable && row.image != i.image -> { delete += row.rowId; insert += i }
                    row.browsable -> update += row.rowId to i
                    i.at > row.at -> { delete += row.rowId; insert += i }
                }
            }
            return Plan(delete, update, insert)
        }
    }
}
