package com.iptvapp.tv.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderingTest {
    private data class Ch(val id: String, val group: String)

    @Test fun groupsFollowChosenOrderThenOriginal() {
        val s = AppSettings(groupOrder = mapOf("1" to listOf("C", "A")))
        assertEquals(listOf("C", "A", "B", "D"), s.sortGroups(1, listOf("A", "B", "C", "D")) { it })
        assertEquals(listOf("A", "B"), s.sortGroups(2, listOf("A", "B")) { it })
    }

    @Test fun channelsSortedByGroupThenChannelOrder() {
        val s = AppSettings(groupOrder = mapOf("0" to listOf("Sport", "News")), channelOrder = mapOf("News" to listOf("n2")))
        val list = listOf(Ch("n1", "News"), Ch("n2", "News"), Ch("s1", "Sport"), Ch("x1", "Altro"))
        assertEquals(listOf("s1", "n2", "n1", "x1"), s.sortChannels(list, { it.id }, { it.group }).map { it.id })
    }

    @Test fun favoritesAndDashFilter() {
        val s = AppSettings(favorites = listOf("b", "a"), hideDashChannels = true)
        assertEquals(listOf("b", "a"), s.sortFavorites(listOf("a", "c", "b")) { it })
        assertTrue(s.isDashChannel(" ----Italia----"))
        assertFalse(s.isChannelVisible("x", "-- Sport --"))
        assertTrue(s.isChannelVisible("x", "Rai 1"))
        assertFalse(AppSettings().isDashChannel("-Sep-"))
    }

    @Test fun adultGroupsHiddenByDefault() {
        val s = AppSettings()
        for (g in listOf("XXX Live", "XXX Abella Danger", "XXX FULLHD Porn", "Adulti", "For Adults", "Canali 18+", "+18 Club")) assertTrue(g, s.isGroupHidden(1, g))
        for (g in listOf("Azione", "Cinema 4K - FHD", "Film 2018", "Xxxenophobia", "Sport")) assertFalse(g, s.isGroupHidden(1, g))
        assertFalse(AppSettings(hideAdult = false).isGroupHidden(1, "XXX Live"))
    }
}
