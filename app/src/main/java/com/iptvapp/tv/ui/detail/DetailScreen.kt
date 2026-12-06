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
import androidx.compose.material.icons.rounded.Replay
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
import com.iptvapp.tv.data.source.loadEpisodes
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.ui.player.formatTime
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.iptvapp.tv.ui.components.Backdrop
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.MetaLine
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame

/** Scheda di un film o di una serie. Voti esterni, cast e trailer arriveranno allo Step 6. */
@Composable
fun DetailScreen(id: String, onPlay: (id: String, startMs: Long) -> Unit) {
    val app = LocalContext.current.app
    val item by produceState<VodEntity?>(null, id) { value = app.db.content().vod(id) }
    val v = item ?: return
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

    Box(Modifier.fillMaxSize()) {
        Backdrop(v.poster, v.name, Modifier.fillMaxWidth().height(440.dp))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.RowGap)) {
            item { Header(v, playFocus, playLabel(v, episodes, progress), progress[v.id], onPlay) }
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
                                    image = e.poster ?: v.poster,
                                    progress = progress[e.id]?.let { p -> if (p.finished) 1f else p.fraction },
                                    focusKey = "ep/${e.id}", onClick = { onPlay(e.id, -1) },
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
private fun Header(v: VodEntity, playFocus: FocusRequester, playText: String, movieProgress: ProgressEntity?, onPlay: (String, Long) -> Unit) {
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
                val resume = movieProgress?.takeIf { !it.finished && it.positionMs > 30_000 }
                // Serie: il player sceglie l'episodio (ultimo iniziato o successivo). Film: riprende dal punto salvato.
                PillButton(playText, Icons.Rounded.PlayArrow, onClick = { onPlay(v.id, if (v.kind == ContentKind.SERIES || resume != null) -1 else 0) }, focusRequester = playFocus)
                if (resume != null) PillButton("Dall'inizio", Icons.Rounded.Replay, onClick = { onPlay(v.id, 0) })
                PillButton("Trailer", Icons.Rounded.Movie, onClick = {})
                PillButton("La mia lista", Icons.Rounded.Add, onClick = {})
            }
        }
        Spacer(Modifier.weight(1f))
        RemoteImage(v.poster, 170.dp, 255.dp, Modifier.size(170.dp, 255.dp), radius = 18.dp)
    }
}


/** Testo del pulsante principale: "Riproduci", "Riprendi (12:34)" o "Riprendi S1 E3". */
private fun playLabel(v: VodEntity, episodes: List<EpisodeEntity>?, progress: Map<String, ProgressEntity>): String {
    if (v.kind != ContentKind.SERIES) {
        val p = progress[v.id]?.takeIf { !it.finished && it.positionMs > 30_000 } ?: return "Riproduci"
        return "Riprendi da ${formatTime(p.positionMs)}"
    }
    val eps = episodes ?: return "Riproduci"
    val last = progress.values.maxByOrNull { it.updatedAt } ?: return "Riproduci S1 E1".takeIf { eps.firstOrNull()?.let { it.season == 1 && it.episode == 1 } == true } ?: "Riproduci"
    val i = eps.indexOfFirst { it.id == last.itemId }
    if (i < 0) return "Riproduci"
    val e = if (last.finished) eps.getOrNull(i + 1) ?: eps[i] else eps[i]
    return (if (last.finished) "Riproduci" else "Riprendi") + " S${e.season} E${e.episode}"
}
