package com.iptvapp.tv.data.source

import com.iptvapp.tv.data.settings.AppSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LegacyIdsTest {
    private val login = SourceUrls.detectXtream("http://esempio.test:8080/get.php?username=utente&password=p%40ss&type=m3u_plus")!!

    @Test fun numeroDallIndirizzo() {
        assertEquals("7", SourceUrls.streamId("http://altro.test/live/utente/p@ss/7.ts", login))
        assertEquals("7", SourceUrls.streamId("http://altro.test:80/utente/p%40ss/7", login))
        assertEquals("123", SourceUrls.streamId("http://esempio.test:8080/movie/utente/p@ss/123.mkv", login))
        assertNull(SourceUrls.streamId("http://altro.test/live/utente/altra/7.ts", login))
        assertNull(SourceUrls.streamId("http://altro.test/live/utente/p@ss/nome.ts", login))
        assertNull(SourceUrls.streamId("http://altro.test/7.ts", login))
    }

    @Test fun codiciVecchiRitrovati() = runBlocking {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="uno" group-title="Italia",Uno HD
            http://esempio.test:8080/live/utente/p@ss/11.ts
            #EXTINF:-1 group-title="Italia",Due HD
            http://esempio.test:8080/live/utente/p@ss/12.ts
            #EXTINF:-1 group-title="Film",Un film
            http://esempio.test:8080/movie/utente/p@ss/13.mkv
        """.trimIndent()
        val uno = "s:L:" + LegacyIds.channelCode("Uno HD", "http://esempio.test:8080/live/utente/p@ss/11.ts")
        val due = "s:L:" + LegacyIds.channelCode("Due HD", "http://esempio.test:8080/live/utente/p@ss/12.ts")
        val found = HashMap<String, String>()
        LegacyIds.find(m3u.reader().buffered(), login, "s:L:", setOf(due, uno, "s:L:mffff"), found)
        assertEquals(mapOf(uno to "s:L:11", due to "s:L:12"), found)

        val s = AppSettings(favorites = listOf(due, "s:L:9", uno, "s:L:11"), hiddenChannels = setOf("s:L:3"), channelOrder = mapOf("Italia" to listOf(uno, due)))
        val (out, fields) = LegacyIds.replace(s, found)
        assertEquals(listOf("s:L:12", "s:L:9", "s:L:11"), out.favorites) // stesso ordine, senza doppioni
        assertEquals(listOf("s:L:11", "s:L:12"), out.channelOrder["Italia"])
        assertEquals(listOf("favorites", "channelOrder"), fields)
    }
}
