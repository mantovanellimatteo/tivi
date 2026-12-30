package com.iptvapp.tv.ui

import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.ui.theme.Palettes
import com.iptvapp.tv.ui.theme.Sun
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun t(s: String) = ZonedDateTime.parse(s).toInstant().toEpochMilli()
    private fun near(expected: String, actual: Long?) = assertTrue("atteso $expected, trovato ${actual?.let(java.time.Instant::ofEpochMilli)}", abs(t(expected) - actual!!) <= 4 * 60_000)

    @Test fun albaETramonto() {
        val lat = 41.9; val lon = 12.5 // Roma
        near("2026-12-30T16:48:00+01:00", Sun.nextChange(t("2026-12-30T12:00:00+01:00"), lat, lon))
        near("2026-12-31T07:37:00+01:00", Sun.nextChange(t("2026-12-30T20:00:00+01:00"), lat, lon))
        near("2026-06-21T20:48:00+02:00", Sun.nextChange(t("2026-06-21T12:00:00+02:00"), lat, lon))
        assertTrue(Sun.isUp(t("2026-12-30T12:00:00+01:00"), lat, lon))
        assertFalse(Sun.isUp(t("2026-12-30T18:00:00+01:00"), lat, lon))
        // Circolo polare a dicembre: il sole non sorge.
        assertEquals(null, Sun.nextChange(t("2026-12-21T12:00:00+01:00"), 72.0, 20.0))
    }

    @Test fun posizioneDalFuso() {
        assertEquals(42.0 to 15.0, Sun.fromTimeZone(TimeZone.getTimeZone("Europe/Rome")))
        assertEquals(-35.0 to 150.0, Sun.fromTimeZone(TimeZone.getTimeZone("Australia/Sydney")))
    }

    /** Chi aggiorna: stesso aspetto, o il più vicino se il tema non c'è più. */
    @Test fun temiVecchi() {
        fun of(id: String, mode: String = "", day: Boolean = true) = Palettes.resolve(AppSettings(theme = id, themeMode = mode), day).let { it.id to it.isLight }
        for (id in listOf("viola", "zucchero", "mattone", "vetro", "satellite")) assertEquals(id to false, of(id))
        assertEquals("zucchero" to true, of("azzurro"))
        assertEquals("zucchero" to true, of("azzurro", "dark")) // una TV con la versione vecchia lo ha riscelto
        assertEquals("zucchero" to false, of("petrolio"))
        assertEquals("viola" to false, of("natale"))
        assertEquals("viola" to false, of("qualcosa"))
    }

    @Test fun modi() {
        fun light(id: String, mode: String, day: Boolean) = Palettes.resolve(AppSettings(theme = id, themeMode = mode), day).isLight
        assertTrue(light("mattone", "light", false))
        assertTrue(light("mattone", "auto", true)); assertFalse(light("mattone", "auto", false))
        assertFalse(light("vetro", "light", true)); assertFalse(light("satellite", "auto", true))
    }

    /** I testi si leggono: contrasto con fondo e superfici, e scritta sul fuoco. */
    @Test fun contrasto() {
        fun lum(c: Int): Double = listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722).sumOf { (s, k) -> ((c shr s and 255) / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) } * k }
        fun ratio(a: Int, b: Int): Double { val (x, y) = listOf(lum(a), lum(b)).sortedDescending(); return (x + 0.05) / (y + 0.05) }
        fun argb(c: androidx.compose.ui.graphics.Color) = (c.value shr 32).toInt()
        for (p in (Palettes.material + Palettes.material.map { Palettes.version(it.id, true) } + Palettes.Satellite)) {
            val n = "${p.id} ${p.isLight}"
            for (bg in listOf(p.background, p.surface, p.surfaceHigh)) {
                assertTrue("$n testo", ratio(argb(p.textPrimary), argb(bg)) >= 7)
                assertTrue("$n secondario", ratio(argb(p.textSecondary), argb(bg)) >= 4.5)
                assertTrue("$n terziario ${ratio(argb(p.textTertiary), argb(bg))}", ratio(argb(p.textTertiary), argb(bg)) >= 4)
            }
            assertTrue("$n fuoco", ratio(argb(p.onFocusFill), argb(p.focusFill)) >= 4.5)
            assertTrue("$n principale", ratio(argb(p.onPrimary), argb(p.primary)) >= 4.5)
        }
    }

    /** Targhetta solo ai loghi bianchi su trasparente. */
    @Test fun loghiBianchi() {
        fun px(white: Int, blue: Int, clear: Int) = IntArray(white + blue + clear) { if (it < white) -1 else if (it < white + blue) 0xFF0040C0.toInt() else 0 }
        assertTrue(com.iptvapp.tv.ui.components.LogoPlate.needsPlate(px(50, 10, 40)))
        assertFalse(com.iptvapp.tv.ui.components.LogoPlate.needsPlate(px(10, 50, 40)))
        assertFalse(com.iptvapp.tv.ui.components.LogoPlate.needsPlate(px(90, 10, 0))) // ha già il suo sfondo
        assertFalse(com.iptvapp.tv.ui.components.LogoPlate.needsPlate(px(0, 0, 100)))
    }
}
