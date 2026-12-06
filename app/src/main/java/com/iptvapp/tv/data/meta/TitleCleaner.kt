package com.iptvapp.tv.data.meta

import java.text.Normalizer
import java.util.Locale

/**
 * I titoli delle playlist IPTV sono "sporchi": "IT: Il Padrino (1972)", "|IT| Dune - Parte Due 4K",
 * "Inception [FHD] 2010". Qui si ricavano titolo pulito e anno per cercarli su TMDB.
 */
object TitleCleaner {
    data class Clean(val title: String, val year: Int?)

    // Prefissi di lingua/paese: "IT:", "IT |", "|IT|", "[IT]", "IT - " (solo maiuscole, per non toccare "Up").
    private val prefix = Regex("""^\s*(?:[|\[(]\s*[A-Z]{2,3}\s*[|\])]|[A-Z]{2,4}\s*[:|]|[A-Z]{2,3}\s+-\s+)\s*""")
    private val yearInBrackets = Regex("""[(\[]\s*((?:19|20)\d\d)\s*[)\]]""")
    private val trailingYear = Regex("""(?:^|[\s\-_.|])((?:19[2-9]|20[0-4])\d)\s*$""")
    private val brackets = Regex("""[\[({][^\])}]*[\])}]""")
    private val tags = Regex(
        """(?i)(?<![\p{L}\d])(4K|UHD|FHD|HD|SD|HDR10\+?|HDR|DV|HEVC|H\.?26[45]|X26[45]|2160P|1080P|720P|480P|MULTI(?:SUB)?|SUB\s*ITA|ITA|ENG|AC3|DTS|DOLBY|ATMOS|REMUX|BLU-?RAY|WEB-?DL|WEBRIP|3D|EXTENDED|DIRECTOR'?S CUT)(?![\p{L}\d])""",
    )

    fun clean(raw: String): Clean {
        var s = raw.trim()
        if (!s.contains(' ') && s.count { it == '.' || it == '_' } >= 2) s = s.replace('.', ' ').replace('_', ' ')
        repeat(2) { s = prefix.replace(s, "") }
        var year = yearInBrackets.find(s)?.groupValues?.get(1)?.toInt()
        s = brackets.replace(s, " ")
        s = tags.replace(s, " ").replace(Regex("""\s+"""), " ").trim()
        if (year == null) {
            // Anno in fondo ("Inception 2010"), ma non se è tutto il titolo ("1917").
            val m = trailingYear.find(s)
            if (m != null && m.range.first > 0) {
                year = m.groupValues[1].toInt()
                s = s.substring(0, m.range.first)
            }
        }
        s = s.trim().trimEnd('-', '|', ':', '.', '_', ',', ' ').trim()
        return Clean(s.ifBlank { raw.trim() }, year)
    }

    private val displayCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Titolo da mostrare nelle card (pulito, con cache: viene chiamato a ogni composizione). */
    fun display(raw: String): String = displayCache.getOrPut(raw) { clean(raw).title }

    /** Forma confrontabile: minuscole, senza accenti né punteggiatura. */
    fun norm(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}"""), "")
        .replace("&", " and ")
        .replace(Regex("""[^\p{L}\d]+"""), " ")
        .trim()
}
