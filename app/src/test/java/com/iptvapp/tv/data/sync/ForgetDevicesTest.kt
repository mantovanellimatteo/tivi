package com.iptvapp.tv.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForgetDevicesTest {
    @Test fun deviceIdFromFileNames() {
        assertEquals("abc-1", SyncManager.deviceIdOf("secure-abc-1.json"))
        assertEquals("abc-1", SyncManager.deviceIdOf("settings-abc-1.json"))
        assertEquals("abc-1", SyncManager.deviceIdOf("progress-abc-1.json"))
        assertNull(SyncManager.deviceIdOf(".prova"))
        assertNull(SyncManager.deviceIdOf("secure-.json"))
        assertNull(SyncManager.deviceIdOf("altro-abc.json"))
    }

    @Test fun lastSeenIsNewestFileAndNameFromSettings() {
        val d = SyncManager.devicesOf(
            listOf(Triple("a", "Salotto", 100L), Triple("b", "Camera", 50L)),
            listOf(SyncManager.ProgressFile("b", 300L, emptyList()), SyncManager.ProgressFile("c", 10L, emptyList())),
        )
        assertEquals(listOf("b", "a", "c"), d.map { it.id })
        assertEquals(300L, d[0].lastSeen)
        assertEquals("Camera", d[0].name)
        assertEquals("TV c", d[2].name)
    }
}
