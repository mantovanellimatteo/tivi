package com.iptvapp.tv.data.source

import androidx.room.withTransaction
import com.iptvapp.tv.data.db.AppDatabase
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.GroupEntity
import com.iptvapp.tv.data.db.SourceStateEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** [fetchedAt]: quando i dati sono stati presi dal fornitore, se è prima di adesso (copia dalla share). */
data class ImportStats(val channels: Int, val movies: Int, val series: Int, val epgUrl: String?, val serverTimezone: String? = null, val fetchedAt: Long? = null)

/**
 * Scarica e salva il contenuto di una sorgente. Tutto avviene in un'unica transazione:
 * se il download si interrompe a metà restano i dati precedenti, e intanto l'interfaccia
 * continua a leggere la versione vecchia (database in modalità WAL).
 */
class SourceImporter(
    private val db: AppDatabase,
    private val http: OkHttpClient,
    private val tmpDir: java.io.File,
    private val cache: com.iptvapp.tv.data.sync.ShareCache? = null,
) {
    private val dao = db.content()

    /** Categorie e fuso del server Xtream: con i tre file scaricati bastano a ricostruire tutto. */
    @kotlinx.serialization.Serializable
    private data class XtreamExtra(
        val liveCats: Map<String, String> = emptyMap(),
        val vodCats: Map<String, String> = emptyMap(),
        val seriesCats: Map<String, String> = emptyMap(),
        val timezone: String? = null,
    )

    /** I file presi dal fornitore, pronti da elaborare (e da lasciare sulla share). */
    private class XtreamData(val live: java.io.File, val vod: java.io.File, val series: java.io.File, val extra: XtreamExtra)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun cacheId(source: Source) = com.iptvapp.tv.data.sync.ShareCache.id("playlist", source.kind.name, source.url.trim(), source.username.trim())

    /**
     * [shareMaxAge]: una copia sulla share (lasciata da un'altra TV) più giovane di così si usa
     * al posto del fornitore; 0 = sempre dal fornitore.
     */
    suspend fun refresh(source: Source, progress: (String) -> Unit = {}, shareMaxAge: Long = 0, ignoreLocal: Boolean = false): Result<ImportStats> = withContext(Dispatchers.IO) {
        val result = runCatching {
            fromShare(source, shareMaxAge, progress, ignoreLocal) ?: when (source.kind) {
                SourceKind.XTREAM -> importXtream(source, progress)
                SourceKind.M3U -> {
                    val xt = SourceUrls.detectXtream(source.url)
                    if (xt != null) {
                        // Link Xtream incollato come M3U: l'API dà dati molto più ricchi (serie, catchup).
                        runCatching { importXtream(source.copy(url = xt.server, username = xt.username, password = xt.password), progress, cacheId(source)) }
                            .getOrElse { e ->
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                android.util.Log.w(TAG, "Dati Xtream non scaricati (${e.javaClass.simpleName}: ${e.message}): si usa la playlist M3U")
                                // La playlist M3U di questi server spesso non indica la guida: senza, la guida
                                // smetterebbe di aggiornarsi. Si usa quella del server Xtream.
                                withXtreamEpg(source, importM3u(source, progress))
                            }
                    } else importM3u(source, progress)
                }
            }
        }
        val now = System.currentTimeMillis()
        result.fold(
            onSuccess = { s -> dao.upsertState(SourceStateEntity(source.id, s.fetchedAt ?: now, true, if (s.fetchedAt != null) VIA_SHARE else "Aggiornata", s.channels, s.movies, s.series, s.epgUrl, s.serverTimezone)) },
            onFailure = { e ->
                val old = dao.state(source.id)
                dao.upsertState(
                    SourceStateEntity(
                        source.id, old?.lastRefresh ?: 0L, false, e.message ?: e.javaClass.simpleName,
                        old?.channels ?: 0, old?.movies ?: 0, old?.series ?: 0, old?.detectedEpgUrl, old?.serverTimezone,
                    ),
                )
            },
        )
        result
    }

    suspend fun clear(sourceId: String) = db.withTransaction {
        dao.deleteEpisodes(sourceId); dao.deleteVod(sourceId); dao.deleteChannels(sourceId); dao.deleteGroups(sourceId); dao.deleteState(sourceId)
    }

    private suspend fun wipe(sourceId: String) {
        dao.deleteEpisodes(sourceId); dao.deleteVod(sourceId); dao.deleteChannels(sourceId); dao.deleteGroups(sourceId)
    }

    /** La playlist M3U di un link Xtream spesso non indica la guida: senza, si usa quella del server. */
    private fun withXtreamEpg(source: Source, m: ImportStats): ImportStats {
        val xt = SourceUrls.detectXtream(source.url) ?: return m
        return if (m.epgUrl.isNullOrBlank()) m.copy(epgUrl = XtreamClient(http, xt.server, xt.username, xt.password, source.userAgent).epgUrl) else m
    }

    /** Client Xtream della sorgente (anche per un link Xtream incollato come M3U). */
    private fun xtreamClient(source: Source): XtreamClient? = when (source.kind) {
        SourceKind.XTREAM -> XtreamClient(http, source.url, source.username, source.password, source.userAgent)
        SourceKind.M3U -> SourceUrls.detectXtream(source.url)?.let { XtreamClient(http, it.server, it.username, it.password, source.userAgent) }
    }

    // ---------------------------------------------------------------- Copia sulla share

    /** Contenuti dalla copia lasciata sulla share da un'altra TV, se è abbastanza recente. */
    private suspend fun fromShare(source: Source, maxAge: Long, progress: (String) -> Unit, ignoreLocal: Boolean = false): ImportStats? {
        val c = cache ?: return null
        if (maxAge <= 0) return null
        val now = System.currentTimeMillis()
        val mine = if (ignoreLocal) 0L else dao.state(source.id)?.takeIf { it.ok }?.lastRefresh ?: 0L
        progress("Cerco una copia sulla share…")
        val hit = c.fetch(cacheId(source), maxOf(mine, now - maxAge), tmpDir, progress) ?: return null
        try {
            val xt = hit.files["live"]?.let { live ->
                val vod = hit.files["vod"] ?: return null
                val series = hit.files["series"] ?: return null
                XtreamData(live, vod, series, hit.meta.extra?.let { json.decodeFromString<XtreamExtra>(it) } ?: XtreamExtra())
            }
            val stats = if (xt != null) {
                val client = xtreamClient(source) ?: return null
                storeXtream(source, client, xt, progress)
            } else {
                val m3u = hit.files["playlist"] ?: return null
                withXtreamEpg(source, storeM3u(source, m3u, progress))
            }
            return stats.copy(fetchedAt = hit.meta.fetchedAt)
        } finally {
            hit.files.values.forEach { it.delete() }
        }
    }

    // ---------------------------------------------------------------- M3U

    private suspend fun importM3u(source: Source, progress: (String) -> Unit): ImportStats {
        progress("Scarico la playlist…")
        val req = Request.Builder().url(source.url.trim())
            .apply { if (source.userAgent.isNotBlank()) header("User-Agent", source.userAgent) }
            .build()
        val file = java.io.File(tmpDir, "import-${source.id}.m3u")
        try {
            val fetchedAt = System.currentTimeMillis()
            http.downloadTo(req, file) { progress("Scaricati ${it / 1_000_000} MB…") }
            return storeM3u(source, file, progress).also {
                cache?.publish(cacheId(source), fetchedAt, mapOf("playlist" to file), progress = progress)
            }
        } finally {
            file.delete()
        }
    }

    private suspend fun storeM3u(source: Source, file: java.io.File, progress: (String) -> Unit): ImportStats {
            progress("Elaboro la playlist…")
            return file.bufferedReader().use { reader -> db.withTransaction {
                wipe(source.id)
                val acc = Accumulator(source.id)
                var epg: String? = null
                var n = 0
                M3uParser.parse(
                    reader,
                    onHeader = { h -> epg = h["url-tvg"] ?: h["x-tvg-url"] },
                    onEntry = { e ->
                        acc.addM3u(e)
                        if (++n % 2000 == 0) {
                            progress("Lette $n voci…")
                            acc.flush(false)
                        }
                    },
                )
                acc.flush(true)
                acc.stats(epg?.split(',')?.firstOrNull()?.trim())
            } }
    }

    // ---------------------------------------------------------------- Xtream

    private suspend fun importXtream(source: Source, progress: (String) -> Unit, cacheKey: String = cacheId(source)): ImportStats {
        val client = XtreamClient(http, source.url, source.username, source.password, source.userAgent)
        progress("Accesso al server…")
        val auth = client.authenticate().getOrThrow()
        val timezone = (auth["server_info"] as? kotlinx.serialization.json.JsonObject)?.str("timezone")
        progress("Leggo le categorie…")
        val liveCats = runCatching { client.categories("get_live_categories") }.getOrDefault(emptyMap())
        val vodCats = runCatching { client.categories("get_vod_categories") }.getOrDefault(emptyMap())
        val seriesCats = runCatching { client.categories("get_series_categories") }.getOrDefault(emptyMap())

        val liveFile = java.io.File(tmpDir, "import-${source.id}-live.json")
        val vodFile = java.io.File(tmpDir, "import-${source.id}-vod.json")
        val seriesFile = java.io.File(tmpDir, "import-${source.id}-series.json")
        try {
        val fetchedAt = System.currentTimeMillis()
        progress("Scarico i canali…")
        client.download("get_live_streams", liveFile)
        progress("Scarico i film…")
        client.download("get_vod_streams", vodFile) { progress("Film: ${it / 1_000_000} MB…") }
        progress("Scarico le serie…")
        client.download("get_series", seriesFile) { progress("Serie: ${it / 1_000_000} MB…") }
        val data = XtreamData(liveFile, vodFile, seriesFile, XtreamExtra(liveCats, vodCats, seriesCats, timezone))
        return storeXtream(source, client, data, progress).also {
            cache?.publish(
                cacheKey, fetchedAt, mapOf("live" to liveFile, "vod" to vodFile, "series" to seriesFile),
                json.encodeToString(XtreamExtra.serializer(), data.extra), progress,
            )
        }
        } finally {
            liveFile.delete(); vodFile.delete(); seriesFile.delete()
        }
    }

    private suspend fun storeXtream(source: Source, client: XtreamClient, data: XtreamData, progress: (String) -> Unit): ImportStats {
        val liveCats = data.extra.liveCats
        val vodCats = data.extra.vodCats
        val seriesCats = data.extra.seriesCats
        val liveFile = data.live
        val vodFile = data.vod
        val seriesFile = data.series
        progress("Elaboro i contenuti…")
        return db.withTransaction {
            wipe(source.id)
            val acc = Accumulator(source.id)
            acc.registerGroups(ContentKind.LIVE, liveCats.values)
            acc.registerGroups(ContentKind.MOVIE, vodCats.values)
            acc.registerGroups(ContentKind.SERIES, seriesCats.values)

            client.parseArray(liveFile) { seq ->
                seq.forEach { o ->
                    val id = o.str("stream_id") ?: return@forEach
                    val archive = o.int("tv_archive") == 1
                    acc.addChannel(
                        remoteId = id, name = o.str("name") ?: "Canale", number = o.int("num"),
                        group = liveCats[o.str("category_id")] ?: "Altri", logo = o.str("stream_icon"),
                        tvgId = o.str("epg_channel_id"), url = client.liveUrl(id),
                        catchupDays = if (archive) (o.int("tv_archive_duration") ?: 0) else 0,
                        catchupType = if (archive) "xc" else null, catchupSource = null,
                    )
                    acc.maybeFlush { progress("Canali: ${acc.channelCount}…") }
                }
            }
            client.parseArray(vodFile) { seq ->
                seq.forEach { o ->
                    val id = o.str("stream_id") ?: return@forEach
                    val name = o.str("name") ?: return@forEach
                    acc.addVod(
                        kind = ContentKind.MOVIE, remoteId = id, name = name,
                        group = vodCats[o.str("category_id")] ?: "Altri", poster = o.str("stream_icon"),
                        url = client.movieUrl(id, o.str("container_extension") ?: "mp4"),
                        year = o.int("year") ?: yearOf(name), rating = o.float("rating")?.takeIf { it > 0f },
                        plot = null, added = (o.long("added") ?: 0L) * 1000,
                        tmdbId = (o.int("tmdb") ?: o.int("tmdb_id"))?.takeIf { it > 0 },
                    )
                    acc.maybeFlush { progress("Film: ${acc.movieCount}…") }
                }
            }
            client.parseArray(seriesFile) { seq ->
                seq.forEach { o ->
                    val id = o.str("series_id") ?: return@forEach
                    val name = o.str("name") ?: return@forEach
                    acc.addVod(
                        kind = ContentKind.SERIES, remoteId = id, name = name,
                        group = seriesCats[o.str("category_id")] ?: "Altri", poster = o.str("cover"),
                        url = null, year = o.int("year") ?: yearOf(o.str("releaseDate") ?: name),
                        rating = o.float("rating")?.takeIf { it > 0f }, plot = o.str("plot"),
                        added = (o.long("last_modified") ?: 0L) * 1000,
                        tmdbId = (o.int("tmdb") ?: o.int("tmdb_id"))?.takeIf { it > 0 },
                    )
                    acc.maybeFlush { progress("Serie: ${acc.seriesCount}…") }
                }
            }
            acc.flush(true)
            acc.stats(source.epgUrl.ifBlank { client.epgUrl }).copy(serverTimezone = data.extra.timezone)
        }
    }

    private val yearRegex = Regex("""\b(19[3-9]\d|20[0-4]\d)\b""")
    private fun yearOf(text: String): Int? = yearRegex.find(text)?.value?.toInt()

    /** Raccoglie le voci e le scrive a blocchi; tiene il conto dei gruppi nell'ordine di arrivo. */
    private inner class Accumulator(private val sourceId: String) {
        private val channels = ArrayList<ChannelEntity>(BATCH)
        private val vods = ArrayList<VodEntity>(BATCH)
        private val episodes = ArrayList<EpisodeEntity>(BATCH)
        private val groups = Array(3) { LinkedHashMap<String, Int>() }
        private val m3uSeries = LinkedHashMap<String, VodEntity>()
        private val seriesEpisodeCount = HashMap<String, Int>()
        var channelCount = 0; private set
        var movieCount = 0; private set
        var seriesCount = 0; private set
        private var sort = 0
        private var pending = 0

        fun registerGroups(kind: Int, names: Collection<String>) = names.forEach { groups[kind].putIfAbsent(it, 0) }

        private fun countGroup(kind: Int, name: String) { groups[kind][name] = (groups[kind][name] ?: 0) + 1 }

        fun addChannel(remoteId: String?, name: String, number: Int?, group: String, logo: String?, tvgId: String?, url: String, catchupDays: Int, catchupType: String?, catchupSource: String?) {
            channelCount++; sort++; pending++
            countGroup(ContentKind.LIVE, group)
            channels += ChannelEntity(
                id = "$sourceId:L:${remoteId ?: ("m" + Integer.toHexString("$name|$url".hashCode()))}", sourceId = sourceId, name = name, number = number ?: channelCount,
                groupName = group, logo = logo, tvgId = tvgId, url = url, catchupDays = catchupDays,
                catchupType = catchupType, catchupSource = catchupSource, remoteId = remoteId, sort = sort,
            )
        }

        fun addVod(kind: Int, remoteId: String, name: String, group: String, poster: String?, url: String?, year: Int?, rating: Float?, plot: String?, added: Long, tmdbId: Int? = null) {
            if (kind == ContentKind.MOVIE) movieCount++ else seriesCount++
            sort++; pending++
            countGroup(kind, group)
            vods += VodEntity(
                id = "$sourceId:${if (kind == ContentKind.MOVIE) "M" else "S"}:$remoteId", sourceId = sourceId, kind = kind,
                remoteId = remoteId, name = name, groupName = group, poster = poster, url = url, year = year,
                rating = rating, plot = plot, added = added, sort = sort, tmdbId = tmdbId,
            )
        }

        fun addM3u(e: M3uEntry) {
            val logo = e.attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
            when (ContentClassifier.classify(e)) {
                0 -> addChannel(
                    remoteId = null, name = e.attrs["tvg-name"]?.takeIf { e.name.isBlank() } ?: e.name,
                    number = e.attrs["tvg-chno"]?.toIntOrNull(), group = e.group, logo = logo,
                    tvgId = e.attrs["tvg-id"]?.takeIf { it.isNotBlank() }, url = e.url,
                    catchupDays = e.attrs["catchup-days"]?.toIntOrNull() ?: e.attrs["timeshift"]?.toIntOrNull() ?: 0,
                    catchupType = e.attrs["catchup"] ?: e.attrs["catchup-type"], catchupSource = e.attrs["catchup-source"],
                )
                1 -> addVod(ContentKind.MOVIE, e.url.hashCode().toString(), e.name, e.group, logo, e.url, yearOf(e.name), null, null, sort.toLong())
                else -> {
                    val m = ContentClassifier.episodeRegex.matchEntire(e.name)
                    val showName = m?.groupValues?.get(1)?.trim()?.ifBlank { null } ?: e.name
                    val series = m3uSeries.getOrPut(showName) {
                        seriesCount++; sort++
                        countGroup(ContentKind.SERIES, e.group)
                        VodEntity(
                            id = "$sourceId:S:${showName.hashCode()}", sourceId = sourceId, kind = ContentKind.SERIES,
                            remoteId = showName.hashCode().toString(), name = showName, groupName = e.group, poster = logo,
                            url = null, year = yearOf(showName), rating = null, plot = null, added = sort.toLong(), sort = sort,
                        )
                    }
                    val idx = (seriesEpisodeCount[series.id] ?: 0) + 1
                    seriesEpisodeCount[series.id] = idx
                    pending++
                    episodes += EpisodeEntity(
                        id = "${series.id}:${e.url.hashCode()}", seriesId = series.id,
                        season = m?.groupValues?.get(2)?.toIntOrNull() ?: 1, episode = m?.groupValues?.get(3)?.toIntOrNull() ?: idx,
                        title = e.name, url = e.url, poster = logo, plot = null, durationSec = null,
                    )
                }
            }
        }

        suspend fun maybeFlush(onFlush: () -> Unit) {
            if (pending >= BATCH) { flush(false); onFlush() }
        }

        suspend fun flush(final: Boolean) {
            if (channels.isNotEmpty()) { dao.insertChannels(channels.toList()); channels.clear() }
            if (vods.isNotEmpty()) { dao.insertVod(vods.toList()); vods.clear() }
            if (episodes.isNotEmpty()) { dao.insertEpisodes(episodes.toList()); episodes.clear() }
            pending = 0
            if (final) {
                if (m3uSeries.isNotEmpty()) m3uSeries.values.chunked(BATCH).forEach { dao.insertVod(it) }
                val g = (0..2).flatMap { kind ->
                    groups[kind].entries.filter { it.value > 0 }.mapIndexed { i, (name, count) -> GroupEntity(sourceId, kind, name, i, count) }
                }
                dao.insertGroups(g)
            }
        }

        fun stats(epg: String?) = ImportStats(channelCount, movieCount, seriesCount, epg)
    }

    companion object {
        private const val BATCH = 1000
        private const val TAG = "IptvImport"
        /** Messaggio di stato quando i dati vengono dalla copia sulla share. */
        const val VIA_SHARE = "Copiata dalla share"
    }
}
