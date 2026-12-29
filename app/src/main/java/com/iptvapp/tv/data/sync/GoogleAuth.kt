package com.iptvapp.tv.data.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import com.iptvapp.tv.i18n.tr

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Collegamento a Google Drive di questa TV: vale solo qui, le altre si collegano con lo stesso account. */
@Serializable
data class DriveConfig(val refreshToken: String = "", /** Come in [ShareConfig.deviceId]. */ val deviceId: String = "") {
    val active get() = refreshToken.isNotEmpty()
}

private object DriveSerializer : Serializer<DriveConfig> {
    override val defaultValue = DriveConfig()
    override suspend fun readFrom(input: InputStream) =
        runCatching { json.decodeFromString(DriveConfig.serializer(), input.readBytes().decodeToString()) }.getOrDefault(DriveConfig())
    override suspend fun writeTo(t: DriveConfig, output: OutputStream) { output.write(json.encodeToString(DriveConfig.serializer(), t).encodeToByteArray()) }
}

/** Fuori dai backup di Android: ripristinato su un'altra TV darebbe due TV con la stessa identità. */
class DriveConfigRepository(context: Context) {
    private val store: DataStore<DriveConfig> = DataStoreFactory.create(
        serializer = DriveSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { DriveConfig() },
        produceFile = { File(context.noBackupFilesDir, "drive.json") },
    )
    val config: Flow<DriveConfig> = store.data
    suspend fun current(): DriveConfig = store.data.first()
    suspend fun save(c: DriveConfig) = update { c }
    suspend fun update(transform: (DriveConfig) -> DriveConfig) { store.updateData(transform) }
}

/** L'accesso non vale più (revocato, o scaduto): serve ricollegare l'account. */
class DriveAccessLost : IOException(tr("Accesso a Google Drive scaduto o revocato: collega di nuovo l'account"))

/**
 * Accesso a Google per dispositivi senza tastiera: la TV mostra un codice, l'utente lo conferma dal telefono.
 * Con questo accesso Google concede solo i file creati dall'app (drive.file): rifiuta anche drive.appdata, che pure documenta.
 */
class GoogleAuth(private val http: OkHttpClient, private val clientId: String, private val clientSecret: String) {
    @Serializable
    data class DeviceCode(
        @SerialName("device_code") val deviceCode: String, @SerialName("user_code") val userCode: String,
        @SerialName("verification_url") val url: String, @SerialName("expires_in") val expiresIn: Long, val interval: Long = 5,
    )

    @Serializable
    private data class Token(
        @SerialName("access_token") val access: String? = null, @SerialName("refresh_token") val refresh: String? = null,
        @SerialName("expires_in") val expiresIn: Long = 0, val scope: String = "", val error: String? = null,
    )

    val available get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    @Volatile private var access: Triple<String, String, Long>? = null // refresh token, token di accesso, scadenza

    suspend fun start(): DeviceCode = withContext(Dispatchers.IO) {
        val (code, body) = post("https://oauth2.googleapis.com/device/code", "client_id" to clientId, "scope" to SCOPE)
        if (code != 200) throw IOException(tr("Google non accetta la richiesta ({0})", code))
        json.decodeFromString(DeviceCode.serializer(), body)
    }

    /** Aspetta che l'utente confermi dal telefono; restituisce il refresh token. */
    suspend fun await(d: DeviceCode): String {
        var wait = d.interval.coerceAtLeast(1)
        var left = d.expiresIn
        while (left > 0) {
            delay(wait * 1000); left -= wait
            val t = try {
                withContext(Dispatchers.IO) {
                    token("client_id" to clientId, "client_secret" to clientSecret, "device_code" to d.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")
                }
            } catch (e: IOException) { continue } // rete assente per un momento: si riprova fino alla scadenza del codice
            when (t.error) {
                null -> {
                    // Nella schermata di Google il permesso si può togliere: senza, non si può fare nulla.
                    if (SCOPE !in t.scope.split(' ')) throw IOException(tr("Manca il permesso su Drive: riprova e lascia attiva la voce richiesta"))
                    val refresh = t.refresh ?: throw IOException(tr("Google non ha dato un accesso duraturo: riprova"))
                    remember(refresh, t)
                    return refresh
                }
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5
                "access_denied" -> throw IOException(tr("Accesso non consentito dal telefono"))
                "expired_token" -> break
                else -> throw IOException(tr("Google ha risposto: {0}", t.error))
            }
        }
        throw IOException(tr("Il codice è scaduto: riprova"))
    }

    /** Token di accesso valido (dura circa un'ora). Bloccante: si chiama da un thread di rete. */
    @Synchronized
    fun accessToken(refresh: String, renew: Boolean = false): String {
        access?.let { (r, a, until) -> if (!renew && r == refresh && System.currentTimeMillis() < until) return a }
        val t = token("client_id" to clientId, "client_secret" to clientSecret, "refresh_token" to refresh, "grant_type" to "refresh_token")
        if (t.error == "invalid_grant") throw DriveAccessLost()
        if (t.error != null) throw IOException(tr("Google ha risposto: {0}", t.error))
        return remember(refresh, t)
    }

    private fun remember(refresh: String, t: Token): String {
        val a = t.access ?: throw IOException(tr("Risposta di Google non valida"))
        access = Triple(refresh, a, System.currentTimeMillis() + (t.expiresIn - 60) * 1000)
        return a
    }

    private fun token(vararg form: Pair<String, String>): Token {
        val (code, body) = post("https://oauth2.googleapis.com/token", *form)
        val t = runCatching { json.decodeFromString(Token.serializer(), body) }.getOrNull()
        if (t == null || (code != 200 && t.error == null) || code >= 500) throw IOException(tr("Google non risponde ({0})", code))
        return t
    }

    private fun post(url: String, vararg form: Pair<String, String>): Pair<Int, String> {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return http.newCall(Request.Builder().url(url).post(body).build()).execute().use { it.code to it.body.string() }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    }
}
