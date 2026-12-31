package com.iptvapp.tv.ui.search

import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import com.iptvapp.tv.data.meta.TitleCleaner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import com.iptvapp.tv.ui.components.FocusMemory
import com.iptvapp.tv.ui.components.LocalFocusMemory
import kotlinx.coroutines.withTimeoutOrNull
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.saveable.rememberSaveable
import com.iptvapp.tv.ui.components.PillButton
import androidx.compose.runtime.collectAsState
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.PosterCard
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang
import com.iptvapp.tv.i18n.groupTitle

private class Results(
    val channels: List<ChannelEntity>,
    /** Programmi della guida (in onda o futuri) con il canale su cui vanno. */
    val tv: List<Pair<ChannelEntity, ChannelProgramme>>,
    val movies: List<VodEntity>,
    val series: List<VodEntity>,
)

/** I risultati restano mentre si guarda un titolo o un canale: tornando la schermata è già pronta, com'era. */
private class SearchMemory : ViewModel() {
    var query = ""
    var results: Results? = null
    var opened = false
}

/** Ricerca unica su canali, programmi della guida, film e serie della sorgente attiva. */
@Composable
fun SearchScreen(onOpenItem: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val app = LocalContext.current.app
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val history = remember { SearchHistory(app) }
    var recent by remember { mutableStateOf(history.load()) }
    /** La tastiera si apre da sola solo entrando nella ricerca, non tornando da un risultato. */
    var firstOpen by rememberSaveable { mutableStateOf(true) }
    val kept = viewModel { SearchMemory() }
    val autoKeyboard = remember { firstOpen && !kept.opened }
    LaunchedEffect(Unit) { firstOpen = false; kept.opened = true }
    // Tornando da un risultato il fuoco riprende la sua card: passando dal campo, le TV lente riaprono la tastiera.
    val memory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Finché la card non ha ripreso il fuoco il campo non può averlo: riporterebbe la pagina in cima.
    var returning by remember { mutableStateOf(memory.pending != null) }
    // La pagina è già dov'era: la card che riprende il fuoco non deve farla scorrere.
    var still by remember { mutableStateOf(returning) }
    val scrolling = LocalBringIntoViewSpec.current
    val spec = remember(scrolling) {
        object : BringIntoViewSpec {
            @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
            override val scrollAnimationSpec = com.iptvapp.tv.ui.theme.Motion.Scroll
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
                if (still) 0f else scrolling.calculateScrollDistance(offset, size, containerSize)
        }
    }
    LaunchedEffect(returning) { if (!returning) { delay(300); still = false } }
    fun saveQuery(q: String = query.text.toString()) {
        if (q.trim().length >= 2) { history.add(q.trim()); recent = history.load() }
    }
    var results by remember { mutableStateOf(kept.results) }
    var menu by remember { mutableStateOf<Pair<ChannelEntity, ChannelProgramme>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val reminders by app.reminders.items.collectAsState()
    LaunchedEffect(notice) { if (notice != null) { delay(3_000); notice = null } }
    LaunchedEffect(Unit) {
        if (autoKeyboard) return@LaunchedEffect // il fuoco lo prende il campo, in scrittura
        keyboard?.hide()
        // La card può non esserci più (o i risultati si stanno ricaricando dopo una chiusura di Android): dopo un po' si ripiega sul campo.
        withTimeoutOrNull(1_500) { while (memory.pending != null) awaitFrame() }
        returning = false
        if (memory.last == null || memory.pending != null) { memory.pending = null; awaitFrame(); focus.requestFocus() }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { query.text.toString().trim() }.collectLatest { q ->
            if (q == kept.query && results != null) return@collectLatest // si torna da un risultato: è già tutto qui
            if (q.length < 2) { results = null; kept.results = null; return@collectLatest }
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
            kept.query = q; kept.results = results
        }
    }
    val r = results
    CompositionLocalProvider(LocalFocusMemory provides memory, LocalBringIntoViewSpec provides spec) { LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = Spacing.ScreenV),
        verticalArrangement = Arrangement.spacedBy(Spacing.RowGap),
    ) {
        item {
            Row(Modifier.focusProperties { canFocus = !returning }.padding(horizontal = Spacing.ScreenH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvTextField(
                    tr("Cerca"), query, placeholder = tr("Canali, programmi, film, serie…"), focusRequester = focus,
                    startEditing = autoKeyboard, onSearch = { saveQuery() },
                    // Dal campo non si torna a una card di prima.
                    modifier = Modifier.weight(1f).onFocusChanged { if (it.hasFocus && memory.pending == null) memory.last = null },
                )
                com.iptvapp.tv.ui.components.VpnKey()
            }
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Primary, modifier = Modifier.padding(horizontal = Spacing.ScreenH, vertical = 6.dp)) }
        }
        when {
            r == null && recent.isNotEmpty() && query.text.isBlank() -> item(key = "h") {
                val first = remember { FocusRequester() }
                ContentRow(tr("Ricerche recenti"), firstFocus = first) {
                    items(recent, key = { it }) { q ->
                        PillButton(q, Icons.Rounded.History, onClick = { query.setTextAndPlaceCursorAtEnd(q) }, focusRequester = if (q == recent.first()) first else null)
                    }
                    item(key = "clear") {
                        PillButton(tr("Cancella cronologia"), Icons.Rounded.DeleteSweep, onClick = { history.clear(); recent = emptyList() })
                    }
                }
            }
            r == null -> item {
                Text(
                    if (com.iptvapp.tv.ui.player.LocalTouchUi.current) tr("Scrivi almeno due lettere: tocca il campo per aprire la tastiera.") else tr("Scrivi almeno due lettere. Premi OK per aprire la tastiera o usa il microfono del telecomando."),
                    style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.ScreenH),
                )
            }
            r.channels.isEmpty() && r.tv.isEmpty() && r.movies.isEmpty() && r.series.isEmpty() -> item {
                Text(tr("Nessun risultato."), style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(horizontal = Spacing.ScreenH))
            }
            else -> {
                if (r.channels.isNotEmpty()) item(key = "c") {
                    ContentRow(tr("Canali")) {
                        items(r.channels, key = { it.id }) { ch ->
                            ChannelCard(ch.name, ch.number, ch.logo, groupTitle(ch.groupName), "s/${ch.id}", onClick = { saveQuery(); onOpenChannel(ch.id) })
                        }
                    }
                }
                if (r.tv.isNotEmpty()) item(key = "t") {
                    val now = System.currentTimeMillis()
                    ContentRow(tr("In TV")) {
                        items(r.tv, key = { (ch, p) -> "${ch.id}/${p.start}" }) { (ch, p) ->
                            val live = p.start <= now && p.stop > now
                            ChannelCard(
                                p.title, ch.number, ch.logo, "${ch.name} · ${whenLabel(p.start, now)}", "s/t/${ch.id}/${p.start}",
                                badge = if (live) tr("IN ONDA") else if (reminders.any { it.channelId == ch.id && it.start == p.start }) tr("AVVISO") else null,
                                onClick = { saveQuery(); if (live) onOpenChannel(ch.id) else menu = ch to p },
                                onLongClick = { saveQuery(); menu = ch to p },
                            )
                        }
                    }
                }
                if (r.movies.isNotEmpty()) item(key = "m") {
                    ContentRow(tr("Film")) { items(r.movies, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { saveQuery(); onOpenItem(v.id) }) } }
                }
                if (r.series.isNotEmpty()) item(key = "s") {
                    ContentRow(tr("Serie TV")) { items(r.series, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { saveQuery(); onOpenItem(v.id) }) } }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp)) }
    } }
    menu?.let { (ch, p) ->
        val t = System.currentTimeMillis()
        val actions = buildList {
            if (p.start <= t && p.stop > t) add(DialogAction(tr("Guarda in diretta"), Icons.Rounded.PlayArrow) { onOpenChannel(ch.id) })
            addAll(recActions(app, ch, p, t) { notice = it })
            reminderAction(app, ch, p, t) { notice = it }?.let { add(it) }
        }
        ActionDialog(p.title, "${ch.name} · ${whenLabel(p.start, t)}", actions, onDismiss = { menu = null })
    }
}

private const val DAY = 24 * 3600_000L

/**
 * Ultime ricerche, su questa TV: si salvano premendo "Cerca" sulla tastiera o aprendo un
 * risultato (così non restano le parole scritte a metà). Le più recenti prima, senza doppioni.
 */
private class SearchHistory(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("search", android.content.Context.MODE_PRIVATE)

    fun load(): List<String> = prefs.getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun add(q: String) {
        val list = (listOf(q) + load().filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
        prefs.edit().putString(KEY, list.joinToString("\n")).apply()
    }

    fun clear() = prefs.edit().remove(KEY).apply()

    private companion object {
        const val KEY = "history"
        const val MAX = 10
    }
}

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

private val timeFmt by perLang { java.text.SimpleDateFormat("HH:mm", Lang.locale) }
private val dayFmt by perLang { java.text.SimpleDateFormat("EEE d", Lang.locale) }

/** "Oggi 21:30", "Domani 6:00", "Sab 20 21:00". */
private fun whenLabel(t: Long, now: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    val day = when (Math.floorDiv(t - c.timeInMillis, DAY)) {
        0L -> tr("Oggi")
        1L -> tr("Domani")
        else -> dayFmt.format(java.util.Date(t)).replaceFirstChar { it.titlecase(Lang.locale) }
    }
    return "$day ${timeFmt.format(java.util.Date(t))}"
}
