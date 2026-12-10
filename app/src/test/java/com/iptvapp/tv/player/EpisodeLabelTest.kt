package com.iptvapp.tv.player

import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.VodEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeLabelTest {
    private val series = VodEntity("s", "src", 2, "1", "Breaking Bad (2008)", "g", null, null, 2008, null, null, 0, 0)
    private fun ep(title: String) = EpisodeEntity(id = "s:1", seriesId = "s", season = 1, episode = 3, title = title, url = "u", poster = null, plot = null, durationSec = null)

    @Test fun stripsProviderPrefix() {
        assertEquals("S1 E3 · Conseguenze radicali", VodItems.episodeLabel(ep("Breaking Bad - Reazioni collaterali (2008) - S01E03 - Conseguenze radicali"), series))
        assertEquals("S1 E3 · Conseguenze radicali", VodItems.episodeLabel(ep("Breaking Bad (2008) Conseguenze radicali"), series))
        assertEquals("S1 E3", VodItems.episodeLabel(ep("Breaking Bad - S01E03"), series))
        assertEquals("S1 E3 · Pilot", VodItems.episodeLabel(ep("Pilot"), series))
    }
}
