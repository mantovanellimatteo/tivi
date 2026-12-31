package com.iptvapp.tv.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import com.iptvapp.tv.i18n.tr

object SourceUrls {
    data class XtreamLogin(val server: String, val username: String, val password: String)

    /** Aggiunge http:// se manca e toglie la barra finale. */
    fun normalizeServer(raw: String): String {
        val t = raw.trim().trimEnd('/')
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "http://$t"
    }

    /** Riconosce i link Xtream (…/get.php?username=…&password=…) dentro un URL M3U. */
    fun detectXtream(url: String): XtreamLogin? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        val path = u.encodedPath
        if (!path.endsWith("/get.php") && !path.endsWith("/player_api.php")) return null
        val user = u.queryParameter("username")?.takeIf { it.isNotBlank() } ?: return null
        val pass = u.queryParameter("password") ?: return null
        val prefix = path.substringBeforeLast('/')
        val server = u.newBuilder().encodedPath(if (prefix.isEmpty()) "/" else prefix).query(null).build().toString().trimEnd('/')
        return XtreamLogin(server, user, pass)
    }

    /**
     * Numero del contenuto in un indirizzo della playlist M3U di un server Xtream (…/utente/password/123.ts): è lo
     * stesso che danno i dati del server. null se l'indirizzo è fatto in un altro modo.
     */
    fun streamId(url: String, login: XtreamLogin): String? {
        val parts = url.toHttpUrlOrNull()?.pathSegments ?: return null
        if (parts.size < 3 || parts[parts.size - 2] != login.password || parts[parts.size - 3] != login.username) return null
        return parts.last().substringBefore('.').takeIf { id -> id.isNotEmpty() && id.all { it in '0'..'9' } }
    }
}

fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

fun JsonObject.int(key: String): Int? = str(key)?.let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() }
fun JsonObject.float(key: String): Float? = str(key)?.replace(',', '.')?.toFloatOrNull()
fun JsonObject.long(key: String): Long? = str(key)?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }

/** Client per l'API "player_api.php" dei server Xtream Codes. */
class XtreamClient(
    @PublishedApi internal val http: OkHttpClient,
    server: String,
    private val username: String,
    private val password: String,
    private val userAgent: String?,
) {
    private val base: HttpUrl = (SourceUrls.normalizeServer(server) + "/").toHttpUrlOrNull()
        ?: throw IOException(tr("Indirizzo del server non valido"))
    @PublishedApi internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @PublishedApi internal fun api(action: String?, vararg extra: Pair<String, String>): HttpUrl = base.newBuilder()
        .addPathSegment("player_api.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action) }
        .apply { extra.forEach { addQueryParameter(it.first, it.second) } }
        .build()

    @PublishedApi internal fun request(url: HttpUrl) = Request.Builder().url(url)
        .apply { if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent) }
        .build()

    private fun streamUrl(kind: String, id: String, ext: String): String {
        val last = "$id.$ext"
        // Con centomila film costruire ogni URL da capo costa secondi: il prefisso si calcola una
        // volta, e si attacca l'ultimo pezzo quando non va codificato (id numerici, quasi sempre).
        if (last.all { it.isLetterOrDigit() && it.code < 128 || it == '.' || it == '-' || it == '_' }) {
            val prefix = prefixes.getOrPut(kind) {
                base.newBuilder().addPathSegment(kind).addPathSegment(username).addPathSegment(password).build().toString().trimEnd('/')
            }
            return "$prefix/$last"
        }
        return base.newBuilder()
            .addPathSegment(kind).addPathSegment(username).addPathSegment(password)
            .addPathSegment(last).build().toString()
    }

    private val prefixes = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun liveUrl(streamId: String) = streamUrl("live", streamId, "ts")
    fun movieUrl(streamId: String, ext: String) = streamUrl("movie", streamId, ext)
    fun episodeUrl(episodeId: String, ext: String) = streamUrl("series", episodeId, ext)
    val epgUrl: String
        get() = base.newBuilder().addPathSegment("xmltv.php")
            .addQueryParameter("username", username).addQueryParameter("password", password).build().toString()

    /** Verifica le credenziali. Restituisce un messaggio d'errore leggibile se falliscono. */
    suspend fun authenticate(): Result<JsonObject> = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(request(api(null))).await().use { r ->
                if (!r.isSuccessful) throw IOException(tr("Il server ha risposto {0}", r.code))
                val root = json.parseToJsonElement(r.body.string()).jsonObject
                val info = root["user_info"] as? JsonObject ?: throw IOException(tr("Risposta non Xtream"))
                if (info.int("auth") != 1) throw IOException(tr("Utente o password non validi"))
                if (info.str("status")?.equals("Active", true) == false) throw IOException(tr("Abbonamento non attivo ({0})", info.str("status")))
                root
            }
        }
    }

    suspend fun categories(action: String): Map<String, String> = withContext(Dispatchers.IO) {
        http.newCall(request(api(action))).await().use { r ->
            val el = json.parseToJsonElement(r.body.string())
            (el as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .mapNotNull { o -> o.str("category_id")?.let { id -> id to (o.str("category_name") ?: "Altri") } }
                .toMap(LinkedHashMap())
        }
    }

    suspend fun download(action: String, dest: java.io.File, onBytes: (Long) -> Unit = {}) =
        http.downloadTo(request(api(action)), dest, onBytes)

    /** Legge un array JSON enorme un oggetto alla volta (decine di migliaia di film senza esaurire la RAM). */
    @OptIn(ExperimentalSerializationApi::class)
    inline fun <T> parseArray(file: java.io.File, block: (Sequence<JsonObject>) -> T): T =
        file.inputStream().buffered().use { input ->
            val seq = runCatching { json.decodeToSequence<JsonElement>(input, DecodeSequenceMode.AUTO_DETECT) }
                .getOrDefault(emptySequence())
                .mapNotNull { it as? JsonObject }
            block(seq)
        }

    suspend fun vodInfo(vodId: String): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request(api("get_vod_info", "vod_id" to vodId))).await().use { r ->
            json.parseToJsonElement(r.body.string()) as? JsonObject ?: JsonObject(emptyMap())
        }
    }

    suspend fun seriesInfo(seriesId: String): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request(api("get_series_info", "series_id" to seriesId))).await().use { r ->
            json.parseToJsonElement(r.body.string()).jsonObject
        }
    }
}
