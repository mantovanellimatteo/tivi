package com.iptvapp.tv.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.main.FAVORITES_GROUP
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang
import com.iptvapp.tv.i18n.groupTitle

/** Una riga dell'elenco: gruppo o canale. [favorite] null = la stella non si mostra. */
private data class Entry(
    val key: String,
    val title: String,
    val subtitle: String,
    val hidden: Boolean,
    val hideable: Boolean,
    val favorite: Boolean?,
    val movable: Boolean,
    /** OK sulla riga apre l'elenco dei canali del gruppo (solo gruppi live). */
    val opens: Boolean,
)

private const val FIRST_ROW = "\u0000first"

private val tabs by perLang { listOf(ContentKind.LIVE to tr("Canali live"), ContentKind.MOVIE to tr("Film"), ContentKind.SERIES to tr("Serie TV")) }

/**
 * Impostazioni › Canali e gruppi: nascondere gruppi e canali, preferiti, ordine.
 * Spostare: ↕ sulla riga, poi ▲ ▼ per muoverla e OK (o Indietro) per lasciarla.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChannelsPanel() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val settings = rememberAppSettings()
    val source = settings.activeSource ?: return
    val dao = app.db.content()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val kind = tabs[tab].first
    // Gruppo live aperto (null = elenco dei gruppi).
    var openGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var localOrder by remember { mutableStateOf<List<String>?>(null) }
    val listState = rememberLazyListState()
    val first = remember { FocusRequester() }
    val adultFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    // Riga da mettere a fuoco appena compare (aprendo un gruppo: la prima; chiudendolo: il gruppo di prima).
    var focusKey by remember { mutableStateOf<String?>(null) }
    val tabRequesters = remember { List(tabs.size) { FocusRequester() } }

    val entries by produceState<List<Entry>?>(null, source.id, tab, openGroup, settings) {
        value = loadEntries(dao, source.id, kind, openGroup, settings)
    }
    // Arrivati i dati aggiornati, l'ordine provvisorio dello spostamento non serve più.
    LaunchedEffect(entries) { if (moving == null) localOrder = null }

    val shown = entries?.let { list ->
        val order = localOrder ?: return@let list
        val byKey = list.associateBy { it.key }
        order.mapNotNull { byKey[it] }
    }

    fun commitMove() {
        val order = localOrder ?: return
        moving = null
        val movable = order.filter { k -> entries?.firstOrNull { it.key == k }?.movable == true }
        scope.launch {
            when {
                kind != ContentKind.LIVE -> app.settings.setGroupOrder(kind, movable)
                openGroup == null -> app.settings.setGroupOrder(ContentKind.LIVE, movable)
                openGroup == FAVORITES_GROUP -> app.settings.setFavorites(movable)
                else -> app.settings.setChannelOrder(openGroup!!, movable)
            }
        }
    }

    fun move(key: String, delta: Int) {
        val list = (localOrder ?: entries?.map { it.key }) ?: return
        val i = list.indexOf(key)
        val j = i + delta
        // "Preferiti" resta sempre in cima: non si scambia.
        if (i < 0 || j < 0 || j >= list.size || entries?.firstOrNull { it.key == list[j] }?.movable != true) return
        localOrder = list.toMutableList().apply { add(j, removeAt(i)) }
        scope.launch { listState.animateScrollToItem((j - 3).coerceAtLeast(0)) }
    }

    // Prima di cambiare elenco il fuoco passa sulla scheda (che resta): se sparisse con la riga
    // finirebbe nella colonna delle categorie e cambierebbe pagina.
    fun parkFocus() { runCatching { tabRequesters[tab].requestFocus() } }

    fun openGroup(key: String) {
        parkFocus()
        moving = null; localOrder = null
        focusKey = FIRST_ROW
        openGroup = key
        scope.launch { listState.scrollToItem(0) }
    }

    fun closeGroup() {
        parkFocus()
        moving = null; localOrder = null
        focusKey = openGroup
        openGroup = null
    }

    BackHandler(enabled = openGroup != null && moving == null) { closeGroup() }

    Column(Modifier.focusProperties { enter = { first } }.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Canali e gruppi"), style = MaterialTheme.typography.headlineMedium)
        Text(
            if (com.iptvapp.tv.ui.player.LocalTouchUi.current) tr("Nascondi gruppi e canali, scegli i preferiti e riordina. ↕ sposta una riga: poi ▲ ▼ e ✓ per lasciarla.")
            else tr("Nascondi gruppi e canali, scegli i preferiti e riordina. ↕ sposta una riga: poi ▲ ▼ e OK per lasciarla."),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        SwitchRow(
            tr("Nascondi i canali che iniziano con un trattino"),
            tr("Molte liste li usano come titolo di sezione (es. «----Italia----»)."),
            settings.hideDashChannels, first,
        ) { scope.launch { app.settings.setHideDashChannels(!settings.hideDashChannels) } }
        SwitchRow(
            tr("Nascondi i contenuti per adulti"),
            tr("Gruppi con XXX, Adult, Porn o 18+ nel nome: canali, film e serie."),
            settings.hideAdult, adultFocus, Modifier.focusProperties { down = tabRequesters[tab] },
        ) { scope.launch { app.settings.setHideAdult(!settings.hideAdult) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.focusProperties { down = listFocus }) {
            tabs.forEachIndexed { i, (_, label) ->
                // La scheda cambia solo con OK: passandoci sopra per sbaglio non si cambia elenco.
                PillButton(label, null, selected = tab == i, focusRequester = tabRequesters[i], onClick = {
                    if (tab != i) { tab = i; openGroup = null; moving = null; localOrder = null }
                })
            }
        }
        if (openGroup != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton(tr("Gruppi"), Icons.AutoMirrored.Rounded.ArrowBack, ::closeGroup, focusRequester = backFocus)
                Text(
                    if (openGroup == FAVORITES_GROUP) tr("Preferiti") else openGroup!!,
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val list = shown
        // Gruppo vuoto (es. nessun preferito): il fuoco va su "Gruppi".
        LaunchedEffect(list) { if (list?.isEmpty() == true && focusKey == FIRST_ROW) { delay(120); runCatching { backFocus.requestFocus() }; focusKey = null } }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.focusRequester(listFocus).focusRestorer(),
        ) {
            if (list != null && list.isEmpty()) item {
                Text(
                    when {
                        openGroup == FAVORITES_GROUP -> tr("Nessun preferito: apri un gruppo e premi ☆ sui canali che vuoi qui.")
                        openGroup != null -> tr("Nessun canale in questo gruppo.")
                        else -> tr("Nessun gruppo in questa sorgente.")
                    },
                    color = AppColors.TextTertiary,
                )
            }
            itemsIndexed(list.orEmpty(), key = { _, e -> e.key }) { i, e ->
                val wanted = focusKey == e.key || (focusKey == FIRST_ROW && i == 0)
                EntryRow(
                    e,
                    moving = moving == e.key,
                    focusRequester = if (wanted) remember { FocusRequester() }.also { r ->
                        LaunchedEffect(Unit) {
                            listState.scrollToItem((i - 3).coerceAtLeast(0))
                            delay(120); runCatching { r.requestFocus() }; focusKey = null
                        }
                    } else null,
                    onMain = {
                        when {
                            e.opens -> openGroup(e.key)
                            e.hideable -> scope.launch { toggleHidden(app.settings, kind, openGroup, e) }
                        }
                    },
                    onStar = { scope.launch { app.settings.setFavorite(e.key, e.favorite != true) } },
                    onEye = { scope.launch { toggleHidden(app.settings, kind, openGroup, e) } },
                    onMove = { moving = e.key; localOrder = list?.map { it.key } },
                    onMoveKey = { delta -> move(e.key, delta) },
                    onDrop = ::commitMove,
                )
            }
        }
    }
}

private suspend fun toggleHidden(repo: com.iptvapp.tv.data.settings.SettingsRepository, kind: Int, openGroup: String?, e: Entry) {
    if (kind == ContentKind.LIVE && openGroup != null) repo.setChannelHidden(e.key, !e.hidden)
    else repo.setGroupHidden(kind, e.key, !e.hidden)
}

private suspend fun loadEntries(
    dao: com.iptvapp.tv.data.db.ContentDao, sourceId: String, kind: Int, openGroup: String?, s: AppSettings,
): List<Entry> = when {
    kind != ContentKind.LIVE || openGroup == null -> {
        val groups = s.sortGroups(kind, dao.groups(sourceId, kind)) { it.name }.map { g ->
            val hidden = s.isGroupHidden(kind, g.name)
            val adult = s.isAdultGroup(g.name)
            Entry(
                g.name, groupTitle(g.name), if (adult) tr("Escluso: contenuti per adulti") else "${g.count} ${if (kind == ContentKind.LIVE) tr("canali") else tr("titoli")}",
                hidden = hidden, hideable = !adult, favorite = null, movable = true, opens = kind == ContentKind.LIVE,
            )
        }
        if (kind == ContentKind.LIVE) listOf(
            Entry(FAVORITES_GROUP, tr("★ Preferiti"), tr("{0} canali · sempre per primo", s.favorites.size), false, hideable = false, favorite = null, movable = false, opens = true),
        ) + groups else groups
    }
    openGroup == FAVORITES_GROUP -> s.sortFavorites(dao.channelsByIds(s.favorites.take(900))) { it.id }.map { ch ->
        Entry(ch.id, ch.name, groupTitle(ch.groupName), hidden = !s.isChannelVisible(ch.id, ch.name), hideable = false, favorite = true, movable = true, opens = false)
    }
    else -> s.sortChannels(dao.channelsInGroup(sourceId, openGroup), { it.id }, { it.groupName }).map { ch ->
        val sub = when {
            s.isDashChannel(ch.name) -> tr("Escluso: inizia con un trattino")
            ch.number > 0 -> tr("Canale {0}", ch.number)
            else -> ""
        }
        Entry(ch.id, ch.name, sub, hidden = s.isChannelHidden(ch.id) || s.isDashChannel(ch.name), hideable = true, favorite = s.isFavorite(ch.id), movable = true, opens = false)
    }
}

@Composable
private fun EntryRow(
    e: Entry,
    moving: Boolean,
    focusRequester: FocusRequester?,
    onMain: () -> Unit,
    onStar: () -> Unit,
    onEye: () -> Unit,
    onMove: () -> Unit,
    onMoveKey: (Int) -> Unit,
    onDrop: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FocusSurface(
            onClick = onMain, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp,
            focusRequester = focusRequester,
            modifier = Modifier.weight(1f).height(58.dp),
        ) { focused ->
            val fg = when {
                focused -> AppColors.OnFocusFill
                e.hidden -> AppColors.TextTertiary
                else -> AppColors.TextPrimary
            }
            val bg = when {
                focused -> AppColors.FocusFill
                moving -> AppColors.Primary.copy(alpha = 0.25f)
                else -> AppColors.tint(0.05f)
            }
            Row(
                Modifier.fillMaxWidth().height(58.dp).background(bg, AppShapes.Card).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(e.title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (e.subtitle.isNotEmpty()) Text(e.subtitle, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f), maxLines = 1)
                }
                if (e.hidden) Text(tr("Nascosto"), style = MaterialTheme.typography.labelLarge, color = fg)
                if (e.opens) Icon(Icons.Rounded.ChevronRight, null, tint = fg, modifier = Modifier.size(22.dp))
            }
        }
        if (e.favorite != null) RowIcon(if (e.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, tr("Preferito"), active = e.favorite, onClick = onStar)
        if (e.hideable) RowIcon(if (e.hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, tr("Visibile"), active = !e.hidden, onClick = onEye)
        if (e.movable) {
            // Durante lo spostamento le frecce muovono la riga e OK/Indietro la lasciano.
            val keys = Modifier.onPreviewKeyEvent { ev ->
                if (!moving) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp -> { if (ev.type == KeyEventType.KeyDown) onMoveKey(-1); true }
                    Key.DirectionDown -> { if (ev.type == KeyEventType.KeyDown) onMoveKey(1); true }
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back, Key.Escape -> { if (ev.type == KeyEventType.KeyUp) onDrop(); true }
                    else -> false
                }
            }
            if (moving && com.iptvapp.tv.ui.player.LocalTouchUi.current) {
                // Col tocco: frecce per spostare la riga e spunta per lasciarla.
                RowIcon(Icons.Rounded.KeyboardArrowUp, tr("Su"), active = true, onClick = { onMoveKey(-1) })
                RowIcon(Icons.Rounded.KeyboardArrowDown, tr("Giù"), active = true, onClick = { onMoveKey(1) })
                RowIcon(Icons.Rounded.Check, tr("Fatto"), active = true, highlight = true, onClick = onDrop)
            } else RowIcon(Icons.Rounded.SwapVert, tr("Sposta"), active = moving, highlight = moving, onClick = onMove, modifier = keys)
        }
    }
}

@Composable
private fun RowIcon(icon: ImageVector, description: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, highlight: Boolean = false) {
    FocusSurface(onClick = onClick, modifier = modifier.size(52.dp), shape = AppShapes.Card, focusedScale = 1.06f, ringWidth = 0.dp) { focused ->
        Box(
            Modifier.size(52.dp).background(
                when {
                    focused && highlight -> AppColors.Primary
                    focused -> AppColors.FocusFill
                    else -> AppColors.tint(0.05f)
                },
                AppShapes.Card,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, description, modifier = Modifier.size(24.dp),
                tint = when {
                    focused && highlight -> AppColors.OnPrimary
                    focused -> AppColors.OnFocusFill
                    active -> AppColors.Primary
                    else -> AppColors.TextTertiary
                },
            )
        }
    }
}

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, requester: FocusRequester?, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    FocusSurface(onClick = onToggle, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, focusRequester = requester, modifier = modifier.fillMaxWidth().heightIn(min = 64.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).background(if (focused) AppColors.FocusFill else AppColors.tint(0.05f), AppShapes.Card).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            // Interruttore disegnato: pillola con pallino.
            Box(
                Modifier.size(48.dp, 28.dp).background(if (checked) AppColors.Primary else AppColors.tint(0.18f), AppShapes.Pill).padding(4.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(Modifier.size(20.dp).background(if (checked) AppColors.OnPrimary else AppColors.TextSecondary, AppShapes.Pill))
            }
        }
    }
}
