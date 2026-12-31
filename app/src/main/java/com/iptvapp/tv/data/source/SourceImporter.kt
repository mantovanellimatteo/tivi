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
import com.iptvapp.tv.i18n.tr

/** [fetchedAt]: quando i dati sono stati presi dal fornitore, se è prima di adesso (copia dalla share). */
data class ImportStats(val channels: Int, val movies: Int, val series: Int, val epgUrl: String?, val serverTimezone: String? = null, val fetchedAt: Long? = null, /** Dati di prima, lasciati com'erano. */ val kept: Boolean = false)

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
                                com.iptvapp.tv.data.diag.EventLog.w(TAG, "Dati Xtream non scaricati (${e.javaClass.simpleName}: ${e.message}): si usa la playlist M3U")
                                keepXtream(source)?.let { return@getOrElse it }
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
            onSuccess = { s -> dao.upsertState(SourceStateEntity(source.id, s.fetchedAt ?: now, true, if (s.kept) KEPT else if (s.fetchedAt != null) VIA_SHARE else "Aggiornata", s.channels, s.movies, s.series, s.epgUrl, s.serverTimezone)) },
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

    /**
     * I dati Xtream già salvati, se non hanno più di [KEEP_XTREAM]: la playlist M3U dello stesso server è più povera e
     * dà codici diversi alle serie, quindi si perderebbero trame ed episodi iniziati per un server fermo qualche ora.
     */
    private suspend fun keepXtream(source: Source): ImportStats? {
        val st = dao.state(source.id) ?: return null
        if (System.currentTimeMillis() - st.lastRefresh !in 0..KEEP_XTREAM || !dao.fromXtream(source.id)) return null
        return ImportStats(st.channels, st.movies, st.series, st.detectedEpgUrl, st.serverTimezone, fetchedAt = st.lastRefresh, kept = true)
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
        progress(tr("Cerco una copia sulla share…"))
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
                if (keepXtream(source) != null) return null
                withXtreamEpg(source, storeM3u(source, m3u, progress))
            }
            return stats.copy(fetchedAt = hit.meta.fetchedAt)
        } finally {
            hit.files.values.forEach { it.delete() }
        }
    }

    // ---------------------------------------------------------------- M3U

    private suspend fun importM3u(source: Source, progress: (String) -> Unit): ImportStats {
        progress(tr("Scarico la playlist…"))
        val req = Request.Builder().url(source.url.trim())
            .apply { if (source.userAgent.isNotBlank()) header("User-Agent", source.userAgent) }
            .build()
        val file = java.io.File(tmpDir, "import-${source.id}.m3u")
        try {
            val fetchedAt = System.currentTimeMillis()
            http.downloadTo(req, file) { progress(tr("Scaricati {0} MB…", it / 1_000_000)) }
            return storeM3u(source, file, progress).also {
                cache?.publish(cacheId(source), fetchedAt, mapOf("playlist" to file), progress = progress)
            }
        } finally {
            file.delete()
        }
    }

    private suspend fun storeM3u(source: Source, file: java.io.File, progress: (String) -> Unit): ImportStats {
            progress(tr("Elaboro la playlist…"))
            return file.bufferedReader().use { reader -> db.withTransaction {
                val acc = Accumulator(source.id, xtream = false, login = SourceUrls.detectXtream(source.url)).apply { begin() }
                var epg: String? = null
                var n = 0
                M3uParser.parse(
                    reader,
                    onHeader = { h -> epg = h["url-tvg"] ?: h["x-tvg-url"] },
                    onEntry = { e ->
                        acc.addM3u(e)
                        if (++n % 2000 == 0) {
                            progress(tr("Lette {0} voci…", n))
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
        progress(tr("Accesso al server…"))
        val auth = client.authenticate().getOrThrow()
        val timezone = (auth["server_info"] as? kotlinx.serialization.json.JsonObject)?.str("timezone")
        progress(tr("Leggo le categorie…"))
        val liveCats = runCatching { client.categories("get_live_categories") }.getOrDefault(emptyMap())
        val vodCats = runCatching { client.categories("get_vod_categories") }.getOrDefault(emptyMap())
        val seriesCats = runCatching { client.categories("get_series_categories") }.getOrDefault(emptyMap())

        val liveFile = java.io.File(tmpDir, "import-${source.id}-live.json")
        val vodFile = java.io.File(tmpDir, "import-${source.id}-vod.json")
        val seriesFile = java.io.File(tmpDir, "import-${source.id}-series.json")
        try {
        val fetchedAt = System.currentTimeMillis()
        progress(tr("Scarico i canali…"))
        client.download("get_live_streams", liveFile)
        progress(tr("Scarico i film…"))
        client.download("get_vod_streams", vodFile) { progress(tr("Film: {0} MB…", it / 1_000_000)) }
        progress(tr("Scarico le serie…"))
        client.download("get_series", seriesFile) { progress(tr("Serie: {0} MB…", it / 1_000_000)) }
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
        progress(tr("Elaboro i contenuti…"))
        return db.withTransaction {
            val acc = Accumulator(source.id, xtream = true).apply { begin() }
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
                    acc.maybeFlush { progress(tr("Canali: {0}…", acc.channelCount)) }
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
                    acc.maybeFlush { progress(tr("Film: {0}…", acc.movieCount)) }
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
                    acc.maybeFlush { progress(tr("Serie: {0}…", acc.seriesCount)) }
                }
            }
            acc.flush(true)
            acc.stats(source.epgUrl.ifBlank { client.epgUrl }).copy(serverTimezone = data.extra.timezone)
        }
    }

    private fun yearOf(text: String): Int? = findYear(text)

    /**
     * Raccoglie le voci e scrive a blocchi solo quelle nuove o cambiate rispetto a quanto già
     * salvato (confronto per impronta, [begin]); alla fine toglie quelle sparite. Di solito da un
     * aggiornamento all'altro cambiano poche decine di righe su centomila: riscriverle tutte costava
     * quasi un minuto sulle TV più lente. Tiene anche il conto dei gruppi nell'ordine di arrivo.
     *
     * Per Xtream gli episodi in archivio sono solo la cache di get_series_info: si buttano quelli
     * delle serie cambiate (nuovi episodi cambiano la data della serie) o sparite.
     */
    private inner class Accumulator(private val sourceId: String, private val xtream: Boolean, /** Server Xtream della playlist M3U. */ private val login: SourceUrls.XtreamLogin? = null) {
        private val channels = ArrayList<ChannelEntity>(BATCH)
        private val vods = ArrayList<VodEntity>(BATCH)
        private val episodes = ArrayList<EpisodeEntity>(BATCH)
        private val groups = Array(3) { LinkedHashMap<String, Int>() }
        private val m3uSeries = LinkedHashMap<String, VodEntity>()
        private val seriesEpisodeCount = HashMap<String, Int>()
        /** Impronte di quanto già salvato; a fine lettura vi restano le righe sparite. */
        private var oldChannels = OldHashes(LongArray(0))
        private var oldVod = OldHashes(LongArray(0))
        private var oldEpisodes = OldHashes(LongArray(0))
        private val changedSeries = ArrayList<String>()
        /** Ultima posizione data in ogni gruppo (i canali sono un gruppo solo: si ordinano tutti insieme). */
        private val lastSort = HashMap<String, Int>()
        var channelCount = 0; private set
        var movieCount = 0; private set
        var seriesCount = 0; private set
        private var seq = 0
        private var pending = 0
        private var written = 0
        private var unchanged = 0
        private var heavyAt = Int.MAX_VALUE
        private var indexes: List<String>? = null
        private val started = System.currentTimeMillis()

        private val sql get() = db.openHelper.writableDatabase

        /** Legge le impronte già salvate. Da chiamare dentro la transazione. */
        fun begin() {
            sql.execSQL("PRAGMA cache_size = -32000") // di norma 2 MB: meno pagine riscritte due volte
            oldChannels = hashes("SELECT hash, sort FROM channels WHERE sourceId = ?")
            oldVod = hashes("SELECT hash, sort FROM vod WHERE sourceId = ?")
            if (!xtream) oldEpisodes = hashes("SELECT e.hash, 0 FROM episodes e JOIN vod v ON v.id = e.seriesId WHERE v.sourceId = ?")
            val old = oldChannels.size + oldVod.size + oldEpisodes.size
            // Se cambia molto (prima importazione, elenco riordinato) conviene togliere gli indici e rifarli alla fine.
            heavyAt = if (old == 0) 0 else maxOf(5000, old / 5)
            if (heavyAt == 0) dropIndexes()
        }

        private fun hashes(query: String): OldHashes {
            var arr = LongArray(1024); var sorts = IntArray(1024); var n = 0
            sql.query(query, arrayOf<Any?>(sourceId)).use { c ->
                while (c.moveToNext()) {
                    val h = c.getLong(0)
                    if (h == 0L) continue
                    if (n == arr.size) { arr = arr.copyOf(n * 2); sorts = sorts.copyOf(n * 2) }
                    sorts[n] = c.getInt(1)
                    arr[n++] = h
                }
            }
            return OldHashes(arr.copyOf(n), sorts.copyOf(n))
        }

        private fun dropIndexes() {
            if (indexes != null) return
            val list = ArrayList<Pair<String, String>>()
            sql.query("SELECT name, sql FROM sqlite_master WHERE type = 'index' AND sql IS NOT NULL AND tbl_name IN ('channels', 'vod', 'episodes')").use { c ->
                while (c.moveToNext()) list += c.getString(0) to c.getString(1)
            }
            list.forEach { (name, _) -> sql.execSQL("DROP INDEX `$name`") }
            indexes = list.map { it.second }
        }

        /**
         * Posizione di una riga nel suo gruppo, o null se quella salvata va ancora bene. Una riga
         * rimasta uguale tiene la sua posizione finché l'ordine regge: i buchi lasciati da quelle
         * tolte non contano. Le nuove o spostate prendono la successiva all'ultima data; alla prima
         * importazione le posizioni si danno a passi di [SORT_STEP], così un film aggiunto in mezzo
         * più avanti non costringe a rinumerare quelli dopo.
         */
        private fun place(key: String, old: OldHashes, h: Long): Int? {
            val last = lastSort[key] ?: 0
            val i = old.take(h)
            if (i >= 0 && old.sortAt(i) > last) { lastSort[key] = old.sortAt(i); return null }
            val next = if (old.size == 0) last + SORT_STEP else last + 1
            lastSort[key] = next
            return next
        }

        fun registerGroups(kind: Int, names: Collection<String>) = names.forEach { groups[kind].putIfAbsent(it, 0) }

        private fun countGroup(kind: Int, name: String) { groups[kind][name] = (groups[kind][name] ?: 0) + 1 }

        fun addChannel(remoteId: String?, name: String, number: Int?, group: String, logo: String?, tvgId: String?, url: String, catchupDays: Int, catchupType: String?, catchupSource: String?, code: String? = remoteId) {
            channelCount++
            countGroup(ContentKind.LIVE, group)
            val e = ChannelEntity(
                id = "$sourceId:L:${code ?: LegacyIds.channelCode(name, url)}", sourceId = sourceId, name = name, number = number ?: channelCount,
                groupName = group, logo = logo, tvgId = tvgId, url = url, catchupDays = catchupDays,
                catchupType = catchupType, catchupSource = catchupSource, remoteId = remoteId, sort = 0,
            )
            val h = fingerprint(e)
            val sort = place("L", oldChannels, h)
            if (sort == null) unchanged++ else { channels += e.copy(sort = sort, hash = h); pending++ }
        }

        fun addVod(kind: Int, remoteId: String, name: String, group: String, poster: String?, url: String?, year: Int?, rating: Float?, plot: String?, added: Long, tmdbId: Int? = null) {
            if (kind == ContentKind.MOVIE) movieCount++ else seriesCount++
            seq++
            countGroup(kind, group)
            val e = VodEntity(
                id = "$sourceId:${if (kind == ContentKind.MOVIE) "M" else "S"}:$remoteId", sourceId = sourceId, kind = kind,
                remoteId = remoteId, name = name, groupName = group, poster = poster, url = url, year = year,
                rating = rating, plot = plot, added = added, sort = 0, tmdbId = tmdbId,
            )
            putVod(e)
        }

        private fun putVod(e: VodEntity) {
            val h = fingerprint(e)
            val sort = place("${e.kind}|${e.groupName}", oldVod, h)
            if (sort == null) { unchanged++; return }
            vods += e.copy(sort = sort, hash = h); pending++
            if (xtream && e.kind == ContentKind.SERIES) changedSeries += e.id
        }

        fun addM3u(e: M3uEntry) {
            val logo = e.attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
            when (ContentClassifier.classify(e)) {
                0 -> addChannel(
                    remoteId = null, code = login?.let { SourceUrls.streamId(e.url, it) }, name = e.channelName,
                    number = e.attrs["tvg-chno"]?.toIntOrNull(), group = e.group, logo = logo,
                    tvgId = e.attrs["tvg-id"]?.takeIf { it.isNotBlank() }, url = e.url,
                    catchupDays = e.attrs["catchup-days"]?.toIntOrNull() ?: e.attrs["timeshift"]?.toIntOrNull() ?: 0,
                    catchupType = e.attrs["catchup"] ?: e.attrs["catchup-type"], catchupSource = e.attrs["catchup-source"],
                )
                1 -> addVod(ContentKind.MOVIE, e.url.hashCode().toString(), e.name, e.group, logo, e.url, yearOf(e.name), null, null, seq.toLong() + 1)
                else -> {
                    val m = ContentClassifier.episodeRegex.matchEntire(e.name)
                    val showName = m?.groupValues?.get(1)?.trim()?.ifBlank { null } ?: e.name
                    val series = m3uSeries.getOrPut(showName) {
                        seriesCount++; seq++
                        countGroup(ContentKind.SERIES, e.group)
                        VodEntity(
                            id = "$sourceId:S:${showName.hashCode()}", sourceId = sourceId, kind = ContentKind.SERIES,
                            remoteId = showName.hashCode().toString(), name = showName, groupName = e.group, poster = logo,
                            url = null, year = yearOf(showName), rating = null, plot = null, added = seq.toLong(), sort = 0,
                        )
                    }
                    val idx = (seriesEpisodeCount[series.id] ?: 0) + 1
                    seriesEpisodeCount[series.id] = idx
                    val ep = EpisodeEntity(
                        id = "${series.id}:${e.url.hashCode()}", seriesId = series.id,
                        season = m?.groupValues?.get(2)?.toIntOrNull() ?: 1, episode = m?.groupValues?.get(3)?.toIntOrNull() ?: idx,
                        title = e.name, url = e.url, poster = logo, plot = null, durationSec = null,
                    )
                    val h = fingerprint(ep)
                    if (oldEpisodes.take(h) >= 0) unchanged++ else { episodes += ep.copy(hash = h); pending++ }
                }
            }
        }

        suspend fun maybeFlush(onFlush: () -> Unit) {
            if (pending >= BATCH) { flush(false); onFlush() }
        }

        suspend fun flush(final: Boolean) {
            if (written + pending >= heavyAt) dropIndexes()
            if (channels.isNotEmpty()) { dao.insertChannels(channels.toList()); channels.clear() }
            if (vods.isNotEmpty()) { dao.insertVod(vods.toList()); vods.clear() }
            if (episodes.isNotEmpty()) { dao.insertEpisodes(episodes.toList()); episodes.clear() }
            written += pending
            pending = 0
            if (!final) return
            m3uSeries.values.forEach(::putVod)
            if (vods.isNotEmpty()) { vods.chunked(BATCH).forEach { dao.insertVod(it) }; written += vods.size; vods.clear() }
            // Le righe sparite dall'elenco del fornitore.
            // Le impronte vecchie non ritrovate: righe sparite o cambiate (queste ultime sono già
            // state riscritte con l'impronta nuova, quindi cancellare per impronta non le tocca).
            val goneChannels = oldChannels.unseen(); val goneVod = oldVod.unseen(); val goneEpisodes = oldEpisodes.unseen()
            val gone = goneChannels.size + goneVod.size + goneEpisodes.size
            if (written + gone >= heavyAt) dropIndexes()
            deleteGone(goneChannels, "DELETE FROM channels WHERE sourceId = ? AND hash IN (SELECT h FROM temp.gone)")
            deleteGone(goneEpisodes, "DELETE FROM episodes WHERE hash IN (SELECT h FROM temp.gone)")
            if (xtream) {
                changedSeries.chunked(DELETE_CHUNK).forEach { dao.deleteEpisodesOf(it) }
                deleteGone(goneVod, "DELETE FROM episodes WHERE seriesId IN (SELECT id FROM vod WHERE sourceId = ? AND hash IN (SELECT h FROM temp.gone))", keep = true)
            }
            deleteGone(goneVod, "DELETE FROM vod WHERE sourceId = ? AND hash IN (SELECT h FROM temp.gone)")
            dao.deleteGroups(sourceId)
            val g = (0..2).flatMap { kind ->
                groups[kind].entries.filter { it.value > 0 }.mapIndexed { i, (name, count) -> GroupEntity(sourceId, kind, name, i, count) }
            }
            dao.insertGroups(g)
            indexes?.forEach(sql::execSQL)
            sql.execSQL("PRAGMA cache_size = -2000")
            com.iptvapp.tv.data.diag.EventLog.i(
                TAG, "Contenuti salvati in ${System.currentTimeMillis() - started} ms: $written righe scritte, $gone versioni vecchie tolte, $unchanged uguali" +
                    if (indexes != null) " (indici rifatti)" else "",
            )
        }

        /** Impronte già caricate nella tabella temporanea. */
        private var goneLoaded: List<Long>? = null

        /**
         * Cancella in un colpo solo le righe con le impronte [hashes], passando da una tabella
         * temporanea: a blocchi, senza indici, ogni blocco rileggerebbe tutta la tabella.
         * [keep]: lascia la tabella temporanea com'è per la cancellazione successiva.
         */
        private fun deleteGone(hashes: List<Long>, statement: String, keep: Boolean = false) {
            if (hashes.isEmpty()) return
            if (goneLoaded !== hashes) {
                sql.execSQL("CREATE TEMP TABLE IF NOT EXISTS gone (h INTEGER PRIMARY KEY)")
                sql.execSQL("DELETE FROM temp.gone")
                sql.compileStatement("INSERT OR IGNORE INTO temp.gone VALUES (?)").use { st ->
                    for (h in hashes) { st.bindLong(1, h); st.executeInsert() }
                }
                goneLoaded = hashes
            }
            val args: Array<Any?> = if (statement.contains("sourceId = ?")) arrayOf(sourceId) else emptyArray()
            sql.execSQL(statement, args)
            if (!keep) { sql.execSQL("DELETE FROM temp.gone"); goneLoaded = null }
        }

        fun stats(epg: String?) = ImportStats(channelCount, movieCount, seriesCount, epg)
    }

    companion object {
        private const val BATCH = 1000
        /** Meno dei 999 parametri che SQLite accetta in una query. */
        private const val DELETE_CHUNK = 500
        private const val SORT_STEP = 64
        private const val TAG = "IptvImport"
        /** Messaggio di stato quando i dati vengono dalla copia sulla share. */
        const val VIA_SHARE = "Copiata dalla share"
        /** Il server non ha risposto: restano i dati di prima. */
        const val KEPT = "Dati di prima"
        private const val KEEP_XTREAM = 3 * 24 * 3_600_000L
    }
}

/**
 * Impronte già salvate, con la posizione di ciascuna riga. [take] trova (e segna) un'impronta e
 * ne dà l'indice per [sortAt], -1 se non c'è; [unseen] dà quelle mai ritrovate.
 */
internal class OldHashes(hashes: LongArray, sorts: IntArray = IntArray(hashes.size)) {
    private val hashes: LongArray
    private val sorts: IntArray
    init {
        val order = hashes.indices.sortedBy { hashes[it] }
        this.hashes = LongArray(order.size) { hashes[order[it]] }
        this.sorts = IntArray(order.size) { sorts[order[it]] }
    }
    private val seen = BooleanArray(this.hashes.size)
    val size get() = hashes.size

    fun take(h: Long): Int {
        val i = hashes.binarySearch(h)
        if (i < 0 || seen[i]) return -1
        seen[i] = true
        return i
    }

    fun sortAt(i: Int) = sorts[i]

    fun unseen(): List<Long> = hashes.indices.filter { !seen[it] }.map { hashes[it] }
}

/** Impronta a 64 bit (FNV-1a) dei campi di una riga, tranne la posizione; comprende l'id, mai 0. */
private class Fingerprint {
    private var h = -0x340d631b7bdddcdbL
    private fun mix(v: Int) { h = (h xor v.toLong()) * 0x100000001b3L }
    fun s(v: String?): Fingerprint { if (v == null) mix(0x1F) else { for (ch in v) mix(ch.code); mix(0x1E) }; return this }
    fun n(v: Long?): Fingerprint { if (v == null) mix(0x1F) else { mix((v ushr 32).toInt()); mix(v.toInt()); mix(0x1E) }; return this }
    fun n(v: Int?): Fingerprint = n(v?.toLong())
    fun n(v: Float?): Fingerprint = n(v?.toRawBits())
    val value get() = if (h == 0L) 1L else h
}

private fun fingerprint(e: ChannelEntity) = Fingerprint().s(e.id).s(e.sourceId).s(e.name).n(e.number).s(e.groupName).s(e.logo).s(e.tvgId)
    .s(e.url).n(e.catchupDays).s(e.catchupType).s(e.catchupSource).s(e.remoteId).value

private fun fingerprint(e: VodEntity) = Fingerprint().s(e.id).s(e.sourceId).n(e.kind).s(e.remoteId).s(e.name).s(e.groupName).s(e.poster)
    .s(e.url).n(e.year).n(e.rating).s(e.plot).n(e.added).n(e.tmdbId).value

private fun fingerprint(e: EpisodeEntity) = Fingerprint().s(e.id).s(e.seriesId).n(e.season).n(e.episode).s(e.title).s(e.url)
    .s(e.poster).s(e.plot).n(e.durationSec).value

/**
 * Primo anno fra 1930 e 2049 che compare come numero a sé nel titolo ("Film (2019)"). Equivale
 * alla regex `\b(19[3-9]\d|20[0-4]\d)\b`, ma senza regex: con centomila titoli costava secondi.
 */
internal fun findYear(text: String): Int? {
    fun word(c: Char) = c.isLetterOrDigit() || c == '_'
    var i = 0
    val n = text.length
    while (i + 4 <= n) {
        if (text[i].isDigit() && (i == 0 || !word(text[i - 1]))) {
            var j = i
            while (j < n && text[j].isDigit()) j++
            if (j - i == 4 && (j == n || !word(text[j]))) {
                val y = (text[i] - '0') * 1000 + (text[i + 1] - '0') * 100 + (text[i + 2] - '0') * 10 + (text[i + 3] - '0')
                if (y in 1930..2049) return y
            }
            i = j
        } else i++
    }
    return null
}
