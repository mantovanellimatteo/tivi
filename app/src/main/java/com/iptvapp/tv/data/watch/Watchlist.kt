package com.iptvapp.tv.data.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.meta.TitleCleaner
import com.iptvapp.tv.ui.components.rememberAppSettings

/**
 * Lista "Da guardare". Il provider mette spesso lo stesso film in più categorie con id diversi
 * ("Recenti" e "Dramma"): per la lista contano come un titolo solo (stesso tipo, titolo e anno).
 */
object Watchlist {
    fun same(a: VodEntity, b: VodEntity): Boolean {
        if (a.id == b.id) return true
        if (a.kind != b.kind) return false
        if (a.tmdbId != null && b.tmdbId != null) return a.tmdbId == b.tmdbId
        val ca = TitleCleaner.clean(a.name)
        val cb = TitleCleaner.clean(b.name)
        if (!ca.title.equals(cb.title, ignoreCase = true)) return false
        val ya = a.year ?: ca.year
        val yb = b.year ?: cb.year
        return ya == null || yb == null || ya == yb // anni diversi: è un rifacimento, non lo stesso film
    }

    /** Gli id in lista che corrispondono a [v] (vuoto se non è in lista). */
    fun idsFor(v: VodEntity, entries: List<VodEntity>, watchlist: List<String>): Set<String> =
        entries.filter { same(v, it) }.map { it.id }.toSet() + listOfNotNull(v.id.takeIf { it in watchlist })
}

/** I contenuti in lista, letti dal catalogo (quelli spariti dalla playlist non ci sono). */
@Composable
fun rememberWatchEntries(): List<VodEntity> {
    val app = LocalContext.current.app
    val ids = rememberAppSettings().watchlist
    val entries by produceState(emptyList<VodEntity>(), ids) {
        value = if (ids.isEmpty()) emptyList() else app.db.content().vodByIds(ids)
    }
    return entries
}
