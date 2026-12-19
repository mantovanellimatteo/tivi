package com.iptvapp.tv.ui.search

import com.iptvapp.tv.data.meta.TitleCleaner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.ui.components.ChannelCard
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.rec.recActions
import com.iptvapp.tv.ui.reminder.reminderAction
import com.iptvapp.tv.data.epg.ChannelProgramme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.collectAsState
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.PosterCard
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

private class Results(
    val channels: List<ChannelEntity>,
    /** Programmi della guida (in onda o futuri) con il canale su cui vanno. */
    val tv: List<Pair<ChannelEntity, ChannelProgramme>>,
    val movies: List<VodEntity>,
    val series: List<VodEntity>,
)

/** Ricerca unica su canali, programmi della guida, film e serie della sorgente attiva. */
@Composable
fun SearchScreen(onOpenItem: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val app = LocalContext.current.app
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    var results by remember { mutableStateOf<Results?>(null) }
    var menu by remember { mutableStateOf<Pair<ChannelEntity, ChannelProgramme>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val reminders by app.reminders.items.collectAsState()
    LaunchedEffect(notice) { if (notice != null) { delay(3_000); notice = null } }
    LaunchedEffect(Unit) { awaitFrame(); focus.requestFocus() }
    LaunchedEffect(Unit) {
        snapshotFlow { query.text.toString().trim() }.collectLatest { q ->
            if (q.length < 2) { results = null; return@collectLatest }
            delay(300) // aspetta che si smetta di scrivere
            val src = app.settings.current().activeSource ?: return@collectLatest
            val dao = app.db.content()
            val s = app.settingsState.value
            results = Results(
                dao.searchChannels(src.id, q, 60).filter { s.isChannelVisible(it.id, it.name) && !s.isGroupHidden(ContentKind.LIVE, it.groupName) }.take(40),
                searchGuide(app, src.id, q),
                dao.searchVod(src.id, ContentKind.MOVIE, q, 60).filterNot { s.isGroupHidden(ContentKind.MOVIE, it.groupName) }.take(40),
                dao.searchVod(src.id, ContentKind.SERIES, q, 60).filterNot { s.isGroupHidden(ContentKind.SERIES, it.groupName) }.take(40),
            )
        }
    }
    val r = results
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = Spacing.ScreenV),
        verticalArrangement = Arrangement.spacedBy(Spacing.RowGap),
    ) {
        item {
            TvTextField(
                "Cerca", query, placeholder = "Canali, programmi, film, serie…", focusRequester = focus,
                modifier = Modifier.padding(horizontal = Spacing.ScreenH),
            )
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Primary, modifier = Modifier.padding(horizontal = Spacing.ScreenH, vertical = 6.dp)) }
        }
        when {
            r == null -> item {
                Text(
                    if (com.iptvapp.tv.ui.player.LocalTouchUi.current) "Scrivi almeno due lettere: tocca il campo per aprire la tastiera." else "Scrivi almeno due lettere. Premi OK per aprire la tastiera o usa il microfono del telecomando.",
                    style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.ScreenH),
                )
            }
            r.channels.isEmpty() && r.tv.isEmpty() && r.movies.isEmpty() && r.series.isEmpty() -> item {
                Text("Nessun risultato.", style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(horizontal = Spacing.ScreenH))
            }
            else -> {
                if (r.channels.isNotEmpty()) item(key = "c") {
                    ContentRow("Canali") {
                        items(r.channels, key = { it.id }) { ch ->
                            ChannelCard(ch.name, ch.number, ch.logo, ch.groupName, "s/${ch.id}", onClick = { onOpenChannel(ch.id) })
                        }
                    }
                }
                if (r.tv.isNotEmpty()) item(key = "t") {
                    val now = System.currentTimeMillis()
                    ContentRow("In TV") {
                        items(r.tv, key = { (ch, p) -> "${ch.id}/${p.start}" }) { (ch, p) ->
                            val live = p.start <= now && p.stop > now
                            ChannelCard(
                                p.title, ch.number, ch.logo, "${ch.name} · ${whenLabel(p.start, now)}", "s/t/${ch.id}/${p.start}",
                                badge = if (live) "IN ONDA" else if (reminders.any { it.channelId == ch.id && it.start == p.start }) "AVVISO" else null,
                                onClick = { if (live) onOpenChannel(ch.id) else menu = ch to p },
                                onLongClick = { menu = ch to p },
                            )
                        }
                    }
                }
                if (r.movies.isNotEmpty()) item(key = "m") {
                    ContentRow("Film") { items(r.movies, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { onOpenItem(v.id) }) } }
                }
                if (r.series.isNotEmpty()) item(key = "s") {
                    ContentRow("Serie TV") { items(r.series, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { onOpenItem(v.id) }) } }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp)) }
    }
    menu?.let { (ch, p) ->
        val t = System.currentTimeMillis()
        val actions = buildList {
            if (p.start <= t && p.stop > t) add(DialogAction("Guarda in diretta", Icons.Rounded.PlayArrow) { onOpenChannel(ch.id) })
            addAll(recActions(app, ch, p, t) { notice = it })
            reminderAction(app, ch, p, t) { notice = it }?.let { add(it) }
        }
        ActionDialog(p.title, "${ch.name} · ${whenLabel(p.start, t)}", actions, onDismiss = { menu = null })
    }
}

private const val DAY = 24 * 3600_000L

/**
 * Programmi in onda o nei prossimi giorni il cui titolo contiene [q], sui canali visibili.
 * Lo stesso programma su più versioni del canale (HD, FHD…) compare una volta sola: preferito o numero più basso.
 */
private suspend fun searchGuide(app: com.iptvapp.tv.IptvApp, sourceId: String, q: String): List<Pair<ChannelEntity, ChannelProgramme>> {
    val now = System.currentTimeMillis()
    val hits = app.epgDb.epg().searchTitles(q, now, now + 5 * DAY, 400)
    if (hits.isEmpty()) return emptyList()
    val s = app.settingsState.value
    val chans = app.db.content().channelsByIds(hits.map { it.channelId }.distinct())
        .filter { it.sourceId == sourceId && s.isChannelVisible(it.id, it.name) && !s.isGroupHidden(ContentKind.LIVE, it.groupName) }
        .associateBy { it.id }
    return hits.filter { it.channelId in chans }
        .groupBy { it.epgId to it.start }
        .map { (_, same) -> same.minBy { h -> chans.getValue(h.channelId).let { (if (s.isFavorite(it.id)) 0 else 1) * 100_000 + it.number } } }
        .sortedBy { it.start }
        .take(40)
        .map { chans.getValue(it.channelId) to it.toProgramme() }
}

private val timeFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ITALIAN)
private val dayFmt = java.text.SimpleDateFormat("EEE d", java.util.Locale.ITALIAN)

/** "Oggi 21:30", "Domani 6:00", "Sab 20 21:00". */
private fun whenLabel(t: Long, now: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    val day = when (Math.floorDiv(t - c.timeInMillis, DAY)) {
        0L -> "Oggi"
        1L -> "Domani"
        else -> dayFmt.format(java.util.Date(t)).replaceFirstChar { it.titlecase(java.util.Locale.ITALIAN) }
    }
    return "$day ${timeFmt.format(java.util.Date(t))}"
}
