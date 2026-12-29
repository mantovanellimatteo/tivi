package com.iptvapp.tv.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.home.Suite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import com.iptvapp.tv.i18n.tr

/**
 * Installa TiVì Launcher (la schermata Home compagna) da GitHub. Non c'è nulla da configurare: appena
 * aperto chiede a TiVì tema, canali e impostazioni condivise (vedi SuiteProvider). Dopo si aggiorna da solo.
 */
class LauncherInstaller(private val app: IptvApp) {
    sealed interface State {
        data object Idle : State
        data class Downloading(val progress: Float) : State
        /** Scaricato e verificato: manca il permesso "installa app sconosciute". */
        data class Ready(val file: File) : State
        data object Installing : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private val json = Json { ignoreUnknownKeys = true }

    /** Il launcher vuole Android 8. */
    val supported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    fun installed(): Boolean = try { app.packageManager.getPackageInfo(Suite.LAUNCHER, 0); true } catch (e: PackageManager.NameNotFoundException) { false }

    fun open(context: Context): Boolean {
        val pm = app.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(Suite.LAUNCHER) ?: pm.getLaunchIntentForPackage(Suite.LAUNCHER) ?: return false
        return runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /** Cerca l'ultima versione, la scarica, la verifica e avvia l'installazione. */
    suspend fun download() {
        if (_state.value is State.Downloading || _state.value is State.Installing) return
        _state.value = State.Downloading(0f)
        runCatching {
            val file = withContext(Dispatchers.IO) {
                val asset = latest()
                val sha = asset.digest?.removePrefix("sha256:")?.lowercase()
                val dir = File(app.cacheDir, "launcher").apply { deleteRecursively(); mkdirs() }
                val f = File(dir, "launcher.apk")
                val md = MessageDigest.getInstance("SHA-256")
                app.http.newCall(Request.Builder().url(asset.url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException(tr("Download non riuscito ({0})", r.code))
                    r.body.byteStream().use { input ->
                        f.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var shown = 0f
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                                val p = if (asset.size > 0) (done.toFloat() / asset.size).coerceAtMost(1f) else 0f
                                if (p - shown >= 0.01f) { shown = p; _state.value = State.Downloading(p) }
                            }
                        }
                    }
                }
                if (sha != null && md.digest().joinToString("") { "%02x".format(it) } != sha) throw IOException(tr("Il file scaricato è danneggiato: riprova"))
                checkSignature(f)
                f
            }
            _state.value = State.Ready(file)
            install()
        }.onFailure { fail(it.message ?: tr("Installazione non riuscita")) }
    }

    private fun latest(): Updater.Asset {
        val req = Request.Builder().url(API).header("Accept", "application/vnd.github+json").header("User-Agent", "TiVi/${BuildConfig.VERSION_NAME}").build()
        val body = app.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException(if (r.code == 404) tr("TiVì Launcher non è ancora disponibile") else tr("GitHub ha risposto {0}", r.code))
            r.body.string()
        }
        return json.decodeFromString<Updater.Release>(body).assets.firstOrNull { it.name.endsWith(".apk") }
            ?: throw IOException(tr("TiVì Launcher non è ancora disponibile"))
    }

    /**
     * È una prima installazione: Android accetterebbe qualunque firma. Qui si pretende quella del launcher,
     * la stessa a cui TiVì affida i propri dati; se non si riesce a leggerla non si installa.
     */
    @Suppress("DEPRECATION")
    private fun checkSignature(file: File) {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES
        val apk = app.packageManager.getPackageArchiveInfo(file.path, flags) ?: throw IOException(tr("Il file scaricato non è un'app valida"))
        val signers = ((if (modern) apk.signingInfo?.apkContentsSigners else null)?.takeIf { it.isNotEmpty() } ?: apk.signatures).orEmpty()
        if (apk.packageName != Suite.LAUNCHER || signers.size != 1 || !Suite.isLauncherKey(signers[0].toByteArray()))
            throw IOException(tr("Il file scaricato non è TiVì Launcher"))
    }

    suspend fun install() {
        val ready = _state.value as? State.Ready ?: return
        if (!app.updater.canInstall()) return // la scheda mostra il pulsante per concedere il permesso
        _state.value = State.Installing
        runCatching {
            withContext(Dispatchers.IO) {
                val installer = app.packageManager.packageInstaller
                val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(Suite.LAUNCHER) })
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, ready.file.length()).use { out -> ready.file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java).putExtra(EXTRA, true), flags).intentSender)
                }
            }
        }.onFailure { fail(it.message ?: tr("Installazione non riuscita")) }
    }

    /** Esito dall'installatore di sistema (vedi [InstallReceiver]). */
    internal fun onInstallResult(status: Int, message: String?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {
                File(app.cacheDir, "launcher").deleteRecursively()
                _state.value = State.Idle
            }
            else -> fail(message ?: tr("Installazione non riuscita"))
        }
    }

    private fun fail(message: String) {
        Log.w(TAG, "TiVì Launcher non installato: $message")
        _state.value = State.Error(message)
    }

    companion object {
        /** Nell'intent dell'esito: riguarda il launcher e non un aggiornamento di TiVì. */
        internal const val EXTRA = "launcher"
        private const val TAG = "IptvUpdate"
        private const val API = "https://api.github.com/repos/mantovanellimatteo/tivi-launcher/releases/latest"
    }
}
