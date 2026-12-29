package com.iptvapp.tv.data.meta

import android.util.Log
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.source.SourceUrls
import com.iptvapp.tv.data.source.XtreamClient
import com.iptvapp.tv.data.source.int
import com.iptvapp.tv.data.source.float
import com.iptvapp.tv.data.source.str
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import com.iptvapp.tv.i18n.Lang

/**
 * Metadati di film e serie: prima i dati del provider (Xtream), poi TMDB in italiano
 * (trama, cast con foto, generi, sfondo, trailer YouTube) e, se c'è la chiave, i voti OMDb.
 */
class MetaRepository(private val app: IptvApp) {
    private val dao get() = app.metaDb.meta()
    private val inFlight = ConcurrentHashMap<String, Deferred<MetaEntity?>>()
    private val json = Json { ignoreUnknownKeys = true }

    fun tmdbKey(): String = app.settingsState.value.tmdbKey.ifBlank { BuildConfig.TMDB_KEY }.trim()
    fun omdbKey(): String = app.settingsState.value.omdbKey.ifBlank { BuildConfig.OMDB_KEY }.trim()

    fun cast(m: MetaEntity?): List<CastMember> =
        m?.castJson?.let { runCatching { json.decodeFromString<List<CastMember>>(it) }.getOrNull() }.orEmpty()

    suspend fun cached(key: String): MetaEntity? = dao.get(key)

    /** Scheda del contenuto: dalla cache se recente, altrimenti scaricata (una sola volta anche se chiesta più volte). */
    suspend fun forVod(v: VodEntity): MetaEntity? {
        val old = dao.get(v.id)
        if (old != null && isFresh(old)) return old
        val job = inFlight.computeIfAbsent(v.id) { app.appScope.async(start = CoroutineStart.LAZY) { load(v, old) } }
        return try { job.await() } finally { inFlight.remove(v.id, job) }
    }

    private fun isFresh(m: MetaEntity): Boolean {
        if (tmdbKey().isNotBlank() && !m.tmdbTried) return false
        val age = System.currentTimeMillis() - m.fetchedAt
        return age < if (m.tmdbId != null) 30 * DAY else 7 * DAY
    }

    private suspend fun load(v: VodEntity, old: MetaEntity?): MetaEntity? {
        val tv = v.kind == ContentKind.SERIES
        var m = MetaEntity(key = v.id, fetchedAt = System.currentTimeMillis(), tmdbId = v.tmdbId)
        runCatching { provider(v) }.onSuccess { p -> if (p != null) m = p.copy(tmdbId = p.tmdbId ?: v.tmdbId) }
            .onFailure { com.iptvapp.tv.data.diag.EventLog.w(TAG, "Info dal provider non disponibili: ${it.message}") }

        val key = tmdbKey()
        if (key.isNotBlank()) {
            val tmdb = TmdbClient(app.http, key)
            try {
                val clean = TitleCleaner.clean(v.name)
                var id = m.tmdbId
                var details = id?.let { runCatching { if (tv) tmdb.tv(it) else tmdb.movie(it) }.getOrNull() }
                if (details == null) {
                    id = tmdb.find(clean.title, clean.year ?: v.year, tv)
                    details = id?.let { if (tv) tmdb.tv(it) else tmdb.movie(it) }
                }
                m = if (id != null && details != null) {
                    Log.i(TAG, "TMDB: \"${v.name}\" → \"${clean.title}\" (${clean.year ?: "-"}) = $id")
                    fromTmdb(m.copy(tmdbId = id), details, tmdb, tv)
                } else {
                    Log.i(TAG, "TMDB: \"${v.name}\" → \"${clean.title}\" (${clean.year ?: "-"}) non trovato")
                    m.copy(tmdbId = null)
                }
                m = m.copy(tmdbTried = true)
            } catch (e: TmdbClient.AuthException) {
                com.iptvapp.tv.data.diag.EventLog.w(TAG, "Chiave TMDB rifiutata")
            } catch (e: IOException) {
                // Rete assente o TMDB irraggiungibile: meglio la vecchia scheda completa che una parziale.
                com.iptvapp.tv.data.diag.EventLog.w(TAG, "TMDB non raggiungibile: ${e.message}")
                if (old != null) return old
            }
        }

        val omdb = omdbKey()
        val imdb = m.imdbId
        if (omdb.isNotBlank() && imdb != null) {
            runCatching { OmdbClient(app.http, omdb).ratings(imdb) }
                .onSuccess { r -> if (r != null) m = m.copy(imdbRating = r.imdb, rtRating = r.rottenTomatoes) }
                .onFailure { com.iptvapp.tv.data.diag.EventLog.w(TAG, "OMDb: ${it.message}") }
        }
        dao.upsert(m)
        return m
    }

    /** Dati del server Xtream (get_vod_info / get_series_info): trama, cast, regia, trailer, id TMDB. */
    private suspend fun provider(v: VodEntity): MetaEntity? {
        val src = app.settings.current().sources.firstOrNull { it.id == v.sourceId } ?: return null
        val login = when (src.kind) {
            SourceKind.XTREAM -> SourceUrls.XtreamLogin(src.url, src.username, src.password)
            SourceKind.M3U -> SourceUrls.detectXtream(src.url) ?: return null
        }
        val client = XtreamClient(app.http, login.server, login.username, login.password, src.userAgent)
        val root = if (v.kind == ContentKind.SERIES) client.seriesInfo(v.remoteId) else client.vodInfo(v.remoteId)
        val i = root["info"] as? JsonObject ?: return null
        val backdrop = when (val b = i["backdrop_path"]) {
            is JsonArray -> (b.firstOrNull() as? JsonPrimitive)?.content
            is JsonPrimitive -> b.content
            else -> null
        }?.takeIf { it.startsWith("http") }
        val trailer = i.str("youtube_trailer")?.let(::youtubeId)
        return MetaEntity(
            key = v.id, fetchedAt = System.currentTimeMillis(),
            tmdbId = (i.int("tmdb_id") ?: i.int("tmdb"))?.takeIf { it > 0 },
            overview = i.str("plot") ?: i.str("description"),
            year = (i.str("releasedate") ?: i.str("releaseDate") ?: i.str("release_date"))?.take(4)?.toIntOrNull(),
            runtimeMin = (i.int("duration_secs")?.div(60) ?: i.int("episode_run_time"))?.takeIf { it > 0 },
            genres = i.str("genre"),
            tmdbRating = i.float("rating")?.takeIf { it > 0f },
            backdrop = backdrop,
            trailerKey = trailer, trailerLang = if (trailer != null) "?" else null,
            director = i.str("director"),
            castJson = i.str("cast")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(15)
                ?.map { CastMember(it) }?.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) },
        )
    }

    private suspend fun fromTmdb(base: MetaEntity, o: JsonObject, tmdb: TmdbClient, tv: Boolean): MetaEntity {
        val id = base.tmdbId!!
        fun names(arr: Any?) = (arr as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }
        val genres = names(o["genres"]).joinToString(", ").ifBlank { null }
        val votes = o.int("vote_count") ?: 0
        val rating = o.float("vote_average")?.takeIf { it > 0f && votes >= 5 }
        val credits = (o[if (tv) "aggregate_credits" else "credits"] as? JsonObject)
        val cast = (credits?.get("cast") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.take(15).mapNotNull { c ->
            val name = c.str("name") ?: return@mapNotNull null
            val role = if (tv) ((c["roles"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("character") else c.str("character")
            CastMember(name, role, TmdbClient.image(c.str("profile_path"), "w185"))
        }
        val director = if (tv) names(o["created_by"]).joinToString(", ").ifBlank { null }
        else (credits?.get("crew") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("job") == "Director" }.mapNotNull { it.str("name") }.distinct().joinToString(", ").ifBlank { null }
        val country = if (Lang.code == Lang.IT) "IT" else "US"
        val certification = if (tv) {
            ((o["content_ratings"] as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("iso_3166_1") == country }?.str("rating")
        } else {
            ((o["release_dates"] as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("iso_3166_1") == country }?.get("release_dates")?.let { it as? JsonArray }.orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("certification") }.firstOrNull()
        }
        val (trailer, lang) = pickTrailer(o["videos"] as? JsonObject) ?: (base.trailerKey to base.trailerLang)
        val overview = o.str("overview") ?: base.overview ?: tmdb.overviewEn(id, tv)
        return base.copy(
            title = o.str(if (tv) "name" else "title"),
            overview = overview,
            tagline = o.str("tagline"),
            year = o.str(if (tv) "first_air_date" else "release_date")?.take(4)?.toIntOrNull() ?: base.year,
            runtimeMin = (if (tv) (o["episode_run_time"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() } else o.int("runtime"))
                ?.takeIf { it > 0 } ?: base.runtimeMin,
            genres = genres ?: base.genres,
            certification = certification ?: base.certification,
            tmdbRating = rating ?: base.tmdbRating,
            tmdbVotes = votes.takeIf { rating != null },
            imdbId = if (tv) (o["external_ids"] as? JsonObject)?.str("imdb_id") else o.str("imdb_id"),
            poster = TmdbClient.image(o.str("poster_path"), "w500"),
            backdrop = TmdbClient.image(o.str("backdrop_path"), "w1280") ?: base.backdrop,
            trailerKey = trailer, trailerLang = lang,
            director = director ?: base.director,
            castJson = if (cast.isNotEmpty()) json.encodeToString(cast) else base.castJson,
            seasons = if (tv) o.int("number_of_seasons") else null,
        )
    }

    /** Trailer YouTube: prima nella lingua dell'app, poi nell'altra; ufficiale e "Trailer" prima di "Teaser". */
    private fun pickTrailer(videos: JsonObject?): Pair<String, String>? {
        val list = (videos?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.str("site") == "YouTube" && it.str("key") != null && it.str("type") in setOf("Trailer", "Teaser") }
        val best = list.minByOrNull { v ->
            val lang = when (v.str("iso_639_1")) { Lang.code -> 0; "en", "it" -> 10; else -> 20 }
            val type = if (v.str("type") == "Trailer") 0 else 4
            val official = if (v.str("official") == "true") 0 else 2
            lang + type + official
        } ?: return null
        return best.str("key")!! to (best.str("iso_639_1") ?: "?")
    }

    /** Titoli, trame e immagini degli episodi di una stagione (solo con TMDB). */
    suspend fun season(v: VodEntity, season: Int): Map<Int, EpisodeMeta> {
        val cached = dao.season(v.id, season)
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < 7 * DAY) return decodeSeason(cached.json)
        val key = tmdbKey().ifBlank { return emptyMap() }
        val tvId = dao.get(v.id)?.tmdbId ?: return emptyMap()
        return runCatching {
            val o = TmdbClient(app.http, key).season(tvId, season)
            val eps = (o["episodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                EpisodeMeta(
                    episode = e.int("episode_number") ?: return@mapNotNull null,
                    title = e.str("name"), overview = e.str("overview"),
                    still = TmdbClient.image(e.str("still_path"), "w500"), runtimeMin = e.int("runtime"),
                )
            }
            val text = json.encodeToString(eps)
            dao.upsertSeason(SeasonMetaEntity(v.id, season, System.currentTimeMillis(), text))
            eps.associateBy { it.episode }
        }.getOrElse { cached?.let { decodeSeason(it.json) } ?: emptyMap() }
    }

    private fun decodeSeason(text: String): Map<Int, EpisodeMeta> =
        runCatching { json.decodeFromString<List<EpisodeMeta>>(text) }.getOrDefault(emptyList()).associateBy { it.episode }

    suspend fun clear() { dao.clear(); dao.clearSeasons() }

    companion object {
        private const val TAG = "IptvMeta"
        private const val DAY = 24 * 3600_000L

        /** "https://www.youtube.com/watch?v=abc", "youtu.be/abc" o direttamente "abc" → "abc". */
        fun youtubeId(s: String): String? {
            val t = s.trim()
            Regex("""(?:v=|youtu\.be/|embed/|shorts/)([\w-]{11})""").find(t)?.let { return it.groupValues[1] }
            return t.takeIf { Regex("""[\w-]{11}""").matches(it) }
        }
    }
}
