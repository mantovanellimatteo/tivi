package com.iptvapp.tv.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    @Test fun `solo dopo un aggiornamento`() {
        assertTrue(WhatsNew.isUpdate(42, 41, false))
        assertFalse("tornando indietro", WhatsNew.isUpdate(39, 41, true))
        assertTrue("prima versione con la pillola, installata sopra un'altra", WhatsNew.isUpdate(42, 0, true))
        assertFalse("app appena installata", WhatsNew.isUpdate(42, 0, false))
    }

    @Test fun `per tre giorni al massimo`() {
        val t = 1_000_000L
        assertTrue(WhatsNew.offered(t, t))
        assertTrue(WhatsNew.offered(t, t + WhatsNew.OFFER_MS - 1))
        assertFalse(WhatsNew.offered(t, t + WhatsNew.OFFER_MS))
        assertFalse(WhatsNew.offered(0, t))
    }

    @Test fun `note senza Markdown`() {
        assertEquals(
            "🩺 TITOLO\nTESTO: vedi l'informativa.\n\n•  Uno: a\n•  Due",
            WhatsNew.plainNotes("# 🩺 TITOLO\r\n**TESTO**: vedi l'[informativa](https://x.y/z#a).\n\n\n- **Uno**: a\n- `Due`\n\n**Installazione**\n```\nadb\n```"),
        )
    }
}
