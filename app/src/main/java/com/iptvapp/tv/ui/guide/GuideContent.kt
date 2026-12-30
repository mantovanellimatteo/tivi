package com.iptvapp.tv.ui.guide

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import com.iptvapp.tv.ui.main.FAVORITES_GROUP
import com.iptvapp.tv.ui.main.favoriteChannels
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.epg.EpgImporter
import com.iptvapp.tv.data.epg.withoutOverlaps
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.rec.recActions
import com.iptvapp.tv.ui.main.favoriteAction
import com.iptvapp.tv.data.rec.RecStatus
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.NotificationsActive
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.LocalFocusMemory
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.main.ContentContext
import com.iptvapp.tv.player.Catchup
import com.iptvapp.tv.ui.catchup.LocalCatchupNav
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.drawBeamEdge
import androidx.compose.ui.draw.drawWithContent
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang
import com.iptvapp.tv.i18n.groupTitle

private const val MIN = 60_000L
private const val SLOT = 30 * MIN
private val PerMinute = 5.dp
private val RowHeight = 54.dp
private val RowGap = 4.dp
private val ChannelColumn = 230.dp

/** Chiave della griglia in [com.iptvapp.tv.ui.components.FocusMemory]. */
private const val GRID_KEY = "guide/grid"

/** Capsula speciale con i canali di tutti i gruppi. */
private const val ALL_CHANNELS = "\u0000all"
/** Nome nelle impostazioni delle due capsule speciali (null = un gruppo della playlist). */
private fun specialKey(g: String) = when (g) { ALL_CHANNELS -> AppSettings.GUIDE_ALL; FAVORITES_GROUP -> AppSettings.GUIDE_FAVORITES; else -> null }
internal fun groupLabel(g: String) = when (g) { ALL_CHANNELS -> tr("Tutti i canali"); FAVORITES_GROUP -> tr("Preferiti"); else -> groupTitle(g) }

private fun floorSlot(t: Long) = t - Math.floorMod(t, SLOT)

/** Cella della riga a fuoco: un programma, oppure un intervallo senza informazioni. */
private data class Cell(val start: Long, val stop: Long, val programme: ChannelProgramme?)

/**
 * Guida TV a griglia. Un solo elemento a fuoco gestisce le frecce: si muove fra i programmi
 * (◀ ▶ anche nel passato, per il catchup) e fra i canali (▲ ▼). Così la griglia non crea
 * centinaia di nodi focalizzabili ed è leggera sulla Chromecast.
 */
@Composable
fun GuideContent(ctx: ContentContext, onOpenChannel: (String) -> Unit, onImmersive: (Boolean) -> Unit, barRequester: FocusRequester, modifier: Modifier = Modifier) {
    val app = LocalContext.current.app
    val settings = rememberAppSettings()
    val dao = app.db.content()
    val epg = app.epgDb.epg()

    // Capsule speciali in testa: Preferiti (se ce ne sono) e Tutti i canali, scambiabili e spegnibili.
    val specials = when {
        settings.favorites.isEmpty() -> listOf(ALL_CHANNELS)
        settings.guideAllFirst -> listOf(ALL_CHANNELS, FAVORITES_GROUP)
        else -> listOf(FAVORITES_GROUP, ALL_CHANNELS)
    }
    fun isOff(g: String) = specialKey(g)?.let { it in settings.guideHidden } == true
    var chosen by rememberSaveable { mutableStateOf<String?>(null) } // null = non ancora scelto: la prima capsula accesa
    val groups by produceState<List<String>?>(null, ctx, settings.hiddenGroups, settings.hideAdult, settings.groupOrder) {
        value = settings.sortGroups(ContentKind.LIVE, dao.groups(ctx.sourceId, ContentKind.LIVE).map { it.name }.filterNot { settings.isGroupHidden(ContentKind.LIVE, it) }, favoritesFirst = false) { it }
    }
    val group = chosen?.takeIf { it != FAVORITES_GROUP || it in specials } ?: specials.firstOrNull { !isOff(it) } ?: groups?.firstOrNull() ?: specials.first()
    val groupOff = isOff(group)
    val channels by produceState<List<ChannelEntity>?>(null, ctx, group, settings) {
        if (groupOff) { value = emptyList(); return@produceState }
        if (group == FAVORITES_GROUP) { value = dao.favoriteChannels(settings); return@produceState }
        val all = when (group) {
            ALL_CHANNELS -> dao.allChannels(ctx.sourceId)
            else -> dao.channelsInGroup(ctx.sourceId, group)
        }
        value = settings.sortChannels(
            all.filter { settings.isChannelVisible(it.id, it.name) && !settings.isGroupHidden(ContentKind.LIVE, it.groupName) }, { it.id }, { it.groupName },
        )
    }
    val epgState by remember(ctx.sourceId) { epg.observeState(ctx.sourceId) }.collectAsState(initial = null)

    // Ora corrente, aggiornata ogni 30 s (linea "adesso" e programmi in onda).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Sotto il salvaschermo o con l'app in secondo piano la guida si ferma: niente anteprima, niente aggiornamenti.
    val screensaver by app.idle.screensaver.collectAsState()
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val awake = !screensaver && life.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(awake) {
        if (!awake) return@LaunchedEffect
        now = System.currentTimeMillis()
        while (true) { delay(30_000); now = System.currentTimeMillis() }
    }

    var row by rememberSaveable(group) { mutableIntStateOf(0) }
    var focusTime by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var viewStart by rememberSaveable { mutableLongStateOf(floorSlot(System.currentTimeMillis()) - SLOT) }
    var gridFocused by remember { mutableStateOf(false) }
    val touch = com.iptvapp.tv.ui.player.LocalTouchUi.current
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) { if (notice != null) { delay(3_000); notice = null } }

    // Barra dei gruppi: scorrendo con ◀ ▶ il gruppo cambia dopo una breve pausa (niente ricariche a ogni tasto).
    var pendingGroup by remember { mutableStateOf<String?>(null) }
    var pendingSet by remember { mutableStateOf(false) }
    LaunchedEffect(pendingGroup, pendingSet) { if (pendingSet) { delay(350); chosen = pendingGroup; pendingSet = false } }
    // Capsula speciale a fuoco (per il suggerimento in alto) e quella che si sta spostando.
    var barFocus by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    // Lasciata una capsula spenta, la guida passa alla prima accesa. (La pausa copre il cambio di capsula e la riaccensione.)
    LaunchedEffect(barFocus, groupOff) { if (barFocus == null && groupOff) { delay(500); chosen = null } }
    val barHint = when {
        barFocus == null -> null
        moving != null -> tr("◀ ▶ scambia il posto, OK per confermare.")
        specials.size > 1 -> tr("OK la nasconde o la mostra. Tieni premuto OK per spostarla.")
        else -> tr("OK la nasconde o la mostra.")
    }
    val gridRequester = remember { FocusRequester() }
    // Tornando da un canale il fuoco rientra nella griglia, sulla riga di prima.
    val memory = LocalFocusMemory.current
    val catchupNav = LocalCatchupNav.current
    // Registrazioni in programma o in corso, per canale (pallino rosso nella griglia).
    val recState by app.recordings.state.collectAsState()
    val recMarks = remember(recState) {
        recState.items.filter { it.status == RecStatus.PENDING || it.status == RecStatus.RECORDING }.groupBy({ it.channelId }, { it.start })
    }
    // Promemoria ("Avvisami"): campanella davanti al titolo.
    val reminders by app.reminders.items.collectAsState()
    val bellMarks = remember(reminders) { reminders.groupBy({ it.channelId }, { it.start }) }
    // Numero del canale digitato col telecomando: si salta a quella riga.
    var digits by remember { mutableStateOf("") }
    var progMenu by remember { mutableStateOf<Pair<ChannelEntity, ChannelProgramme>?>(null) }
    var chMenu by remember { mutableStateOf<ChannelEntity?>(null) }
    // OK tenuto premuto: menu del programma. Si agisce al rilascio, solo se la pressione è partita qui.
    var okDown by remember { mutableStateOf(false) }
    var okLong by remember { mutableStateOf(false) }
    // Nella griglia la barra in alto si nasconde e la guida sale: più canali visibili.
    LaunchedEffect(gridFocused) { onImmersive(gridFocused) }
    val top by animateDpAsState(if (gridFocused) 18.dp else Spacing.TopBarHeight, tween(220), label = "guideTop")

    // Anteprima in diretta: solo se attiva e se non toglie il flusso a una registrazione in corso.
    val recBusy = settings.recConnections <= 1 && recState.items.any { it.status == RecStatus.RECORDING }
    val preview = if (settings.guidePreview && !recBusy) rememberPreviewPlayer(settings.activeSource?.userAgent) else null
    val open: (String) -> Unit = { id -> preview?.stop(); onOpenChannel(id) }

    val list = channels
    Column(modifier.fillMaxSize().padding(top = top)) {
        if (list == null) return@Column
        if (epgState == null || epgState?.programmes == 0) {
            EmptyGuide(epgState?.message)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val areaWidth = maxWidth - Spacing.ScreenH * 2 - ChannelColumn
            val spanMin = (areaWidth / PerMinute).toLong()
            val span = spanMin * MIN

            // Programmi delle righe vicine a quella visibile, per la finestra di tempo corrente (+/- margine).
            val listState = rememberLazyListState()
            val firstVisible by remember { derivedStateOf { listState.firstVisibleItemIndex } }
            val block = floorSlot(viewStart) / (3 * 3600_000L)
            val progs by produceState<Map<String, List<ChannelProgramme>>>(emptyMap(), list, block, firstVisible / 10) {
                val from = block * 3 * 3600_000L - 3 * 3600_000L
                val to = from + 12 * 3600_000L
                val lo = (firstVisible - 10).coerceAtLeast(0)
                val ids = list.subList(lo.coerceAtMost(list.size), (lo + 40).coerceAtMost(list.size)).map { it.id }
                if (ids.isEmpty()) { value = emptyMap(); return@produceState }
                val raw = epg.range(ids, from, to)
                value = raw.groupBy { it.channelId }.mapValues { it.value.withoutOverlaps() }
                android.util.Log.i("IptvEpg", "Griglia: ${value.values.sumOf { it.size }} programmi (${raw.size} prima di togliere le sovrapposizioni) per ${value.size}/${ids.size} canali")
            }

            fun cellAt(ch: ChannelEntity, t: Long): Cell {
                val ps = progs[ch.id].orEmpty()
                ps.firstOrNull { it.start <= t && it.stop > t }?.let { return Cell(it.start, it.stop, it) }
                // Buco nella guida: una cella vuota fino al prossimo programma (o mezz'ora).
                val next = ps.firstOrNull { it.start > t }?.start
                val prev = ps.lastOrNull { it.stop <= t }?.stop
                val s = maxOf(prev ?: floorSlot(t), floorSlot(t))
                return Cell(s, minOf(next ?: (s + SLOT), s + SLOT).coerceAtLeast(s + MIN), null)
            }

            val focusedChannel = list.getOrNull(row.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
            val focusedCell = focusedChannel?.let { cellAt(it, focusTime) }
            if (preview != null) PreviewEffect(preview, focusedChannel?.takeIf { (gridFocused || touch) && awake }, settings.guidePreviewAudio)
            val minTime = now - 7 * EpgImporter.DAY
            val maxTime = now + 5 * EpgImporter.DAY

            fun ensureVisible(cell: Cell) {
                if (cell.start < viewStart && cell.stop <= viewStart + SLOT) viewStart = floorSlot(maxOf(cell.start, cell.stop - span / 2))
                else if (cell.start >= viewStart + span - SLOT / 2) viewStart = floorSlot(cell.start) - SLOT
            }
            val scope = rememberCoroutineScope()
            fun moveRow(to: Int) {
                if (list.isEmpty()) return
                row = to.coerceIn(0, list.size - 1)
                // Si scorre solo vicino ai bordi: in mezzo cambia solo l'evidenziazione (molto più leggero).
                val visible = listState.layoutInfo.visibleItemsInfo
                val first = listState.firstVisibleItemIndex
                val fullyVisible = visible.count { it.offset >= 0 && it.offset + it.size <= listState.layoutInfo.viewportEndOffset }.coerceAtLeast(3)
                when {
                    row < first + 1 -> scope.launch { listState.animateScrollToItem((row - 1).coerceAtLeast(0)) }
                    row > first + fullyVisible - 2 -> scope.launch { listState.animateScrollToItem((row - fullyVisible + 2).coerceAtLeast(0)) }
                }
            }

            /** OK (o tocco su una cella già scelta): diretta, catchup o un avviso. */
            fun activate(ch: ChannelEntity, cell: Cell) {
                val p = cell.programme
                when {
                    p == null || (p.start <= now && p.stop > now) -> open(ch.id)
                    p.stop <= now && Catchup.isAvailable(ch, p.start, now) -> { preview?.stop(); catchupNav.play(ch.id, p.start, p.stop) }
                    p.stop <= now && ch.catchupDays > 0 -> notice = tr("Troppo vecchio: il catchup di questo canale copre {0} giorni.", ch.catchupDays)
                    p.stop <= now -> notice = tr("Programma già andato in onda: questo canale non ha il catchup.")
                    else -> progMenu = ch to p
                }
            }
            // Numero digitato: dopo una breve pausa si va alla riga di quel canale (nel gruppo mostrato).
            LaunchedEffect(digits) {
                if (digits.isEmpty()) return@LaunchedEffect
                notice = tr("Canale {0}…", digits)
                delay(1_200)
                val n = digits.toInt()
                val idx = list.indexOfFirst { it.number == n }
                notice = if (idx >= 0) { moveRow(idx); null } else tr("Il canale {0} non c'è in questo gruppo", n)
                digits = ""
            }
            fun openMenu(ch: ChannelEntity, cell: Cell) {
                val p = cell.programme
                if (p == null) chMenu = ch else progMenu = ch to p
            }
            // Tocco: un tocco sceglie la cella, un secondo tocco sulla stessa la apre; sul canale apre la diretta.
            val onTapAt by rememberUpdatedState { x: Float, y: Float, density: Float ->
                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
                val ch = item?.let { list.getOrNull(it.index) }
                if (ch != null) {
                    val areaX = x - (Spacing.ScreenH + ChannelColumn).value * density
                    if (areaX < 0) open(ch.id)
                    else {
                        val t = viewStart + (areaX / (areaWidth.value * density) * span).toLong()
                        val cell = cellAt(ch, t)
                        if (item.index == row && focusedCell?.start == cell.start) activate(ch, cell)
                        else { row = item.index; focusTime = cell.start.coerceAtLeast(minTime); notice = null }
                    }
                }
            }

            Column(Modifier.fillMaxSize()) {
                // Dettaglio del programma a fuoco.
                ProgrammeInfo(focusedChannel, focusedCell?.programme, now, notice ?: barHint, preview)
                // Senza ancora le categorie la fila non si disegna: troppo corta, perderebbe lo scorrimento salvato.
                val loaded = groups
                if (loaded == null) Spacer(Modifier.height(GroupBarHeight))
                else GroupBar(
                    specials, loaded, (if (pendingSet) pendingGroup else null) ?: group, barRequester, ::isOff, moving,
                    onSpecialFocus = { g, on -> if (on) barFocus = g else if (barFocus == g) barFocus = null },
                    onToggle = { g ->
                        chosen = g; pendingSet = false
                        scope.launch { app.settings.setGuideHidden(specialKey(g)!!, !isOff(g)) }
                    },
                    onMoving = { g -> moving = g; if (g != null) { chosen = g; pendingSet = false } },
                    onSwap = { scope.launch { app.settings.setGuideAllFirst(!settings.guideAllFirst) } },
                    onFocusGroup = { g -> if (g != group || pendingSet) { pendingGroup = g; pendingSet = true } },
                    onPick = { g -> chosen = g; pendingSet = false; runCatching { gridRequester.requestFocus() } },
                )
                LaunchedEffect(Unit) {
                    if (memory?.pending == GRID_KEY) {
                        withFrameNanos { }
                        if (gridRequester.requestFocus()) memory.pending = null
                    }
                }
                TimeHeader(viewStart, spanMin, now, tr("{0} canali", list.size))
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (!touch) Modifier else Modifier
                                .pointerInput(Unit) { detectTapGestures { o -> onTapAt(o.x, o.y, density) } }
                                // Trascinando in orizzontale si sposta l'orario (in verticale scorre l'elenco).
                                .pointerInput(span, areaWidth) {
                                    val pxPerMs = areaWidth.toPx() / span
                                    detectHorizontalDragGestures(onDragEnd = { viewStart = floorSlot(viewStart + SLOT / 2) }) { _, dx ->
                                        viewStart = (viewStart - (dx / pxPerMs).toLong()).coerceIn(minTime, maxTime)
                                    }
                                },
                        )
                        // Capsula spenta o gruppo vuoto: non c'è niente su cui andare.
                        .focusProperties { canFocus = list.isNotEmpty() }
                        .focusRequester(gridRequester)
                        .onFocusChanged { gridFocused = it.isFocused; if (it.isFocused) memory?.last = GRID_KEY }
                        .onKeyEvent { ev ->
                            if (focusedChannel == null || focusedCell == null) return@onKeyEvent false
                            if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                                when (ev.type) {
                                    KeyEventType.KeyDown -> when {
                                        ev.nativeKeyEvent.repeatCount == 0 -> { okDown = true; okLong = false }
                                        okDown && !okLong -> { okLong = true; openMenu(focusedChannel, focusedCell) }
                                    }
                                    KeyEventType.KeyUp -> { if (okDown && !okLong) activate(focusedChannel, focusedCell); okDown = false }
                                }
                                return@onKeyEvent true
                            }
                            if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                            com.iptvapp.tv.ui.player.digitOf(ev.key.nativeKeyCode)?.let { d ->
                                if (digits.length < 4) digits += d
                                return@onKeyEvent true
                            }
                            when (ev.key) {
                                Key.DirectionUp -> { if (row == 0) runCatching { barRequester.requestFocus() } else moveRow(row - 1); true }
                                Key.DirectionDown -> { moveRow(row + 1); true }
                                Key.ChannelUp, Key.PageUp -> { moveRow(row - 8); true }
                                Key.ChannelDown, Key.PageDown -> { moveRow(row + 8); true }
                                Key.DirectionRight -> {
                                    val t = focusedCell.stop
                                    if (t < maxTime) {
                                        val next = cellAt(focusedChannel, t)
                                        focusTime = next.start
                                        ensureVisible(next)
                                    }
                                    true
                                }
                                Key.DirectionLeft -> {
                                    val t = maxOf(focusedCell.start, viewStart) - 1
                                    if (t > minTime) {
                                        val prev = cellAt(focusedChannel, t)
                                        focusTime = maxOf(prev.start, minOf(t, viewStart - SLOT))
                                        if (prev.start < viewStart) viewStart = floorSlot(maxOf(prev.start, viewStart - span / 2))
                                    }
                                    true
                                }
                                Key.MediaFastForward -> { focusTime += EpgImporter.DAY; viewStart += EpgImporter.DAY; true }
                                Key.MediaRewind -> { focusTime -= EpgImporter.DAY; viewStart -= EpgImporter.DAY; true }
                                Key.Menu -> { openMenu(focusedChannel, focusedCell); true }
                                else -> false
                            }
                        }
                        .focusable(),
                ) {
                    // Sotto alla griglia: si vede fra le righe e nei vuoti; dentro il programma in onda la ridisegna la cella, dietro al titolo.
                    if (!groupOff) NowLine(viewStart, span, now)
                    else Text(
                        tr("«{0}» è nascosto. Premi OK sulla capsula per mostrarlo di nuovo.", groupLabel(group)),
                        style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = Spacing.ScreenH, vertical = 20.dp),
                    )
                    LazyColumn(state = listState, userScrollEnabled = touch, verticalArrangement = Arrangement.spacedBy(RowGap), contentPadding = PaddingValues(bottom = 40.dp)) {
                        itemsIndexed(list, key = { _, c -> c.id }) { i, ch ->
                            GuideRow(
                                ch, progs[ch.id], viewStart, span, areaWidth, now,
                                focused = if ((gridFocused || touch) && i == row) focusedCell else null,
                                loaded = progs.containsKey(ch.id) || progs.isNotEmpty(),
                                recStarts = recMarks[ch.id].orEmpty(),
                                bellStarts = bellMarks[ch.id].orEmpty(),
                                favorite = settings.isFavorite(ch.id),
                            )
                        }
                    }
                }
            }
        }
    }
    chMenu?.let { ch ->
        ActionDialog(
            ch.name, tr("Nessun programma in questo orario"),
            listOf(DialogAction(tr("Guarda in diretta"), Icons.Rounded.PlayArrow) { open(ch.id) }, favoriteAction(app, ch.id, onDone = { notice = "${ch.name}: ${it.lowercase()}" })),
            onDismiss = { chMenu = null },
        )
    }
    progMenu?.let { (ch, p) ->
        val t = System.currentTimeMillis()
        val actions = buildList {
            if (p.start <= t && p.stop > t) add(DialogAction(tr("Guarda in diretta"), Icons.Rounded.PlayArrow) { open(ch.id) })
            if (p.stop <= t && Catchup.isAvailable(ch, p.start, t)) add(DialogAction(tr("Guarda"), Icons.Rounded.PlayArrow) { preview?.stop(); catchupNav.play(ch.id, p.start, p.stop) })
            addAll(recActions(app, ch, p, t) { notice = it })
            com.iptvapp.tv.ui.reminder.reminderAction(app, ch, p, t) { notice = it }?.let { add(it) }
            add(favoriteAction(app, ch.id, onDone = { notice = "${ch.name}: ${it.lowercase()}" }))
        }
        if (actions.isEmpty()) { progMenu = null; notice = tr("Programma già andato in onda: questo canale non ha il catchup.") }
        else ActionDialog(
            p.title, "${ch.name} · ${dayLabel(p.start, t)} ${hhmm(p.start)} – ${hhmm(p.stop)}",
            actions, onDismiss = { progMenu = null },
        )
    }
}

@Composable
private fun EmptyGuide(message: String?) {
    Text(
        when {
            message != null -> tr("Guida TV non disponibile: {0}. Puoi indicare l'URL di una guida XMLTV in Impostazioni › Guida TV.", message)
            else -> tr("Nessuna guida TV per questa sorgente. Puoi indicare l'URL di una guida XMLTV in Impostazioni › Guida TV.")
        },
        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        modifier = Modifier.padding(horizontal = Spacing.ScreenH, vertical = 6.dp),
    )
}

private val timeFmt by perLang { SimpleDateFormat("HH:mm", Lang.locale) }
private val dayFmt by perLang { SimpleDateFormat("EEE d MMM", Lang.locale) }
private fun hhmm(t: Long) = timeFmt.format(Date(t))

private fun dayLabel(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val diff = Math.floorDiv(t - c.timeInMillis, EpgImporter.DAY)
    return when (diff) {
        0L -> tr("Oggi")
        -1L -> tr("Ieri")
        1L -> tr("Domani")
        else -> dayFmt.format(Date(t)).replaceFirstChar { it.titlecase(Lang.locale) }
    }
}

/** Area in alto: titolo, orario, episodio e trama del programma a fuoco. */
@Composable
private fun ProgrammeInfo(ch: ChannelEntity?, p: ChannelProgramme?, now: Long, notice: String?, preview: PreviewPlayer?) {
    Row(Modifier.fillMaxWidth().height(116.dp).padding(horizontal = Spacing.ScreenH), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(p?.title ?: ch?.name ?: "", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p != null) {
                    val live = p.start <= now && p.stop > now
                    if (live) Text(tr("IN ONDA"), style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.background(AppColors.Live, AppShapes.Small).padding(horizontal = 6.dp, vertical = 1.dp))
                    else if (p.stop <= now && (ch?.catchupDays ?: 0) > 0) Text("↺ CATCHUP", style = MaterialTheme.typography.labelMedium, color = AppColors.OnPrimary, modifier = Modifier.background(AppColors.Primary, AppShapes.Small).padding(horizontal = 6.dp, vertical = 1.dp))
                    Text(
                        listOfNotNull(
                            "${dayLabel(p.start, now)} ${hhmm(p.start)} – ${hhmm(p.stop)}",
                            ch?.name, p.episode, p.subtitle?.takeIf { it != p.title }, p.category,
                        ).joinToString("  ·  "),
                        style = MaterialTheme.typography.titleSmall, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                } else if (ch != null) {
                    Text(tr("Nessuna informazione per questo orario"), style = MaterialTheme.typography.titleSmall, color = AppColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                notice ?: p?.description ?: "",
                style = MaterialTheme.typography.bodyMedium, color = if (notice != null) AppColors.Primary else AppColors.TextTertiary,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(820.dp),
            )
        }
        if (preview != null) {
            Spacer(Modifier.width(24.dp))
            PreviewBox(preview, ch)
        }
    }
}

@Composable
private fun TimeHeader(viewStart: Long, spanMin: Long, now: Long, label: String) {
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = Spacing.ScreenH, bottom = 6.dp)) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, color = AppColors.TextTertiary, maxLines = 1,
            modifier = Modifier.width(ChannelColumn - 10.dp).align(Alignment.CenterVertically).padding(start = 14.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            var t = viewStart
            while (t < viewStart + spanMin * MIN) {
                val x = PerMinute * ((t - viewStart) / MIN).toFloat()
                Text(if (t == viewStart) "${dayLabel(t, now)} ${hhmm(t)}" else hhmm(t), style = MaterialTheme.typography.labelLarge, color = if (t == viewStart) AppColors.Primary else AppColors.TextSecondary, modifier = Modifier.offset(x = x + 6.dp).align(Alignment.CenterStart))
                Box(Modifier.offset(x = x).width(1.dp).height(14.dp).align(Alignment.BottomStart).background(AppColors.tint(0.25f)))
                t += SLOT
            }
        }
    }
}

@Composable
private fun GuideRow(
    ch: ChannelEntity, programmes: List<ChannelProgramme>?, viewStart: Long, span: Long, areaWidth: Dp, now: Long,
    focused: Cell?, loaded: Boolean, recStarts: List<Long> = emptyList(), favorite: Boolean = false, bellStarts: List<Long> = emptyList(),
) {
    Row(Modifier.fillMaxWidth().height(RowHeight).padding(start = Spacing.ScreenH)) {
        // Canale
        Row(
            Modifier.width(ChannelColumn).fillMaxHeight().padding(end = 6.dp)
                .background(if (focused != null) AppColors.SurfaceHighest else AppColors.Surface, AppShapes.Small)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (ch.number > 0) "${ch.number}" else "", style = MaterialTheme.typography.labelMedium, color = if (focused != null) AppColors.TextSecondary else AppColors.TextTertiary, modifier = Modifier.width(30.dp))
            Box(Modifier.size(52.dp, 34.dp), contentAlignment = Alignment.Center) {
                RemoteImage(ch.logo, 52.dp, 34.dp, Modifier.size(52.dp, 34.dp), contentScale = ContentScale.Fit)
            }
            Text(ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (favorite) Text("★", style = MaterialTheme.typography.titleSmall, color = AppColors.Rating)
        }
        // Programmi
        Box(Modifier.width(areaWidth).fillMaxHeight().clipToBounds()) {
            val end = viewStart + span
            val beam = com.iptvapp.tv.ui.theme.LocalPalette.current.beam
            val visible = programmes.orEmpty().filter { it.stop > viewStart && it.start < end }
            if (visible.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(end = 3.dp).background(if (focused != null) AppColors.FocusFill else AppColors.tint(0.04f), AppShapes.Small).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        if (!loaded) "" else tr("Nessuna informazione"), style = MaterialTheme.typography.bodySmall,
                        color = if (focused != null) AppColors.OnFocusFill else AppColors.TextTertiary, maxLines = 1,
                    )
                }
            }
            for (p in visible) {
                val s = maxOf(p.start, viewStart)
                val e = minOf(p.stop, end)
                val x = PerMinute * ((s - viewStart).toFloat() / MIN)
                val w = PerMinute * ((e - s).toFloat() / MIN)
                val isFocused = focused?.programme?.let { it.start == p.start } == true
                val live = p.start <= now && p.stop > now
                val past = p.stop <= now
                val bg = when {
                    isFocused -> AppColors.FocusFill
                    live -> AppColors.OnAirFill
                    past -> AppColors.tint(0.05f)
                    else -> AppColors.SurfaceHigh
                }
                val fg = if (isFocused) AppColors.OnFocusFill else if (past) AppColors.TextTertiary else AppColors.TextPrimary
                val lineColor = AppColors.Live
                val nowX = if (live) PerMinute * ((now - s).toFloat() / MIN) else null
                Column(
                    Modifier.offset(x = x).width(w).fillMaxHeight().padding(end = 3.dp).background(bg, AppShapes.Small)
                        .then(if (isFocused && beam) Modifier.drawWithContent { drawContent(); drawBeamEdge() } else Modifier)
                        .then(if (nowX == null) Modifier else Modifier.drawBehind {
                            // Mai sulla curva degli angoli né oltre il bordo della cella.
                            val px = nowX.toPx()
                            if (px > 4.dp.toPx() && px < size.width - 4.dp.toPx()) drawRect(lineColor, Offset(px - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                        })
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (w > 26.dp) {
                        // In programma o in registrazione: pallino rosso davanti al titolo.
                        val rec = recStarts.any { it >= p.start && it < p.stop }
                        val bell = p.start in bellStarts
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (rec) Text("● ", style = MaterialTheme.typography.titleSmall, color = AppColors.Live, maxLines = 1)
                            if (bell) androidx.tv.material3.Icon(
                                Icons.Rounded.NotificationsActive, null, tint = if (isFocused) AppColors.OnFocusFill else AppColors.Primary,
                                modifier = Modifier.padding(end = 4.dp).size(16.dp),
                            )
                            Text(p.title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (w > 110.dp) Text(
                            (if (past && ch.catchupDays > 0) "↺ " else "") + "${hhmm(p.start)} – ${hhmm(p.stop)}",
                            style = MaterialTheme.typography.labelSmall, color = if (past && !isFocused) fg else fg.copy(alpha = 0.7f), maxLines = 1,
                        )
                    }
                }
            }
            // Cella vuota a fuoco dentro un buco della guida.
            if (focused != null && focused.programme == null && visible.isNotEmpty()) {
                val s = maxOf(focused.start, viewStart)
                val e = minOf(focused.stop, end)
                if (e > s) Box(
                    Modifier.offset(x = PerMinute * ((s - viewStart).toFloat() / MIN)).width(PerMinute * ((e - s).toFloat() / MIN)).fillMaxHeight()
                        .padding(end = 3.dp).background(AppColors.FocusFill, AppShapes.Small),
                )
            }
        }
    }
}

/** Linea verticale dell'ora attuale. */
@Composable
private fun NowLine(viewStart: Long, span: Long, now: Long) {
    if (now < viewStart || now > viewStart + span) return
    val x = Spacing.ScreenH + ChannelColumn + PerMinute * ((now - viewStart).toFloat() / MIN)
    Box(Modifier.offset(x = x - 1.dp).width(2.dp).fillMaxHeight().background(AppColors.Live))
}
