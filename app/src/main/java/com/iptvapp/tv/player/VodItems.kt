package com.iptvapp.tv.player

import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.rec.Recordings
import com.iptvapp.tv.data.source.loadEpisodes
import com.iptvapp.tv.data.user.PlayKind

/** Qualcosa da riprodurre on demand: un film o un episodio. */
data class VodItem(
    val id: String,
    val kind: Int,
    val title: String,
    val subtitle: String?,
    val url: String,
    val image: String?,
    /** Per gli episodi: la serie. */
    val parentId: String?,
    val sourceId: String,
    /** Punto da cui partire (ms). */
    val startMs: Long,
)

object VodItems {
    /** Sotto questa soglia il punto salvato non vale una ripresa; oltre il 95% il titolo è considerato visto. */
    private const val MIN_RESUME_MS = 30_000L
    const val FINISHED_FRACTION = 0.95
    private val SEASON_CODE = Regex("""\b[Ss]\d{1,2}\s?[Ee]\d{1,3}\b""")

    /**
     * Risolve un id in qualcosa da riprodurre:
     * film → il film; episodio → l'episodio; serie → l'episodio da cui riprendere (o il primo).
     * [startMs] < 0 significa "riprendi dal punto salvato, se c'è".
     */
    suspend fun resolve(app: IptvApp, id: String, startMs: Long): VodItem? {
        if (id.startsWith(Recordings.PLAY_PREFIX)) {
            val file = id.removePrefix(Recordings.PLAY_PREFIX)
            val info = runCatching { app.recordings.info(file) }.getOrNull()
            val day = java.text.SimpleDateFormat("EEE d MMM, HH:mm", com.iptvapp.tv.i18n.Lang.locale)
            return VodItem(
                id, PlayKind.RECORDING, info?.title ?: file.substringAfterLast('/').substringBeforeLast('.'),
                info?.let { "${it.channelName} · ${day.format(java.util.Date(it.start))}" }, Recordings.uriFor(file),
                info?.logo, null, "", start(app, id, startMs),
            )
        }
        val dao = app.db.content()
        dao.vod(id)?.let { v ->
            return when (v.kind) {
                ContentKind.SERIES -> nextForSeries(app, v)
                else -> v.url?.let { url ->
                    VodItem(v.id, PlayKind.MOVIE, v.name, v.year?.toString(), url, v.poster, null, v.sourceId, start(app, v.id, startMs))
                }
            }
        }
        dao.episode(id)?.let { e ->
            val series = dao.vod(e.seriesId) ?: return null
            return episodeItem(series, e, start(app, e.id, startMs))
        }
        // Episodio iniziato su un'altra TV: qui la serie non è mai stata aperta e i suoi episodi non sono
        // ancora stati scaricati. Si scaricano ora; se l'episodio non c'è più, si riprende dalla serie.
        val seriesId = app.userDb.user().progress(id)?.parentId ?: id.substringBeforeLast(':', "")
        val series = dao.vod(seriesId) ?: return null
        val e = loadEpisodes(app, series).firstOrNull { it.id == id } ?: return nextForSeries(app, series)
        return episodeItem(series, e, start(app, e.id, startMs))
    }

    /** Episodio successivo a [current], se esiste. */
    suspend fun next(app: IptvApp, current: VodItem): VodItem? {
        val seriesId = current.parentId ?: return null
        val series = app.db.content().vod(seriesId) ?: return null
        val eps = app.db.content().episodes(seriesId)
        val i = eps.indexOfFirst { it.id == current.id }
        return eps.getOrNull(i + 1)?.takeIf { i >= 0 }?.let { episodeItem(series, it, 0) }
    }

    fun episodeLabel(e: EpisodeEntity, series: VodEntity): String {
        // Molti fornitori ripetono serie, anno e codice: "Serie - Titolo (2008) - S01E01 - Nome". Resta solo "Nome".
        val code = SEASON_CODE.find(e.title)
        val t = (if (code != null) e.title.substring(code.range.last + 1) else e.title.removePrefix(series.name)).trim(' ', '-', '.', ':', '|')
        return "S${e.season} E${e.episode}" + if (t.isNotBlank()) " · $t" else ""
    }

    private fun episodeItem(series: VodEntity, e: EpisodeEntity, startMs: Long) = VodItem(
        id = e.id, kind = PlayKind.EPISODE, title = series.name, subtitle = episodeLabel(e, series),
        url = e.url, image = e.poster ?: series.poster, parentId = series.id, sourceId = series.sourceId, startMs = startMs,
    )

    private suspend fun start(app: IptvApp, id: String, requested: Long): Long {
        if (requested >= 0) return requested
        val p = app.userDb.user().progress(id) ?: return 0
        return if (!p.finished && p.positionMs > MIN_RESUME_MS) (p.positionMs - 5_000).coerceAtLeast(0) else 0
    }

    /** Serie: l'ultimo episodio iniziato, o il successivo a quello finito, o il primo. */
    private suspend fun nextForSeries(app: IptvApp, series: VodEntity): VodItem? {
        val eps = loadEpisodes(app, series)
        if (eps.isEmpty()) return null
        val last = app.userDb.user().progressForSeries(series.id).firstOrNull()
        val i = last?.let { p -> eps.indexOfFirst { it.id == p.itemId } } ?: -1
        return when {
            i < 0 -> episodeItem(series, eps.first(), 0)
            !last!!.finished -> episodeItem(series, eps[i], start(app, eps[i].id, -1))
            else -> episodeItem(series, eps.getOrNull(i + 1) ?: eps[i], 0)
        }
    }
}
