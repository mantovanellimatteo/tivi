package com.iptvapp.tv.player

import com.iptvapp.tv.data.db.ChannelEntity
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Costruisce l'URL per rivedere un canale da un certo istante (catchup / timeshift).
 * Supporta i formati usati dai provider: Xtream ("xc") e gli attributi M3U
 * catchup="default|append|shift|flussonic" con catchup-source (segnaposto {utc}, {Y}-{m}-{d}, ${start}…).
 */
object Catchup {
    fun isAvailable(ch: ChannelEntity, start: Long, now: Long = System.currentTimeMillis()): Boolean =
        ch.catchupDays > 0 && start < now && start >= now - ch.catchupDays * 24 * 3600_000L - 3600_000L

    /**
     * @param start inizio richiesto (ms UTC)
     * @param durationMin durata da richiedere, in minuti
     * @param serverTimezone fuso del server Xtream (null = quello del dispositivo)
     */
    fun url(ch: ChannelEntity, start: Long, durationMin: Int, serverTimezone: String?): String? {
        val type = ch.catchupType?.lowercase(Locale.ROOT)?.trim()
        val src = ch.catchupSource?.trim().orEmpty()
        val end = start + durationMin * 60_000L
        return when {
            type == "xc" || type == "xtream" -> xtream(ch.url, start, durationMin, serverTimezone)
            type == "flussonic" || type == "flussonic-hls" || type == "flussonic-ts" || type == "fs" -> flussonic(ch.url, start, durationMin)
            type == "append" -> ch.url + fill(src, start, end)
            type == "shift" || (type == null && src.isEmpty()) ->
                // Senza indicazioni: se è un link Xtream si usa quel formato, altrimenti "shift" (il più comune).
                xtream(ch.url, start, durationMin, serverTimezone) ?: (ch.url + (if ('?' in ch.url) "&" else "?") + "utc=${start / 1000}&lutc=${System.currentTimeMillis() / 1000}")
            src.isNotEmpty() -> if (src.startsWith("http", true)) fill(src, start, end) else ch.url + fill(src, start, end)
            else -> null
        }
    }

    private val xtreamLive = Regex("""^(https?://[^/]+(?:/[^/]+)*?)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.(\w+))?(?:\?.*)?$""")

    /** http://host/live/user/pass/123.ts → http://host/timeshift/user/pass/90/2026-12-06:20-30/123.ts */
    fun xtream(liveUrl: String, start: Long, durationMin: Int, timezone: String?): String? {
        val m = xtreamLive.matchEntire(liveUrl) ?: return null
        val (base, user, pass, id) = m.destructured
        val c = calendar(start, timezone?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault())
        val t = String.format(Locale.ROOT, "%04d-%02d-%02d:%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return "$base/timeshift/$user/$pass/$durationMin/$t/$id.ts"
    }

    /** Flussonic: …/index.m3u8 → …/index-{start}-{durata}.m3u8; …/mpegts → …/timeshift_abs-{start}.ts */
    private fun flussonic(url: String, start: Long, durationMin: Int): String {
        val s = start / 1000
        val d = durationMin * 60
        return when {
            url.contains("/mpegts") -> url.replace(Regex("/mpegts.*$"), "/timeshift_abs-$s.ts")
            url.contains(".m3u8") -> url.replace(Regex("/([^/]*?)(\\.m3u8)"), "/$1-$s-$d$2").let { if (it == url) url.replace(".m3u8", "-$s-$d.m3u8") else it }
            else -> "$url/timeshift_abs-$s.ts"
        }
    }

    private fun calendar(t: Long, tz: TimeZone) = Calendar.getInstance(tz).apply { timeInMillis = t }

    /** Sostituisce i segnaposto più diffusi (Kodi IPTV Simple, TiviMate, OTT Navigator). */
    fun fill(template: String, start: Long, end: Long): String {
        val now = System.currentTimeMillis()
        val s = start / 1000
        val e = end / 1000
        val utc = calendar(start, TimeZone.getTimeZone("UTC"))
        val utcEnd = calendar(end, TimeZone.getTimeZone("UTC"))
        fun two(v: Int) = String.format(Locale.ROOT, "%02d", v)
        var out = template
        // Formati {utc:Y-m-d} / ${start:Y-m-d-H-M-S}
        out = Regex("""\$?\{(utc|start|utcend|end|lutc|now|timestamp):([^}]*)\}""").replace(out) { m ->
            val cal = when (m.groupValues[1]) { "utcend", "end" -> utcEnd; "lutc", "now", "timestamp" -> calendar(now, TimeZone.getTimeZone("UTC")); else -> utc }
            m.groupValues[2]
                .replace("Y", cal.get(Calendar.YEAR).toString()).replace("m", two(cal.get(Calendar.MONTH) + 1))
                .replace("d", two(cal.get(Calendar.DAY_OF_MONTH))).replace("H", two(cal.get(Calendar.HOUR_OF_DAY)))
                .replace("M", two(cal.get(Calendar.MINUTE))).replace("S", two(cal.get(Calendar.SECOND)))
        }
        val dur = e - s
        val values = mapOf(
            "utc" to s, "start" to s, "timestamp" to now / 1000, "lutc" to now / 1000, "now" to now / 1000,
            "utcend" to e, "end" to e, "duration" to dur, "offset" to (now / 1000 - s),
        )
        for ((k, v) in values) {
            out = out.replace("\${$k}", v.toString()).replace("{$k}", v.toString())
        }
        // {duration:60} = durata in minuti (divisore)
        out = Regex("""\{duration:(\d+)\}""").replace(out) { m -> (dur / (m.groupValues[1].toLongOrNull()?.coerceAtLeast(1) ?: 1)).toString() }
        out = out.replace("{Y}", utc.get(Calendar.YEAR).toString()).replace("{m}", two(utc.get(Calendar.MONTH) + 1))
            .replace("{d}", two(utc.get(Calendar.DAY_OF_MONTH))).replace("{H}", two(utc.get(Calendar.HOUR_OF_DAY)))
            .replace("{M}", two(utc.get(Calendar.MINUTE))).replace("{S}", two(utc.get(Calendar.SECOND)))
        return out
    }
}
