package com.iptvapp.tv.ui.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.ViewTimeline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RadioButtonChecked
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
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
import com.iptvapp.tv.ui.components.Snowfall
import com.iptvapp.tv.ui.components.TopNav
import com.iptvapp.tv.ui.components.WideCard
import com.iptvapp.tv.ui.components.rememberVpnKey
import com.iptvapp.tv.ui.components.rememberVerticalPivot
import com.iptvapp.tv.ui.theme.Spacing
import com.iptvapp.tv.app
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang

val Sections by perLang { listOf(tr("Per te"), "Live TV", tr("Guida TV"), tr("Film"), tr("Serie TV"), tr("Catchup"), tr("Registrazioni")) }

/** Icone della barra in alto, nello stesso ordine di [Sections]. */
private val SectionIcons = listOf(
    Icons.Rounded.AutoAwesome,
    Icons.Rounded.LiveTv,
    Icons.Rounded.ViewTimeline,
    Icons.Rounded.Movie,
    Icons.Rounded.VideoLibrary,
    Icons.Rounded.History,
    Icons.Rounded.RadioButtonChecked,
)


@Composable
fun MainScreen(
    contentContext: ContentContext,
    onOpenItem: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlay: (String) -> Unit,
    onRestart: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onUpdate: () -> Unit = {},
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var shown by rememberSaveable { mutableIntStateOf(0) }
    val memory = rememberSaveable(saver = Saver(save = { it.last ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })) { FocusMemory() }
    // Un punto d'ingresso del fuoco per sezione: ogni sezione visitata resta composta (vedi sotto).
    val contentRequesters = remember { List(Sections.size) { FocusRequester() } }

    val tabRequesters = remember { List(Sections.size) { FocusRequester() } }
    val ctx = contentContext
    var navHasFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Il contenuto cambia solo quando il focus si ferma su una sezione, e a capsula della barra
    // ormai arrivata: cambiarlo a metà corsa la farebbe scattare.
    LaunchedEffect(selected) {
        if (selected != shown) {
            delay(500) // la capsula impiega 450 ms (TopNav)
            shown = selected
        }
    }

    // ▼ premuto prima che la pagina cambi: il fuoco finirebbe nella pagina vecchia, che un attimo dopo
    // si nasconde e se lo porta via. La pagina cambia subito e il fuoco entra appena c'è dove metterlo.
    var focusedSection by remember { mutableIntStateOf(-1) }
    var entering by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (focusedSection >= 0 && focusedSection != shown) entering = true }
    LaunchedEffect(entering, shown) {
        if (!entering) return@LaunchedEffect
        val until = System.nanoTime() + 4_000_000_000L
        while (focusedSection != shown && System.nanoTime() < until) {
            withFrameNanos { }
            runCatching { contentRequesters[shown].requestFocus() }
        }
        entering = false
    }

    // Primo avvio, o elemento da ripristinare non più presente: focus sulla sezione attiva.
    LaunchedEffect(Unit) {
        // Al ritorno da un dettaglio le righe si ricaricano dal database: si aspetta (al massimo 4 s)
        // che la card da ripristinare si prenda il focus, controllando a ogni fotogramma.
        val until = System.nanoTime() + 4_000_000_000L
        do withFrameNanos { } while (memory.pending != null && System.nanoTime() < until)
        if (memory.pending != null || memory.last == null) {
            memory.pending = null
            tabRequesters[selected].requestFocus()
        }
    }

    val listStates = Sections.indices.map { i -> key(i) { rememberSaveable(saver = LazyListState.Saver) { LazyListState() } } }
    val listState = listStates[shown]
    // Sezioni già visitate: restano composte ma nascoste (non misurate né disegnate). Tornandoci
    // non si ricostruisce nulla: niente ricomposizione, niente letture dal database, niente decodifica immagini.
    val visited = remember(ctx) { mutableStateListOf<Int>() }
    if (shown !in visited) visited.add(shown)
    // Preparazione in anticipo: quando non si tocca il telecomando da un po', le altre sezioni si
    // compongono e si misurano nascoste (dati, testi, immagini pronti), una alla volta.
    var lastKey by remember { mutableLongStateOf(System.nanoTime()) }
    val idle = LocalContext.current.app.idle
    LaunchedEffect(ctx) {
        for (i in listOf(SectionIndex.LIVE, SectionIndex.MOVIES, SectionIndex.SERIES, SectionIndex.GUIDE, SectionIndex.CATCHUP, SectionIndex.HOME)) {
            // Sotto il salvaschermo non si prepara nulla: la TV resta a riposo.
            while (System.nanoTime() - lastKey < 2_000_000_000L || idle.screensaver.value) delay(500)
            if (i !in visited) { visited.add(i); delay(1_500) }
        }
    }

    BackHandler(enabled = !navHasFocus || selected != 0) {
        if (!navHasFocus) {
            scope.launch { listState.animateScrollToItem(0) }
            tabRequesters[selected].requestFocus()
        } else {
            tabRequesters[0].requestFocus()
        }
    }

    val atTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 40 } }
    var immersive by remember { mutableStateOf(false) } // la guida chiede tutto lo schermo
    LaunchedEffect(shown) { if (shown != SectionIndex.GUIDE) immersive = false }
    val navAlpha by animateFloatAsState(if (navHasFocus || (atTop && !immersive)) 1f else 0f, tween(200), label = "navAlpha")

    CompositionLocalProvider(LocalFocusMemory provides memory) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { lastKey = System.nanoTime(); false }) {
            for (i in visited) key(i, ctx) {
                Box(
                    (if (i == shown) Modifier.fillMaxSize() else Modifier.fillMaxSize().hiddenSection())
                        .onFocusChanged { if (it.hasFocus) focusedSection = i else if (focusedSection == i) focusedSection = -1 },
                ) {
                    SectionContent(
                        index = i,
                        ctx = ctx,
                        listState = listStates[i],
                        onOpenItem = onOpenItem,
                        onOpenChannel = onOpenChannel,
                        onPlay = onPlay,
                        onRestart = onRestart,
                        onImmersive = { if (i == shown) immersive = it }, // le sezioni preparate in anticipo non toccano la barra
                        // Nella guida il ▼ dalla barra punta dritto alla categoria attiva: niente ricerca per vicinanza.
                        guideEntry = contentRequesters[i],
                        modifier = if (i == SectionIndex.GUIDE) Modifier else Modifier.focusRequester(contentRequesters[i]).focusRestorer(),
                    )
                }
            }
            // Tema Natale: neve sopra il contenuto, sotto la barra. Non nella guida (anteprima video e
            // griglia fitta: lì ogni fotogramma in più si paga).
            if (com.iptvapp.tv.ui.theme.LocalPalette.current.festive) {
                Snowfall(running = shown != SectionIndex.GUIDE && !idle.screensaver.value)
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(Spacing.TopBarHeight + 24.dp)
                    .graphicsLayer { alpha = navAlpha }
                    .background(topScrim()),
            )
            val vpn = rememberVpnKey()
            val whatsNew = androidx.compose.ui.platform.LocalContext.current.app.whatsNew
            val offerNews by whatsNew.offer.collectAsState()
            val notes by whatsNew.notes.collectAsState()
            var readingNews by remember { mutableStateOf(false) }
            if (readingNews) com.iptvapp.tv.ui.components.WhatsNewDialog(com.iptvapp.tv.BuildConfig.VERSION_NAME, notes.orEmpty()) {
                // La pillola sparisce: prima si sposta il fuoco, altrimenti andrebbe perso.
                runCatching { tabRequesters[selected].requestFocus() }
                readingNews = false
                whatsNew.markSeen()
            }
            TopNav(
                sections = Sections,
                icons = SectionIcons,
                selected = selected,
                tabRequesters = tabRequesters,
                onSelect = { selected = it },
                onSearch = onSearch,
                onSettings = onSettings,
                contentRequester = contentRequesters[shown],
                onUpdate = onUpdate.takeIf { updateShown() },
                onWhatsNew = { readingNews = true }.takeIf { offerNews && notes != null },
                vpnOn = vpn?.on,
                onVpn = { vpn?.toggle() },
                modifier = Modifier
                    .graphicsLayer { alpha = navAlpha }
                    .onFocusChanged { navHasFocus = it.hasFocus }
                    .onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val down = it.key == Key.DirectionDown
                        if (down && selected != shown) { shown = selected; entering = true }
                        else if (!down) entering = false // si è mosso altrove: non gli si toglie il fuoco
                        down && entering
                    },
            )
        }

    }
}

/**
 * Sezione nascosta: il contenuto si misura (così le righe e le immagini sono pronte) ma non si
 * posiziona, quindi non si disegna e non può prendere il fuoco. La composizione resta viva per il ritorno.
 */
private fun Modifier.hiddenSection() = layout { measurable, constraints ->
    measurable.measure(constraints)
    layout(constraints.maxWidth, constraints.maxHeight) {}
}

/** Velatura dietro la barra in alto: scura sui temi scuri, chiara sul tema chiaro. */
@Composable
private fun topScrim(): Brush {
    val p = com.iptvapp.tv.ui.theme.LocalPalette.current
    return remember(p) {
        Brush.verticalGradient(listOf((if (p.isLight) p.background.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.55f)), Color.Transparent))
    }
}

/** C'è una versione nuova da installare (anche se l'avviso è stato rimandato). */
@Composable
private fun updateShown(): Boolean {
    val st by androidx.compose.ui.platform.LocalContext.current.app.updater.state.collectAsState()
    return when (st) {
        is com.iptvapp.tv.data.update.Updater.State.Available, is com.iptvapp.tv.data.update.Updater.State.Downloading,
        is com.iptvapp.tv.data.update.Updater.State.Ready, is com.iptvapp.tv.data.update.Updater.State.Installing -> true
        is com.iptvapp.tv.data.update.Updater.State.Error -> (st as com.iptvapp.tv.data.update.Updater.State.Error).info != null
        else -> false
    }
}
