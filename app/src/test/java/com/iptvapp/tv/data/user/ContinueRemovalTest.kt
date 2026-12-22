package com.iptvapp.tv.data.user

import org.junit.Assert.assertEquals
import org.junit.Test

class ContinueRemovalTest {
    private fun p(id: String, at: Long, series: String? = null) = ProgressEntity(
        id, if (series != null) PlayKind.EPISODE else PlayKind.MOVIE, id, null, null, series, 1_000, 10_000, at, false,
    )

    @Test fun `una card per serie, la visione più recente`() {
        val all = listOf(p("s:2", 30, "s"), p("film", 20), p("s:1", 10, "s"))
        assertEquals(listOf("s:2", "film"), ContinueRemoval.visible(all, emptyList()).map { it.itemId })
    }

    @Test fun `tolta la serie non ricompare con un episodio precedente`() {
        val all = listOf(p("s:2", 30, "s"), p("film", 20), p("s:1", 10, "s"))
        val marker = ContinueRemoval.marker(all[0], now = 40)
        assertEquals(listOf("film"), ContinueRemoval.visible(all, listOf(marker)).map { it.itemId })
    }

    @Test fun `riguardandola torna nella riga`() {
        val marker = ContinueRemoval.marker(p("s:2", 30, "s"), now = 40)
        assertEquals(listOf("s:1"), ContinueRemoval.visible(listOf(p("s:1", 50, "s"), p("s:2", 30, "s")), listOf(marker)).map { it.itemId })
    }

    @Test fun `vale anche se la visione viene da una TV con l'orologio avanti`() {
        val ahead = p("film", 100)
        assertEquals(emptyList<ProgressEntity>(), ContinueRemoval.visible(listOf(ahead), listOf(ContinueRemoval.marker(ahead, now = 50))))
    }
}
