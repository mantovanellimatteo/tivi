package com.iptvapp.tv.ui.search

import com.iptvapp.tv.data.meta.TitleCleaner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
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
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.PosterCard
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

private class Results(val channels: List<ChannelEntity>, val movies: List<VodEntity>, val series: List<VodEntity>)

/** Ricerca unica su canali, film e serie della sorgente attiva. */
@Composable
fun SearchScreen(onOpenItem: (String) -> Unit, onOpenChannel: (String) -> Unit) {
    val app = LocalContext.current.app
    val query = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    var results by remember { mutableStateOf<Results?>(null) }
    LaunchedEffect(Unit) { awaitFrame(); focus.requestFocus() }
    LaunchedEffect(Unit) {
        snapshotFlow { query.text.toString().trim() }.collectLatest { q ->
            if (q.length < 2) { results = null; return@collectLatest }
            delay(300) // aspetta che si smetta di scrivere
            val src = app.settings.current().activeSource ?: return@collectLatest
            val dao = app.db.content()
            val s = app.settingsState.value
            results = Results(
                dao.searchChannels(src.id, q, 60).filter { s.isChannelVisible(it.id, it.name) && !s.isGroupHidden(ContentKind.LIVE, it.groupName) }.take(40),
                dao.searchVod(src.id, ContentKind.MOVIE, q, 60).filterNot { s.isGroupHidden(ContentKind.MOVIE, it.groupName) }.take(40),
                dao.searchVod(src.id, ContentKind.SERIES, q, 60).filterNot { s.isGroupHidden(ContentKind.SERIES, it.groupName) }.take(40),
            )
        }
    }
    val r = results
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = Spacing.ScreenV),
        verticalArrangement = Arrangement.spacedBy(Spacing.RowGap),
    ) {
        item {
            TvTextField(
                "Cerca", query, placeholder = "Canali, film, serie…", focusRequester = focus,
                modifier = Modifier.padding(horizontal = Spacing.ScreenH),
            )
        }
        when {
            r == null -> item {
                Text(
                    if (com.iptvapp.tv.ui.player.LocalTouchUi.current) "Scrivi almeno due lettere: tocca il campo per aprire la tastiera." else "Scrivi almeno due lettere. Premi OK per aprire la tastiera o usa il microfono del telecomando.",
                    style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.ScreenH),
                )
            }
            r.channels.isEmpty() && r.movies.isEmpty() && r.series.isEmpty() -> item {
                Text("Nessun risultato.", style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(horizontal = Spacing.ScreenH))
            }
            else -> {
                if (r.channels.isNotEmpty()) item(key = "c") {
                    ContentRow("Canali") {
                        items(r.channels, key = { it.id }) { ch ->
                            ChannelCard(ch.name, ch.number, ch.logo, ch.groupName, "s/${ch.id}", onClick = { onOpenChannel(ch.id) })
                        }
                    }
                }
                if (r.movies.isNotEmpty()) item(key = "m") {
                    ContentRow("Film") { items(r.movies, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { onOpenItem(v.id) }) } }
                }
                if (r.series.isNotEmpty()) item(key = "s") {
                    ContentRow("Serie TV") { items(r.series, key = { it.id }) { v -> PosterCard(TitleCleaner.display(v.name), v.poster, "s/${v.id}", onClick = { onOpenItem(v.id) }) } }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp)) }
    }
}
