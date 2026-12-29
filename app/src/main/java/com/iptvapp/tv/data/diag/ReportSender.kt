package com.iptvapp.tv.data.diag

import com.iptvapp.tv.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import com.iptvapp.tv.i18n.tr

/**
 * Manda il rapporto a chi sviluppa TiVì, solo quando lo si chiede. La mail la spedisce il sito, che conosce il destinatario:
 * nell'app non ci sono password né indirizzi di posta.
 */
class ReportSender(http: OkHttpClient, private val url: String = URL, private val log: (String) -> Unit = { EventLog.w("TiVi", it) }) {
    // Senza redirect: un POST rediretto diventa un GET e il rapporto andrebbe perso in silenzio.
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(40, TimeUnit.SECONDS).build()

    /** Null se è partito, altrimenti che cosa dire a chi guarda. */
    suspend fun send(code: String, report: String): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("X-TiVi-Codice", code).header("X-TiVi-Versione", BuildConfig.VERSION_NAME)
            .post(cut(report).toRequestBody("text/plain; charset=utf-8".toMediaType())).build()
        try {
            http.newCall(req).execute().use { r ->
                val ok = r.code == 200 && runCatching { Json.parseToJsonElement(r.body.string()).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull }.getOrNull() == true
                if (!ok) log("Rapporto non inviato: risposta ${r.code}")
                when {
                    ok -> null
                    r.code == 429 -> tr("Sono già stati inviati diversi rapporti: riprova fra un'ora, oppure usa il codice QR.")
                    else -> tr("Invio non riuscito: riprova più tardi, oppure usa il codice QR.")
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            log("Rapporto non inviato: ${e.javaClass.simpleName}")
            tr("Il sito non risponde: controlla la connessione, oppure usa il codice QR.")
        }
    }

    companion object {
        private const val URL = "https://www.mantovanelli.org/tivi/diagnostica.php"
        internal const val MAX_BYTES = 60_000
        /** Senza caratteri che a voce o a schermo si confondono (0/O, 1/I). */
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun newCode(): String { val r = SecureRandom(); return String(CharArray(4) { ALPHABET[r.nextInt(ALPHABET.length)] }) }

        const val OTHER = "Altro"
        /** Che cosa non funziona, a scelta: scrivere con il telecomando è scomodo. */
        val TOPICS = listOf("Un canale non si vede", "Film o serie", "Guida TV", "Le TV non si allineano", OTHER)

        /** Che cosa manca prima di poter inviare: senza sapere il problema, il rapporto serve a poco. Null se c'è tutto. */
        fun missing(topic: String?, note: String): String? = when {
            topic == null -> tr("Scegli prima che cosa non funziona.")
            topic == OTHER && note.count { it.isLetterOrDigit() } < 5 -> tr("Scrivi in poche parole che cosa non funziona.")
            else -> null
        }

        /** Il sito riporta nella mail le righe prima di quella vuota: ognuna deve restare una riga sola. */
        fun compose(code: String, topic: String, note: String, report: String): String {
            val n = note.replace(Regex("\\s+"), " ").trim().take(500)
            return "Codice: $code\nProblema: $topic\n" + (if (n.isNotEmpty()) "Nota: $n\n" else "") + "\n" + report
        }

        /** Il registro è in fondo, dal più recente: se è troppo si perdono gli eventi più vecchi. */
        internal fun cut(t: String): String {
            val b = t.encodeToByteArray()
            return if (b.size <= MAX_BYTES) t else b.copyOf(MAX_BYTES).decodeToString().trimEnd('\uFFFD').substringBeforeLast('\n')
        }
    }
}
