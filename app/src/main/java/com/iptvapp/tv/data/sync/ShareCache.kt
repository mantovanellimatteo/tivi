package com.iptvapp.tv.data.sync

import com.iptvapp.tv.data.diag.EventLog as Log
import com.iptvapp.tv.IptvApp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import com.iptvapp.tv.i18n.tr

/**
 * Copia sulla share di quello che si scarica dal fornitore (playlist, guida): la prima TV che
 * aggiorna la lascia lì, le altre la prendono dalla rete di casa invece di riscaricarla.
 * Più veloce, e il fornitore vede un solo download invece di uno per TV.
 *
 * Sulla share: cache/<id>/meta.json (cifrato) che indica la cartella cache/<id>/<data>/ con i file,
 * compressi e cifrati come le impostazioni (contengono indirizzi con le credenziali). Ogni
 * pubblicazione va in una cartella nuova e la vecchia si cancella dopo: chi legge non mescola mai
 * due versioni.
 */
class ShareCache(private val app: IptvApp) {
    @Serializable
    data class Meta(
        val fetchedAt: Long,
        val device: String,
        val folder: String,
        val files: List<String>,
        /** Dati in più di chi pubblica (es. categorie Xtream), in JSON. */
        val extra: String? = null,
    )

    @Serializable
    private data class SealedMeta(val sealed: Sealed)

    data class Hit(val meta: Meta, val files: Map<String, File>)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Scarica dalla share la copia [id] se è stata presa dal fornitore dopo [newerThan]; i file
     * finiscono in [dir]. Null se non c'è, è vecchia o qualcosa va storto: si scarica dal fornitore.
     */
    suspend fun fetch(id: String, newerThan: Long, dir: File, progress: (String) -> Unit = {}): Hit? {
        val cfg = app.shareConfig.current()
        if (!cfg.active) return null
        val started = System.currentTimeMillis()
        val out = HashMap<String, File>()
        return runCatching {
            SmbStore(cfg).use {
                val raw = read("cache/$id/meta.json") ?: return@use null
                val meta = json.decodeFromString<Meta>(ShareCrypto.open(cfg, json.decodeFromString<SealedMeta>(raw.decodeToString()).sealed).decodeToString())
                if (meta.fetchedAt <= newerThan) return@use null
                for (name in meta.files) {
                    progress(tr("Copio dalla share: {0}…", name))
                    val f = File(dir, "share-$id-$name")
                    val input = readStream("cache/$id/${meta.folder}/$name.bin") ?: throw java.io.IOException("manca $name")
                    GZIPInputStream(ShareCrypto.openStream(cfg, input), 1 shl 16).use { gz -> f.outputStream().buffered(1 shl 16).use { gz.copyTo(it, 1 shl 16) } }
                    out[name] = f
                }
                Hit(meta, out.toMap())
            }
        }.onSuccess { hit ->
            if (hit != null) Log.i(TAG, "Dalla share in ${System.currentTimeMillis() - started} ms: ${hit.meta.files.joinToString()} (scaricati da ${hit.meta.device} ${ago(hit.meta.fetchedAt)})")
        }.onFailure { e ->
            out.values.forEach { it.delete() }
            Log.w(TAG, "Copia sulla share non usata (${e.javaClass.simpleName}: ${e.message}): si scarica dal fornitore")
        }.getOrNull()
    }

    /** Lascia sulla share i file appena scaricati dal fornitore. Se non riesce, pazienza: è solo una copia. */
    suspend fun publish(id: String, fetchedAt: Long, files: Map<String, File>, extra: String? = null, progress: (String) -> Unit = {}) {
        val cfg = app.shareConfig.current()
        if (!cfg.active || files.isEmpty()) return
        val tvName = app.tv.currentName()
        val started = System.currentTimeMillis()
        runCatching {
            progress(tr("Lascio una copia sulla share per le altre TV…"))
            SmbStore(cfg).use {
                val folder = fetchedAt.toString()
                ensure("cache/$id/$folder")
                for ((name, f) in files) {
                    writeStream("cache/$id/$folder/$name.bin") { out ->
                        GZIPOutputStream(ShareCrypto.sealStream(cfg, out), 1 shl 16).use { gz -> f.inputStream().buffered(1 shl 16).use { it.copyTo(gz, 1 shl 16) } }
                    }
                }
                val meta = Meta(fetchedAt, tvName, folder, files.keys.toList(), extra)
                val sealed = ShareCrypto.seal(cfg, json.encodeToString(Meta.serializer(), meta).encodeToByteArray())
                write("cache/$id/meta.json", json.encodeToString(SealedMeta.serializer(), SealedMeta(sealed)).encodeToByteArray())
                // Le versioni precedenti non servono più.
                list("cache/$id").filter { it != folder && it.all(Char::isDigit) }.forEach { runCatching { deleteDir("cache/$id/$it") } }
            }
        }.onSuccess {
            Log.i(TAG, "Copia lasciata sulla share in ${System.currentTimeMillis() - started} ms: ${files.keys.joinToString()} (${files.values.sumOf { it.length() } / 1_000_000} MB)")
        }.onFailure { e -> Log.w(TAG, "Copia sulla share non riuscita: ${e.message}") }
    }

    companion object {
        private const val TAG = "IptvShareCache"

        /** Nome della copia sulla share: impronta dei dati che la identificano (niente credenziali in chiaro). */
        fun id(vararg parts: String): String =
            MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

        private fun ago(t: Long): String {
            val min = (System.currentTimeMillis() - t) / 60_000
            return if (min < 60) "$min min fa" else "${min / 60} h fa"
        }
    }
}
