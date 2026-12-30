package com.iptvapp.tv.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.tv.material3.Icon
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import com.iptvapp.tv.app
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.iptvapp.tv.data.meta.CastMember
import com.iptvapp.tv.data.meta.EpisodeMeta
import com.iptvapp.tv.data.meta.MetaEntity
import com.iptvapp.tv.data.meta.TitleCleaner
import com.iptvapp.tv.ui.components.ArtPlaceholder
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.source.loadEpisodes
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.ui.player.formatTime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.iptvapp.tv.ui.components.Backdrop
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.groupTitle

/** Scheda di un film o di una serie: dati del provider subito, poi TMDB (trama, cast, sfondo, trailer). */
@Composable
fun DetailScreen(id: String, onPlay: (id: String, startMs: Long) -> Unit) {
    val app = LocalContext.current.app
    val item by produceState<VodEntity?>(null, id) { value = app.db.content().vod(id) }
    val v = item ?: return
    val meta by produceState<MetaEntity?>(null, id) {
        value = app.meta.cached(id) // istantaneo se già visto
        value = app.meta.forVod(v)
    }
    val cast = remember(meta) { app.meta.cast(meta) }
    val episodes by produceState<List<EpisodeEntity>?>(null, id) {
        value = if (v.kind == ContentKind.SERIES) loadEpisodes(app, v) else emptyList()
    }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); playFocus.requestFocus() }
    var season by rememberSaveable { mutableIntStateOf(-1) }
    // Al ritorno dal player si rileggono i punti di visione.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val progress by produceState<Map<String, ProgressEntity>>(emptyMap(), id, resumeTick, episodes) {
        val dao = app.userDb.user()
        val list = if (v.kind == ContentKind.SERIES) dao.progressForSeries(v.id) else listOfNotNull(dao.progress(v.id))
        value = list.associateBy { it.itemId }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Con il focus sui pulsanti in alto la scheda resta intera (titolo compreso).
    fun toTop() {
        if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) scope.launch { listState.animateScrollToItem(0) }
    }

    Box(Modifier.fillMaxSize()) {
        val m = meta
        if (m?.backdrop != null) WideBackdrop(m.backdrop, Modifier.fillMaxSize())
        else Backdrop(m?.poster ?: v.poster, v.name, Modifier.fillMaxWidth().height(440.dp))
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.RowGap)) {
            item {
                Box {
                    Header(v, m, playFocus, playLabel(v, episodes, progress), progress[v.id], onPlay, onHeaderFocus = ::toTop)
                    com.iptvapp.tv.ui.components.VpnKey(Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = Spacing.ScreenH), onFocus = ::toTop)
                }
            }
            val eps = episodes
            if (v.kind == ContentKind.SERIES) {
                if (eps == null) {
                    item { Text(tr("Carico gli episodi…"), color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH)) }
                } else if (eps.isEmpty()) {
                    item { Text(tr("Nessun episodio disponibile."), color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH)) }
                } else {
                    val seasons = eps.map { it.season }.distinct().sorted()
                    val current = if (season in seasons) season else seasons.first()
                    if (seasons.size > 1) {
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = Spacing.ScreenH),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(seasons) { s ->
                                    PillButton(tr("Stagione {0}", s), null, selected = s == current, onClick = { season = s }, onFocus = { season = s })
                                }
                            }
                        }
                    }
                    item(key = "season-$current") {
                        val epMeta by produceState<Map<Int, EpisodeMeta>>(emptyMap(), current, m?.tmdbId) {
                            if (m?.tmdbId != null) value = app.meta.season(v, current)
                        }
                        ContentRow(tr("Stagione {0}", current)) {
                            items(eps.filter { it.season == current }, key = { it.id }) { e ->
                                val em = epMeta[e.episode]
                                val providerTitle = e.title.removePrefix(v.name).trim(' ', '-', '.', ':')
                                val generic = providerTitle.isBlank() || Regex("""(?i)^(s\d+\s*e\d+|(episodio|episode)\s*\d+)$""").matches(providerTitle)
                                val title = (if (generic) em?.title else null) ?: providerTitle.ifBlank { em?.title ?: tr("Episodio {0}", e.episode) }
                                WideCard(
                                    title = "${e.episode}. $title",
                                    subtitle = (e.durationSec?.div(60) ?: em?.runtimeMin)?.let { "$it min" },
                                    image = em?.still ?: e.poster ?: m?.backdrop ?: v.poster,
                                    progress = progress[e.id]?.let { p -> if (p.finished) 1f else p.fraction },
                                    focusKey = "ep/${e.id}", onClick = { onPlay(e.id, -1) },
                                )
                            }
                        }
                    }
                }
            }
            if (cast.isNotEmpty()) {
                item(key = "cast") {
                    ContentRow(tr("Cast")) {
                        items(cast, key = { "${it.name}/${it.role}" }) { c -> CastCard(c) }
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

/** Sfondo orizzontale nitido (TMDB) con le sfumature già cotte nell'immagine: un solo disegno opaco. */
@Composable
private fun WideBackdrop(url: String, modifier: Modifier) {
    val context = LocalContext.current
    val bg = AppColors.Background.toArgb()
    val palette = com.iptvapp.tv.ui.theme.LocalPalette.current
    val req = remember(url, palette) {
        ImageRequest.Builder(context).data(url).size(BakedBackdrop.W, BakedBackdrop.H).transformations(BakedBackdrop(bg, palette.isLight, palette.drawn)).build()
    }
    AsyncImage(req, null, contentScale = ContentScale.FillBounds, modifier = modifier)
}

@Composable
private fun Header(v: VodEntity, m: MetaEntity?, playFocus: FocusRequester, playText: String, movieProgress: ProgressEntity?, onPlay: (String, Long) -> Unit, onHeaderFocus: () -> Unit) {
    val context = LocalContext.current
    val series = v.kind == ContentKind.SERIES
    Row(Modifier.padding(start = Spacing.ScreenH, top = 96.dp, end = Spacing.ScreenH), verticalAlignment = Alignment.Bottom) {
        // Testo e locandina devono stare insieme nella riga: se no la locandina si stringe e perde lati e angoli.
        Column(Modifier.weight(1f).padding(end = 24.dp)) {
            Text(m?.title ?: TitleCleaner.clean(v.name).title, style = MaterialTheme.typography.displayMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            m?.tagline?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic, color = AppColors.Primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            Ratings(m?.tmdbRating ?: v.rating, m?.imdbRating, m?.rtRating, m?.certification)
            Spacer(Modifier.height(8.dp))
            val runtime = m?.runtimeMin?.let { if (it >= 60 && !series) "${it / 60} h" + (if (it % 60 > 0) " ${it % 60} min" else "") else "$it min" }
            val seasons = m?.seasons?.let { if (it == 1) tr("1 stagione") else tr("{0} stagioni", it) }
            Text(
                listOfNotNull((m?.year ?: v.year)?.toString(), seasons ?: runtime, m?.genres ?: groupTitle(v.groupName)).joinToString("  ·  "),
                style = MaterialTheme.typography.titleSmall, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                m?.overview ?: v.plot ?: tr("Trama non disponibile."),
                style = MaterialTheme.typography.bodyLarge, color = AppColors.TextPrimary.copy(alpha = 0.85f), maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            m?.director?.let {
                Spacer(Modifier.height(8.dp))
                Text((if (series) tr("Ideata da ") else tr("Regia di ")) + it, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(22.dp))
            // Con tutti i pulsanti e un tempo lungo la riga può non bastare: l'ultimo va a capo.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val resume = movieProgress?.takeIf { !it.finished && it.positionMs > 30_000 }
                // Serie: il player sceglie l'episodio (ultimo iniziato o successivo). Film: riprende dal punto salvato.
                PillButton(playText, Icons.Rounded.PlayArrow, onClick = { onPlay(v.id, if (series || resume != null) -1 else 0) }, focusRequester = playFocus, onFocus = onHeaderFocus, onMedia = true)
                if (resume != null) PillButton(tr("Dall'inizio"), Icons.Rounded.Replay, onClick = { onPlay(v.id, 0) }, onFocus = onHeaderFocus, onMedia = true)
                val app = context.app
                val listedIds = com.iptvapp.tv.data.watch.Watchlist.idsFor(
                    v, com.iptvapp.tv.data.watch.rememberWatchEntries(), com.iptvapp.tv.ui.components.rememberAppSettings().watchlist,
                )
                val listed = listedIds.isNotEmpty()
                PillButton(
                    if (listed) tr("Nella lista") else tr("Da guardare"),
                    if (listed) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    onFocus = onHeaderFocus, onMedia = true,
                    onClick = {
                        app.appScope.launch { if (listed) app.settings.removeFromWatchlist(listedIds) else app.settings.addToWatchlist(v.id) }
                    },
                )
                m?.trailerKey?.let { key ->
                    val label = if (m.trailerLang != Lang.code && m.trailerLang in setOf("it", "en")) "Trailer (${m.trailerLang!!.uppercase()})" else "Trailer"
                    PillButton(label, Icons.Rounded.Movie, onFocus = onHeaderFocus, onMedia = true, onClick = {
                        if (!openYouTube(context, key)) Toast.makeText(context, tr("YouTube non è installato"), Toast.LENGTH_SHORT).show()
                    })
                }
            }
        }
        val poster = m?.poster ?: v.poster
        Box(Modifier.size(160.dp, 240.dp)) {
            ArtPlaceholder(v.name.hashCode(), TitleCleaner.clean(v.name).title, Modifier.fillMaxSize(), shape = AppShapes.CardLarge)
            RemoteImage(poster, 160.dp, 240.dp, Modifier.fillMaxSize(), radius = 18.dp)
        }
    }
}

/** Voti: TMDB (stella), IMDb, Rotten Tomatoes e divieto, come piccoli badge. */
@Composable
private fun Ratings(tmdb: Float?, imdb: String?, rt: String?, certification: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (tmdb != null && tmdb > 0f) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Star, null, tint = AppColors.Rating, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("%.1f".format(Lang.locale, tmdb), style = MaterialTheme.typography.titleMedium)
            }
        }
        imdb?.let { Badge("IMDb", it, Color(0xFFF5C518), Color.Black) }
        rt?.let { Badge("RT", it, Color(0xFFFA320A), Color.White) }
        certification?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = AppColors.TextSecondary,
                modifier = Modifier.border(1.dp, AppColors.TextTertiary, AppShapes.Small).padding(horizontal = 6.dp, vertical = 1.dp))
        }
    }
}

@Composable
private fun Badge(label: String, value: String, bg: Color, fg: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = fg, modifier = Modifier.background(bg, AppShapes.Small).padding(horizontal = 5.dp, vertical = 1.dp))
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun CastCard(c: CastMember) {
    val shape = if (AppShapes.square) AppShapes.Card else CircleShape
    Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusSurface(onClick = {}, shape = shape, focusedScale = 1.08f, modifier = Modifier.size(112.dp)) {
            Box(Modifier.fillMaxSize().background(AppColors.SurfaceHigh, shape), contentAlignment = Alignment.Center) {
                Text(c.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), style = MaterialTheme.typography.titleLarge, color = AppColors.TextSecondary)
            }
            RemoteImage(c.photo, 112.dp, 112.dp, Modifier.fillMaxSize(), radius = 56.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(c.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        c.role?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
    }
}

/** Apre il trailer nell'app YouTube (su Google TV) o, in mancanza, nel browser. */
private fun openYouTube(context: Context, key: String): Boolean {
    val intents = listOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$key")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$key")),
    )
    for (i in intents) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(i); return true } catch (_: ActivityNotFoundException) { }
    }
    return false
}

/** Testo del pulsante principale: "Riproduci", "Riprendi (12:34)" o "Riprendi S1 E3". */
private fun playLabel(v: VodEntity, episodes: List<EpisodeEntity>?, progress: Map<String, ProgressEntity>): String {
    if (v.kind != ContentKind.SERIES) {
        val p = progress[v.id]?.takeIf { !it.finished && it.positionMs > 30_000 } ?: return tr("Riproduci")
        return tr("Riprendi da {0}", formatTime(p.positionMs))
    }
    val eps = episodes ?: return tr("Riproduci")
    val last = progress.values.maxByOrNull { it.updatedAt } ?: return tr("Riproduci S1 E1").takeIf { eps.firstOrNull()?.let { it.season == 1 && it.episode == 1 } == true } ?: tr("Riproduci")
    val i = eps.indexOfFirst { it.id == last.itemId }
    if (i < 0) return tr("Riproduci")
    val e = if (last.finished) eps.getOrNull(i + 1) ?: eps[i] else eps[i]
    return (if (last.finished) tr("Riproduci") else tr("Riprendi")) + " S${e.season} E${e.episode}"
}
