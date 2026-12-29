package com.iptvapp.tv.player

import com.iptvapp.tv.data.net.NetGrade
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.i18n.tr

/**
 * Quanto video tenere pronto. Più buffer = avvio un po' più lento ma meno blocchi su connessioni deboli.
 * [startMs]: quanto serve per partire; [resumeMs]: quanto aspettare dopo un blocco prima di ripartire.
 */
enum class BufferProfile(
    val id: String, private val text: String,
    val minLiveMs: Int, val minVodMs: Int, val maxMs: Int, val startMs: Int, val resumeMs: Int, val maxBytes: Int,
) {
    SHORT("short", "Breve", 8_000, 15_000, 30_000, 800, 2_000, 32 shl 20),
    NORMAL("normal", "Normale", 15_000, 25_000, 50_000, 1_000, 3_000, 48 shl 20),
    LARGE("large", "Ampio", 30_000, 40_000, 90_000, 2_500, 6_000, 80 shl 20);

    val label get() = tr(text)

    companion object {
        /** Scelte nelle impostazioni, in ordine ("auto" decide da test e blocchi recenti). */
        val CHOICES = listOf("auto", "short", "normal", "large")

        fun label(mode: String) = when (mode) {
            "auto" -> tr("Automatico")
            else -> entries.firstOrNull { it.id == mode }?.label ?: tr("Automatico")
        }

        /** Profilo da usare adesso, con il motivo se è automatico. */
        fun resolve(s: AppSettings, now: Long = System.currentTimeMillis()): Pair<BufferProfile, String?> {
            entries.firstOrNull { it.id == s.bufferMode }?.let { return it to null }
            return when {
                s.bufferBoostUntil > now -> LARGE to tr("blocchi recenti durante la visione")
                NetGrade.isPoor(s.netResult?.grade) -> LARGE to tr("connessione {0}", s.netResult?.grade)
                s.netResult != null -> NORMAL to tr("connessione {0}", s.netResult.grade)
                else -> NORMAL to tr("nessuna misura")
            }
        }
    }
}

/** Blocchi durante la visione: se si ripetono, il buffer automatico diventa ampio per un paio di giorni. */
object StallWatch {
    private val recent = ArrayDeque<Long>()
    const val WINDOW_MS = 10 * 60_000L
    const val LIMIT = 3
    const val BOOST_MS = 48 * 60 * 60_000L

    /** Registra un blocco; true se con questo si supera il limite nella finestra. */
    @Synchronized
    fun onStall(now: Long): Boolean {
        recent.addLast(now)
        while (recent.isNotEmpty() && now - recent.first() > WINDOW_MS) recent.removeFirst()
        if (recent.size < LIMIT) return false
        recent.clear()
        return true
    }
}
