package com.iptvapp.tv.ui.main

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

/** Identifica i dati da mostrare: cambia quando cambia sorgente o finisce un aggiornamento. */
data class ContentContext(val sourceId: String, val version: Long)

sealed interface RowSpec {
    val key: String
    val title: String

    class Channels(override val key: String, override val title: String, val catchup: Boolean = false, val load: suspend () -> List<ChannelEntity>) : RowSpec
    class Vod(override val key: String, override val title: String, val load: suspend () -> List<VodEntity>) : RowSpec
}

private const val ROW_LIMIT = 40

@Composable
private fun groups(dao: ContentDao, ctx: ContentContext, kind: Int): List<GroupEntity>? {
    val flow = remember(ctx.sourceId, kind) { dao.observeGroups(ctx.sourceId, kind) }
    return flow.collectAsState(initial = null).value
}

@Composable
private fun rowsFor(index: Int, ctx: ContentContext, dao: ContentDao): List<RowSpec>? {
    val id = ctx.sourceId
    return when (index) {
        0 -> remember(ctx) {
            listOf(
                RowSpec.Channels("ch", "Canali") { dao.firstChannels(id, ROW_LIMIT) },
                RowSpec.Vod("rm", "Film aggiunti di recente") { dao.recentVod(id, ContentKind.MOVIE, ROW_LIMIT) },
                RowSpec.Vod("rs", "Serie aggiunte di recente") { dao.recentVod(id, ContentKind.SERIES, ROW_LIMIT) },
            )
        }
        1 -> groups(dao, ctx, ContentKind.LIVE)?.map { g -> RowSpec.Channels("g:${g.name}", g.name) { dao.channelsInGroup(id, g.name) } }
        2, 3 -> {
            val kind = if (index == 2) ContentKind.MOVIE else ContentKind.SERIES
            groups(dao, ctx, kind)?.let { list ->
                if (list.isEmpty()) emptyList() else listOf<RowSpec>(RowSpec.Vod("recent", "Aggiunti di recente") { dao.recentVod(id, kind, ROW_LIMIT) }) +
                    list.map { g -> RowSpec.Vod("g:${g.name}", g.name) { dao.vodInGroup(id, kind, g.name, ROW_LIMIT) } }
            }
        }
        else -> {
            val st by produceState<List<RowSpec>?>(null, ctx) {
                value = dao.catchupChannels(id).groupBy { it.groupName }.map { (g, list) ->
                    RowSpec.Channels("c:$g", g, catchup = true) { list }
                }
            }
            st
        }
    }
}

@Composable
private fun heroFor(index: Int, ctx: ContentContext, dao: ContentDao): HeroInfo? {
    val kind = when (index) { 0, 2 -> ContentKind.MOVIE; 3 -> ContentKind.SERIES; else -> return null }
    val hero by produceState<HeroInfo?>(null, ctx, kind) {
        val pick = dao.recentVod(ctx.sourceId, kind, 30).filter { !it.poster.isNullOrBlank() }.randomOrNull()
            ?: dao.recentVod(ctx.sourceId, if (kind == ContentKind.MOVIE) ContentKind.SERIES else ContentKind.MOVIE, 30)
                .filter { !it.poster.isNullOrBlank() }.randomOrNull()
        value = pick?.let {
            HeroInfo(
                id = it.id, title = it.name, rating = it.rating, plot = it.plot, image = it.poster,
                meta = listOfNotNull(it.year?.toString(), it.groupName, if (it.kind == ContentKind.SERIES) "Serie TV" else "Film"),
            )
        }
    }
    return hero
}

private val emptyText = listOf(
    "Nessun contenuto da mostrare.",
    "Nessun canale in questa playlist.",
    "Nessun film in questa playlist.",
    "Nessuna serie in questa playlist.",
    "Nessun canale con catchup in questa playlist.",
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SectionContent(
    index: Int,
    ctx: ContentContext,
    listState: LazyListState,
    onOpenItem: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dao = LocalContext.current.app.db.content()
    val rows = rowsFor(index, ctx, dao)
    val hero = heroFor(index, ctx, dao)
    val scope = rememberCoroutineScope()
    val prefix = "sec$index"

    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberVerticalPivot()) {
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize(),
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
            if (index == 0) item(key = "continue") { ContinueRow(prefix, onPlay) }
            if (rows != null && rows.isEmpty()) {
                item(key = "empty") {
                    Text(emptyText[index], style = MaterialTheme.typography.titleLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH, top = 24.dp))
                }
            }
            items(rows.orEmpty(), key = { it.key }) { spec ->
                when (spec) {
                    is RowSpec.Channels -> ChannelRow(spec, ctx, prefix, onOpenChannel)
                    is RowSpec.Vod -> VodRow(spec, ctx, prefix, onOpenItem)
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(spec: RowSpec.Channels, ctx: ContentContext, prefix: String, onOpen: (String) -> Unit) {
    val items by produceState<List<ChannelEntity>?>(null, ctx, spec.key) { value = spec.load() }
    val list = items
    if (list != null && list.isEmpty()) return
    ContentRow(spec.title) {
        if (list == null) skeleton(CardSize.ChannelW, CardSize.ChannelH)
        else items(list, key = { it.id }) { ch ->
            ChannelCard(
                name = ch.name, number = ch.number, logo = ch.logo,
                subtitle = if (spec.catchup) "Catchup ${ch.catchupDays} giorni" else null,
                badge = if (!spec.catchup && ch.catchupDays > 0) "↺" else null,
                focusKey = "$prefix/${spec.key}/${ch.id}", onClick = { onOpen(ch.id) },
            )
        }
    }
}

@Composable
private fun VodRow(spec: RowSpec.Vod, ctx: ContentContext, prefix: String, onOpen: (String) -> Unit) {
    val items by produceState<List<VodEntity>?>(null, ctx, spec.key) { value = spec.load() }
    val list = items
    if (list != null && list.isEmpty()) return
    ContentRow(spec.title) {
        if (list == null) skeleton(CardSize.PosterW, CardSize.PosterH)
        else items(list, key = { it.id }) { v ->
            PosterCard(v.name, v.poster, "$prefix/${spec.key}/${v.id}", onClick = { onOpen(v.id) })
        }
    }
}

/** "Continua a guardare": film ed episodi iniziati, il più recente per primo. */
@Composable
private fun ContinueRow(prefix: String, onPlay: (String) -> Unit) {
    val app = LocalContext.current.app
    val flow = remember { app.userDb.user().continueWatching(20) }
    val list = flow.collectAsState(initial = emptyList()).value
    if (list.isEmpty()) return
    ContentRow("Continua a guardare") {
        items(list, key = { it.itemId }) { p ->
            WideCard(
                title = p.title, subtitle = p.subtitle ?: "Restano ${((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1)} min",
                image = p.image, progress = p.fraction, focusKey = "$prefix/continue/${p.itemId}", onClick = { onPlay(p.itemId) },
            )
        }
    }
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
