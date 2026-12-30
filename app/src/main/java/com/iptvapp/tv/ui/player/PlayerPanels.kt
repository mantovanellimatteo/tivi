package com.iptvapp.tv.ui.player

import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import com.iptvapp.tv.ui.main.FAVORITES_GROUP
import com.iptvapp.tv.ui.main.favoriteChannels
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.GroupEntity
import com.iptvapp.tv.data.user.HistoryEntity
import com.iptvapp.tv.player.PlaybackSession
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.LocalPalette
import com.iptvapp.tv.ui.theme.liquidGlass
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.groupTitle

private val LeftScrim = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.92f), 0.75f to Color.Black.copy(alpha = 0.8f), 1f to Color.Transparent)
private val RightScrim = Brush.horizontalGradient(0f to Color.Transparent, 0.25f to Color.Black.copy(alpha = 0.8f), 1f to Color.Black.copy(alpha = 0.92f))

/** Fondo di un pannello laterale: velatura fino al bordo, oppure lastra staccata col tema di vetro. */
@Composable
private fun Modifier.sidePanel(scrim: Brush, scrimWidth: Dp, glassWidth: Dp): Modifier = if (!LocalPalette.current.glass) fillMaxHeight().width(scrimWidth).background(scrim)
    else padding(16.dp).fillMaxHeight().width(glassWidth).background(AppColors.SurfaceHigh, AppShapes.CardLarge).liquidGlass(AppShapes.CardLarge)

/** Riga di un elenco nei pannelli: a fuoco diventa una pillola chiara, come i pulsanti. */
@Composable
private fun PanelRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocus: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.(focused: Boolean, fg: Color) -> Unit,
) {
    FocusSurface(
        onClick = onClick, onFocus = onFocus, focusRequester = focusRequester, onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(56.dp), shape = AppShapes.Card, focusedScale = 1.03f, ringWidth = 0.dp,
    ) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxSize().background(if (focused) AppColors.FocusFill else Color.Transparent, AppShapes.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) { content(focused, fg) }
    }
}

@Composable
private fun PanelTitle(text: String, sub: String? = null) {
    Column(Modifier.padding(start = 14.dp, bottom = 12.dp)) {
        Text(text, style = MaterialTheme.typography.headlineSmall, color = Color.White)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
    }
}

/** Richiede il fuoco su un elemento appena il pannello è composto. */
@Composable
private fun FocusOnOpen(requester: FocusRequester) {
    LaunchedEffect(Unit) {
        awaitFrame()
        runCatching { requester.requestFocus() }
    }
}

// ───────────────────────── ◀ Lista canali ─────────────────────────

/**
 * Lista canali rapida: a sinistra i gruppi, a destra i canali del gruppo a fuoco.
 * Si apre sul canale in visione; OK cambia canale e chiude.
 */
@Composable
fun ChannelListPanel(sourceId: String, current: ChannelEntity, onPick: (ChannelEntity) -> Unit) {
    val dao = LocalContext.current.app.db.content()
    val app = LocalContext.current.app
    val settings = app.settingsState.collectAsState().value
    // Gruppi nell'ordine scelto, con "Preferiti" per primo se ce ne sono.
    val groups by produceState<List<GroupEntity>>(emptyList(), sourceId) {
        val fav = if (settings.favorites.isEmpty()) emptyList() else listOf(GroupEntity(sourceId, ContentKind.LIVE, FAVORITES_GROUP, -1, settings.favorites.size))
        value = fav + settings.sortGroups(ContentKind.LIVE, dao.groups(sourceId, ContentKind.LIVE)) { it.name }
    }
    var group by remember { mutableStateOf(current.groupName) }
    val channels by produceState<List<ChannelEntity>?>(null, group) {
        delay(if (group == current.groupName) 0 else 320) // scorrendo i gruppi non carica ogni passaggio
        value = if (group == FAVORITES_GROUP) dao.favoriteChannels(settings)
        else settings.sortChannels(dao.channelsInGroup(sourceId, group).filter { it.id == current.id || settings.isChannelVisible(it.id, it.name) }, { it.id }, { it.groupName })
    }
    // Programma in onda per i canali del gruppo mostrato.
    val onAir by produceState<Map<String, String>>(emptyMap(), channels) {
        val ids = channels?.map { it.id }.orEmpty()
        if (ids.isEmpty()) return@produceState
        value = app.epgDb.epg().current(ids.take(900), System.currentTimeMillis()).associate { it.channelId to it.title }
    }
    Box(Modifier.sidePanel(LeftScrim, 980.dp, 790.dp)) {
        Row(Modifier.fillMaxHeight().padding(start = 36.dp, top = 40.dp, bottom = 24.dp)) {
            // Gruppi
            Column(Modifier.width(260.dp)) {
                val scope = rememberCoroutineScope()
                val top = remember { FocusRequester() }
                val hasFavorites = settings.favorites.isNotEmpty() || groups.any { settings.isGroupFavorite(ContentKind.LIVE, it.name) }
                PanelTitle(tr("Gruppi"), if (hasFavorites && !LocalTouchUi.current) tr("◀ torna ai preferiti") else null)
                val shownGroups = groups.filter { it.name == current.groupName || !settings.isGroupHidden(ContentKind.LIVE, it.name) }
                val initial = shownGroups.indexOfFirst { it.name == current.groupName }.coerceAtLeast(0)
                // Lo stato nasce quando i gruppi sono caricati: così la lista parte già dal gruppo in visione.
                val state = remember(groups.isEmpty()) { LazyListState((initial - 3).coerceAtLeast(0)) }
                // Con ◀ dai canali, il fuoco entra sul gruppo del canale in visione (poi su quello lasciato).
                val groupFocus = remember { FocusRequester() }
                LazyColumn(state = state, modifier = Modifier.onPreviewKeyEvent { ev ->
                    // ◀ dai gruppi: in cima, dove stanno Preferiti e i gruppi preferiti.
                    if (ev.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) scope.launch {
                        state.scrollToItem(0)
                        awaitFrame()
                        runCatching { top.requestFocus() }
                    }
                    true
                }.focusRestorer(groupFocus), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(shownGroups, key = { _, g -> g.name }) { i, g ->
                        // OK tenuto premuto: tutto il gruppo fra i preferiti (o via); si sposta in cima alla prossima apertura.
                        PanelRow(
                            onClick = { group = g.name }, onFocus = { group = g.name },
                            modifier = if (i == 0) Modifier.focusRequester(top) else Modifier,
                            onLongClick = if (g.name == FAVORITES_GROUP) null else {
                                { app.appScope.launch { app.settings.setGroupFavorite(ContentKind.LIVE, g.name, !settings.isGroupFavorite(ContentKind.LIVE, g.name)) } }
                            },
                            focusRequester = if (g.name == current.groupName) groupFocus else null,
                        ) { _, fg ->
                            Text(if (g.name == FAVORITES_GROUP) tr("★ Preferiti") else groupTitle(g.name), color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (settings.isGroupFavorite(ContentKind.LIVE, g.name)) Text("★", color = if (fg == AppColors.OnFocusFill) fg else AppColors.Rating, style = MaterialTheme.typography.titleSmall)
                            Text("${g.count}", color = fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.width(20.dp))
            // Canali del gruppo
            Column(Modifier.width(440.dp)) {
                PanelTitle(if (group == FAVORITES_GROUP) tr("Preferiti") else group, channels?.let { tr("{0} canali", it.size) })
                val list = channels.orEmpty()
                val start = list.indexOfFirst { it.id == current.id }
                val focus = remember { FocusRequester() }
                // Il fuoco va sul canale in visione una volta sola, all'apertura. Ripassando sul suo gruppo
                // scorrendo i gruppi non deve scattare: la colonna mostra ancora i canali del gruppo
                // precedente, il fuoco finirebbe su una riga che sta per sparire e il pannello si bloccherebbe.
                var opened by remember { mutableStateOf(false) }
                if (list.isNotEmpty()) key(group) {
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
                    LazyColumn(
                        state = state, modifier = Modifier.focusRestorer(), verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(list, key = { _, c -> c.id }) { i, ch ->
                            // OK tenuto premuto: aggiunge o toglie dai preferiti.
                            PanelRow(
                                onClick = { onPick(ch) }, focusRequester = if (i == start) focus else null,
                                onLongClick = { app.appScope.launch { app.settings.setFavorite(ch.id, !settings.isFavorite(ch.id)) } },
                            ) { focused, fg ->
                                ChannelLine(ch.number, ch.name, ch.logo, fg, playing = ch.id == current.id, extra = onAir[ch.id], favorite = settings.isFavorite(ch.id), focused = focused)
                            }
                        }
                    }
                    if (!opened && group == current.groupName && start >= 0) LaunchedEffect(Unit) {
                        awaitFrame()
                        runCatching { focus.requestFocus() }
                        opened = true
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.ChannelLine(number: Int, name: String, logo: String?, fg: Color, playing: Boolean, extra: String? = null, favorite: Boolean = false, focused: Boolean = false) {
    Text(if (number > 0) "$number" else "", color = fg.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp))
    Box(Modifier.size(56.dp, 36.dp).background(Color.White.copy(alpha = 0.08f), AppShapes.Small), contentAlignment = Alignment.Center) {
        RemoteImage(logo, 56.dp, 36.dp, Modifier.size(56.dp, 36.dp), radius = 0.dp, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
    }
    Column(Modifier.weight(1f)) {
        Text(name, color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (extra != null) Text(extra, color = fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
    if (favorite) Text("★", color = if (focused) fg else AppColors.Rating, style = MaterialTheme.typography.titleSmall)
    if (playing) Box(Modifier.size(10.dp).background(AppColors.Live, AppShapes.Pill))
}

// ───────────────────────── ▶ Cronologia ─────────────────────────

@Composable
fun HistoryPanel(currentId: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val dao = LocalContext.current.app.userDb.user()
    val items by produceState<List<HistoryEntity>?>(null) { value = dao.history(30) }
    val fmt = remember { SimpleDateFormat("HH:mm", Lang.locale) }
    Box(modifier.sidePanel(RightScrim, 620.dp, 490.dp), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(460.dp).fillMaxHeight().padding(top = 40.dp, end = 36.dp, bottom = 24.dp)) {
            PanelTitle(tr("Visti di recente"))
            val list = items ?: return@Column
            if (list.isEmpty()) {
                Text(tr("Ancora nessun canale."), color = AppColors.TextSecondary, modifier = Modifier.padding(start = 14.dp))
                return@Column
            }
            // Il primo è quasi sempre il canale in visione: il fuoco parte dal precedente (zapping avanti/indietro).
            val start = if (list.first().channelId == currentId && list.size > 1) 1 else 0
            val focus = remember { FocusRequester() }
            LazyColumn(Modifier.focusRestorer(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(list, key = { _, h -> h.channelId }) { i, h ->
                    PanelRow(onClick = { onPick(h.channelId) }, focusRequester = if (i == start) focus else null) { _, fg ->
                        ChannelLine(h.number, h.name, h.logo, fg, playing = h.channelId == currentId, extra = fmt.format(Date(h.watchedAt)))
                    }
                }
            }
            FocusOnOpen(focus)
        }
    }
}

// ───────────────────────── OK › Opzioni ─────────────────────────

private class TrackChoice(val label: String, val selected: Boolean, val apply: () -> Unit)

@OptIn(UnstableApi::class)
private fun trackLabel(f: Format, n: Int): String {
    val lang = f.language?.takeIf { it != "und" && it.isNotBlank() }?.let { code ->
        Locale.forLanguageTag(code).getDisplayLanguage(Lang.locale).replaceFirstChar { it.titlecase(Lang.locale) }.ifBlank { code }
    }
    val ch = when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }
    return listOfNotNull(f.label ?: lang ?: tr("Traccia {0}", n), ch).joinToString(" · ")
}

@OptIn(UnstableApi::class)
private fun choices(session: PlaybackSession, tracks: Tracks, type: Int): List<TrackChoice> {
    val player = session.player
    val out = mutableListOf<TrackChoice>()
    var n = 0
    for (g in tracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            n++
            out += TrackChoice(trackLabel(g.getTrackFormat(i), n), g.isTrackSelected(i)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
            }
        }
    }
    return out
}

/** Pannello opzioni: audio, sottotitoli, formato immagine e dati tecnici del flusso. */
@OptIn(UnstableApi::class)
@Composable
fun OptionsPanel(
    session: PlaybackSession, aspect: AspectMode, onAspect: (AspectMode) -> Unit, modifier: Modifier = Modifier,
    actions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val tracks = session.tracks
    val audio = remember(tracks) { choices(session, tracks, C.TRACK_TYPE_AUDIO) }
    val text = remember(tracks) { choices(session, tracks, C.TRACK_TYPE_TEXT) }
    val player = session.player
    val textOff = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) || text.none { it.selected }
    var refresh by remember { mutableStateOf(0) } // ridisegna i segni di spunta dopo una scelta
    val first = remember { FocusRequester() }

    Box(modifier.sidePanel(RightScrim, 620.dp, 450.dp), contentAlignment = Alignment.TopEnd) {
        LazyColumn(
            Modifier.width(420.dp).fillMaxHeight().padding(end = 36.dp),
            contentPadding = PaddingValues(top = 40.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item { PanelTitle(tr("Opzioni"), listOfNotNull(session.videoInfo, session.lastStartupMs?.let { tr("avvio {0} ms", it) }).joinToString(" · ").ifBlank { null }) }
            if (actions.isNotEmpty()) {
                item { Section(tr("Azioni")) }
                actions.forEachIndexed { i, (label, run) -> item(key = "x$i") { Choice(label, false, if (i == 0) first else null, run) } }
            }
            item { Section(tr("Formato immagine")) }
            AspectMode.entries.forEachIndexed { i, m ->
                item(key = "a$i") { Choice(m.label, m == aspect, if (i == 0 && actions.isEmpty()) first else null) { onAspect(m) } }
            }
            if (audio.size > 1) {
                item { Section(tr("Audio")) }
                audio.forEachIndexed { i, c -> item(key = "au$i$refresh") { Choice(c.label, c.selected) { c.apply(); refresh++ } } }
            }
            if (text.isNotEmpty()) {
                item { Section(tr("Sottotitoli")) }
                item(key = "toff$refresh") {
                    Choice(tr("Disattivati"), textOff) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        refresh++
                    }
                }
                text.forEachIndexed { i, c -> item(key = "t$i$refresh") { Choice(c.label, c.selected && !textOff) { c.apply(); refresh++ } } }
            }
        }
        FocusOnOpen(first)
    }
}

@Composable
private fun Section(title: String) {
    Text(title.uppercase(Lang.locale), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary, modifier = Modifier.padding(start = 14.dp, top = 16.dp, bottom = 6.dp))
}

@Composable
private fun Choice(label: String, selected: Boolean, requester: FocusRequester? = null, onClick: () -> Unit) {
    PanelRow(onClick = onClick, focusRequester = requester) { _, fg ->
        Text(label, color = fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Rounded.Check, null, tint = if (fg == AppColors.OnFocusFill) fg else AppColors.Primary, modifier = Modifier.size(22.dp))
    }
}


// ───────────────────────── ▼ Episodi (serie) ─────────────────────────

/**
 * Stagioni ed episodi della serie in visione: a sinistra le stagioni, a destra gli episodi della stagione
 * a fuoco. Si apre sull'episodio in visione; OK ne avvia un altro (dal punto salvato, se iniziato).
 * In cima alle stagioni c'è la scorciatoia per audio, sottotitoli e formato.
 */
@Composable
fun EpisodesPanel(seriesId: String, currentId: String, onPick: (String) -> Unit, onOptions: () -> Unit) {
    val app = LocalContext.current.app
    val data by produceState<Pair<com.iptvapp.tv.data.db.VodEntity, List<com.iptvapp.tv.data.db.EpisodeEntity>>?>(null, seriesId) {
        val series = app.db.content().vod(seriesId) ?: return@produceState
        value = series to com.iptvapp.tv.data.source.loadEpisodes(app, series)
    }
    val progress by produceState<Map<String, com.iptvapp.tv.data.user.ProgressEntity>>(emptyMap(), seriesId) {
        value = app.userDb.user().progressForSeries(seriesId).associateBy { it.itemId }
    }
    val (series, episodes) = data ?: (null to emptyList())
    val seasons = remember(episodes) { episodes.map { it.season }.distinct() }
    val currentSeason = episodes.firstOrNull { it.id == currentId }?.season
    var season by remember(currentSeason) { mutableStateOf(currentSeason) }
    val shown = season ?: seasons.firstOrNull()
    // ◀ dagli episodi porta alla stagione mostrata (non a quella che sta di fianco sullo schermo).
    val seasonFocus = remember { FocusRequester() }
    // Il fuoco va sull'episodio in visione solo all'apertura, non ogni volta che si ripassa sulla sua stagione.
    var opened by remember { mutableStateOf(false) }

    Box(Modifier.sidePanel(LeftScrim, 1100.dp, 910.dp)) {
        Row(Modifier.fillMaxHeight().padding(start = 36.dp, top = 40.dp, bottom = 24.dp)) {
            // Stagioni (e scorciatoia alle opzioni)
            Column(Modifier.width(260.dp)) {
                PanelTitle(series?.name ?: tr("Episodi"))
                LazyColumn(Modifier.focusRestorer(seasonFocus), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item(key = "options") {
                        PanelRow(onClick = onOptions) { _, fg ->
                            Text(tr("Audio, sottotitoli e formato"), color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    itemsIndexed(seasons, key = { _, s -> "s$s" }) { _, s ->
                        PanelRow(onClick = { season = s }, onFocus = { season = s }, focusRequester = if (s == shown) seasonFocus else null) { _, fg ->
                            Text(tr("Stagione {0}", s), color = fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text("${episodes.count { it.season == s }}", color = fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
                            if (s == currentSeason) Box(Modifier.size(10.dp).background(AppColors.Live, AppShapes.Pill))
                        }
                    }
                }
            }
            Spacer(Modifier.width(20.dp))
            // Episodi della stagione
            Column(Modifier.width(560.dp)) {
                val list = episodes.filter { it.season == shown }
                PanelTitle(shown?.let { tr("Stagione {0}", it) } ?: tr("Episodi"), if (data == null) tr("Carico gli episodi…") else tr("{0} episodi", list.size))
                if (data != null && episodes.isEmpty()) {
                    Text(tr("Episodi non disponibili dal server."), color = AppColors.TextSecondary, modifier = Modifier.padding(start = 14.dp))
                }
                val start = list.indexOfFirst { it.id == currentId }
                val focus = remember { FocusRequester() }
                if (list.isNotEmpty() && series != null) key(shown) {
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
                    // ▶ dalle stagioni: sull'episodio in visione (o sul primo della stagione), non su quello di fianco.
                    LazyColumn(
                        state = state, modifier = Modifier.focusRestorer(focus), verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                            PanelRow(onClick = { onPick(e.id) }, focusRequester = if (i == start.coerceAtLeast(0)) focus else null) { _, fg ->
                                EpisodeLine(e, series, progress[e.id], fg, playing = e.id == currentId)
                            }
                        }
                    }
                    // Apertura: fuoco sull'episodio in visione (o sul primo della stagione).
                    if (!opened && (shown == currentSeason || currentSeason == null)) {
                        LaunchedEffect(Unit) {
                            awaitFrame()
                            runCatching { focus.requestFocus() }
                            opened = true
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.EpisodeLine(
    e: com.iptvapp.tv.data.db.EpisodeEntity, series: com.iptvapp.tv.data.db.VodEntity,
    p: com.iptvapp.tv.data.user.ProgressEntity?, fg: Color, playing: Boolean,
) {
    Text("${e.episode}", color = fg.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(36.dp))
    Column(Modifier.weight(1f)) {
        val title = com.iptvapp.tv.player.VodItems.episodeLabel(e, series).substringAfter(" · ", tr("Episodio {0}", e.episode))
        Text(title, color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Avanzamento: barra sottile per gli episodi iniziati.
        if (p != null && !p.finished && p.durationMs > 0) {
            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).background(fg.copy(alpha = 0.2f), AppShapes.Pill)) {
                Box(Modifier.fillMaxWidth((p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f)).height(3.dp).background(AppColors.Primary, AppShapes.Pill))
            }
        }
    }
    if (p?.finished == true) Text("✓", color = fg.copy(alpha = 0.7f), style = MaterialTheme.typography.titleSmall)
    if (playing) Box(Modifier.size(10.dp).background(AppColors.Live, AppShapes.Pill))
}
