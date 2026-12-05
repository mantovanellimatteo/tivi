package com.iptvapp.tv.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.EpisodeEntity
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.source.SourceUrls
import com.iptvapp.tv.data.source.XtreamClient
import com.iptvapp.tv.data.source.int
import com.iptvapp.tv.data.source.str
import com.iptvapp.tv.ui.components.Backdrop
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.MetaLine
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Scheda di un film o di una serie. Voti esterni, cast e trailer arriveranno allo Step 6. */
@Composable
fun DetailScreen(id: String) {
    val app = LocalContext.current.app
    val item by produceState<VodEntity?>(null, id) { value = app.db.content().vod(id) }
    val v = item ?: return
    val episodes by produceState<List<EpisodeEntity>?>(null, id) {
        value = if (v.kind == ContentKind.SERIES) loadEpisodes(app, v) else emptyList()
    }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); playFocus.requestFocus() }
    var season by rememberSaveable { mutableIntStateOf(-1) }

    Box(Modifier.fillMaxSize()) {
        Backdrop(v.poster, v.name, Modifier.fillMaxWidth().height(440.dp))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.RowGap)) {
            item { Header(v, playFocus) }
            val eps = episodes
            if (v.kind == ContentKind.SERIES) {
                if (eps == null) {
                    item { Text("Carico gli episodi…", color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH)) }
                } else if (eps.isEmpty()) {
                    item { Text("Nessun episodio disponibile.", color = AppColors.TextSecondary, modifier = Modifier.padding(start = Spacing.ScreenH)) }
                } else {
                    val seasons = eps.map { it.season }.distinct().sorted()
                    val current = if (season in seasons) season else seasons.first()
                    if (seasons.size > 1) {
                        item {
                            LazyRow(
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Spacing.ScreenH),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(seasons) { s ->
                                    PillButton(if (s == current) "● Stagione $s" else "Stagione $s", null, onClick = { season = s }, onFocus = { season = s })
                                }
                            }
                        }
                    }
                    item(key = "season-$current") {
                        ContentRow("Stagione $current") {
                            items(eps.filter { it.season == current }, key = { it.id }) { e ->
                                WideCard(
                                    title = "${e.episode}. ${e.title.removePrefix(v.name).trim(' ', '-', '.', ':').ifBlank { "Episodio ${e.episode}" }}",
                                    subtitle = e.durationSec?.let { "${it / 60} min" },
                                    image = e.poster ?: v.poster, progress = null,
                                    focusKey = "ep/${e.id}", onClick = {},
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun Header(v: VodEntity, playFocus: FocusRequester) {
    Row(Modifier.padding(start = Spacing.ScreenH, top = 110.dp, end = Spacing.ScreenH), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.width(580.dp)) {
            Text(v.name, style = MaterialTheme.typography.displayMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            MetaLine(v.rating, listOfNotNull(v.year?.toString(), v.groupName, if (v.kind == ContentKind.SERIES) "Serie TV" else "Film"))
            Spacer(Modifier.height(12.dp))
            Text(
                v.plot ?: "Trama non disponibile: la recupereremo dai servizi di recensioni (Step 6).",
                style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Riproduci", Icons.Rounded.PlayArrow, onClick = {}, focusRequester = playFocus)
                PillButton("Trailer", Icons.Rounded.Movie, onClick = {})
                PillButton("La mia lista", Icons.Rounded.Add, onClick = {})
            }
        }
        Spacer(Modifier.weight(1f))
        RemoteImage(v.poster, 170.dp, 255.dp, Modifier.size(170.dp, 255.dp), radius = 18.dp)
    }
}

/** Episodi: dal database per le playlist M3U, dal server (get_series_info) per Xtream. */
private suspend fun loadEpisodes(app: com.iptvapp.tv.IptvApp, v: VodEntity): List<EpisodeEntity> {
    val local = app.db.content().episodes(v.id)
    if (local.isNotEmpty()) return local
    val src = app.settings.current().sources.firstOrNull { it.id == v.sourceId } ?: return emptyList()
    val login = when (src.kind) {
        SourceKind.XTREAM -> SourceUrls.XtreamLogin(src.url, src.username, src.password)
        SourceKind.M3U -> SourceUrls.detectXtream(src.url) ?: return emptyList()
    }
    return runCatching {
        val client = XtreamClient(app.http, login.server, login.username, login.password, src.userAgent)
        val root = client.seriesInfo(v.remoteId)
        val bySeason = root["episodes"] as? JsonObject ?: return@runCatching emptyList()
        val list = bySeason.entries.flatMap { (seasonKey, arr) ->
            (arr as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e ->
                val epId = e.str("id") ?: return@mapNotNull null
                val info = e["info"] as? JsonObject
                EpisodeEntity(
                    id = "${v.id}:$epId", seriesId = v.id,
                    season = e.int("season") ?: seasonKey.toIntOrNull() ?: 1,
                    episode = e.int("episode_num") ?: 0,
                    title = e.str("title") ?: "Episodio",
                    url = client.episodeUrl(epId, e.str("container_extension") ?: "mp4"),
                    poster = info?.str("movie_image"), plot = info?.str("plot"), durationSec = info?.int("duration_secs"),
                )
            }
        }.sortedWith(compareBy({ it.season }, { it.episode }))
        app.db.content().insertEpisodes(list) // cache: la prossima apertura è istantanea
        list
    }.getOrDefault(emptyList())
}
