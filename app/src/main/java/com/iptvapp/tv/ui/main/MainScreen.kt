package com.iptvapp.tv.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.iptvapp.tv.ui.components.ChannelCard
import com.iptvapp.tv.ui.components.ContentRow
import com.iptvapp.tv.ui.components.FeaturedHero
import com.iptvapp.tv.ui.components.FocusMemory
import com.iptvapp.tv.ui.components.LocalFocusMemory
import com.iptvapp.tv.ui.components.PosterCard
import com.iptvapp.tv.ui.components.TopNav
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.components.rememberVerticalPivot
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val Sections = listOf("Per te", "Live TV", "Guida TV", "Film", "Serie TV", "Catchup")

private val TopScrim = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))

@Composable
fun MainScreen(
    contentContext: ContentContext,
    onOpenItem: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlay: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var shown by rememberSaveable { mutableIntStateOf(0) }
    val memory = rememberSaveable(saver = Saver(save = { it.last ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })) { FocusMemory() }
    val contentRequester = remember { FocusRequester() }

    val tabRequesters = remember { List(Sections.size) { FocusRequester() } }
    val ctx = contentContext
    var navHasFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Il contenuto cambia solo quando il focus si ferma su una sezione.
    LaunchedEffect(selected) {
        if (selected != shown) {
            delay(250)
            shown = selected
        }
    }

    // Primo avvio, o elemento da ripristinare non più presente: focus sulla sezione attiva.
    LaunchedEffect(Unit) {
        // Al ritorno da un dettaglio le righe si ricaricano dal database: si aspetta (al massimo 1,5 s)
        // che la card da ripristinare si prenda il focus, controllando a ogni fotogramma.
        val until = System.nanoTime() + 1_500_000_000L
        do withFrameNanos { } while (memory.pending != null && System.nanoTime() < until)
        if (memory.pending != null || memory.last == null) {
            memory.pending = null
            tabRequesters[selected].requestFocus()
        }
    }

    val listState = key(shown) { rememberSaveable(saver = LazyListState.Saver) { LazyListState() } }

    BackHandler(enabled = !navHasFocus || selected != 0) {
        if (!navHasFocus) {
            scope.launch { listState.animateScrollToItem(0) }
            tabRequesters[selected].requestFocus()
        } else {
            tabRequesters[0].requestFocus()
        }
    }

    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 40 } }
    var immersive by remember { mutableStateOf(false) } // la guida chiede tutto lo schermo
    val navAlpha by animateFloatAsState(if (navHasFocus || (atTop && !immersive)) 1f else 0f, tween(200), label = "navAlpha")

    CompositionLocalProvider(LocalFocusMemory provides memory) {
        Box(Modifier.fillMaxSize()) {
            key(shown, ctx) {
                SectionContent(
                    index = shown,
                    ctx = ctx,
                    listState = listState,
                    onOpenItem = onOpenItem,
                    onOpenChannel = onOpenChannel,
                    onPlay = onPlay,
                    onImmersive = { immersive = it },
                    modifier = Modifier.focusRequester(contentRequester).focusRestorer(),
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(Spacing.TopBarHeight + 24.dp)
                    .graphicsLayer { alpha = navAlpha }
                    .background(TopScrim),
            )
            TopNav(
                sections = Sections,
                selected = selected,
                tabRequesters = tabRequesters,
                onSelect = { selected = it },
                onSearch = onSearch,
                onSettings = onSettings,
                contentRequester = contentRequester,
                modifier = Modifier
                    .graphicsLayer { alpha = navAlpha }
                    .onFocusChanged { navHasFocus = it.hasFocus },
            )
        }
    }
}

