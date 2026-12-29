package com.iptvapp.tv.data.meta

import com.iptvapp.tv.data.source.await
import com.iptvapp.tv.data.source.int
import com.iptvapp.tv.data.source.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/**
 * Client TMDB (themoviedb.org) in italiano. Accetta sia la "API key" v3 (32 caratteri)
 * sia il "token di accesso in lettura" v4 (lungo, inizia con "eyJ").
 */
class TmdbClient(private val http: OkHttpClient, key: String) {
    private val key = key.trim()
    private val bearer = this.key.length > 40
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class AuthException : IOException(tr("Chiave TMDB non valida"))

    private suspend fun get(path: String, vararg params: Pair<String, String?>): JsonObject = withContext(Dispatchers.IO) {
        val url = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder().apply {
            if (!bearer) addQueryParameter("api_key", key)
            params.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) }
        }.build()
        http.newCall(request(url)).await().use { r ->
            if (r.code == 401) throw AuthException()
            if (!r.isSuccessful) throw IOException(tr("TMDB ha risposto {0}", r.code))
            json.parseToJsonElement(r.body.string()).jsonObject
        }
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("Accept", "application/json")
        .apply { if (bearer) header("Authorization", "Bearer $key") }
        .build()

    /** Verifica la chiave. */
    suspend fun check() { get("configuration") }

    /** Cerca un titolo; [tv] = serie. Restituisce l'id TMDB del risultato più credibile. */
    suspend fun find(title: String, year: Int?, tv: Boolean): Int? =
        // Con l'app in inglese i titoli della playlist possono essere comunque quelli italiani.
        find(title, year, tv, LANG) ?: if (Lang.code != Lang.IT) find(title, year, tv, "it-IT") else null

    private suspend fun find(title: String, year: Int?, tv: Boolean, lang: String): Int? {
        suspend fun search(y: Int?): List<JsonObject> = (get(
            if (tv) "search/tv" else "search/movie",
            "query" to title, "language" to lang, "include_adult" to "false",
            (if (tv) "first_air_date_year" else "year") to y?.toString(),
        )["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

        val wanted = TitleCleaner.norm(title)
        fun yearOf(o: JsonObject) = (o.str(if (tv) "first_air_date" else "release_date"))?.take(4)?.toIntOrNull()
        fun titles(o: JsonObject) = listOfNotNull(o.str("title"), o.str("name"), o.str("original_title"), o.str("original_name")).map(TitleCleaner::norm)
        fun pick(list: List<JsonObject>): JsonObject? {
            if (list.isEmpty()) return null
            // 1) titolo identico (e anno compatibile), 2) primo risultato se l'anno coincide,
            // 3) primo risultato se il titolo è contenuto nell'altro (es. sottotitoli diversi).
            list.firstOrNull { o -> wanted in titles(o) && (year == null || yearOf(o)?.let { kotlin.math.abs(it - year) <= 1 } != false) }?.let { return it }
            val first = list.first()
            if (year != null && yearOf(first)?.let { kotlin.math.abs(it - year) <= 1 } == true) return first
            if (titles(first).any { it.isNotEmpty() && (it.startsWith(wanted) || wanted.startsWith(it)) }) return first
            return null
        }
        val withYear = if (year != null) pick(search(year)) else null
        return (withYear ?: pick(search(null)))?.int("id")
    }

    suspend fun movie(id: Int): JsonObject = get(
        "movie/$id", "language" to LANG,
        "append_to_response" to "credits,videos,release_dates", "include_video_language" to "it,en,null",
    )

    suspend fun tv(id: Int): JsonObject = get(
        "tv/$id", "language" to LANG,
        "append_to_response" to "aggregate_credits,videos,content_ratings,external_ids", "include_video_language" to "it,en,null",
    )

    /** Trama in inglese, se manca quella italiana. */
    suspend fun overviewEn(id: Int, tv: Boolean): String? =
        runCatching { get(if (tv) "tv/$id" else "movie/$id", "language" to "en-US").str("overview") }.getOrNull()

    suspend fun season(tvId: Int, season: Int): JsonObject = get("tv/$tvId/season/$season", "language" to LANG)

    companion object {
        val LANG get() = if (Lang.code == Lang.IT) "it-IT" else "en-US"
        fun image(path: String?, size: String): String? = path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/$size$it" }
    }
}

/** OMDb (facoltativo): voti IMDb e Rotten Tomatoes a partire dall'id IMDb. */
class OmdbClient(private val http: OkHttpClient, private val key: String) {
    data class Ratings(val imdb: String?, val rottenTomatoes: String?)

    suspend fun ratings(imdbId: String): Ratings? = withContext(Dispatchers.IO) {
        val url = "https://www.omdbapi.com/".toHttpUrl().newBuilder()
            .addQueryParameter("i", imdbId).addQueryParameter("apikey", key.trim()).build()
        http.newCall(Request.Builder().url(url).build()).await().use { r ->
            if (r.code == 401) throw IOException(tr("Chiave OMDb non valida"))
            if (!r.isSuccessful) return@use null
            val o = Json.parseToJsonElement(r.body.string()).jsonObject
            if (o.str("Response") == "False") {
                if (o.str("Error")?.contains("API key", true) == true) throw IOException(tr("Chiave OMDb non valida"))
                return@use null
            }
            val rt = (o["Ratings"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("Source") == "Rotten Tomatoes" }?.str("Value")
            Ratings(o.str("imdbRating")?.takeIf { it != "N/A" }, rt)
        }
    }

    suspend fun check() {
        // "tt0111161" esiste sempre: serve solo a verificare la chiave.
        ratings("tt0111161")
    }
}

