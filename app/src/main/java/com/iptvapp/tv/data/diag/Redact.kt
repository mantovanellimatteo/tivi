package com.iptvapp.tv.data.diag

import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.sync.ShareConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Toglie dalla diagnostica indirizzi, credenziali e chiavi: il rapporto si manda ad altri. */
class Redact(secrets: Collection<String> = emptyList()) {
    // I più lunghi per primi: togliendo prima un pezzo, il resto di un indirizzo resterebbe leggibile.
    private val secrets = secrets.map { it.trim() }.filter { it.length >= 3 }.distinct().sortedByDescending { it.length }

    operator fun invoke(text: String): String {
        var t = text
        for (s in secrets) t = t.replace(s, HIDDEN, ignoreCase = true)
        t = URL.replace(t) { it.groupValues[1] + "://" + HIDDEN }
        t = UNC.replace(t, HIDDEN)
        t = PARAM.replace(t) { it.groupValues[1] + "=" + HIDDEN }
        t = NAS.replace(t) { it.groupValues[1] + "\"" + HIDDEN + "\"" }
        t = EMAIL.replace(t, HIDDEN)
        t = IP.replace(t, HIDDEN)
        return HOST.replace(t) { if (it.value.substringAfterLast('.') in NOT_HOSTS) it.value else HIDDEN }
    }

    companion object {
        const val HIDDEN = "•••"
        private val URL = Regex("""\b([A-Za-z][A-Za-z0-9+]{1,9})://[^\s"'<>)]+""")
        private val UNC = Regex("""\\\\[^\s"'<>)]+""")
        private val PARAM = Regex("""(?i)\b(user(?:name)?|pass(?:word)?|token|api_?key|key|secret)=[^\s&"']+""")
        /** Nome del NAS o della cartella nei messaggi d'errore della share. */
        private val NAS = Regex("""((?:NAS|resolve host) )"[^"]+"""")
        private val EMAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
        private val IP = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b(?::\d+)?|\b(?:[0-9a-fA-F]{1,4}:){3,7}[0-9a-fA-F]{0,4}""")
        /** Nomi di server nei messaggi d'errore ("Unable to resolve host …"). */
        private val HOST = Regex("""\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}\b(?::\d+)?""")
        private val NOT_HOSTS = setOf("apk", "dm", "json", "xml", "gz", "ts", "mkv", "avi", "m3u")

        /** Tutto ciò che di riservato c'è nelle impostazioni di questa TV. */
        fun of(s: AppSettings, share: ShareConfig?) = Redact(buildList {
            for (src in s.sources) {
                if (src.name !in COMMON) add(src.name)
                add(src.url); add(src.username); add(src.password); add(src.epgUrl)
                for (u in listOf(src.url, src.epgUrl)) u.trim().toHttpUrlOrNull()?.let { h ->
                    add(h.host)
                    // Anche il solo dominio: gli altri server del fornitore lo contengono.
                    if (!IP.matches(h.host)) add(h.host.split('.').takeLast(2).joinToString("."))
                    for (i in 0 until h.querySize) h.queryParameterValue(i)?.takeIf { it.length > 4 && it !in COMMON }?.let(::add)
                }
            }
            add(s.tmdbKey); add(s.omdbKey)
            s.weather?.let { add(it.name) }
            share?.let { c ->
                add(c.path); add(c.username); add(c.password)
                c.location?.let { add(it.toString()); add(it.host) }
            }
        })
        private val COMMON = setOf("m3u_plus", "mpegts", "Playlist", "Server")
    }
}
