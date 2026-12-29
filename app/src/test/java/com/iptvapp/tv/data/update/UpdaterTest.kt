package com.iptvapp.tv.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versions() {
        assertTrue(Updater.compareVersions("0.2.3", "0.2.2") > 0)
        assertTrue(Updater.compareVersions("0.2.10", "0.2.9") > 0)
        assertTrue(Updater.compareVersions("0.3", "0.2.9") > 0)
        assertEquals(0, Updater.compareVersions("0.2.0", "0.2"))
        // Verso la 1.0: ogni versione in uso deve vedere la successiva.
        listOf("0.7.6", "0.8.1b8", "0.9b1", "0.9b2", "1.0", "1.0.1").zipWithNext { old, new -> assertTrue("$old → $new", Updater.compareVersions(new, old) > 0) }
        assertTrue(Updater.compareVersions("0.2.2", "0.2.2-test") == 0)
        assertTrue(Updater.compareVersions("0.2.1", "0.2.2") < 0)
    }

    @Test fun `una firma non letta non e una chiave diversa`() {
        assertFalse(Updater.differentKey(setOf("a"), setOf("a")))
        assertTrue(Updater.differentKey(setOf("a"), setOf("b")))
        assertFalse(Updater.differentKey(setOf("a"), null))
        assertFalse(Updater.differentKey(setOf("a"), emptySet()))
        assertFalse(Updater.differentKey(null, setOf("a")))
    }

    @Test fun betas() {
        assertTrue(Updater.compareVersions("0.8b", "0.7.1") > 0)
        assertTrue(Updater.compareVersions("0.8b2", "0.8b") > 0)
        assertTrue(Updater.compareVersions("0.8b10", "0.8b9") > 0)
        assertTrue(Updater.compareVersions("0.8.1b6", "0.8b6") > 0)
        assertTrue(Updater.compareVersions("0.8.1b6", "0.7.5") > 0)
        assertTrue(Updater.compareVersions("0.8", "0.8b3") > 0)
        assertTrue(Updater.compareVersions("0.8.0", "0.8b3") > 0)
        assertTrue(Updater.compareVersions("0.8b", "1.0") < 0)
        assertEquals(0, Updater.compareVersions("0.8b", "0.8b"))
        assertTrue(Updater.compareVersions("0.9.0-beta.1", "0.8.0") > 0)
        assertTrue(Updater.compareVersions("0.9.0-beta.2", "0.9.0-beta.1") > 0)
        assertTrue(Updater.compareVersions("0.9.0-beta.10", "0.9.0-beta.9") > 0)
        assertTrue("la definitiva supera le sue beta", Updater.compareVersions("0.9.0", "0.9.0-beta.3") > 0)
        assertTrue(Updater.compareVersions("0.9.0-beta.1", "1.0.0") < 0)
    }

    private fun release(tag: String, apk: Boolean = true, draft: Boolean = false) =
        Updater.Release(tag, assets = if (apk) listOf(Updater.Asset("TiVi.apk", 1, "https://example.com/a.apk")) else emptyList(), draft = draft)

    @Test fun `canale beta prende la piu recente installabile`() {
        assertEquals("v0.9.0-beta.1", Updater.newest(listOf(release("v0.8.0"), release("v0.9.0-beta.1"), release("v0.7.0")))?.tagName)
        assertEquals("v1.0.0", Updater.newest(listOf(release("v1.0.0-beta.4"), release("v1.0.0")))?.tagName)
        assertEquals("v0.8.0", Updater.newest(listOf(release("v0.9.0-beta.1", apk = false), release("v0.9.0", draft = true), release("v0.8.0")))?.tagName)
        assertEquals(null, Updater.newest(emptyList()))
    }
}
