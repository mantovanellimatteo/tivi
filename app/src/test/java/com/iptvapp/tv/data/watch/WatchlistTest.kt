package com.iptvapp.tv.data.watch

import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistTest {
    private fun vod(id: String, name: String, group: String, year: Int? = null, kind: Int = ContentKind.MOVIE, tmdb: Int? = null) =
        VodEntity(id, "src", kind, id, name, group, null, null, year, null, null, 0L, 0, tmdb)

    @Test fun stessoFilmInDueCategorie() {
        assertTrue(Watchlist.same(vod("a", "Homebound (2025)", "Recenti"), vod("b", "Homebound (2025)", "Dramma")))
        assertTrue(Watchlist.same(vod("a", "Homebound", "Recenti", 2025), vod("b", "HOMEBOUND", "Dramma")))
    }

    @Test fun rifacimentiEFilmDiversi() {
        assertFalse(Watchlist.same(vod("a", "Dune (1984)", "Fantascienza"), vod("b", "Dune (2021)", "Fantascienza")))
        assertFalse(Watchlist.same(vod("a", "Dune", "x", tmdb = 841), vod("b", "Dune", "y", tmdb = 438631)))
        assertFalse(Watchlist.same(vod("a", "Fargo", "x"), vod("b", "Fargo", "y", kind = ContentKind.SERIES)))
    }

    @Test fun idDaTogliere() {
        val entries = listOf(vod("a", "Homebound (2025)", "Recenti"), vod("c", "Bad Day", "Azione"))
        assertEquals(setOf("a"), Watchlist.idsFor(vod("b", "Homebound (2025)", "Dramma"), entries, listOf("a", "c")))
        assertEquals(emptySet<String>(), Watchlist.idsFor(vod("d", "Altro", "Dramma"), entries, listOf("a", "c")))
    }
}
