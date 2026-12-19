package com.iptvapp.tv.data.source

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamUrlTest {
    private val c = XtreamClient(OkHttpClient(), "http://esempio.test:8080", "utente", "p@ss/word", null)

    @Test fun urlComeDaOkHttp() {
        assertEquals("http://esempio.test:8080/movie/utente/p@ss%2Fword/123.mkv", c.movieUrl("123", "mkv"))
        assertEquals("http://esempio.test:8080/live/utente/p@ss%2Fword/7.ts", c.liveUrl("7"))
        // Un id con caratteri da codificare passa dal costruttore di OkHttp.
        assertEquals("http://esempio.test:8080/series/utente/p@ss%2Fword/a%20b.mp4", c.episodeUrl("a b", "mp4"))
    }

    @Test fun serverInSottocartella() {
        val s = XtreamClient(OkHttpClient(), "http://esempio.test/iptv", "u", "p", null)
        assertEquals("http://esempio.test/iptv/movie/u/p/5.mp4", s.movieUrl("5", "mp4"))
    }
}
