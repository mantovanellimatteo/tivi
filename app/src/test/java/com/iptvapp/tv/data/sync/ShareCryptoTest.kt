package com.iptvapp.tv.data.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareCryptoTest {
    private fun cfg(user: String = "utente", password: String = "segreta", path: String = "smb://nas/condivisa/tivi") =
        ShareConfig(path = path, username = user, password = password, enabled = true, deviceId = "tv", deviceName = "TV prova")

    private val plain = """{"sources":[{"username":"abc","password":"xyz"}]}""".encodeToByteArray()

    @Test fun andataERitorno() {
        val sealed = ShareCrypto.seal(cfg(), plain)
        assertArrayEquals(plain, ShareCrypto.open(cfg(), sealed))
        // Stesso percorso scritto in un altro modo: stessa chiave.
        assertArrayEquals(plain, ShareCrypto.open(cfg(path = "\\\\NAS\\Condivisa\\tivi\\"), sealed))
    }

    @Test fun nienteInChiaro() {
        val sealed = ShareCrypto.seal(cfg(), plain)
        val text = sealed.toString()
        assertFalse("xyz" in text || "abc" in text)
    }

    @Test fun credenzialiDiverseNonDecifrano() {
        val sealed = ShareCrypto.seal(cfg(), plain)
        for (other in listOf(cfg(password = "altra"), cfg(user = "altro"), cfg(path = "smb://nas/condivisa/altra"))) {
            assertTrue(runCatching { ShareCrypto.open(other, sealed) }.isFailure)
        }
    }
}
