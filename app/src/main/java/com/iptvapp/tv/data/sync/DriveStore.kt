package com.iptvapp.tv.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import com.iptvapp.tv.i18n.tr

/**
 * Cartella "TiVì" sul Google Drive dell'utente. La crea l'app: a una TV Google non dà accesso agli altri file.
 * La chiave di cifratura è casuale e sta nelle proprietà private della cartella (appProperties), che Google mostra
 * solo a quest'app: la trovano le TV collegate allo stesso account, e chi riceve la cartella in condivisione no.
 *
 * [token]: token di accesso; con `true` se ne chiede uno nuovo.
 */
class DriveStore(private val http: OkHttpClient, private val token: (renew: Boolean) -> String) {
    @Serializable private data class Item(val id: String, val name: String = "", val modifiedTime: String = "", val createdTime: String = "", val appProperties: Map<String, String> = emptyMap())
    @Serializable private data class Items(val files: List<Item> = emptyList(), val nextPageToken: String? = null)
    @Serializable private data class NewFile(val name: String, val parents: List<String>? = null, val mimeType: String? = null, val appProperties: Map<String, String>? = null)

    private class Place(val folder: String, val key: SecretKey, val at: Long)
    @Volatile private var place: Place? = null

    suspend fun <T> use(block: SyncFolder.() -> T): T = withContext(Dispatchers.IO) {
        try { Folder(place()).block() } catch (e: IOException) {
            place = null // cartella o chiave possono essere sparite: la prossima volta si ricercano
            throw if (e is java.net.UnknownHostException) IOException(tr("Google Drive non raggiungibile: controlla internet"), e) else e
        }
    }

    /** Cartella e chiave si ricontrollano ogni tanto: l'utente può aver cancellato la cartella da Drive. */
    @Synchronized
    private fun place(): Place = place?.takeIf { System.currentTimeMillis() - it.at < PLACE_MS } ?: run {
        existing() ?: run {
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.toByteString().base64()
            create(NewFile("TiVì", mimeType = FOLDER, appProperties = mapOf("tivi" to "sync", KEY to key)), null)
            existing() ?: throw IOException(tr("Cartella su Google Drive non trovata: riprova"))
        }
    }.also { place = it }

    /** Se due TV creano la cartella nello stesso momento, tutte scelgono la più vecchia (e la sua chiave). */
    private fun existing(): Place? =
        find("mimeType = '$FOLDER' and trashed = false and 'me' in owners and appProperties has { key='tivi' and value='sync' }")
            .sortedWith(compareBy({ it.createdTime }, { it.id }))
            .firstNotNullOfOrNull { f ->
                f.appProperties[KEY]?.decodeBase64()?.toByteArray()?.takeIf { it.size == 32 }?.let { Place(f.id, SecretKeySpec(it, "AES"), System.currentTimeMillis()) }
            }

    private inner class Folder(private val place: Place) : SyncFolder {
        /** File per nome, il più recente per primo (un invio interrotto e ripetuto può lasciare un doppione). */
        private var files = load()
        private fun load() = find("'${place.folder}' in parents and trashed = false").groupBy { it.name }
            .mapValues { (_, l) -> l.sortedByDescending { it.modifiedTime } }.toMutableMap()

        override fun list(): List<String> { files = load(); return files.keys.toList() }
        override fun read(name: String): ByteArray? = files[name]?.firstOrNull()?.let { download(it.id) }
        override fun modified(name: String): Long = files[name]?.firstOrNull()?.let { millis(it.modifiedTime) } ?: 0
        override fun delete(name: String) { files.remove(name)?.forEach { remove(it.id) } }
        override fun write(name: String, bytes: ByteArray) {
            val old = files[name].orEmpty()
            val id = old.firstOrNull()?.id
            if (id != null && update(id, bytes)) old.drop(1).forEach { remove(it.id) }
            else files[name] = listOf(Item(create(NewFile(name, listOf(place.folder)), bytes), name))
        }
        override fun seal(plain: ByteArray) = ShareCrypto.seal(place.key, plain)
        override fun open(s: Sealed) = ShareCrypto.open(place.key, s)
    }

    private fun find(q: String): List<Item> {
        val out = mutableListOf<Item>()
        var page: String? = null
        do {
            val url = "$API/files".toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("spaces", "drive")
                .addQueryParameter("fields", "nextPageToken,files(id,name,modifiedTime,createdTime,appProperties)").addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }.build()
            val r = json.decodeFromString(Items.serializer(), call(Request.Builder().url(url))!!.decodeToString())
            out += r.files; page = r.nextPageToken
        } while (page != null)
        return out
    }

    private fun create(meta: NewFile, content: ByteArray?): String {
        val m = json.encodeToString(NewFile.serializer(), meta).toRequestBody(JSON_TYPE)
        val req = if (content == null) Request.Builder().url("$API/files?fields=id").post(m)
            else Request.Builder().url("$UPLOAD/files?uploadType=multipart&fields=id")
                .post(MultipartBody.Builder().setType("multipart/related".toMediaType()).addPart(m).addPart(content.toRequestBody(BINARY)).build())
        return json.decodeFromString(Item.serializer(), call(req)!!.decodeToString()).id
    }

    private fun download(id: String): ByteArray? = call(Request.Builder().url("$API/files/$id?alt=media"), single = true)
    private fun update(id: String, bytes: ByteArray): Boolean =
        call(Request.Builder().url("$UPLOAD/files/$id?uploadType=media&fields=id").patch(bytes.toRequestBody(BINARY)), single = true) != null
    private fun remove(id: String) { call(Request.Builder().url("$API/files/$id").delete(), single = true) }

    /** Null se il file non c'è (più). Token scaduto prima del previsto: se ne chiede uno nuovo e si riprova. */
    private fun call(b: Request.Builder, single: Boolean = false): ByteArray? {
        for (renew in listOf(false, true)) {
            http.newCall(b.header("Authorization", "Bearer ${token(renew)}").build()).execute().use { r ->
                if (r.isSuccessful) return r.body.bytes()
                val why = r.body.string()
                when {
                    r.code == 401 && !renew -> Unit
                    r.code == 401 -> throw DriveAccessLost()
                    r.code == 404 && single -> return null
                    "storageQuotaExceeded" in why -> throw IOException(tr("Spazio esaurito su Google Drive"))
                    r.code == 429 || "ateLimitExceeded" in why -> throw IOException(tr("Google Drive è occupato: si riprova fra poco"))
                    else -> throw IOException(tr("Google Drive ha risposto {0}", r.code))
                }
            }
        }
        throw DriveAccessLost()
    }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FOLDER = "application/vnd.google-apps.folder"
        const val KEY = "chiave"
        const val PLACE_MS = 10 * 60 * 1000L
        /** Ora di Google (RFC 3339, UTC). java.time manca su Android 7.1. */
        fun millis(t: String): Long? = runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(t)?.time
        }.getOrNull()
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        val BINARY = "application/octet-stream".toMediaType()
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }
}
