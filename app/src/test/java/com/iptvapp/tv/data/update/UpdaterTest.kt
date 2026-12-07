package com.iptvapp.tv.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun versions() {
        assertTrue(Updater.compareVersions("0.2.3", "0.2.2") > 0)
        assertTrue(Updater.compareVersions("0.2.10", "0.2.9") > 0)
        assertTrue(Updater.compareVersions("0.3", "0.2.9") > 0)
        assertEquals(0, Updater.compareVersions("0.2.0", "0.2"))
        assertTrue(Updater.compareVersions("0.2.2", "0.2.2-test") == 0)
        assertTrue(Updater.compareVersions("0.2.1", "0.2.2") < 0)
    }
}
