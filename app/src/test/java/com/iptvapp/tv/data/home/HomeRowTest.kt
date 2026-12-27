package com.iptvapp.tv.data.home

import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowTest {
    private fun item(key: String, at: Long) = HomeItem(key, HomeLink(false, key), key, null, "img", false, false, null, null, false, 0, 0, at)

    @Test fun `il link conserva id con caratteri speciali`() {
        for (l in listOf(HomeLink(true, "a-b:L:m1f"), HomeLink(false, "src:S:-12:è /?#&"))) assertEquals(l, HomeLink.parse(l.uri))
    }

    @Test fun `link estranei ignorati`() {
        for (u in listOf(null, "", "tivi://altro/1", "https://live/1", "tivi://live/", "tivi://live/%zz")) assertNull(HomeLink.parse(u))
    }

    @Test fun `aggiunge aggiorna e toglie`() {
        val p = HomeRow.plan(listOf(HomeEntry(1, "a", 5, true, "img"), HomeEntry(2, "b", 5, true, "img")), listOf(item("a", 6), item("c", 7)))
        assertEquals(listOf(2L), p.delete)
        assertEquals(listOf(1L), p.update.map { it.first })
        assertEquals(listOf("c"), p.insert.map { it.key })
    }

    @Test fun `tolta dalla Home resta tolta finche non si riguarda`() {
        val old = listOf(HomeEntry(1, "a", 5, false, "img"))
        HomeRow.plan(old, listOf(item("a", 5))).let { assertTrue(it.delete.isEmpty() && it.update.isEmpty() && it.insert.isEmpty()) }
        HomeRow.plan(old, listOf(item("a", 6))).let { assertEquals(listOf(1L), it.delete); assertEquals(1, it.insert.size) }
    }

    @Test fun `con un'immagine nuova la card si sostituisce`() {
        val p = HomeRow.plan(listOf(HomeEntry(1, "live", 5, true, "logo vecchio")), listOf(item("live", 6)))
        assertEquals(listOf(1L), p.delete)
        assertTrue(p.update.isEmpty())
        assertEquals(1, p.insert.size)
    }

    @Test fun `le righe doppie si puliscono`() {
        val p = HomeRow.plan(listOf(HomeEntry(1, "a", 5, true, "img"), HomeEntry(2, "a", 5, true, "img")), listOf(item("a", 6)))
        assertEquals(listOf(2L), p.delete)
        assertEquals(1, p.update.size)
    }

    @Test fun `immagini con credenziali mai pubblicate`() {
        val x = Source(name = "x", kind = SourceKind.XTREAM, url = "http://h", username = "utente1", password = "segreta1")
        val m = Source(name = "m", kind = SourceKind.M3U, url = "http://h/get.php?username=utente2&password=segreta2&type=m3u")
        assertEquals("https://img/p.jpg", HomeRow.safeImage("https://img/p.jpg", x))
        assertNull(HomeRow.safeImage("http://h/utente1/segreta1/p.jpg", x))
        assertNull(HomeRow.safeImage("http://h/segreta2/p.jpg", m))
        assertNull(HomeRow.safeImage("http://a:b@h/p.jpg", x))
        assertNull(HomeRow.safeImage("http://h/p.jpg?token=1", x))
        assertNull(HomeRow.safeImage(null, x))
    }

    @Test fun `poco visto non basta`() {
        assertFalse(HomeRow.worthResuming(60_000, 6_000_000))
        assertTrue(HomeRow.worthResuming(120_000, 6_000_000))
        assertTrue(HomeRow.worthResuming(40_000, 1_200_000))
    }
}
