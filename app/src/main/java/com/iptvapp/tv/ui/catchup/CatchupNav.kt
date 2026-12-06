package com.iptvapp.tv.ui.catchup

import androidx.compose.runtime.staticCompositionLocalOf

/** Navigazione verso il catchup, disponibile ovunque (guida, sezione Catchup, player live). */
interface CatchupNav {
    /** Rivedi un programma passato del canale. */
    fun play(channelId: String, start: Long, stop: Long)
    /** Elenco dei programmi passati del canale, giorno per giorno. */
    fun channel(channelId: String)
}

val LocalCatchupNav = staticCompositionLocalOf<CatchupNav> {
    object : CatchupNav {
        override fun play(channelId: String, start: Long, stop: Long) = Unit
        override fun channel(channelId: String) = Unit
    }
}
