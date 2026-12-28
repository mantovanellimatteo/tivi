package com.iptvapp.tv.data.source

import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.settings.SourceKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Episodi: dal database per le playlist M3U, dal server (get_series_info) per Xtream. [refresh]: li richiede anche se ce ne sono già. */
suspend fun loadEpisodes(app: IptvApp, v: VodEntity, refresh: Boolean = false): List<EpisodeEntity> {
    val local = app.db.content().episodes(v.id)
    if (local.isNotEmpty() && !refresh) return local
    val src = app.settings.current().sources.firstOrNull { it.id == v.sourceId } ?: return local
    val login = when (src.kind) {
        SourceKind.XTREAM -> SourceUrls.XtreamLogin(src.url, src.username, src.password)
        SourceKind.M3U -> SourceUrls.detectXtream(src.url) ?: return local
    }
    return runCatching {
        val client = XtreamClient(app.http, login.server, login.username, login.password, src.userAgent)
        val root = client.seriesInfo(v.remoteId)
        val bySeason = root["episodes"] as? JsonObject ?: return@runCatching local
        val list = bySeason.entries.flatMap { (seasonKey, arr) ->
            (arr as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                val epId = e.str("id") ?: return@mapNotNull null
                val info = e["info"] as? JsonObject
                EpisodeEntity(
                    id = "${v.id}:$epId", seriesId = v.id,
                    season = e.int("season") ?: seasonKey.toIntOrNull() ?: 1,
                    episode = e.int("episode_num") ?: 0,
                    title = e.str("title") ?: "Episodio",
                    url = client.episodeUrl(epId, e.str("container_extension") ?: "mp4"),
                    poster = info?.str("movie_image"), plot = info?.str("plot"), durationSec = info?.int("duration_secs"),
                )
            }
        }.sortedWith(compareBy({ it.season }, { it.episode }))
        app.db.content().insertEpisodes(list) // cache: la prossima apertura è istantanea
        list
    }.getOrDefault(local)
}
