package com.iptvapp.tv.data.source

import java.io.BufferedReader

class M3uEntry(
    val name: String,
    val attrs: Map<String, String>,
    val url: String,
    /** Gruppo da #EXTGRP, se group-title manca. */
    val extGroup: String?,
    val userAgent: String?,
) {
    val group: String get() = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: extGroup ?: "Altri"
    val channelName: String get() = attrs["tvg-name"]?.takeIf { name.isBlank() } ?: name
}

/**
 * Lettore M3U/M3U8 "a flusso": legge una riga alla volta, quindi anche playlist da
 * decine di migliaia di voci non occupano memoria.
 */
object M3uParser {
    @PublishedApi internal val attrRegex = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")

    // inline: le callback possono chiamare funzioni sospese (scritture a blocchi nel database).
    inline fun parse(reader: BufferedReader, onHeader: (Map<String, String>) -> Unit, onEntry: (M3uEntry) -> Unit) {
        var info: String? = null
        var extGroup: String? = null
        var ua: String? = null
        reader.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U") -> onHeader(attributes(line))
                line.startsWith("#EXTINF") -> { info = line; extGroup = null; ua = null }
                line.startsWith("#EXTGRP:") -> extGroup = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:http-user-agent=") -> ua = line.substringAfter('=').trim()
                line.startsWith("#") -> Unit
                else -> {
                    val i = info
                    if (i != null) {
                        onEntry(M3uEntry(name = title(i), attrs = attributes(i), url = line, extGroup = extGroup, userAgent = ua))
                    }
                    info = null
                }
            }
        }
    }

    @PublishedApi internal fun attributes(line: String): Map<String, String> =
        attrRegex.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }

    /** Il titolo è dopo la prima virgola che non sta dentro le virgolette. */
    @PublishedApi internal fun title(line: String): String {
        var quoted = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return line.substring(i + 1).trim()
            }
        }
        return line.substringAfterLast(',').trim()
    }
}

object ContentClassifier {
    private val movieExt = setOf("mp4", "mkv", "avi", "mov", "m4v", "wmv", "flv", "webm")
    val episodeRegex = Regex("""^(.*?)[\s._\-:|]*[Ss](\d{1,2})\s*[Ee](\d{1,3})\b.*$""")

    /** 0 = live, 1 = film, 2 = episodio di serie. */
    fun classify(entry: M3uEntry): Int {
        val path = entry.url.substringBefore('?').lowercase()
        if ("/series/" in path) return 2
        val isFile = path.substringAfterLast('.', "") in movieExt
        if ("/movie/" in path || isFile) return if (episodeRegex.matches(entry.name)) 2 else 1
        return 0
    }
}
