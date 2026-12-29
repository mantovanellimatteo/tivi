package com.iptvapp.tv.data.watch

import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.source.loadEpisodes
import com.iptvapp.tv.data.user.ContinueRemoval
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.player.VodItems
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.iptvapp.tv.i18n.tr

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

/** Quante visioni si guardano per comporre la riga. */
private const val LOOK_BACK = 60
private const val RETRY_MS = 10 * 60_000L
private val loading = Mutex()
/** Ultimo tentativo per episodio: se il fornitore non risponde (o l'episodio non c'è più) non si insiste. */
private val asked = HashMap<String, Long>()

/**
 * Serie di cui questa TV non conosce l'episodio appena finito: visto su un'altra TV, oppure elenco cancellato da un
 * aggiornamento della playlist. Senza, la serie mancherebbe da "Continua a guardare": qui si scaricano gli episodi.
 * True se ora c'è qualcosa in più da mostrare.
 */
suspend fun loadMissingEpisodes(app: IptvApp, all: List<ProgressEntity>): Boolean {
    val dao = app.db.content()
    val missing = all.take(LOOK_BACK).filter { it.finished && it.kind == PlayKind.EPISODE && it.parentId != null && dao.episode(it.itemId) == null }
    if (missing.isEmpty()) return false
    // In appScope: lasciando la pagina lo scaricamento finisce comunque e serve alla prossima apertura.
    return app.appScope.async {
        loading.withLock {
            for (p in missing) {
                val now = System.currentTimeMillis()
                if (dao.episode(p.itemId) != null || now - (asked[p.itemId] ?: 0) < RETRY_MS) continue
                val series = dao.vod(p.parentId!!) ?: continue
                asked[p.itemId] = now
                loadEpisodes(app, series, refresh = true)
            }
        }
        missing.any { dao.episode(it.itemId) != null }
    }.await()
}

/** Dalle ultime visioni alle card: titolo a metà, oppure episodio successivo a quello finito. */
suspend fun continueCards(app: IptvApp, all: List<ProgressEntity>): List<ContinueCard> {
    val dao = app.db.content()
    return all.take(LOOK_BACK).mapNotNull { p ->
        when {
            !p.finished -> ContinueCard(
                p, p.itemId, p.title, p.subtitle ?: tr("Restano {0} min", ((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)), p.image, p.fraction,
            )
            // Episodio finito: il successivo, se la serie ne ha ancora (vedi [loadMissingEpisodes]).
            p.kind == PlayKind.EPISODE && p.parentId != null -> {
                val series = dao.vod(p.parentId) ?: return@mapNotNull null
                val eps = dao.episodes(series.id)
                val i = eps.indexOfFirst { it.id == p.itemId }
                val e = eps.getOrNull(i + 1)?.takeIf { i >= 0 } ?: return@mapNotNull null
                val label = VodItems.episodeLabel(e, series)
                ContinueCard(p, e.id, series.name, tr("Prossimo: {0}", label), e.poster ?: series.poster ?: p.image, null, label)
            }
            else -> null // film finito
        }
    }.take(20)
}
