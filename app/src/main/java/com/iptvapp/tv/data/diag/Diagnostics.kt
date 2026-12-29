package com.iptvapp.tv.data.diag

import android.os.Build
import android.os.StatFs
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.sync.SyncManager
import com.iptvapp.tv.data.user.ContinueRemoval
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.data.watch.continueCards
import com.iptvapp.tv.data.watch.localProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import com.iptvapp.tv.i18n.Lang

/** Lo stato di TiVì su questa TV, per capire da lontano che cosa non va. Niente indirizzi, credenziali o chiavi ([Redact]). */
object Diagnostics {
    data class Row(val label: String, val text: String, val problem: Boolean = false)
    data class Section(val title: String, val rows: List<Row>)

    private const val WATCHED = 10
    private const val EVENTS = 150

    suspend fun collect(app: IptvApp): List<Section> = withContext(Dispatchers.IO) {
        val s = app.settings.current()
        val share = app.shareConfig.current()
        val redact = Redact.of(s, share)
        val name = app.tv.currentName()
        listOf(tv(app, name), sync(app), playlists(app), watched(app), events()).map { sec ->
            sec.copy(rows = sec.rows.map { it.copy(label = redact(it.label), text = redact(it.text)) })
        }
    }

    /** La nota scritta a mano, ripulita come il resto. */
    suspend fun note(app: IptvApp, raw: String) = Redact.of(app.settings.current(), app.shareConfig.current())(raw)

    fun text(sections: List<Section>): String = buildString {
        appendLine("Diagnostica di TiVì, ${time(System.currentTimeMillis())}")
        for (s in sections) {
            appendLine(); appendLine("== ${s.title} ==")
            for (r in s.rows) appendLine((if (r.problem) "! " else "  ") + r.label + ": " + r.text)
        }
    }

    private fun tv(app: IptvApp, name: String) = Section("Questa TV", buildList {
        add(Row("Nome", name))
        add(Row("TiVì", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"))
        add(Row("Lingua", Lang.code))
        add(Row("Modello", "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})"))
        // Con l'ora sbagliata le modifiche di questa TV vincono, o perdono, sempre.
        add(Row("Ora della TV", "${time(System.currentTimeMillis())} (${TimeZone.getDefault().id})"))
        val free = runCatching { StatFs(app.filesDir.path).availableBytes / 1_048_576 }.getOrNull()
        if (free != null) add(Row("Spazio libero", "$free MB", free < 300))
        add(Row("VPN", if (app.nord.connected.value) "attiva" else "non attiva"))
    })

    private suspend fun sync(app: IptvApp): Section {
        val drive = app.sync.onDrive()
        if (!app.sync.active()) return Section("Condivisione", listOf(Row("Stato", "non collegata")))
        val st = if (drive) app.sync.driveStatus.value else app.sync.status.value
        return Section("Condivisione", buildList {
            add(Row("Tipo", if (drive) "Google Drive" else "Share di rete"))
            add(when (st.state) {
                SyncManager.State.ERROR -> Row("Stato", "errore: ${st.message}", true)
                SyncManager.State.SYNCING -> Row("Stato", "sincronizzazione in corso")
                SyncManager.State.OK -> Row("Stato", "funziona")
                SyncManager.State.OFF -> Row("Stato", "in attesa")
            })
            add(Row("Ultima lettura", if (st.lastRead > 0) time(st.lastRead) else "nessuna da quando è aperta l'app", st.lastRead == 0L))
            add(Row("Ultima scrittura", if (st.lastWrite > 0) time(st.lastWrite) else "nessuna da quando è aperta l'app", st.lastWrite == 0L))
            st.warning?.let { add(Row("Avviso", it, true)) }
            add(Row("Codice di questa TV", app.tv.id().take(8)))
            if (st.devices.isEmpty()) add(Row("Altre TV", "nessuna"))
            else st.devices.forEach { add(Row("Altra TV", "${it.name} (${it.id.take(8)}), vista ${time(it.lastSeen)}")) }
        })
    }

    private suspend fun playlists(app: IptvApp): Section {
        val s = app.settings.current()
        if (s.sources.isEmpty()) return Section("Playlist", listOf(Row("Playlist", "nessuna", true)))
        val active = s.activeSource
        return Section("Playlist", buildList {
            s.sources.forEachIndexed { i, src ->
                val st = app.db.content().state(src.id)
                add(Row(
                    "Playlist ${i + 1}", "${src.kind.name}, codice ${code(src.id)}${if (src.id == active?.id) ", attiva" else ""}: " + when {
                        st == null -> "mai scaricata su questa TV"
                        !st.ok -> "errore: ${st.message}"
                        else -> "aggiornata ${time(st.lastRefresh)}, ${st.channels} canali, ${st.movies} film, ${st.series} serie"
                    }, src.id == active?.id && st?.ok != true,
                ))
            }
            if (duplicated(s.sources)) add(Row("Avviso", "la stessa playlist è inserita più di una volta", true))
        })
    }

    internal fun duplicated(l: List<Source>) = l.distinctBy { Triple(it.kind, it.url.trim().trimEnd('/'), it.username.trim()) }.size < l.size

    private suspend fun watched(app: IptvApp): Section {
        val user = app.userDb.user()
        val dao = app.db.content()
        // Come la riga "Continua a guardare", ma tenendo anche ciò che la riga scarta.
        val all = localProgress(app, user.continueWatching(listOf(PlayKind.MOVIE, PlayKind.EPISODE), 400).first())
        val removed = localProgress(app, user.continueRemoved().first())
        val visible = ContinueRemoval.visible(all, removed)
        val cards = continueCards(app, visible).associateBy { it.p.itemId }
        val latest = all.distinctBy(ContinueRemoval::keyOf).map { it.itemId }.toSet()
        val shown = visible.map { it.itemId }.toSet()
        val src = app.settings.current().activeSource?.id
        return Section("Ultimi punti di visione", all.take(WATCHED).map { p ->
            val key = ContinueRemoval.keyOf(p)
            val card = cards[p.itemId]
            val here = dao.vod(key) != null
            val eps = if (p.kind == PlayKind.EPISODE && here) dao.episodes(key).map { it.id } else emptyList()
            val (why, problem) = outcome(p, card != null, card?.nextLabel, p.itemId in latest, p.itemId in shown, here, eps)
            Row(
                "${p.title}${if (p.kind == PlayKind.EPISODE) " · ${p.subtitle}" else ""}",
                "${(p.fraction * 100).toInt()}%, ${if (p.finished) "finito" else "a metà"}, ${time(p.updatedAt)}, playlist ${code(p.itemId)}${if (p.itemId.substringBefore(':') != src) " (non attiva)" else ""} → $why",
                problem,
            )
        }.ifEmpty { listOf(Row("Visti", "niente ancora")) })
    }

    /** Che fine fa una visione in "Continua a guardare", e se è qualcosa che non va. */
    internal fun outcome(p: ProgressEntity, card: Boolean, next: String?, latest: Boolean, shown: Boolean, titleHere: Boolean, episodes: List<String>): Pair<String, Boolean> = when {
        card && !titleHere -> "nella riga, ma non si può riprodurre: il titolo non è nelle playlist di questa TV" to true
        card -> (if (next != null) "nella riga, propone $next" else "nella riga") to false
        !latest -> "c'è una visione più recente della stessa serie" to false
        !shown -> "tolto dalla riga con «Rimuovi»" to false
        p.finished && p.kind == PlayKind.MOVIE -> "film finito" to false
        !titleHere -> "non compare: la serie non è nelle playlist di questa TV" to true
        p.finished && episodes.isEmpty() -> "non compare: elenco degli episodi non scaricato" to true
        p.finished && p.itemId !in episodes -> "non compare: l'episodio non è più nella playlist" to true
        p.finished && episodes.last() == p.itemId -> "non compare: è l'ultimo episodio disponibile" to false
        else -> "non compare: la riga mostra solo i titoli più recenti" to false
    }

    private fun events() = Section("Registro", EventLog.all().takeLast(EVENTS).asReversed().map {
        Row(time(it.at), "${it.text}${if (it.times > 1) " (×${it.times})" else ""}", it.error)
    }.ifEmpty { listOf(Row("Registro", "vuoto")) })

    private fun code(id: String) = id.substringBefore(':').take(8)
    private fun time(t: Long) = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ITALIAN).format(Date(t))
}
