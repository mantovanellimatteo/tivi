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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import com.iptvapp.tv.data.user.ContinueRemoval
import com.iptvapp.tv.data.watch.ContinueCard
import com.iptvapp.tv.data.watch.continueCards
import com.iptvapp.tv.data.watch.loadMissingEpisodes
import com.iptvapp.tv.data.watch.localProgress
import com.iptvapp.tv.ui.components.CardAction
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
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang
import com.iptvapp.tv.i18n.groupTitle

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
    return remember(all, settings.hiddenGroups, settings.hideAdult, settings.groupOrder, settings.favoriteGroups) {
        settings.sortGroups(kind, all.filterNot { settings.isGroupHidden(kind, it.name) }) { it.name }
    }
}

/** Canali preferiti visibili, nell'ordine scelto. */
suspend fun ContentDao.favoriteChannels(s: AppSettings): List<ChannelEntity> =
    if (s.favorites.isEmpty()) emptyList()
    else s.sortFavorites(channelsByAnyIds(s.favorites)) { it.id }.filter { s.isChannelVisible(it.id, it.name) }

/** Voce di menu "Aggiungi/Togli dai preferiti" per un canale (Live TV, guida, player). */
fun favoriteAction(
    app: com.iptvapp.tv.IptvApp, channelId: String,
    /** Come eseguire la modifica (es. riportando il fuoco nella pagina se la card sparisce). */
    run: (suspend () -> Unit) -> Unit = { block -> app.appScope.launch { block() } },
    onDone: (String) -> Unit = {},
): DialogAction {
    val fav = app.settingsState.value.isFavorite(channelId)
    return DialogAction(if (fav) tr("Togli dai preferiti") else tr("Aggiungi ai preferiti"), if (fav) Icons.Rounded.StarBorder else Icons.Rounded.Star) {
        run {
            app.settings.setFavorite(channelId, !fav)
            onDone(if (fav) tr("Tolto dai preferiti") else tr("Aggiunto ai preferiti"))
        }
    }
}

/** Voce di menu per tenere in testa alla sezione il gruppo di canali o la categoria di film e serie (o toglierla). */
private fun groupFavoriteAction(app: com.iptvapp.tv.IptvApp, kind: Int, name: String, run: (suspend () -> Unit) -> Unit): DialogAction {
    val fav = app.settingsState.value.isGroupFavorite(kind, name)
    val label = groupTitle(name)
    return DialogAction(
        when { kind == ContentKind.LIVE && fav -> tr("Togli il gruppo «{0}» dai preferiti", label); kind == ContentKind.LIVE -> tr("Gruppo «{0}» fra i preferiti", label)
            fav -> tr("Togli la categoria «{0}» dai preferiti", label); else -> tr("Categoria «{0}» fra i preferiti", label) },
        if (fav) Icons.Rounded.StarBorder else Icons.Rounded.Star,
    ) { run { app.settings.setGroupFavorite(kind, name, !fav) } }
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
        SectionIndex.HOME -> {
            // "Per te" è personale: si ricalcola quando cambiano i punti di visione o i canali guardati.
            val user = LocalContext.current.app.userDb.user()
            val progressStamp by remember { user.lastProgressUpdate() }.collectAsState(initial = null)
            val history by remember { user.observeHistory(20) }.collectAsState(initial = null)
            produceState<List<RowSpec>?>(null, ctx, progressStamp, history, settings.hiddenGroups, settings.hideAdult, settings.hiddenChannels, settings.hideDashChannels) {
                val h = history ?: return@produceState
                value = homeRows(dao, user, id, settings, h, visible)
            }.value
        }
        SectionIndex.LIVE -> groups(dao, ctx, ContentKind.LIVE, settings)?.let { list ->
            remember(list, settings.hiddenChannels, settings.hideDashChannels, settings.favorites, settings.favoriteGroups, settings.channelOrder) {
                val fav = if (settings.favorites.isEmpty()) emptyList()
                else listOf<RowSpec>(RowSpec.Channels("fav", tr("Preferiti")) { dao.favoriteChannels(settings) })
                fav + list.map { g ->
                    RowSpec.Channels("g:${g.name}", (if (settings.isGroupFavorite(ContentKind.LIVE, g.name)) "★ " else "") + groupTitle(g.name)) { settings.sortChannels(visible(dao.channelsInGroup(id, g.name)), { it.id }, { it.groupName }) }
                }
            }
        }
        SectionIndex.MOVIES, SectionIndex.SERIES -> {
            val kind = if (index == SectionIndex.MOVIES) ContentKind.MOVIE else ContentKind.SERIES
            groups(dao, ctx, kind, settings)?.let { list ->
                remember(list, settings.favoriteGroups) {
                    if (list.isEmpty()) emptyList() else listOf<RowSpec>(RowSpec.Vod("recent", tr("Aggiunti di recente")) {
                        dao.visibleRecentVod(id, kind, ROW_LIMIT, settings)
                    }) + list.map { g -> RowSpec.Vod("g:${g.name}", (if (settings.isGroupFavorite(kind, g.name)) "★ " else "") + groupTitle(g.name), group = g.name, kind = kind) { dao.vodInGroup(id, kind, g.name, ROW_LIMIT) } }
                }
            }
        }
        else -> {
            val st by produceState<List<RowSpec>?>(null, ctx, settings) {
                value = settings.sortChannels(visible(dao.catchupChannels(id)), { it.id }, { it.groupName }).groupBy { it.groupName }.map { (g, list) ->
                    RowSpec.Channels("c:$g", groupTitle(g), catchup = true) { list }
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
    val user = LocalContext.current.app.userDb.user()
    // Il titolo in evidenza si sceglie a caso una volta sola: tornando da un dettaglio resta lo stesso.
    var heroId by rememberSaveable(ctx.sourceId, kind) { mutableStateOf<String?>(null) }
    // Mai da un gruppo nascosto (es. contenuti per adulti), neppure il titolo già scelto.
    val hidden = settings.hiddenGroups to settings.hideAdult
    val hero by produceState(HeroState(false, null), ctx, kind, hidden) {
        fun ok(v: VodEntity) = !v.poster.isNullOrBlank() && !settings.isGroupHidden(v.kind, v.groupName)
        val personal = index == SectionIndex.HOME
        val pick = heroId?.let { dao.vod(it) }?.takeIf(::ok)
            ?: (if (personal) personalPick(dao, user, ctx.sourceId, settings) else null)
            ?: dao.visibleRecentVod(ctx.sourceId, kind, 30, settings) { !it.poster.isNullOrBlank() }.randomOrNull()
            ?: dao.visibleRecentVod(ctx.sourceId, if (kind == ContentKind.MOVIE) ContentKind.SERIES else ContentKind.MOVIE, 30, settings) {
                !it.poster.isNullOrBlank()
            }.randomOrNull()
        heroId = pick?.id
        value = HeroState(true, pick?.let {
            HeroInfo(
                id = it.id, title = TitleCleaner.display(it.name), rating = it.rating, plot = it.plot, image = it.poster,
                meta = listOfNotNull(it.year?.toString(), groupTitle(it.groupName), if (it.kind == ContentKind.SERIES) tr("Serie TV") else tr("Film")),
                label = if (personal) tr("SCELTO PER TE") else tr("IN EVIDENZA"),
            )
        })
    }
    return hero
}

/** Ultimo film e ultima serie guardati (la serie dall'episodio), più recente per primo. */
private suspend fun lastWatched(dao: ContentDao, user: com.iptvapp.tv.data.user.UserDao): List<VodEntity> {
    val recent = user.recentProgress(60)
    return listOf(PlayKind.MOVIE, PlayKind.EPISODE).mapNotNull { k ->
        val p = recent.firstOrNull { it.kind == k && (it.positionMs > 0 || it.finished) } ?: return@mapNotNull null
        dao.vod((if (k == PlayKind.EPISODE) p.parentId else p.itemId) ?: return@mapNotNull null)?.let { it to p.updatedAt }
    }.sortedByDescending { it.second }.map { it.first }
}

/** Titoli della stessa categoria di [v], senza [v] e senza ciò che si è già iniziato. */
private suspend fun similarTo(dao: ContentDao, user: com.iptvapp.tv.data.user.UserDao, sourceId: String, v: VodEntity, limit: Int): List<VodEntity> {
    val seen = user.recentProgress(200).flatMap { listOfNotNull(it.itemId, it.parentId) }.toSet()
    return dao.vodInGroup(sourceId, v.kind, v.groupName, limit * 2).filter { it.id != v.id && it.id !in seen }.take(limit)
}

/** Banner di Per te: un titolo simile all'ultimo guardato, mai già iniziato. */
private suspend fun personalPick(dao: ContentDao, user: com.iptvapp.tv.data.user.UserDao, sourceId: String, s: AppSettings): VodEntity? =
    lastWatched(dao, user).firstOrNull { !s.isGroupHidden(it.kind, it.groupName) }?.let { v ->
        similarTo(dao, user, sourceId, v, 30).filter { !it.poster.isNullOrBlank() }.randomOrNull()
    }

/**
 * Righe di Per te, tutte personali: i tuoi canali (con il programma in onda), nuovi episodi delle serie
 * che segui, titoli simili agli ultimi guardati. Senza ancora nessuna visione: le novità del catalogo.
 */
private suspend fun homeRows(
    dao: ContentDao, user: com.iptvapp.tv.data.user.UserDao, sourceId: String, s: AppSettings,
    history: List<HistoryEntity>, visible: (List<ChannelEntity>) -> List<ChannelEntity>,
): List<RowSpec> {
    val rows = mutableListOf<RowSpec>()
    if (history.isNotEmpty()) rows += RowSpec.Channels("mine", tr("I tuoi canali")) {
        val byId = dao.channelsByIds(history.map { it.channelId }).associateBy { it.id }
        visible(history.mapNotNull { byId[it.channelId] })
    }
    // Serie seguite con episodi aggiunti dopo l'ultima visione (solo dove il fornitore dice quando).
    val recent = user.recentProgress(200).filter { it.kind == PlayKind.EPISODE && it.parentId != null }
    val lastBySeries = recent.groupBy { it.parentId!! }.mapValues { (_, l) -> l.maxOf { it.updatedAt } }
    if (lastBySeries.isNotEmpty()) {
        val updated = dao.vodByIds(lastBySeries.keys.toList())
            .filter { it.added > 1_000_000_000_000L && it.added > (lastBySeries[it.id] ?: Long.MAX_VALUE) && !s.isGroupHidden(it.kind, it.groupName) }
            .sortedByDescending { it.added }
        if (updated.isNotEmpty()) rows += RowSpec.Vod("newEpisodes", tr("Nuovi episodi delle tue serie")) { updated }
    }
    for (v in lastWatched(dao, user)) {
        if (s.isGroupHidden(v.kind, v.groupName)) continue
        val name = TitleCleaner.display(v.name)
        rows += RowSpec.Vod("because:${v.kind}:${v.id}", tr("Perché hai guardato {0}", name), group = v.groupName, kind = v.kind) {
            similarTo(dao, user, sourceId, v, ROW_LIMIT)
        }
    }
    if (rows.isEmpty()) {
        rows += RowSpec.Vod("rm", tr("Film aggiunti di recente")) { dao.visibleRecentVod(sourceId, ContentKind.MOVIE, ROW_LIMIT, s) }
        rows += RowSpec.Vod("rs", tr("Serie aggiunte di recente")) { dao.visibleRecentVod(sourceId, ContentKind.SERIES, ROW_LIMIT, s) }
    }
    return rows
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

private val emptyText by perLang { listOf(
    tr("Nessun contenuto da mostrare."),
    tr("Nessun canale in questa playlist."),
    "",
    tr("Nessun film in questa playlist."),
    tr("Nessuna serie in questa playlist."),
    tr("Nessun canale con catchup in questa playlist."),
) }

/** Bersaglio del menu "tieni premuto OK". */
private sealed interface MenuTarget {
    class Channel(val ch: ChannelEntity) : MenuTarget
    /** [remove]: toglie la card, con "Annulla". [focusNeighbour]: mette a fuoco la card accanto nella riga (false se non ce n'è). */
    class Progress(val c: ContinueCard, val remove: () -> Unit, val focusNeighbour: suspend () -> Boolean) : MenuTarget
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
    /** Film o episodio dall'inizio, ignorando il punto salvato. */
    onRestart: (String) -> Unit,
    onImmersive: (Boolean) -> Unit = {},
    /** Guida: categoria attiva, dove entra il fuoco scendendo dalla barra in alto. */
    guideEntry: FocusRequester = remember { FocusRequester() },
    modifier: Modifier = Modifier,
) {
    if (index == SectionIndex.GUIDE) {
        GuideContent(ctx, onOpenChannel, onImmersive, guideEntry, modifier)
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
    val continueKinds = when (index) {
        SectionIndex.HOME -> ALL_VOD
        SectionIndex.MOVIES -> listOf(PlayKind.MOVIE)
        SectionIndex.SERIES -> listOf(PlayKind.EPISODE)
        else -> null
    }
    // null finché non sono pronte: la disposizione (riga sopra il banner o no) si decide una volta sola.
    val continueCards = continueKinds?.let { rememberContinueCards(it) }
    // Con qualcosa da continuare la riga va in cima, bassa, e il banner si riduce: entrambi in una schermata.
    // Per te: le cose iniziate in cima a tutto (riga bassa) e il banner ridotto, entrambi in una schermata.
    // Film e Serie TV sono una vetrina: banner grande, e le cose iniziate sotto la prima riga.
    val continueOnTop = index == SectionIndex.HOME && hero != null && !continueCards.isNullOrEmpty()
    val continueRequesters = remember { HashMap<String, FocusRequester>() }
    // null finché non è pronta: arrivando dopo sposterebbe di un posto la posizione salvata della pagina.
    val watchlist = when (val kinds = watchKinds(index)) { null -> emptyList(); else -> rememberWatchlist(kinds) }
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
            // Se la riga ha altre card resta, e non c'è nulla da rimettere a posto.
            val gone = kotlinx.coroutines.withTimeoutOrNull(1_000) {
                androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.none { it.key == rowKey } }.first { it }
            } != null
            // Tolta la riga, quelle sotto scalano di un posto.
            if (gone) listState.scrollToItem(anchor.index - 1, -anchor.offset)
        }
    }

    // La lista si disegna solo quando righe e banner sono pronti: altrimenti la posizione salvata
    // (tornando da un dettaglio) verrebbe scartata perché all'inizio la lista è quasi vuota.
    if (rows != null && heroState.loaded && (continueKinds == null || continueCards != null) && watchlist != null) CompositionLocalProvider(LocalBringIntoViewSpec provides rememberVerticalPivot()) {
        LazyColumn(
            state = listState,
            modifier = modifier.focusRequester(contentFocus).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.RowGap),
        ) {
            val dao2 = app.userDb.user()
            // Azzeramento immediato, senza conferma; la riga sparisce e il fuoco torna nella pagina.
            fun clearRecent() = hide { dao2.clearHistory() }
            fun continueItem(compact: Boolean) {
                if (!continueCards.isNullOrEmpty()) item(key = "continue") {
                    ContinueRow(
                        prefix, continueCards.orEmpty(), continueRequesters, compact, onPlay, onRestart, onInfo = onOpenItem,
                        onRemoved = { c, next -> scope.launch { removeFromRow("continue", next) { dao2.upsertProgress(ContinueRemoval.marker(c.p)) } } },
                        onMenu = { menu = it },
                    )
                }
            }
            if (continueOnTop) {
                item(key = "top") { Spacer(Modifier.height(Spacing.TopBarHeight)) }
                continueItem(compact = true)
            }
            if (hero != null) {
                item(key = "hero") {
                    FeaturedHero(
                        hero, onPlay = { onPlay(hero.id) }, onInfo = { onOpenItem(hero.id) },
                        focusKeyPrefix = "$prefix/hero", compact = continueOnTop,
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
            // Film e Serie TV: prima la riga del catalogo più nuova, poi le cose iniziate e la lista.
            val catalogFirst = index != SectionIndex.HOME
            fun rowItems(list: List<RowSpec>) = items(list, key = { it.key }) { spec ->
                when (spec) {
                    is RowSpec.Channels -> ChannelRow(spec, ctx, prefix, if (spec.catchup) catchupNav::channel else onOpenChannel, onMenu = { menu = MenuTarget.Channel(it) })
                    is RowSpec.Vod -> VodRow(spec, ctx, prefix, onOpenItem, onMenu = { v -> menu = MenuTarget.Vod(v) })
                }
            }
            if (catalogFirst) rowItems(rows.orEmpty().take(1))
            if (!continueOnTop) continueItem(compact = false)
            // "Da guardare", subito sotto "Continua a guardare".
            // Solo se c'è qualcosa: una riga vuota (alta zero) fra il banner e le righe fuori schermo
            // impedirebbe a ▼ di scendere.
            if (watchlist.isNotEmpty()) item(key = "watchlist") { WatchlistRow(prefix, watchlist, onOpenItem) { v, next -> menu = MenuTarget.Vod(v, next) } }
            when (index) {
                SectionIndex.LIVE -> item(key = "recent") {
                    RecentChannelsRow(prefix, onOpenChannel, onClear = { clearRecent() }) { menu = MenuTarget.Recent(it) }
                }
            }
            if (rows != null && rows.isEmpty()) {
                item(key = "empty") {
                    Text(emptyText[index], style = MaterialTheme.typography.titleLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH, top = 24.dp))
                }
            }
            rowItems(if (catalogFirst) rows.orEmpty().drop(1) else rows.orEmpty())
        }
    }

    when (val m = menu) {
        is MenuTarget.Channel -> ActionDialog(
            m.ch.name, groupTitle(m.ch.groupName),
            listOf(
                // Togliendo, la card della riga Preferiti sparisce: il fuoco torna nella pagina.
                if (settings.isFavorite(m.ch.id)) favoriteAction(app, m.ch.id, run = { hide(it) }) else favoriteAction(app, m.ch.id),
                DialogAction(tr("Nascondi canale"), Icons.Rounded.VisibilityOff) { hide { app.settings.setChannelHidden(m.ch.id, true) } },
                groupFavoriteAction(app, ContentKind.LIVE, m.ch.groupName) { hide(it) },
                DialogAction(tr("Nascondi gruppo «{0}»", groupTitle(m.ch.groupName)), Icons.Rounded.VisibilityOff) { hide { app.settings.setGroupHidden(ContentKind.LIVE, m.ch.groupName, true) } },
                DialogAction(tr("Annulla"), null) {},
            ),
            onDismiss = { menu = null },
        )
        is MenuTarget.Progress -> ActionDialog(
            m.c.title, m.c.subtitle,
            listOfNotNull(
                if (m.c.progress != null) DialogAction(tr("Guarda dall'inizio"), Icons.Rounded.Replay) { onRestart(m.c.playId) } else null,
                DialogAction(tr("Dettagli"), Icons.Rounded.Info) { onOpenItem(m.c.key) },
                DialogAction(if (m.c.p.parentId != null) tr("Segna l'episodio come visto") else tr("Segna come visto"), Icons.Rounded.Check) {
                    scope.launch {
                        val user = app.userDb.user()
                        val seen = suspend { user.upsertProgress(m.c.watched()) }
                        // Serie con altri episodi: la card resta e passa al successivo. Altrimenti sparisce.
                        val eps = m.c.p.parentId?.let { dao.episodes(it) }.orEmpty()
                        val i = eps.indexOfFirst { it.id == m.c.playId }
                        if (i >= 0 && i < eps.lastIndex) seen() else removeFromRow("continue", m.focusNeighbour, seen)
                    }
                },
                DialogAction(tr("Rimuovi da Continua a guardare"), Icons.Rounded.DeleteOutline) { m.remove() },
                DialogAction(tr("Annulla"), null) {},
            ),
            onDismiss = { menu = null },
        )
        is MenuTarget.Vod -> {
            val listedIds = com.iptvapp.tv.data.watch.Watchlist.idsFor(m.v, watchEntries, settings.watchlist)
            val listed = listedIds.isNotEmpty()
            ActionDialog(
                TitleCleaner.display(m.v.name), groupTitle(m.v.groupName),
                listOfNotNull(
                    if (listed) DialogAction(tr("Togli da Da guardare"), Icons.Rounded.Close) {
                        scope.launch {
                            val remove = suspend { app.settings.removeFromWatchlist(listedIds) }
                            // Da una riga di categoria la card resta dov'è: il fuoco non si sposta.
                            m.focusNeighbour?.let { removeFromRow("watchlist", it, remove) } ?: remove()
                        }
                    } else DialogAction(tr("Aggiungi a Da guardare"), Icons.Rounded.BookmarkBorder) {
                        scope.launch { app.settings.addToWatchlist(m.v.id) }
                    },
                    groupFavoriteAction(app, m.v.kind, m.v.groupName) { hide(it) },
                    DialogAction(tr("Nascondi categoria «{0}»", groupTitle(m.v.groupName)), Icons.Rounded.VisibilityOff) { hide { app.settings.setGroupHidden(m.v.kind, m.v.groupName, true) } },
                    DialogAction(tr("Annulla"), null) {},
                ),
                onDismiss = { menu = null },
            )
        }
        is MenuTarget.Recent -> ActionDialog(
            m.h.name, tr("Canali recenti"),
            listOf(
                DialogAction(tr("Rimuovi dai canali recenti"), Icons.Rounded.Close) { hide { app.userDb.user().removeHistory(m.h.channelId) } },
                DialogAction(tr("Annulla"), null) {},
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
    if (list == null) return SkeletonRow(spec.title, CardSize.ChannelW, CardSize.ChannelH)
    ContentRow(spec.title) {
        items(list, key = { it.id }) { ch ->
            val p = now[ch.id]
            ChannelCard(
                name = ch.name, number = ch.number, logo = ch.logo,
                subtitle = p?.title ?: if (spec.catchup) tr("Catchup {0} giorni", ch.catchupDays) else null,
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
    if (list == null) return SkeletonRow(spec.title, CardSize.PosterW, CardSize.PosterH)
    ContentRow(spec.title) {
        items(list, key = { it.id }) { v ->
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
private fun rememberWatchlist(kinds: Set<Int>): List<VodEntity>? {
    val app = LocalContext.current.app
    val ids = rememberAppSettings().watchlist
    return produceState<List<VodEntity>?>(null, ids, kinds) {
        val order = ids.withIndex().associate { (i, id) -> id to i }
        // Contenuti di un'altra sorgente (o spariti dalla playlist) non ci sono: semplicemente non si vedono.
        val found = if (ids.isEmpty()) emptyList() else app.db.content().vodByIds(ids).filter { it.kind in kinds }.sortedByDescending { order[it.id] ?: -1 }
        // Lo stesso titolo aggiunto da due categorie diverse: una copertina sola.
        value = found.fold(emptyList<VodEntity>()) { acc, v -> if (acc.any { com.iptvapp.tv.data.watch.Watchlist.same(it, v) }) acc else acc + v }
    }.value
}

@Composable
private fun WatchlistRow(prefix: String, list: List<VodEntity>, onOpen: (String) -> Unit, onMenu: (VodEntity, suspend () -> Boolean) -> Unit) {
    val requesters = remember { HashMap<String, FocusRequester>() }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if (list.isEmpty()) return
    ContentRow(tr("Da guardare")) {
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

/**
 * "Continua a guardare": OK riprende. Sotto la card a fuoco compaiono i suoi pulsanti (▼ per arrivarci):
 * dall'inizio, dettagli, rimuovi. Rimuovendo, la card resta qualche secondo con "Annulla"; poi, o appena
 * il fuoco va altrove, sparisce davvero ([onRemoved]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueRow(
    prefix: String, list: List<ContinueCard>, requesters: HashMap<String, FocusRequester>, compact: Boolean,
    onPlay: (String) -> Unit, onRestart: (String) -> Unit, onInfo: (String) -> Unit,
    onRemoved: (ContinueCard, focusNeighbour: suspend () -> Boolean) -> Unit, onMenu: (MenuTarget.Progress) -> Unit,
) {
    val app = LocalContext.current.app
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if (list.isEmpty()) return
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    /** Card (o suoi pulsanti) con il fuoco, e l'ultima che l'ha avuto: rientrando nella riga si torna lì. */
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var lastKey by remember { mutableStateOf<String?>(null) }
    /** Card in attesa di "Annulla". */
    var pending by remember { mutableStateOf<ContinueCard?>(null) }
    val current by androidx.compose.runtime.rememberUpdatedState(list)

    // La card accanto (la successiva, o la precedente se era l'ultima) per dopo la rimozione.
    fun neighbourOf(c: ContinueCard): suspend () -> Boolean = {
        // Dopo un menu (finestra a parte) si aspetta che la pagina riabbia il fuoco, poi lo si sposta.
        androidx.compose.runtime.snapshotFlow { window.isWindowFocused }.first { it }
        kotlinx.coroutines.android.awaitFrame()
        val i = current.indexOfFirst { it.key == c.key }
        val target = (current.getOrNull(i + 1) ?: current.getOrNull(i - 1))?.let { requesters[it.key] }
        // Era l'ultima: la riga sparisce, il fuoco scende alla riga sotto (non sul banner).
        if (target == null) focusManager.moveFocus(FocusDirection.Down) else runCatching { target.requestFocus() }.getOrDefault(false)
    }
    LaunchedEffect(pending) {
        val c = pending ?: return@LaunchedEffect
        val until = System.currentTimeMillis() + UNDO_MS
        while (focusedKey == c.key && System.currentTimeMillis() < until) delay(100)
        onRemoved(c, if (focusedKey == c.key) neighbourOf(c) else ({ true }))
        // Resta "Rimosso" finché la card non esce dalla lista.
        androidx.compose.runtime.snapshotFlow { current }.first { l -> l.none { it.key == c.key } }
        pending = null
    }
    // Uscendo dalla pagina con "Annulla" ancora in vista: la rimozione vale.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { pending?.let { c -> app.appScope.launch { app.userDb.user().upsertProgress(ContinueRemoval.marker(c.p)) } } }
    }

    ContentRow(tr("Continua a guardare"), compact = compact, firstFocus = requester((list.firstOrNull { it.key == lastKey } ?: list.first()).key)) {
        items(list, key = { it.key }) { c ->
            val cardFocus = requester(c.key)
            val actionFocus = remember { FocusRequester() }
            val removing = pending?.key == c.key
            val active = focusedKey == c.key
            val remove = { pending = c }
            var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            // I pulsanti "contano" come la card: raggiungerli non fa scorrere né la riga né la pagina.
            val asCard = remember {
                object : androidx.compose.foundation.relocation.BringIntoViewResponder {
                    override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect) =
                        androidx.compose.ui.geometry.Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())
                    override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) = Unit
                }
            }
            Column(
                Modifier.bringIntoViewResponder(asCard).onFocusChanged {
                    if (it.hasFocus) { focusedKey = c.key; lastKey = c.key } else if (focusedKey == c.key) focusedKey = null
                },
            ) {
                WideCard(
                    title = c.title, subtitle = if (removing) tr("Rimosso") else c.subtitle,
                    image = c.image, progress = c.progress, focusKey = "$prefix/continue/${c.key}",
                    onClick = { if (removing) pending = null else onPlay(c.playId) },
                    focusRequester = cardFocus, small = compact,
                    modifier = Modifier.onSizeChanged { size = it }
                        .graphicsLayer { alpha = if (removing) 0.5f else 1f }
                        .focusProperties { if (active) down = actionFocus },
                    onLongClick = { if (!removing) onMenu(MenuTarget.Progress(c, remove, neighbourOf(c))) },
                )
                // Lo spazio c'è sempre, così la pagina non salta; i pulsanti solo sotto la card a fuoco.
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(top = 6.dp).height(CardSize.ActionH).focusProperties { up = cardFocus },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (active || removing) {
                        val hasRestart = !removing && c.progress != null
                        if (hasRestart) CardAction(Icons.Rounded.Replay, tr("Dall'inizio"), { onRestart(c.playId) }, Modifier.focusRequester(actionFocus))
                        if (!removing) CardAction(Icons.Rounded.Info, tr("Dettagli"), { onInfo(c.key) }, if (hasRestart) Modifier else Modifier.focusRequester(actionFocus))
                        // Lo stesso pulsante diventa "Annulla": il fuoco non si sposta.
                        CardAction(
                            if (removing) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.DeleteOutline, if (removing) tr("Annulla") else tr("Rimuovi"),
                            onClick = { if (removing) pending = null else remove() },
                            modifier = if (removing) Modifier.focusRequester(actionFocus) else Modifier, alwaysLabel = removing,
                        )
                    }
                }
            }
        }
    }
}

/** Quanto resta "Annulla" dopo aver tolto una card. */
private const val UNDO_MS = 10_000L

/** Le card di "Continua a guardare" per [kinds]; null finché non sono state calcolate la prima volta. */
@Composable
private fun rememberContinueCards(kinds: List<Int>): List<ContinueCard>? {
    val app = LocalContext.current.app
    // Appena installata l'app i punti di visione arrivano prima della playlist: quando c'è, si ricalcola.
    val playlists by remember { app.db.content().observeStates() }.collectAsState(initial = null)
    val flow = remember(kinds, playlists) {
        val user = app.userDb.user()
        kotlinx.coroutines.flow.combine(user.continueWatching(kinds, 400), user.continueRemoved()) { w, removed ->
            ContinueRemoval.visible(localProgress(app, w), localProgress(app, removed))
        }
    }
    val all by flow.collectAsState(initial = null)
    return produceState<List<ContinueCard>?>(null, all, playlists) {
        val l = all ?: return@produceState
        value = continueCards(app, l)
        if (loadMissingEpisodes(app, l)) value = continueCards(app, l)
    }.value
}

/** Live TV: gli ultimi canali guardati. */
@Composable
private fun RecentChannelsRow(prefix: String, onOpen: (String) -> Unit, onClear: () -> Unit, onMenu: (HistoryEntity) -> Unit) {
    val app = LocalContext.current.app
    val flow = remember { app.userDb.user().observeHistory(20) }
    val list = flow.collectAsState(initial = emptyList()).value
    if (list.isEmpty()) return
    ContentRow(tr("Canali recenti"), action = { ClearButton(onClear) }) {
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
private fun ClearButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    com.iptvapp.tv.ui.components.IconPill(Icons.Rounded.DeleteSweep, tr("Azzera cronologia"), onClick, modifier)
}

/**
 * Sagome grigie mentre la riga si carica: l'altezza resta stabile, niente salti. È una riga a sé: se la
 * riga vera partisse con sei sagome, tornando da un dettaglio la posizione salvata (per esempio la
 * ventesima locandina) verrebbe scartata e la card da rimettere a fuoco non ci sarebbe.
 */
@Composable
private fun SkeletonRow(title: String, w: Dp, h: Dp) = ContentRow(title) {
    items(6) {
        Column {
            Box(Modifier.size(w, h).background(AppColors.Surface, AppShapes.Card))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(w * 0.6f, 12.dp).background(AppColors.Surface, AppShapes.Pill))
        }
    }
}
