package com.iptvapp.tv.data.diag

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class ReportSenderTest {
    /** Risponde una volta con [answer] e restituisce ciò che è arrivato. */
    private fun with(answer: String, body: String): Pair<String?, String> {
        val s = ServerSocket(0)
        var got = ""
        val t = thread {
            s.accept().use { c ->
                val i = c.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(i.read().toChar())
                val n = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                got = head.toString() + i.readNBytes(n).decodeToString()
                c.getOutputStream().apply { write(answer.encodeToByteArray()); flush() }
            }
        }
        val r = runBlocking { ReportSender(OkHttpClient(), "http://127.0.0.1:${s.localPort}/d", {}).send("K7M2", body) }
        t.join(5_000); s.close()
        return r to got
    }
    private fun http(status: String, json: String, extra: String = "") = "HTTP/1.1 $status\r\nContent-Length: ${json.length}\r\n${extra}Connection: close\r\n\r\n$json"

    @Test fun `partito solo se il sito lo conferma`() {
        val (error, got) = with(http("200 OK", """{"ok":true}"""), "riga è\nfine")
        assertNull(error)
        assertTrue(got.startsWith("POST /d ") && "X-TiVi-Codice: K7M2" in got && got.endsWith("riga è\nfine"))
        assertNotNull(with(http("200 OK", """{"ok":false}"""), "x").first)
        assertNotNull(with(http("200 OK", "<html>"), "x").first)
        assertNotNull(with(http("500 Errore", """{"ok":false}"""), "x").first)
        assertNotNull(with(http("301 Spostato", "", "Location: http://127.0.0.1:1/\r\n"), "x").first)
        assertTrue("ora" in with(http("429 Troppi", """{"ok":false}"""), "x").first!!)
        assertNotNull(runBlocking { ReportSender(OkHttpClient(), "http://127.0.0.1:1/", {}).send("K7M2", "x") })
    }

    @Test fun `codice e dimensione come li vuole il sito`() {
        repeat(200) { assertTrue(Regex("^[A-HJ-NP-Z2-9]{4}$").matches(ReportSender.newCode())) }
        val long = ReportSender.cut((1..9_000).joinToString("\n") { "riga $it •••" })
        assertTrue(long.encodeToByteArray().size <= ReportSender.MAX_BYTES && long.endsWith("•••"))
        assertEquals("Codice: K7M2\nProblema: Guida TV\nNota: non va da ieri\n\nR", ReportSender.compose("K7M2", "Guida TV", " non va\n\nda ieri ", "R"))
        assertEquals("Codice: K7M2\nProblema: Guida TV\n\nR", ReportSender.compose("K7M2", "Guida TV", " ", "R"))
    }

    @Test fun `senza il problema non parte`() {
        assertNotNull(ReportSender.missing(null, "qualcosa di lungo"))
        assertNotNull(ReportSender.missing(ReportSender.OTHER, " ... "))
        assertNull(ReportSender.missing(ReportSender.OTHER, "si blocca"))
        assertNull(ReportSender.missing("Guida TV", ""))
    }
}
