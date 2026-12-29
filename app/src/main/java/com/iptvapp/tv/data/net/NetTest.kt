package com.iptvapp.tv.data.net

import android.os.SystemClock
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.rec.RecStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import com.iptvapp.tv.i18n.tr

/** Esito dell'ultima misura della connessione verso il server dei flussi (resta su questa TV). */
@Serializable
data class NetResult(
    val at: Long,
    /** Media in Mbit/s, dopo il primo secondo (avvio della connessione). */
    val downMbps: Double,
    /** Velocità dei momenti peggiori (10° percentile, Mbit/s): dice quanto è stabile. */
    val lowMbps: Double,
    /** Tempo per aprire una connessione col server (mediana, ms) e quanto varia. */
    val latencyMs: Int,
    val jitterMs: Int,
    val grade: String,
    /** Misurata su un film (banda piena) o su un canale in diretta (il server invia solo il necessario). */
    val onLive: Boolean = false,
)

object NetGrade {
    /** Voto da A a F: la banda "utile" pesa media e momenti peggiori; un server lento a rispondere toglie un voto. */
    fun of(downMbps: Double, lowMbps: Double, latencyMs: Int): String {
        val useful = (downMbps + lowMbps) / 2
        var i = when {
            useful >= 50 -> 0
            useful >= 25 -> 1
            useful >= 12 -> 2
            useful >= 6 -> 3
            useful >= 3 -> 4
            else -> 5
        }
        if (latencyMs > 250 && i < 5) i++
        return "ABCDEF"[i].toString()
    }

    fun describe(grade: String) = when (grade) {
        "A" -> tr("Eccellente: anche il 4K parte e scorre senza esitazioni")
        "B" -> tr("Ottima: 4K e Full HD fluidi")
        "C" -> tr("Buona: Full HD fluido, il 4K può bloccarsi")
        "D" -> tr("Sufficiente: HD fluido, il Full HD può bloccarsi")
        "E" -> tr("Scarsa: vanno bene solo i canali più leggeri")
        else -> tr("Insufficiente: attese e blocchi frequenti")
    }

    /** Il buffer "automatico" diventa ampio da D in giù. */
    fun isPoor(grade: String?) = grade != null && grade >= "D"
}

/**
 * Misura la connessione verso il server che eroga i flussi: tempo di risposta (apertura di connessioni)
 * e velocità di scaricamento leggendo per qualche secondo un film del catalogo, o in mancanza un canale.
 * Verso il server non si può misurare l'invio: un server IPTV non accetta dati, quindi si misura la risposta.
 */
class NetTester(private val app: IptvApp) {
    class Progress(val text: String, val fraction: Float)

    suspend fun run(onProgress: (Progress) -> Unit): Result<NetResult> = withContext(Dispatchers.IO) {
        runCatching {
            val s = app.settings.current()
            val src = s.activeSource ?: throw IOException(tr("Nessuna sorgente configurata"))
            val busy = app.recordings.state.value.items.count { it.status == RecStatus.RECORDING }
            if (busy >= s.recConnections) throw IOException(tr("Registrazione in corso: il test userebbe un'altra connessione col server e l'abbonamento non lo permette"))
            val dao = app.db.content()
            // Qualche film di riserva: sul server gli ultimi aggiunti a volte sono file vuoti o segnaposto.
            val movies = dao.recentVod(src.id, ContentKind.MOVIE, 5).mapNotNull { it.url?.toHttpUrlOrNull() }
            val channel = if (movies.isNotEmpty()) null else (app.userDb.user().history(10).firstNotNullOfOrNull { h -> dao.channel(h.channelId)?.takeIf { it.sourceId == src.id } }
                ?: dao.firstChannels(src.id, 1).firstOrNull())?.url?.toHttpUrlOrNull()
            val urls = movies.ifEmpty { listOfNotNull(channel) }
            val url = urls.firstOrNull() ?: throw IOException(tr("Nessun contenuto da usare per la misura: aggiorna la sorgente"))

            onProgress(Progress(tr("Misuro il tempo di risposta del server…"), 0.05f))
            val addr = InetAddress.getByName(url.host)
            val pings = (1..6).map { i ->
                coroutineContext.ensureActive()
                val t = SystemClock.elapsedRealtime()
                Socket().use { it.connect(InetSocketAddress(addr, url.port), 4_000) }
                onProgress(Progress(tr("Misuro il tempo di risposta del server…"), 0.02f * i))
                (SystemClock.elapsedRealtime() - t).toInt()
            }.sorted()
            val latency = pings[pings.size / 2]
            val jitter = pings.map { kotlin.math.abs(it - latency) }.average().toInt()

            onProgress(Progress(tr("Misuro la velocità di scaricamento…"), 0.15f))
            val client = app.http.newBuilder().readTimeout(8, TimeUnit.SECONDS).build()
            val buckets = mutableListOf<Long>()
            var measured = 0L
            var elapsed = 1L
            for (u in urls) {
                val req = Request.Builder().url(u).apply { src.userAgent.takeIf { it.isNotBlank() }?.let { header("User-Agent", it) } }.build()
                buckets.clear()
                var total = 0L
                measured = 0L
                val start = SystemClock.elapsedRealtime()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException(when (r.code) {
                        401, 403 -> tr("Il server rifiuta la connessione ({0}): forse stai già usando tutte quelle permesse", r.code)
                        else -> tr("Il server ha risposto {0}", r.code)
                    })
                    val input = r.body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    var bucketStart = start
                    var bucketBytes = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        val now = SystemClock.elapsedRealtime()
                        // Il primo secondo serve alla connessione per prendere velocità: non si conta.
                        if (now - start >= WARMUP_MS) { measured += n; bucketBytes += n }
                        if (now - bucketStart >= BUCKET_MS) {
                            if (now - start >= WARMUP_MS + BUCKET_MS) buckets += bucketBytes * 1000 / (now - bucketStart)
                            bucketStart = now; bucketBytes = 0
                            onProgress(Progress(tr("Misuro la velocità di scaricamento…"), 0.15f + 0.85f * ((now - start).toFloat() / DURATION_MS).coerceAtMost(1f)))
                        }
                        if (now - start >= DURATION_MS || total >= MAX_BYTES) break
                    }
                }
                elapsed = (SystemClock.elapsedRealtime() - start - WARMUP_MS).coerceAtLeast(1)
                if (measured >= MIN_BYTES) break
            }
            if (measured < MIN_BYTES) throw IOException(tr("Il server ha inviato troppo pochi dati per una misura"))
            val down = measured * 8.0 / elapsed / 1000.0
            val low = buckets.sorted().let { if (it.isEmpty()) down else it[(it.size * 0.1).toInt()] * 8.0 / 1_000_000 }
            NetResult(
                at = System.currentTimeMillis(), downMbps = down, lowMbps = low.coerceAtMost(down),
                latencyMs = latency, jitterMs = jitter, grade = NetGrade.of(down, low.coerceAtMost(down), latency), onLive = movies.isEmpty(),
            ).also { app.settings.setNetResult(it) }
        }
    }

    companion object {
        private const val MIN_BYTES = 256 * 1024L
        private const val WARMUP_MS = 1_000L
        private const val BUCKET_MS = 500L
        private const val DURATION_MS = 9_000L
        private const val MAX_BYTES = 400L * 1024 * 1024
    }
}
