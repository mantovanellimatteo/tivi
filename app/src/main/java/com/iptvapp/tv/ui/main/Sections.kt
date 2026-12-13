package com.iptvapp.tv.ui.main

import com.iptvapp.tv.data.meta.TitleCleaner
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentDao
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.GroupEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.ui.components.CardSize
import com.iptvapp.tv.ui.components.ChannelCard
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.FeaturedHero
import com.iptvapp.tv.ui.components.HeroInfo
import com.iptvapp.tv.ui.components.PosterCard
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.components.rememberVerticalPivot
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteSweep
import com.iptvapp.tv.data.user.HistoryEntity
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.data.user.ProgressEntity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.guide.GuideContent

/** Identifica i dati da mostrare: cambia quando cambia sorgente o finisce un aggiornamento. */
data class ContentContext(val sourceId: String, val version: Long)

sealed interface RowSpec {
    val key: String
    val title: String

    class Channels(override val key: String, override val title: String, val catchup: Boolean = false, val load: suspend () -> List<ChannelEntity>) : RowSpec
    class Vod(override val key: String, override val title: String, val group: String? = null, val kind: Int = 0, val load: suspend () -> List<VodEntity>) : RowSpec
}

private const val ROW_LIMIT = 40

@Composable
private fun groups(dao: ContentDao, ctx: ContentContext, kind: Int, settings: AppSettings): List<GroupEntity>? {
    val flow = remember(ctx.sourceId, kind) { dao.observeGroups(ctx.sourceId, kind) }
    val all = flow.collectAsState(initial = null).value ?: return null
    return remember(all, settings.hiddenGroups, settings.hideAdult, settings.groupOrder) {
        settings.sortGroups(kind, all.filterNot { settings.isGroupHidden(kind, it.name) }) { it.name }
    }
}

/** Canali preferiti visibili, nell'ordine scelto. */
suspend fun ContentDao.favoriteChannels(s: AppSettings): List<ChannelEntity> =
    if (s.favorites.isEmpty()) emptyList()
    else s.sortFavorites(channelsByIds(s.favorites.take(900))) { it.id }.filter { s.isChannelVisible(it.id, it.name) }

/** Voce di menu "Aggiungi/Togli dai preferiti" per un canale (Live TV, guida, player). */
fun favoriteAction(
    app: com.iptvapp.tv.IptvApp, channelId: String,
    /** Come eseguire la modifica (es. riportando il fuoco nella pagina se la card sparisce). */
    run: (suspend () -> Unit) -> Unit = { block -> app.appScope.launch { block() } },
    onDone: (String) -> Unit = {},
): DialogAction {
    val fav = app.settingsState.value.isFavorite(channelId)
    return DialogAction(if (fav) "Togli dai preferiti" else "Aggiungi ai preferiti", if (fav) Icons.Rounded.StarBorder else Icons.Rounded.Star) {
        run {
            app.settings.setFavorite(channelId, !fav)
            onDone(if (fav) "Tolto dai preferiti" else "Aggiunto ai preferiti")
        }
    }
}

/** Nome riservato del gruppo "Preferiti" (non può coincidere con un gruppo della playlist). */
const val FAVORITES_GROUP = "\u0000fav"

/** Indici delle sezioni (vedi [Sections]). */
object SectionIndex {
    const val HOME = 0
    const val LIVE = 1
    const val GUIDE = 2
    const val MOVIES = 3
    const val SERIES = 4
    const val CATCHUP = 5
    const val RECORDINGS = 6
}

@Composable
private fun rowsFor(index: Int, ctx: ContentContext, dao: ContentDao, settings: AppSettings): List<RowSpec>? {
    val id = ctx.sourceId
    val visible: (List<ChannelEntity>) -> List<ChannelEntity> = { list ->
        list.filter { settings.isChannelVisible(it.id, it.name) && !settings.isGroupHidden(ContentKind.LIVE, it.groupName) }
    }
    return when (index) {
        SectionIndex.HOME -> remember(ctx, settings.hiddenGroups, settings.hideAdult, settings.hiddenChannels, settings.hideDashChannels) {
            listOf(
                RowSpec.Channels("ch", "Canali") { visible(dao.firstChannels(id, ROW_LIMIT * 2)).take(ROW_LIMIT) },
                RowSpec.Vod("rm", "Film aggiunti di recente") { dao.visibleRecentVod(id, ContentKind.MOVIE, ROW_LIMIT, settings) },
                RowSpec.Vod("rs", "Serie aggiunte di recente") { dao.visibleRecentVod(id, ContentKind.SERIES, ROW_LIMIT, settings) },
            )
        }
        SectionIndex.LIVE -> groups(dao, ctx, ContentKind.LIVE, settings)?.let { list ->
            remember(list, settings.hiddenChannels, settings.hideDashChannels, settings.favorites, settings.channelOrder) {
                val fav = if (settings.favorites.isEmpty()) emptyList()
                else listOf<RowSpec>(RowSpec.Channels("fav", "Preferiti") { dao.favoriteChannels(settings) })
                fav + list.map { g ->
                    RowSpec.Channels("g:${g.name}", g.name) { settings.sortChannels(visible(dao.channelsInGroup(id, g.name)), { it.id }, { it.groupName }) }
                }
            }
        }
        SectionIndex.MOVIES, SectionIndex.SERIES -> {
            val kind = if (index == SectionIndex.MOVIES) ContentKind.MOVIE else ContentKind.SERIES
            groups(dao, ctx, kind, settings)?.let { list ->
                remember(list) {
                    if (list.isEmpty()) emptyList() else listOf<RowSpec>(RowSpec.Vod("recent", "Aggiunti di recente") {
                        dao.visibleRecentVod(id, kind, ROW_LIMIT, settings)
                    }) + list.map { g -> RowSpec.Vod("g:${g.name}", g.name, group = g.name, kind = kind) { dao.vodInGroup(id, kind, g.name, ROW_LIMIT) } }
                }
            }
        }
        else -> {
            val st by produceState<List<RowSpec>?>(null, ctx, settings) {
                value = settings.sortChannels(visible(dao.catchupChannels(id)), { it.id }, { it.groupName }).groupBy { it.groupName }.map { (g, list) ->
                    RowSpec.Channels("c:$g", g, catchup = true) { list }
                }
            }
            st
        }
    }
}

@Composable
private fun heroFor(index: Int, ctx: ContentContext, dao: ContentDao, settings: AppSettings): HeroState {
    val kind = when (index) {
        SectionIndex.HOME, SectionIndex.MOVIES -> ContentKind.MOVIE
        SectionIndex.SERIES -> ContentKind.SERIES
        else -> return HeroState(true, null)
    }
    // Il titolo in evidenza si sceglie a caso una volta sola: tornando da un dettaglio resta lo stesso.
    var heroId by rememberSaveable(ctx.sourceId, kind) { mutableStateOf<String?>(null) }
    // Mai da un gruppo nascosto (es. contenuti per adulti), neppure il titolo già scelto.
    val hidden = settings.hiddenGroups to settings.hideAdult
    val hero by produceState(HeroState(false, null), ctx, kind, hidden) {
        fun ok(v: VodEntity) = !v.poster.isNullOrBlank() && !settings.isGroupHidden(v.kind, v.groupName)
        val pick = heroId?.let { dao.vod(it) }?.takeIf(::ok)
            ?: dao.visibleRecentVod(ctx.sourceId, kind, 30, settings) { !it.poster.isNullOrBlank() }.randomOrNull()
            ?: dao.visibleRecentVod(ctx.sourceId, if (kind == ContentKind.MOVIE) ContentKind.SERIES else ContentKind.MOVIE, 30, settings) {
                !it.poster.isNullOrBlank()
            }.randomOrNull()
        heroId = pick?.id
        value = HeroState(true, pick?.let {
            HeroInfo(
                id = it.id, title = TitleCleaner.display(it.name), rating = it.rating, plot = it.plot, image = it.poster,
                meta = listOfNotNull(it.year?.toString(), it.groupName, if (it.kind == ContentKind.SERIES) "Serie TV" else "Film"),
            )
        })
    }
    return hero
}

/**
 * I più recenti fuori dai gruppi nascosti, filtrati già nella query: in certe liste gli ultimi
 * arrivati sono decine di migliaia di titoli di gruppi nascosti (es. per adulti).
 */
internal suspend fun ContentDao.visibleRecentVod(
    sourceId: String, kind: Int, limit: Int, s: AppSettings, extra: (VodEntity) -> Boolean = { true },
): List<VodEntity> {
    val (hidden, visible) = groups(sourceId, kind).map { it.name }.partition { s.isGroupHidden(kind, it) }
    // Si passa l'elenco più corto (SQLite limita il numero di parametri).
    val rows = when {
        hidden.isEmpty() -> recentVod(sourceId, kind, limit * 3)
        hidden.size <= visible.size && hidden.size <= MAX_SQL_ARGS -> recentVodNotIn(sourceId, kind, hidden, limit * 3)
        visible.isEmpty() -> emptyList()
        visible.size <= MAX_SQL_ARGS -> recentVodIn(sourceId, kind, visible, limit * 3)
        else -> recentVod(sourceId, kind, limit * 20)
    }
    return rows.filter { !s.isGroupHidden(kind, it.groupName) && extra(it) }.take(limit)
}

private const val MAX_SQL_ARGS = 900

private class HeroState(val loaded: Boolean, val hero: HeroInfo?)

private val emptyText = listOf(
    "Nessun contenuto da mostrare.",
    "Nessun canale in questa playlist.",
    "",
    "Nessun film in questa playlist.",
    "Nessuna serie in questa playlist.",
    "Nessun canale con catchup in questa playlist.",
)

/** Bersaglio del menu "tieni premuto OK". */
private sealed interface MenuTarget {
    class Channel(val ch: ChannelEntity) : MenuTarget
    /** [focusNeighbour]: mette a fuoco la card accanto nella riga (false se non ce n'è). */
    class Progress(val p: ProgressEntity, val focusNeighbour: suspend () -> Boolean = { false }) : MenuTarget
    class Recent(val h: HistoryEntity) : MenuTarget
    /** Film o serie: "Da guardare" e nascondi categoria. [focusNeighbour] come per [Progress]. */
    class Vod(val v: VodEntity, val focusNeighbour: (suspend () -> Boolean)? = null) : MenuTarget
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SectionContent(
    index: Int,
    ctx: ContentContext,
    listState: LazyListState,
    onOpenItem: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlay: (String) -> Unit,
    onImmersive: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (index == SectionIndex.GUIDE) {
        GuideContent(ctx, onOpenChannel, onImmersive, modifier)
        return
    }
    LaunchedEffect(Unit) { onImmersive(false) }
    if (index == SectionIndex.RECORDINGS) {
        com.iptvapp.tv.ui.rec.RecordingsContent(onPlay, modifier)
        return
    }
    val app = LocalContext.current.app
    val dao = app.db.content()
    val settings = rememberAppSettings()
    val watchEntries = com.iptvapp.tv.data.watch.rememberWatchEntries()
    val rows = rowsFor(index, ctx, dao, settings)
    val heroState = heroFor(index, ctx, dao, settings)
    val hero = heroState.hero
    val scope = rememberCoroutineScope()
    val prefix = "sec$index"
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    val catchupNav = com.iptvapp.tv.ui.catchup.LocalCatchupNav.current
    val contentFocus = remember { FocusRequester() }
    // Dopo aver nascosto qualcosa la card a fuoco sparisce: il fuoco torna nella pagina, non sulla barra in alto.
    fun hide(action: suspend () -> Unit) {
        scope.launch {
            action()
            delay(250)
            runCatching { contentFocus.requestFocus() }
        }
    }

    /**
     * Toglie una card da "Continua a guardare" o "Da guardare" ([rowKey]). Prima il fuoco va sulla card
     * accanto, o sulla riga sotto se era l'ultima ([focusNeighbour]); poi la rimozione. Se la riga sparisce,
     * la pagina si sposterebbe e la card a fuoco finirebbe mezza fuori schermo: si rimette la riga sotto
     * dov'era.
     */
    suspend fun removeFromRow(rowKey: String, focusNeighbour: suspend () -> Boolean, remove: suspend () -> Unit) {
        val moved = focusNeighbour()
        delay(400) // fine dello scorrimento verso la card a fuoco
        val info = listState.layoutInfo.visibleItemsInfo
        val row = info.firstOrNull { it.key == rowKey }?.index
        val anchor = row?.let { r -> info.firstOrNull { it.index > r && it.size > 0 } }
        remove()
        if (!moved) { delay(250); runCatching { contentFocus.requestFocus() }; return }
        if (anchor != null) {
            kotlinx.coroutines.android.awaitFrame(); kotlinx.coroutines.android.awaitFrame()
            if (listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == anchor.index }?.offset != anchor.offset)
                listState.scrollToItem(anchor.index, -anchor.offset)
        }
    }

    // La lista si disegna solo quando righe e banner sono pronti: altrimenti la posizione salvata
    // (tornando da un dettaglio) verrebbe scartata perché all'inizio la lista è quasi vuota.
    if (rows != null && heroState.loaded) CompositionLocalProvider(LocalBringIntoViewSpec provides rememberVerticalPivot()) {
        LazyColumn(
            state = listState,
            modifier = modifier.focusRequester(contentFocus).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.RowGap),
        ) {
            if (hero != null) {
                item(key = "hero") {
                    FeaturedHero(
                        hero, onPlay = { onPlay(hero.id) }, onInfo = { onOpenItem(hero.id) },
                        focusKeyPrefix = "$prefix/hero",
                        // Sul banner la pagina torna sempre in cima: il banner resta intero.
                        onFocus = {
                            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                                scope.launch { listState.animateScrollToItem(0) }
                            }
                        },
                    )
                }
            } else {
                item(key = "top") { Spacer(Modifier.height(Spacing.TopBarHeight + 8.dp)) }
            }
            val dao2 = app.userDb.user()
            // Azzeramento immediato, senza conferma; la riga sparisce e il fuoco torna nella pagina.
            fun clear(kinds: List<Int>?) = hide { if (kinds != null) dao2.clearProgress(kinds) else dao2.clearHistory() }
            when (index) {
                SectionIndex.HOME -> item(key = "continue") {
                    ContinueRow(prefix, ALL_VOD, onPlay, onClear = { clear(ALL_VOD) }) { p, next -> menu = MenuTarget.Progress(p, next) }
                }
                SectionIndex.MOVIES -> item(key = "continue") {
                    ContinueRow(prefix, listOf(PlayKind.MOVIE), onPlay, onClear = { clear(listOf(PlayKind.MOVIE)) }) { p, next -> menu = MenuTarget.Progress(p, next) }
                }
                SectionIndex.SERIES -> item(key = "continue") {
                    ContinueRow(prefix, listOf(PlayKind.EPISODE), onPlay, onClear = { clear(listOf(PlayKind.EPISODE)) }) { p, next -> menu = MenuTarget.Progress(p, next) }
                }
            }
            // "Da guardare", subito sotto "Continua a guardare".
            watchKinds(index)?.let { kinds ->
                item(key = "watchlist") { WatchlistRow(prefix, kinds, onOpenItem) { v, next -> menu = MenuTarget.Vod(v, next) } }
            }
            when (index) {
                SectionIndex.LIVE -> item(key = "recent") {
                    RecentChannelsRow(prefix, onOpenChannel, onClear = { clear(null) }) { menu = MenuTarget.Recent(it) }
                }
            }
            if (rows != null && rows.isEmpty()) {
                item(key = "empty") {
                    Text(emptyText[index], style = MaterialTheme.typography.titleLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH, top = 24.dp))
                }
            }
            items(rows.orEmpty(), key = { it.key }) { spec ->
                when (spec) {
                    is RowSpec.Channels -> ChannelRow(spec, ctx, prefix, if (spec.catchup) catchupNav::channel else onOpenChannel, onMenu = { menu = MenuTarget.Channel(it) })
                    is RowSpec.Vod -> VodRow(spec, ctx, prefix, onOpenItem, onMenu = { v -> menu = MenuTarget.Vod(v) })
                }
            }
        }
    }

    when (val m = menu) {
        is MenuTarget.Channel -> ActionDialog(
            m.ch.name, m.ch.groupName,
            listOf(
                // Togliendo, la card della riga Preferiti sparisce: il fuoco torna nella pagina.
                if (settings.isFavorite(m.ch.id)) favoriteAction(app, m.ch.id, run = { hide(it) }) else favoriteAction(app, m.ch.id),
                DialogAction("Nascondi canale", Icons.Rounded.VisibilityOff) { hide { app.settings.setChannelHidden(m.ch.id, true) } },
                DialogAction("Nascondi gruppo «${m.ch.groupName}»", Icons.Rounded.VisibilityOff) { hide { app.settings.setGroupHidden(ContentKind.LIVE, m.ch.groupName, true) } },
                DialogAction("Annulla", null) {},
            ),
            onDismiss = { menu = null },
        )
        is MenuTarget.Progress -> ActionDialog(
            m.p.title, m.p.subtitle,
            listOf(
                // Il fuoco resta nella riga, sulla card accanto: tornando sul banner un OK in più farebbe partire un altro titolo.
                DialogAction("Rimuovi da Continua a guardare", Icons.Rounded.Close) {
                    scope.launch { removeFromRow("continue", m.focusNeighbour) { app.userDb.user().clearProgressItem(m.p.itemId) } }
                },
                DialogAction("Annulla", null) {},
            ),
            onDismiss = { menu = null },
        )
        is MenuTarget.Vod -> {
            val listedIds = com.iptvapp.tv.data.watch.Watchlist.idsFor(m.v, watchEntries, settings.watchlist)
            val listed = listedIds.isNotEmpty()
            ActionDialog(
                TitleCleaner.display(m.v.name), m.v.groupName,
                listOfNotNull(
                    if (listed) DialogAction("Togli da Da guardare", Icons.Rounded.Close) {
                        scope.launch {
                            val remove = suspend { app.settings.removeFromWatchlist(listedIds) }
                            // Da una riga di categoria la card resta dov'è: il fuoco non si sposta.
                            m.focusNeighbour?.let { removeFromRow("watchlist", it, remove) } ?: remove()
                        }
                    } else DialogAction("Aggiungi a Da guardare", Icons.Rounded.BookmarkBorder) {
                        scope.launch { app.settings.addToWatchlist(m.v.id) }
                    },
                    DialogAction("Nascondi categoria «${m.v.groupName}»", Icons.Rounded.VisibilityOff) { hide { app.settings.setGroupHidden(m.v.kind, m.v.groupName, true) } },
                    DialogAction("Annulla", null) {},
                ),
                onDismiss = { menu = null },
            )
        }
        is MenuTarget.Recent -> ActionDialog(
            m.h.name, "Canali recenti",
            listOf(
                DialogAction("Rimuovi dai canali recenti", Icons.Rounded.Close) { hide { app.userDb.user().removeHistory(m.h.channelId) } },
                DialogAction("Annulla", null) {},
            ),
            onDismiss = { menu = null },
        )
        null -> Unit
    }
}

@Composable
private fun ChannelRow(spec: RowSpec.Channels, ctx: ContentContext, prefix: String, onOpen: (String) -> Unit, onMenu: (ChannelEntity) -> Unit) {
    val app = LocalContext.current.app
    val items by produceState<List<ChannelEntity>?>(null, ctx, spec) { value = spec.load() }
    val list = items
    // Programma in onda adesso, per tutti i canali della riga in una sola lettura.
    val now by produceState<Map<String, ChannelProgramme>>(emptyMap(), list) {
        if (list.isNullOrEmpty()) return@produceState
        val t = System.currentTimeMillis()
        value = app.epgDb.epg().current(list.map { it.id }, t).associateBy { it.channelId }
    }
    if (list != null && list.isEmpty()) return
    val t = remember(now) { System.currentTimeMillis() }
    ContentRow(spec.title) {
        if (list == null) skeleton(CardSize.ChannelW, CardSize.ChannelH)
        else items(list, key = { it.id }) { ch ->
            val p = now[ch.id]
            ChannelCard(
                name = ch.name, number = ch.number, logo = ch.logo,
                subtitle = p?.title ?: if (spec.catchup) "Catchup ${ch.catchupDays} giorni" else null,
                progress = p?.progress(t),
                badge = if (!spec.catchup && ch.catchupDays > 0) "↺" else null,
                focusKey = "$prefix/${spec.key}/${ch.id}", onClick = { onOpen(ch.id) },
                onLongClick = { onMenu(ch) },
            )
        }
    }
}

@Composable
private fun VodRow(spec: RowSpec.Vod, ctx: ContentContext, prefix: String, onOpen: (String) -> Unit, onMenu: (VodEntity) -> Unit) {
    val items by produceState<List<VodEntity>?>(null, ctx, spec) { value = spec.load() }
    val list = items
    if (list != null && list.isEmpty()) return
    ContentRow(spec.title) {
        if (list == null) skeleton(CardSize.PosterW, CardSize.PosterH)
        else items(list, key = { it.id }) { v ->
            PosterCard(TitleCleaner.display(v.name), v.poster, "$prefix/${spec.key}/${v.id}", onClick = { onOpen(v.id) }, onLongClick = { onMenu(v) })
        }
    }
}

private fun watchKinds(index: Int): Set<Int>? = when (index) {
    SectionIndex.HOME -> setOf(ContentKind.MOVIE, ContentKind.SERIES)
    SectionIndex.MOVIES -> setOf(ContentKind.MOVIE)
    SectionIndex.SERIES -> setOf(ContentKind.SERIES)
    else -> null
}

/** "Da guardare": film e serie messi da parte, l'ultimo aggiunto per primo. Sincronizzata tra le TV. */
@Composable
private fun WatchlistRow(prefix: String, kinds: Set<Int>, onOpen: (String) -> Unit, onMenu: (VodEntity, suspend () -> Boolean) -> Unit) {
    val app = LocalContext.current.app
    val ids = rememberAppSettings().watchlist
    val items by produceState<List<VodEntity>>(emptyList(), ids, kinds) {
        val order = ids.withIndex().associate { (i, id) -> id to i }
        // Contenuti di un'altra sorgente (o spariti dalla playlist) non ci sono: semplicemente non si vedono.
        val found = if (ids.isEmpty()) emptyList() else app.db.content().vodByIds(ids).filter { it.kind in kinds }.sortedByDescending { order[it.id] ?: -1 }
        // Lo stesso titolo aggiunto da due categorie diverse: una copertina sola.
        value = found.fold(emptyList()) { acc, v -> if (acc.any { com.iptvapp.tv.data.watch.Watchlist.same(it, v) }) acc else acc + v }
    }
    val list = items
    val requesters = remember { HashMap<String, FocusRequester>() }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if (list.isEmpty()) return
    ContentRow("Da guardare") {
        items(list, key = { it.id }) { v ->
            PosterCard(
                TitleCleaner.display(v.name), v.poster, "$prefix/watchlist/${v.id}", onClick = { onOpen(v.id) },
                focusRequester = requesters.getOrPut(v.id) { FocusRequester() },
                onLongClick = {
                    val i = list.indexOf(v)
                    val neighbour = (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.id
                    onMenu(v) {
                        androidx.compose.runtime.snapshotFlow { window.isWindowFocused }.first { it }
                        kotlinx.coroutines.android.awaitFrame()
                        // Era l'ultima: la riga sparisce, il fuoco scende alla riga sotto (non sul banner).
                        val target = neighbour?.let { requesters[it] } ?: return@onMenu focusManager.moveFocus(FocusDirection.Down)
                        runCatching { target.requestFocus() }.getOrDefault(false)
                    }
                },
            )
        }
    }
}

/** "Continua a guardare": film ed episodi iniziati, il più recente per primo; di una serie solo l'ultimo episodio. */
@Composable
private fun ContinueRow(prefix: String, kinds: List<Int>, onPlay: (String) -> Unit, onClear: () -> Unit, onMenu: (ProgressEntity, suspend () -> Boolean) -> Unit) {
    val app = LocalContext.current.app
    val flow = remember(kinds) { app.userDb.user().continueWatching(kinds, 60) }
    val all = flow.collectAsState(initial = emptyList()).value
    val list = remember(all) { all.distinctBy { it.parentId ?: it.itemId }.take(20) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if (list.isEmpty()) return
    ContentRow("Continua a guardare", action = { ClearButton(onClear) }) {
        items(list, key = { it.itemId }) { p ->
            WideCard(
                title = p.title, subtitle = p.subtitle ?: "Restano ${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)} min",
                image = p.image, progress = p.fraction, focusKey = "$prefix/continue/${p.itemId}", onClick = { onPlay(p.itemId) },
                focusRequester = requesters.getOrPut(p.itemId) { FocusRequester() },
                onLongClick = {
                    // La card accanto (la successiva, o la precedente se era l'ultima) per dopo la rimozione.
                    val i = list.indexOf(p)
                    val neighbour = (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.itemId
                    onMenu(p) {
                        // Il menu è una finestra a parte: si aspetta che la pagina riabbia il fuoco, poi lo si sposta.
                        androidx.compose.runtime.snapshotFlow { window.isWindowFocused }.first { it }
                        kotlinx.coroutines.android.awaitFrame()
                        // Era l'ultima: la riga sparisce, il fuoco scende alla riga sotto (non sul banner).
                        val target = neighbour?.let { requesters[it] } ?: return@onMenu focusManager.moveFocus(FocusDirection.Down)
                        runCatching { target.requestFocus() }.getOrDefault(false)
                    }
                },
            )
        }
    }
}

/** Live TV: gli ultimi canali guardati. */
@Composable
private fun RecentChannelsRow(prefix: String, onOpen: (String) -> Unit, onClear: () -> Unit, onMenu: (HistoryEntity) -> Unit) {
    val app = LocalContext.current.app
    val flow = remember { app.userDb.user().observeHistory(20) }
    val list = flow.collectAsState(initial = emptyList()).value
    if (list.isEmpty()) return
    ContentRow("Canali recenti", action = { ClearButton(onClear) }) {
        items(list, key = { it.channelId }) { h ->
            ChannelCard(
                name = h.name, number = h.number, logo = h.logo, subtitle = null,
                focusKey = "$prefix/recent/${h.channelId}", onClick = { onOpen(h.channelId) }, onLongClick = { onMenu(h) }, scale = 0.7f,
            )
        }
    }
}

private val ALL_VOD = listOf(PlayKind.MOVIE, PlayKind.EPISODE)

/** Pulsantino cestino accanto al titolo della riga: azzera la cronologia di quella sezione. */
@Composable
private fun ClearButton(onClick: () -> Unit) {
    com.iptvapp.tv.ui.components.IconPill(Icons.Rounded.DeleteSweep, "Azzera cronologia", onClick)
}

/** Sagome grigie mentre la riga si carica: l'altezza resta stabile, niente salti. */
private fun LazyListScope.skeleton(w: Dp, h: Dp) {
    items(6) {
        Column {
            Box(Modifier.size(w, h).background(AppColors.Surface, AppShapes.Card))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(w * 0.6f, 12.dp).background(AppColors.Surface, AppShapes.Pill))
        }
    }
}
