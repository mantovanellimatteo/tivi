package com.iptvapp.tv.data.watch

import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity

/**
 * Gli id cominciano con quello della sorgente, che nasce sulla TV in cui si inserisce la playlist: la stessa playlist
 * reinserita a mano ha un id nuovo, e i punti di visione di prima (o di un'altra TV) non troverebbero più il titolo.
 * Qui si riportano sulla sorgente attiva quando il titolo qui non c'è, ma c'è lì con lo stesso id del fornitore e lo
 * stesso nome. Le righe riportate si salvano: servono anche alla scheda della serie e al player.
 */
suspend fun localProgress(app: IptvApp, rows: List<ProgressEntity>): List<ProgressEntity> {
    val src = app.settings.current().activeSource?.id ?: return rows
    val dao = app.db.content()
    val foreign = rows.filter { it.kind in KINDS && !titleOf(it).startsWith("$src:") }
    if (foreign.isEmpty()) return rows
    val ids = foreign.map(::titleOf).distinct()
    val names = (ids + ids.map { onSource(it, src) }).distinct().chunked(500).flatMap { dao.vodByIds(it) }.associate { it.id to it.name }
    val moved = foreign.filter { titleOf(it) !in names && names[onSource(titleOf(it), src)] == it.title }.associateWith { p ->
        val marker = p.itemId.startsWith(MARKER)
        p.copy(itemId = if (marker) MARKER + onSource(titleOf(p), src) else onSource(p.itemId, src), parentId = p.parentId?.let { onSource(it, src) })
    }
    if (moved.isEmpty()) return rows
    val user = app.userDb.user()
    val here = moved.values.map { it.itemId }.distinct().chunked(500).flatMap { user.progressFor(it) }.associateBy { it.itemId }
    val newest = moved.values.groupBy { it.itemId }.mapValues { (id, l) -> (l + listOfNotNull(here[id])).maxBy { it.updatedAt } }
    newest.forEach { (id, p) -> if (p.updatedAt > (here[id]?.updatedAt ?: Long.MIN_VALUE)) user.upsertProgress(p) }
    return rows.map { r -> moved[r]?.let { newest.getValue(it.itemId) } ?: r }
        .distinctBy { it.itemId }.filter { it.kind == PlayKind.REMOVED || it.positionMs > 0 || it.finished }.sortedByDescending { it.updatedAt }
}

private const val MARKER = "removed:"
private val KINDS = setOf(PlayKind.MOVIE, PlayKind.EPISODE, PlayKind.REMOVED)
/** Id del film o della serie a cui la riga si riferisce. */
private fun titleOf(p: ProgressEntity) = p.parentId ?: p.itemId.removePrefix(MARKER)
private fun onSource(id: String, src: String) = "$src:${id.substringAfter(':')}"
