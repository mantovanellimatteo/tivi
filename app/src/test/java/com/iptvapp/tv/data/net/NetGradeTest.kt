package com.iptvapp.tv.data.net

import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.player.BufferProfile
import com.iptvapp.tv.player.StallWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetGradeTest {
    @Test fun grades() {
        assertEquals("A", NetGrade.of(90.0, 60.0, 20))
        assertEquals("B", NetGrade.of(40.0, 20.0, 20))
        assertEquals("C", NetGrade.of(20.0, 8.0, 20))
        assertEquals("D", NetGrade.of(8.0, 5.0, 20))
        assertEquals("E", NetGrade.of(4.0, 3.0, 20))
        assertEquals("F", NetGrade.of(2.0, 1.0, 20))
        // Server lento a rispondere: un voto in meno, mai oltre F.
        assertEquals("B", NetGrade.of(90.0, 60.0, 400))
        assertEquals("F", NetGrade.of(2.0, 1.0, 400))
        // Media alta ma con cali profondi: non è una connessione da A.
        assertEquals("B", NetGrade.of(80.0, 5.0, 20))
    }

    private fun result(g: String) = NetResult(0, 10.0, 10.0, 10, 1, g)

    @Test fun autoBuffer() {
        val now = 1_000_000L
        assertEquals(BufferProfile.NORMAL, BufferProfile.resolve(AppSettings(), now).first)
        assertEquals(BufferProfile.NORMAL, BufferProfile.resolve(AppSettings(netResult = result("C")), now).first)
        assertEquals(BufferProfile.LARGE, BufferProfile.resolve(AppSettings(netResult = result("D")), now).first)
        assertEquals(BufferProfile.LARGE, BufferProfile.resolve(AppSettings(netResult = result("A"), bufferBoostUntil = now + 1), now).first)
        assertEquals(BufferProfile.NORMAL, BufferProfile.resolve(AppSettings(netResult = result("A"), bufferBoostUntil = now - 1), now).first)
        // Scelta manuale: vince sempre.
        assertEquals(BufferProfile.SHORT, BufferProfile.resolve(AppSettings(bufferMode = "short", netResult = result("F")), now).first)
    }

    @Test fun stallsOnlyCountInsideWindow() {
        assertFalse(StallWatch.onStall(0))
        assertFalse(StallWatch.onStall(StallWatch.WINDOW_MS + 10)) // il primo è uscito dalla finestra
        assertFalse(StallWatch.onStall(StallWatch.WINDOW_MS + 20))
        assertTrue(StallWatch.onStall(StallWatch.WINDOW_MS + 30))
        assertFalse(StallWatch.onStall(StallWatch.WINDOW_MS + 40)) // dopo l'intervento si riparte da zero
    }
}
