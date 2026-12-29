package com.iptvapp.tv.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.IptvApp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import com.iptvapp.tv.i18n.tr

/**
 * Aggiornamento dall'app: legge l'ultima release su GitHub, scarica l'APK, ne verifica impronta
 * e firma e lo passa all'installatore di sistema (che chiede conferma all'utente).
 */
class Updater(private val app: IptvApp) {
    /** [dmUrl]: profilo di compilazione allegato alla release (vedi scripts/make-dm.sh), se c'è. */
    data class Info(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?, val dmUrl: String? = null, val dmSha256: String? = null)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: Info) : State
        data class Downloading(val info: Info, val progress: Float) : State
        /** Scaricato e verificato: manca il permesso "installa app sconosciute" oppure la conferma. */
        data class Ready(val info: Info, val file: File) : State
        data class Installing(val info: Info) : State
        data class Error(val message: String, val info: Info? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val mutex = Mutex()
    private val prefs = app.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Versione che l'utente ha rimandato con "Più tardi" in questa sessione: niente avviso ripetuto. */
    var postponed by mutableStateOf<String?>(null)

    val installedVersion: String get() = BuildConfig.VERSION_NAME

    private val _beta = MutableStateFlow(prefs.getBoolean(KEY_BETA, false))
    /** Riceve anche le versioni di prova. Vale per questa TV: non si sincronizza con le altre. */
    val beta: StateFlow<Boolean> = _beta

    /** Cambia canale e ricontrolla subito. Spegnendolo la beta installata resta, fino alla stabile successiva. */
    suspend fun setBeta(on: Boolean) {
        prefs.edit().putBoolean(KEY_BETA, on).remove(KEY_CACHED).apply()
        _beta.value = on
        check()
    }

    /** [auto]: controllo all'avvio, al massimo una volta ogni [AUTO_INTERVAL]. */
    suspend fun check(auto: Boolean = false) = mutex.withLock {
        if (auto && System.currentTimeMillis() - prefs.getLong(KEY_LAST, 0) < AUTO_INTERVAL) {
            // Avviso già noto da un controllo recente: lo si ripropone senza interrogare GitHub.
            prefs.getString(KEY_CACHED, null)?.let { runCatching { decide(json.decodeFromString<Release>(it)) } }
            return@withLock
        }
        if (_state.value is State.Downloading || _state.value is State.Installing) return@withLock
        _state.value = State.Checking
        runCatching {
            val wanted = _beta.value
            val body = withContext(Dispatchers.IO) {
                // "latest" di GitHub non comprende mai le versioni di prova: per quelle serve l'elenco.
                val url = if (wanted) BuildConfig.UPDATE_API.removeSuffix("/latest") + "?per_page=20" else BuildConfig.UPDATE_API
                val req = Request.Builder().url(url)
                    .header("Accept", "application/vnd.github+json").header("User-Agent", "TiVi/${BuildConfig.VERSION_NAME}").build()
                app.http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException(if (r.code == 404) tr("Nessuna versione pubblicata") else tr("GitHub ha risposto {0}", r.code))
                    r.body.string()
                }
            }
            val release = if (wanted) newest(json.decodeFromString<List<Release>>(body)) ?: throw IOException(tr("Nessuna versione pubblicata"))
                else json.decodeFromString<Release>(body)
            prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).putString(KEY_CACHED, json.encodeToString(Release.serializer(), release)).apply()
            decide(release)
        }.onFailure { e ->
            Log.w(TAG, "Controllo aggiornamenti non riuscito: ${e.message}")
            _state.value = if (auto) State.Idle else State.Error(e.message ?: tr("Controllo non riuscito"))
        }
    }

    /** La release trovata dall'ultimo controllo. */
    internal fun cachedRelease(): Release? = prefs.getString(KEY_CACHED, null)?.let { runCatching { json.decodeFromString<Release>(it) }.getOrNull() }

    private fun decide(r: Release) {
        val version = r.tagName.removePrefix("v")
        val asset = r.assets.firstOrNull { it.name.endsWith(".apk") }
        val dm = asset?.let { a -> r.assets.firstOrNull { it.name == a.name.removeSuffix(".apk") + ".dm" } }
        _state.value = if (asset == null || compareVersions(version, installedVersion) <= 0) State.UpToDate
        else State.Available(Info(
            version, r.body.orEmpty(), asset.url, asset.size, asset.digest?.removePrefix("sha256:")?.lowercase(),
            dm?.url, dm?.digest?.removePrefix("sha256:")?.lowercase(),
        ))
    }

    /** Scarica e verifica; se si può, avvia subito l'installazione. */
    suspend fun download(info: Info) {
        if (_state.value is State.Downloading) return
        _state.value = State.Downloading(info, 0f)
        runCatching {
            val dir = File(app.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
            val file = File(dir, "TiVi-${info.version}.apk")
            withContext(Dispatchers.IO) {
                val md = MessageDigest.getInstance("SHA-256")
                app.http.newCall(Request.Builder().url(info.url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException(tr("Download non riuscito ({0})", r.code))
                    val total = r.body.contentLength().takeIf { it > 0 } ?: info.size
                    r.body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastShown = 0f
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                val p = if (total > 0) done.toFloat() / total else 0f
                                if (p - lastShown >= 0.01f) { lastShown = p; _state.value = State.Downloading(info, p) }
                            }
                        }
                    }
                }
                val hex = md.digest().joinToString("") { "%02x".format(it) }
                if (info.sha256 != null && hex != info.sha256) throw IOException(tr("Il file scaricato è danneggiato: riprova"))
                checkSignature(file)
                fetchProfile(info, File(dir, "TiVi-${info.version}.dm"))
            }
            _state.value = State.Ready(info, file)
            install()
        }.onFailure { e ->
            Log.w(TAG, "Aggiornamento non riuscito: ${e.message}")
            _state.value = State.Error(e.message ?: tr("Aggiornamento non riuscito"), info)
        }
    }

    /**
     * Profilo di compilazione (Android 12+): con quello il sistema compila l'app già durante
     * l'installazione, invece di farla girare lenta finché la TV non lo fa da sola di notte.
     * Facoltativo: se manca o non si scarica, si installa solo l'APK.
     */
    private fun fetchProfile(info: Info, dest: File) {
        val url = info.dmUrl ?: return
        if (Build.VERSION.SDK_INT < 31) return
        runCatching {
            app.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("risposta ${r.code}")
                val bytes = r.body.bytes()
                val hex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                if (info.dmSha256 != null && hex != info.dmSha256) throw IOException(tr("impronta diversa"))
                dest.writeBytes(bytes)
            }
        }.onFailure { e -> dest.delete(); Log.w(TAG, "Profilo di compilazione non scaricato: ${e.message}") }
    }

    /** La firma deve essere la stessa della versione installata, altrimenti Android rifiuta l'aggiornamento. */
    private fun checkSignature(file: File) {
        val pm = app.packageManager
        // Android 8.1 (API 27) non ha ancora signingInfo: lì si usano le firme col metodo vecchio.
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        @Suppress("DEPRECATION")
        // Servono tutti e due: su Android 9, 10 e 13 la firma di un file APK si legge solo chiedendo anche GET_SIGNATURES.
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES
        val apk = pm.getPackageArchiveInfo(file.path, flags) ?: throw IOException(tr("Il file scaricato non è un'app valida"))
        if (apk.packageName != app.packageName) throw IOException(tr("Il file scaricato non è TiVì"))
        @Suppress("DEPRECATION")
        fun signers(info: android.content.pm.PackageInfo) =
            ((if (modern) info.signingInfo?.apkContentsSigners else null)?.takeIf { it.isNotEmpty() } ?: info.signatures)
                ?.map { it.toCharsString() }?.toSet()
        val mine = signers(pm.getPackageInfo(app.packageName, flags))
        val theirs = signers(apk)
        if (differentKey(mine, theirs)) throw IOException(DIFFERENT_KEY)
        if (mine.isNullOrEmpty() || theirs.isNullOrEmpty()) Log.w(TAG, "Firma non leggibile: la controlla Android durante l'installazione")
    }

    /** Serve il permesso "installa app sconosciute" per TiVì (lo si concede una volta dalle impostazioni di sistema). */
    fun canInstall(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.packageManager.canRequestPackageInstalls()
        // Fino ad Android 7.1 il permesso è l'interruttore generale "Origini sconosciute".
        else @Suppress("DEPRECATION") (Settings.Secure.getInt(app.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1)

    /** Apre la schermata di sistema del permesso; su alcune TV manca e si ripiega sulle impostazioni di sicurezza. */
    fun openInstallPermission(context: Context) {
        val intents = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")) else null,
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in intents) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }

    /** Passa l'APK pronto all'installatore di sistema. */
    suspend fun install() {
        val ready = _state.value as? State.Ready ?: return
        if (!canInstall()) return // la UI mostra il pulsante per concedere il permesso
        _state.value = State.Installing(ready.info)
        runCatching {
            withContext(Dispatchers.IO) {
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                val dm = File(ready.file.path.removeSuffix(".apk") + ".dm").takeIf { it.exists() }
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, ready.file.length()).use { out ->
                        ready.file.inputStream().use { it.copyTo(out) }
                        s.fsync(out)
                    }
                    // Stesso nome dell'APK: il sistema lo riconosce come suo profilo di compilazione.
                    dm?.let { f -> s.openWrite("base.dm", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) } }
                    lastWithProfile = dm != null
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java), flags)
                    s.commit(pi.intentSender)
                }
            }
        }.onFailure { e -> _state.value = State.Error(e.message ?: tr("Installazione non riuscita"), ready.info) }
    }

    /** L'ultima installazione aveva il profilo di compilazione: se fallisce, si riprova senza. */
    @Volatile private var lastWithProfile = false

    /** Esito dall'installatore (vedi [InstallReceiver]). */
    internal fun onInstallResult(status: Int, message: String?) {
        val info = (_state.value as? State.Installing)?.info
        val file = File(File(app.cacheDir, "updates"), "TiVi-${info?.version}.apk")
        if (info != null && lastWithProfile && status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_PENDING_USER_ACTION &&
            status != PackageInstaller.STATUS_FAILURE_ABORTED && file.exists()) {
            Log.w(TAG, "Installazione con profilo non riuscita ($message): si riprova con il solo APK")
            File(file.path.removeSuffix(".apk") + ".dm").delete()
            lastWithProfile = false
            _state.value = State.Ready(info, file)
            app.appScope.launch { install() }
            return
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit
            PackageInstaller.STATUS_SUCCESS -> Unit // l'app viene chiusa e sostituita
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = info?.let { State.Available(it) } ?: State.Idle
            else -> _state.value = State.Error(
                if (message?.contains("UPDATE_INCOMPATIBLE") == true) DIFFERENT_KEY else message ?: tr("Installazione non riuscita"), info,
            )
        }
    }

    @Serializable
    internal data class Release(
        @SerialName("tag_name") val tagName: String, val body: String? = null, val assets: List<Asset> = emptyList(), val draft: Boolean = false,
    )

    @Serializable
    internal data class Asset(val name: String, val size: Long, @SerialName("browser_download_url") val url: String, val digest: String? = null)

    companion object {
        private const val TAG = "IptvUpdate"
        private const val KEY_LAST = "lastCheck"
        private const val KEY_CACHED = "lastRelease"
        private const val KEY_BETA = "beta"
        private val DIFFERENT_KEY get() =
            tr("La nuova versione è firmata con una chiave diversa: per passarci disinstalla TiVì e installala di nuovo (una volta sola).")

        /** Solo se entrambe le firme sono note e diverse: una firma non letta non vuol dire "chiave diversa". */
        internal fun differentKey(mine: Set<String>?, theirs: Set<String>?): Boolean =
            !mine.isNullOrEmpty() && !theirs.isNullOrEmpty() && mine != theirs
        private const val AUTO_INTERVAL = 12 * 60 * 60 * 1000L

        /** La più recente fra stabili e beta, installabile (con l'APK allegato). */
        internal fun newest(list: List<Release>): Release? =
            list.filter { r -> !r.draft && r.assets.any { it.name.endsWith(".apk") } }
                .maxWithOrNull { a, b -> compareVersions(a.tagName.removePrefix("v"), b.tagName.removePrefix("v")) }

        /** "0.8b", "0.8b2" (anche "0.8-beta.2"): numeri della versione e numero della beta. */
        private val BETA = Regex("""(?<=\d)-?b(?:eta)?\.?(\d*)$""")
        /** Numero della beta; una versione definitiva viene dopo tutte le sue beta. */
        private fun betaOf(v: String): Int = BETA.find(v)?.let { it.groupValues[1].toIntOrNull() ?: 1 } ?: Int.MAX_VALUE
        private fun numbers(v: String) = v.replace(BETA, "").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        /** Confronto numerico: "0.2.10" > "0.2.9", "0.8" > "0.8b2" > "0.8b" > "0.7.1". Altri suffissi non contano. */
        fun compareVersions(a: String, b: String): Int {
            val x = numbers(a)
            val y = numbers(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return betaOf(a).compareTo(betaOf(b))
        }
    }
}
