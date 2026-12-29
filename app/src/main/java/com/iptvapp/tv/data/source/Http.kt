package com.iptvapp.tv.data.source

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import com.iptvapp.tv.i18n.tr

/** Chiamata OkHttp annullabile: se il lavoro viene annullato, la connessione viene chiusa subito. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { cont.resume(response) { _, _, _ -> response.close() } }
    })
}

/**
 * Scarica su file. Il database non viene toccato finché il download non è completo:
 * una rete lenta o bloccata non trattiene mai la scrittura (né blocca altri aggiornamenti).
 */
suspend fun OkHttpClient.downloadTo(request: Request, dest: File, onBytes: (Long) -> Unit = {}) {
    val call = newCall(request)
    call.await().use { resp ->
        if (!resp.isSuccessful) throw IOException(tr("Il server ha risposto {0}", resp.code))
        resp.body.byteStream().use { input ->
            dest.outputStream().buffered().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                var lastReport = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (total - lastReport > 1_000_000) { onBytes(total); lastReport = total }
                }
            }
        }
    }
}
