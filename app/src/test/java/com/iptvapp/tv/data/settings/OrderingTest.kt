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

    /** I gruppi preferiti vanno in testa, nell'ordine scelto, ognuno solo nel suo tipo; dove si sceglie l'ordine no. */
    @Test fun gruppiPreferiti() {
        val s = AppSettings(groupOrder = mapOf("0" to listOf("C", "B", "A")), favoriteGroups = listOf("0:A", "0:B", "1:D"))
        val list = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "A", "C", "D"), s.sortGroups(0, list) { it })
        assertEquals(listOf("C", "B", "A", "D"), s.sortGroups(0, list, favoritesFirst = false) { it })
        assertEquals(listOf("D", "A", "B", "C"), s.sortGroups(1, list) { it })
        assertEquals(list, s.sortGroups(2, list) { it })
    }

    /** Un'altra TV riceve i gruppi preferiti; una versione vecchia, che non li conosce, non li cancella. */
    @Test fun gruppiPreferitiSincronizzati() {
        val mine = AppSettings(favoriteGroups = listOf("0:A"), stamps = mapOf("favoriteGroups" to 10L))
        val merge = com.iptvapp.tv.data.sync.SyncManager.Companion::mergeSettings
        assertEquals(listOf("0:A"), merge(AppSettings(), mine).favoriteGroups)
        assertEquals(listOf("0:A"), merge(mine, AppSettings(theme = "mattone", stamps = mapOf("theme" to 20L))).favoriteGroups)
    }
}
