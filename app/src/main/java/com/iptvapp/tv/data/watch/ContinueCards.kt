package com.iptvapp.tv.data.watch

import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.user.ContinueRemoval
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.player.VodItems

/** Una card di "Continua a guardare": [p] è l'ultimo punto salvato, [playId] ciò che parte con OK. */
class ContinueCard(
    val p: ProgressEntity, val playId: String, val title: String, val subtitle: String?, val image: String?, val progress: Float?,
    /** Nome dell'episodio proposto, quando non è quello di [p]. */
    val nextLabel: String? = null,
) {
    /** Id del film o della serie: resta lo stesso passando all'episodio dopo. */
    val key = ContinueRemoval.keyOf(p)

    /** Il punto da salvare per segnare come visto ciò che la card propone. */
    fun watched(): ProgressEntity {
        val now = maxOf(System.currentTimeMillis(), p.updatedAt + 1)
        return if (playId == p.itemId) p.copy(positionMs = p.durationMs, finished = true, updatedAt = now)
        else p.copy(itemId = playId, title = title, subtitle = nextLabel, image = image, positionMs = 0, durationMs = 0, finished = true, updatedAt = now)
    }
}

/** Dalle ultime visioni alle card: titolo a metà, oppure episodio successivo a quello finito. */
suspend fun continueCards(app: IptvApp, all: List<ProgressEntity>): List<ContinueCard> {
    val dao = app.db.content()
    return all.take(60).mapNotNull { p ->
        when {
            !p.finished -> ContinueCard(
                p, p.itemId, p.title, p.subtitle ?: "Restano ${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)} min", p.image, p.fraction,
            )
            // Episodio finito: il successivo, se la serie ne ha ancora (episodi già scaricati su questa TV).
            p.kind == PlayKind.EPISODE && p.parentId != null -> {
                val series = dao.vod(p.parentId) ?: return@mapNotNull null
                val eps = dao.episodes(series.id)
                val i = eps.indexOfFirst { it.id == p.itemId }
                val e = eps.getOrNull(i + 1)?.takeIf { i >= 0 } ?: return@mapNotNull null
                val label = VodItems.episodeLabel(e, series)
                ContinueCard(p, e.id, series.name, "Prossimo: $label", e.poster ?: series.poster ?: p.image, null, label)
            }
            else -> null // film finito
        }
    }.take(20)
}
