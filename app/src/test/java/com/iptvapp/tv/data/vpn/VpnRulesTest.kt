package com.iptvapp.tv.data.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnRulesTest {
    private fun s(enabled: Boolean = true, vpn: Boolean = false, bypass: Boolean = false, waited: Long = 0) =
        VpnRules.status(enabled, vpn, bypass, 1_000, 1_000 + waited)

    @Test fun `spenta non blocca mai`() {
        assertEquals(VpnStatus.OFF, s(enabled = false, waited = 999_999))
        assertEquals(VpnStatus.OFF, s(enabled = false, vpn = true))
    }

    @Test fun `aspetta e poi avvisa`() {
        assertEquals(VpnStatus.WAITING, s())
        assertEquals(VpnStatus.WAITING, s(waited = VpnRules.WAIT_MS - 1))
        assertEquals(VpnStatus.FAILED, s(waited = VpnRules.WAIT_MS))
    }

    @Test fun `la VPN attiva vince su attesa scaduta e su continua senza`() {
        assertEquals(VpnStatus.ON, s(vpn = true, waited = 999_999))
        assertEquals(VpnStatus.ON, s(vpn = true, bypass = true))
        assertEquals(VpnStatus.BYPASS, s(bypass = true, waited = 999_999))
    }

    @Test fun `il passaggio da NordVPN non e una nuova apertura`() {
        assertTrue(VpnRules.isNewOpening(null, 0))
        assertFalse(VpnRules.isNewOpening(1_000, 21_000))
        assertTrue(VpnRules.isNewOpening(1_000, 1_000 + VpnRules.SAME_OPENING_MS))
    }

    @Test fun `scollegata apposta non insiste, ma solo se e successo subito`() {
        assertFalse(VpnRules.isWanted(null, 5_000))
        assertTrue(VpnRules.isWanted(1_000, 21_000))
        assertFalse(VpnRules.isWanted(1_000, 1_000 + 2 * VpnRules.WAIT_MS))
    }
}
