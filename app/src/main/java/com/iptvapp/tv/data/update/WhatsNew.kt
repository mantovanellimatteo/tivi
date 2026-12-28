package com.iptvapp.tv.data.update

import android.content.Context
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.diag.EventLog as Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.IOException

/**
 * Novità della versione installata: dopo un aggiornamento la barra in alto le offre finché non si aprono, al massimo
 * per [OFFER_MS]. Il testo sono le note della release su GitHub, salvate per rileggerle da Informazioni.
 */
class WhatsNew(private val app: IptvApp) {
    private val prefs = app.getSharedPreferences("whatsnew", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val _notes = MutableStateFlow<String?>(null)
    /** Note della versione installata, già pulite; null finché non si conoscono. */
    val notes: StateFlow<String?> = _notes
    private val _offer = MutableStateFlow(false)
    /** L'app è stata aggiornata da poco e le novità non sono ancora state aperte. */
    val offer: StateFlow<Boolean> = _offer

    /** All'avvio: si è appena passati a una versione più nuova? */
    suspend fun start() {
        val code = BuildConfig.VERSION_CODE
        val seen = prefs.getInt(KEY_CODE, 0)
        val now = System.currentTimeMillis()
        if (code != seen) {
            val updated = isUpdate(code, seen, runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()?.let { it.firstInstallTime != it.lastUpdateTime } == true)
            prefs.edit().putInt(KEY_CODE, code).putLong(KEY_SINCE, if (updated) now else 0).remove(KEY_NOTES).apply()
        }
        _offer.value = offered(prefs.getLong(KEY_SINCE, 0), now)
        if (_offer.value) load()
    }

    /** Legge le note: già salvate, dall'ultimo controllo degli aggiornamenti, o da GitHub. Se non riesce riprova la volta dopo. */
    suspend fun load() = mutex.withLock {
        if (_notes.value != null) return@withLock
        prefs.getString(KEY_NOTES, null)?.let { _notes.value = it; return@withLock }
        try {
            val tag = "v${BuildConfig.VERSION_NAME}"
            val release = app.updater.cachedRelease()?.takeIf { it.tagName == tag } ?: withContext(Dispatchers.IO) {
                val req = Request.Builder().url(BuildConfig.UPDATE_API.removeSuffix("latest") + "tags/$tag")
                    .header("Accept", "application/vnd.github+json").header("User-Agent", "TiVi/${BuildConfig.VERSION_NAME}").build()
                app.http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("GitHub ha risposto ${r.code}")
                    json.decodeFromString<Updater.Release>(r.body.string())
                }
            }
            val text = plainNotes(release.body.orEmpty())
            if (text.isNotEmpty()) { prefs.edit().putString(KEY_NOTES, text).apply(); _notes.value = text }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Novità non scaricate: ${e.message}") }
    }

    fun markSeen() { prefs.edit().putLong(KEY_SINCE, 0).apply(); _offer.value = false }

    companion object {
        private const val TAG = "IptvUpdate"
        private const val KEY_CODE = "code"
        private const val KEY_SINCE = "since"
        private const val KEY_NOTES = "notes"
        internal const val OFFER_MS = 3 * 24 * 60 * 60 * 1000L

        /** [seen] = 0: prima versione con questa funzione, decide Android ([replaced]: installata sopra un'altra). */
        internal fun isUpdate(code: Int, seen: Int, replaced: Boolean) = if (seen == 0) replaced else code > seen
        internal fun offered(since: Long, now: Long) = since > 0 && now - since in 0 until OFFER_MS

        /** Note della release in testo semplice: senza Markdown e senza la parte sull'installazione dal computer. */
        fun plainNotes(md: String): String =
            md.replace("\r", "").substringBefore("**Installazione").lineSequence().map { it.trim() }
                .filterNot { it.startsWith("```") || it.equals("**Novità**", ignoreCase = true) }
                .map {
                    it.replace(Regex("^#+\\s*"), "").replace(Regex("^[-*]\\s+"), "•  ").replace("**", "").replace("`", "")
                        .replace(Regex("""\[([^]]+)]\([^)]+\)"""), "$1")
                }
                .joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
