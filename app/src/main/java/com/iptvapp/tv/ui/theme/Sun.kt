package com.iptvapp.tv.ui.theme

import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Alba e tramonto calcolati sul posto (niente internet): servono al tema automatico. */
object Sun {
    private const val MINUTE = 60_000L

    /** Altezza del sole sull'orizzonte in gradi (formule astronomiche semplificate: errore di un minuto o due). */
    fun elevation(time: Long, lat: Double, lon: Double): Double {
        val d = time / 86_400_000.0 + 2440587.5 - 2451545.0
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val l = Math.toRadians(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439)
        val ra = atan2(cos(e) * sin(l), cos(l))
        val dec = asin(sin(e) * sin(l))
        val hour = Math.toRadians((18.697374558 + 24.06570982441908 * d) % 24 * 15 + lon) - ra
        val la = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(hour)))
    }

    /** Il sole è sorto (bordo del disco e rifrazione dell'aria compresi). */
    fun isUp(time: Long, lat: Double, lon: Double) = elevation(time, lat, lon) > -0.833

    /** Prossima alba o tramonto, al minuto; null se entro un giorno non succede (vicino ai poli). */
    fun nextChange(time: Long, lat: Double, lon: Double): Long? {
        val now = isUp(time, lat, lon)
        var a = time
        while (a < time + 24 * 60 * MINUTE) {
            val b = a + 10 * MINUTE
            if (isUp(b, lat, lon) != now) return (a..b step MINUTE).first { isUp(it, lat, lon) != now || it + MINUTE > b }
            a = b
        }
        return null
    }

    /**
     * Posizione approssimata dal fuso orario, per chi non ha scelto una località per il meteo:
     * il centro del fuso, a 42 gradi nord (o 35 sud, dove l'ora legale cade a gennaio).
     */
    fun fromTimeZone(tz: TimeZone = TimeZone.getDefault()): Pair<Double, Double> {
        val south = tz.useDaylightTime() && tz.inDaylightTime(java.util.Date(1_768_435_200_000L)) // 15 gennaio 2026
        return (if (south) -35.0 else 42.0) to tz.rawOffset / 3_600_000.0 * 15
    }
}
