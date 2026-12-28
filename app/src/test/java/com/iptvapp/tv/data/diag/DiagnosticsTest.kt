package com.iptvapp.tv.data.diag

import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.sync.ShareConfig
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class DiagnosticsTest {
    private val settings = AppSettings(
        sources = listOf(
            Source(id = "a", name = "Fornitore Mio", kind = SourceKind.M3U, url = "http://tv.finto-server.xyz:8080/get.php?username=marione77&password=Segreta99&type=m3u_plus"),
            Source(id = "b", name = "p", kind = SourceKind.XTREAM, url = "http://altro.esempio.org", username = "luisa", password = "chiave!"),
        ),
        tmdbKey = "0123456789abcdef",
    )
    private val redact = Redact.of(settings, ShareConfig("smb://nas-casa/Video/tivi", "utentenas", "passnas", true))

    @Test fun `indirizzi credenziali e chiavi spariscono`() {
        val raw = listOf(
            "Unable to resolve host \"tv.finto-server.xyz\": No address", "failed to connect to altro.esempio.org/93.184.216.34 (port 80)",
            "Avvio http://cdn2.finto-server.xyz:80/…/123.ts da 0s", "http://x/live/marione77/Segreta99/1.ts", "MARIONE77 luisa chiave! 0123456789ABCDEF",
            "Pubblicato su smb://nas-casa/Video/tivi: impostazioni", "\\\\nas-casa\\Video", "NAS \"nas-casa\" non trovato", "utentenas passnas", "Fornitore Mio",
            "api_key=zzz999 token=abc", "io@posta.it", "picon.altrosito.live",
        )
        val out = raw.joinToString("\n") { redact(it) }.lowercase()
        for (s in listOf("finto-server", "esempio", "93.184", "marione77", "segreta99", "luisa", "chiave!", "0123456789abcdef", "nas-casa", "video", "utentenas", "passnas", "fornitore mio", "zzz999", "abc", "posta.it", "altrosito"))
            assertFalse("resta «$s»:\n$out", s in out)
    }

    @Test fun `il resto si legge ancora`() {
        for (s in listOf("Breaking Bad (2008) · S2 E13 · Albuquerque", "0.8.1b7 (40)", "Errore ERROR_CODE_IO_BAD_HTTP_STATUS: Response code: 403", "28/12 22:03:32", "95%, finito, 28/12 22:03:32, playlist 9392dede → film finito", "TiVi-0.8.1b7.apk"))
            assertEquals(s, redact(s))
    }

    @Test fun `anche nel registro, che non conosce le impostazioni`() {
        val out = Redact()("Il NAS \"vecchio-nas\" non risponde. Unable to resolve host \"server\" http://a.b/live/tizio/caio/1.ts")
        assertEquals("Il NAS \"•••\" non risponde. Unable to resolve host \"•••\" http://•••", out)
    }

    private fun p(id: String, fin: Boolean = true, kind: Int = PlayKind.EPISODE) = ProgressEntity(id, kind, "T", "S1 E2", null, if (kind == PlayKind.EPISODE) "s:S:1" else null, 95, 100, 1, fin)
    private fun why(p: ProgressEntity, card: Boolean = false, next: String? = null, latest: Boolean = true, shown: Boolean = true, here: Boolean = true, eps: List<String> = emptyList()) =
        Diagnostics.outcome(p, card, next, latest, shown, here, eps)

    @Test fun `spiega perché un titolo non compare`() {
        assertEquals("non compare: elenco degli episodi non scaricato" to true, why(p("e2")))
        assertEquals("non compare: la serie non è nelle playlist di questa TV" to true, why(p("e2"), here = false))
        assertEquals("non compare: è l'ultimo episodio disponibile" to false, why(p("e2"), eps = listOf("e1", "e2")))
        assertEquals("non compare: l'episodio non è più nella playlist" to true, why(p("e9"), eps = listOf("e1", "e2")))
        assertEquals("nella riga, propone S1 E3" to false, why(p("e2"), card = true, next = "S1 E3"))
        assertTrue(why(p("e2", false), card = true, here = false).second)
        assertFalse(why(p("m", kind = PlayKind.MOVIE)).second)
        assertFalse(why(p("e2"), shown = false).second)
    }

    @Test fun `stessa playlist inserita due volte`() {
        val a = settings.sources[0]
        assertTrue(Diagnostics.duplicated(listOf(a, a.copy(id = "z", name = "altra"))))
        assertFalse(Diagnostics.duplicated(settings.sources))
    }

    @Test fun `il rapporto si apre solo con il suo indirizzo`() {
        val s = ReportServer("riga <uno> & due", "Camera da letto").start()
        fun get(path: String) = (URL("http://127.0.0.1:${s.port}$path").openConnection() as HttpURLConnection)
        try {
            assertEquals(404, get("/").responseCode)
            assertEquals(404, get("/0000000000000000").responseCode)
            assertTrue("riga &lt;uno&gt; &amp; due" in get(s.path).inputStream.reader().readText())
            val file = get(s.path + "/file")
            assertEquals("riga <uno> & due", file.inputStream.reader().readText())
            assertTrue("TiVi-diagnostica-Camera-da-letto.txt" in file.getHeaderField("Content-Disposition"))
        } finally { s.stop() }
        assertTrue(runCatching { get(s.path).responseCode }.isFailure)
    }
}
