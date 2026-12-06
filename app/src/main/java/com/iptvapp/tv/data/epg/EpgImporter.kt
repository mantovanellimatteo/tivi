package com.iptvapp.tv.data.epg

import android.util.Log
import android.util.Xml
import androidx.room.withTransaction
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.source.downloadTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Scarica e importa una guida XMLTV (anche .gz). Tiene solo i canali presenti nella playlist
 * e solo la finestra utile (7 giorni indietro per il catchup, 5 avanti): così resta piccola e veloce.
 */
class EpgImporter(private val db: EpgDatabase, private val http: OkHttpClient, private val tmpDir: File) {
    private val dao = db.epg()

    suspend fun refresh(sourceId: String, url: String, userAgent: String?, channels: List<ChannelEntity>, progress: (String) -> Unit): Result<EpgStateEntity> =
        withContext(Dispatchers.IO) {
            val file = File(tmpDir, "epg-$sourceId.xml")
            val started = System.currentTimeMillis()
            val result = runCatching {
                progress("Scarico la guida TV…")
                val req = Request.Builder().url(url.trim()).apply { if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent) }.build()
                http.downloadTo(req, file) { progress("Guida TV: ${it / 1_000_000} MB…") }
                progress("Elaboro la guida TV…")
                open(file).use { input -> import(sourceId, url, input, channels, progress) }
            }
            file.delete()
            result.onSuccess { Log.i(TAG, "Guida importata in ${System.currentTimeMillis() - started} ms: ${it.programmes} programmi, ${it.matched}/${it.total} canali") }
            result.onFailure { e ->
                Log.w(TAG, "Guida non importata: ${e.message}")
                val old = dao.state(sourceId)
                dao.upsertState(
                    EpgStateEntity(sourceId, url, old?.lastRefresh ?: 0, false, e.message ?: "Errore sconosciuto", old?.programmes ?: 0, old?.matched ?: 0, old?.total ?: channels.size)
                )
            }
            result
        }

    /** Apre il file riconoscendo da solo se è compresso (gzip), qualunque sia l'estensione. */
    private fun open(file: File): InputStream {
        val raw = BufferedInputStream(file.inputStream(), 256 * 1024)
        raw.mark(2)
        val gz = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        return if (gz) BufferedInputStream(GZIPInputStream(raw, 64 * 1024), 256 * 1024) else raw
    }

    private suspend fun import(sourceId: String, url: String, input: InputStream, channels: List<ChannelEntity>, progress: (String) -> Unit): EpgStateEntity {
        val now = System.currentTimeMillis()
        val from = now - 7 * DAY
        val to = now + 5 * DAY

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        // Canali dichiarati dalla guida: id → nomi visualizzati.
        val epgChannels = LinkedHashMap<String, MutableList<String>>()
        var mapping: Map<String, String>? = null // epgId → (almeno) un canale della playlist
        var wanted: Set<String> = emptySet()
        val batch = ArrayList<ProgrammeEntity>(BATCH)
        var count = 0
        var matched = 0

        return db.withTransaction {
            dao.clearProgrammes()
            dao.clearMap()

            suspend fun ensureMapping() {
                if (mapping != null) return
                val links = ChannelMatcher.match(channels, epgChannels)
                dao.insertMap(links.map { (ch, epg) -> ChannelMapEntity(ch, epg) })
                matched = links.size
                wanted = links.values.toHashSet()
                mapping = links
            }

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "channel" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val names = readChannelNames(parser)
                            if (id != null) epgChannels.getOrPut(id) { ArrayList(2) }.addAll(names)
                        }
                        "programme" -> {
                            ensureMapping()
                            val ch = parser.getAttributeValue(null, "channel")
                            val start = XmlTvTime.parse(parser.getAttributeValue(null, "start"))
                            val stop = XmlTvTime.parse(parser.getAttributeValue(null, "stop"))
                            if (ch != null && ch in wanted && start != null && stop != null && stop > from && start < to && stop > start) {
                                readProgramme(parser, ch, start, stop)?.let { batch += it }
                                if (batch.size >= BATCH) {
                                    count += batch.size
                                    dao.insertProgrammes(batch.toList()); batch.clear()
                                    progress("Guida TV: $count programmi…")
                                }
                            } else skip(parser)
                        }
                    }
                }
                event = parser.next()
            }
            ensureMapping()
            if (batch.isNotEmpty()) { count += batch.size; dao.insertProgrammes(batch.toList()) }
            val message = when {
                epgChannels.isEmpty() -> "La guida non contiene canali"
                matched == 0 -> "Nessun canale della playlist trovato nella guida"
                else -> "Aggiornata"
            }
            EpgStateEntity(sourceId, url, now, matched > 0, message, count, matched, channels.size).also { dao.upsertState(it) }
        }
    }

    private fun readChannelNames(p: XmlPullParser): List<String> {
        val names = ArrayList<String>(2)
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) break
            if (e == XmlPullParser.START_TAG && p.name == "display-name") names += p.nextText().trim()
        }
        return names
    }

    private fun readProgramme(p: XmlPullParser, ch: String, start: Long, stop: Long): ProgrammeEntity? {
        var title: String? = null
        var sub: String? = null
        var desc: String? = null
        var cat: String? = null
        var ep: String? = null
        var icon: String? = null
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) break
            if (e != XmlPullParser.START_TAG) continue
            when (p.name) {
                "title" -> { val t = p.nextText().trim(); if (title == null) title = t }
                "sub-title" -> { val t = p.nextText().trim(); if (sub == null) sub = t }
                "desc" -> { val t = p.nextText().trim(); if (desc == null) desc = t }
                "category" -> { val t = p.nextText().trim(); if (cat == null) cat = t }
                "episode-num" -> {
                    val system = p.getAttributeValue(null, "system")
                    val t = p.nextText().trim()
                    if (ep == null || system == "onscreen") ep = episodeLabel(system, t) ?: ep
                }
                "icon" -> if (icon == null) icon = p.getAttributeValue(null, "src")
            }
        }
        // Alcune guide mettono "S1 E13 — titolo" all'inizio della descrizione.
        if (ep == null && desc != null) {
            DESC_EPISODE.find(desc)?.let { m -> ep = "S${m.groupValues[1]} E${m.groupValues[2]}"; desc = desc!!.substring(m.range.last + 1).trim(' ', '—', '-', '·').ifBlank { null } }
        }
        return ProgrammeEntity(ch, start, stop, title?.ifBlank { null } ?: return null, sub?.ifBlank { null }, desc?.ifBlank { null }, cat, ep, icon)
    }

    private fun episodeLabel(system: String?, t: String): String? = when (system) {
        "xmltv_ns" -> {
            // "stagione.episodio.parte", contati da zero
            val parts = t.split('.')
            val s = parts.getOrNull(0)?.substringBefore('/')?.trim()?.toIntOrNull()
            val e = parts.getOrNull(1)?.substringBefore('/')?.trim()?.toIntOrNull()
            when {
                s != null && e != null -> "S${s + 1} E${e + 1}"
                e != null -> "Ep. ${e + 1}"
                else -> null
            }
        }
        "onscreen" -> t.ifBlank { null }
        else -> null
    }

    private fun skip(p: XmlPullParser) {
        if (p.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth != 0) {
            when (p.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    companion object {
        private const val TAG = "IptvEpg"
        private const val BATCH = 2000
        const val DAY = 24 * 3600 * 1000L
        private val DESC_EPISODE = Regex("""^\s*S(\d{1,2})\s*E(\d{1,3})\b""")
    }
}

/** Orari XMLTV: "20261206013900 +0000" (fuso facoltativo). Calcolo diretto, senza SimpleDateFormat. */
object XmlTvTime {
    fun parse(s: String?): Long? {
        if (s == null || s.length < 12) return null
        fun num(from: Int, len: Int): Int {
            var v = 0
            for (i in from until from + len) {
                val c = s[i]
                if (c !in '0'..'9') return -1
                v = v * 10 + (c - '0')
            }
            return v
        }
        val y = num(0, 4); val mo = num(4, 2); val d = num(6, 2); val h = num(8, 2); val mi = num(10, 2)
        val sec = if (s.length >= 14) num(12, 2).coerceAtLeast(0) else 0
        if (y < 0 || mo !in 1..12 || d !in 1..31 || h < 0 || mi < 0) return null
        var offsetMin = 0
        val plus = s.indexOf('+', 12).takeIf { it > 0 } ?: s.indexOf('-', 12)
        if (plus > 0 && s.length >= plus + 5) {
            val oh = num(plus + 1, 2); val om = num(plus + 3, 2)
            if (oh >= 0 && om >= 0) offsetMin = (oh * 60 + om) * if (s[plus] == '-') -1 else 1
        }
        val days = daysFromCivil(y, mo, d)
        return ((days * 86400L + h * 3600L + mi * 60L + sec) - offsetMin * 60L) * 1000L
    }

    /** Giorni dal 1970-01-01 (algoritmo di H. Hinnant). */
    private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}

/** Abbina i canali della playlist a quelli della guida: prima per tvg-id, poi per nome. */
object ChannelMatcher {
    private val prefix = Regex("""^[a-z]{2,3}\s*[:|\-]\s*""")
    private val brackets = Regex("""[(\[][^)\]]*[)\]]""")
    private val quality = Regex("""\b(fhd|uhd|hd|sd|4k|hevc|h265|h264|1080p?|720p?|backup|bk)\b""")
    private val country = Regex("""\.[a-z]{2,3}$""")

    /** "Rai 1 HD (1080p)" → "rai1"; "IT: Canale 5" → "canale5"; mantiene "+1". */
    fun normName(s: String): String {
        var t = s.lowercase().trim()
        t = prefix.replace(t, "")
        t = brackets.replace(t, " ")
        t = quality.replace(t, " ")
        return t.filter { it.isLetterOrDigit() || it == '+' }
    }

    /** "7Gold.it@SD" → "7goldit"; "Rai 1.it" → "rai1it". */
    fun normId(s: String): String = s.substringBefore('@').lowercase().filter { it.isLetterOrDigit() }

    fun match(channels: List<ChannelEntity>, epg: Map<String, List<String>>): Map<String, String> {
        val byId = HashMap<String, String>()
        val byName = HashMap<String, String>()
        for ((id, names) in epg) {
            byId.putIfAbsent(normId(id), id)
            byName.putIfAbsent(normName(country.replace(id.substringBefore('@').lowercase(), "")), id)
            names.forEach { byName.putIfAbsent(normName(it), id) }
        }
        val out = HashMap<String, String>()
        for (ch in channels) {
            val viaId = ch.tvgId?.let { byId[normId(it)] }
            val epgId = viaId ?: normName(ch.name).takeIf { it.isNotEmpty() }?.let { byName[it] } ?: ch.tvgId?.let { byName[normName(it.substringBefore('@').substringBeforeLast('.'))] }
            if (epgId != null) out[ch.id] = epgId
        }
        return out
    }
}
