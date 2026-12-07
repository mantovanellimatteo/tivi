package com.iptvapp.tv.data.sync

import com.iptvapp.tv.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncTest {
    @Test fun parsesSharePaths() {
        assertEquals(ShareLocation("nas", 445, "video", "IPTV"), ShareLocation.parse("smb://nas/video/IPTV"))
        assertEquals(ShareLocation("192.168.1.10", 445, "Public", "app/iptv"), ShareLocation.parse("""\\192.168.1.10\Public\app\iptv\"""))
        assertEquals(ShareLocation("nas.local", 4445, "dati", ""), ShareLocation.parse("nas.local:4445/dati"))
        assertNull(ShareLocation.parse("solo-host"))
        assertNull(ShareLocation.parse(""))
    }

    @Test fun mergeTakesNewestFieldFromEachSide() {
        val local = AppSettings(refreshHours = 6, hiddenGroups = setOf("0:Sport"), stamps = mapOf("refreshHours" to 200L, "hiddenGroups" to 100L))
        val remote = AppSettings(refreshHours = 24, hiddenGroups = setOf("1:Horror"), tmdbKey = "k", stamps = mapOf("refreshHours" to 150L, "hiddenGroups" to 300L, "tmdbKey" to 50L))
        val m = SyncManager.mergeSettings(local, remote)
        assertEquals(6, m.refreshHours)                 // locale più recente
        assertEquals(setOf("1:Horror"), m.hiddenGroups) // remoto più recente
        assertEquals("k", m.tmdbKey)                    // mai toccato in locale
        assertEquals(mapOf("refreshHours" to 200L, "hiddenGroups" to 300L, "tmdbKey" to 50L), m.stamps)
    }

    @Test fun mergeIsStableWhenNothingNewer() {
        val s = AppSettings(refreshHours = 6, stamps = mapOf("refreshHours" to 200L))
        assertEquals(s, SyncManager.mergeSettings(s, s.copy(refreshHours = 1)))
    }
}
