package com.iptvapp.tv.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Tune
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.rec.RecStatus
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.user.HistoryEntity
import com.iptvapp.tv.player.PlayStatus
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.ProgressLine
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.player.Catchup
import com.iptvapp.tv.ui.catchup.LocalCatchupNav
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.groupTitle

private enum class LiveOverlay { None, Banner, Channels, History, Options }

private class LiveStart(val source: Source?, val channel: ChannelEntity)

@Composable
fun LivePlayerScreen(channelId: String, onExit: () -> Unit) {
    val app = LocalContext.current.app
    val start by produceState<LiveStart?>(null, channelId) {
        val ch = app.db.content().channel(channelId)
        if (ch == null) { onExit(); return@produceState }
        value = LiveStart(app.settings.current().sources.firstOrNull { it.id == ch.sourceId }, ch)
    }
    val s = start
    if (s == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { Spinner() }
        return
    }
    LivePlayer(s.source, s.channel)
}

@Composable
private fun LivePlayer(source: Source?, startChannel: ChannelEntity) {
    val app = LocalContext.current.app
    val dao = app.db.content()
    val scope = rememberCoroutineScope()
    val session = rememberPlaybackSession(live = true, userAgent = source?.userAgent)

    /** Canale mostrato nel banner: durante lo zapping cambia subito, il flusso lo segue dopo una pausa. */
    var current by remember { mutableStateOf(startChannel) }
    var list by remember { mutableStateOf(listOf(startChannel)) }
    var overlay by remember { mutableStateOf(LiveOverlay.Banner) }
    var bannerTick by remember { mutableIntStateOf(0) }
    var digits by remember { mutableStateOf("") }
    var digitsMiss by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(AspectMode.Fit) }
    var firstPlay by remember { mutableStateOf(true) }
    /** Canale davvero avviato: se nel frattempo se n'è scelto un altro, al ritorno parte solo quello nuovo. */
    var playedId by remember { mutableStateOf<String?>(null) }
    val rootFocus = remember { FocusRequester() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Elenco per lo zapping: il gruppo del canale corrente, nell'ordine scelto.
    LaunchedEffect(current.groupName) {
        val s = app.settingsState.value
        list = s.sortChannels(dao.channelsInGroup(current.sourceId, current.groupName).filter { it.id == current.id || s.isChannelVisible(it.id, it.name) }, { it.id }, { it.groupName })
            .ifEmpty { listOf(current) }
    }
    // Programma in onda e successivo, aggiornati a ogni cambio canale e ogni minuto.
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); minute++ } }
    val nowNext by produceState<List<ChannelProgramme>>(emptyList(), current.id, minute) {
        value = app.epgDb.epg().upcoming(current.id, System.currentTimeMillis())
    }

    // Il flusso parte 300 ms dopo l'ultimo tasto: si può scorrere veloce senza aprire ogni canale.
    LaunchedEffect(current.id) {
        if (!firstPlay) delay(300)
        // Mai avviare un canale con l'app in background (Home premuto subito dopo un cambio canale).
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
        firstPlay = false
        playedId = current.id
        session.play(MediaItem.fromUri(current.url))
        val ch = current
        app.userDb.user().upsertHistory(HistoryEntity(ch.id, ch.name, ch.number, ch.logo, System.currentTimeMillis()))
    }

    // Il banner si nasconde da solo dopo qualche secondo.
    LaunchedEffect(overlay, bannerTick) {
        if (overlay == LiveOverlay.Banner) { delay(5_000); overlay = LiveOverlay.None }
    }
    // Inserimento numero canale: si conferma da solo dopo 1,5 s.
    LaunchedEffect(digits) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(1_500)
        val ch = dao.channelByNumber(current.sourceId, digits.toInt())
        if (ch != null) { current = ch; overlay = LiveOverlay.Banner; bannerTick++; digits = "" } else { digitsMiss = true; delay(1_200); digits = ""; digitsMiss = false }
    }
    // Chiuso un pannello, i tasti tornano al player.
    LaunchedEffect(overlay) {
        if (overlay == LiveOverlay.None || overlay == LiveOverlay.Banner) { awaitFrame(); runCatching { rootFocus.requestFocus() } }
    }
    // App in background: si ferma il flusso (non occupa banda né una connessione del provider); al ritorno riparte.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (playedId == current.id) session.retry() }

    BackHandler(enabled = overlay != LiveOverlay.None || digits.isNotEmpty()) {
        digits = ""
        overlay = LiveOverlay.None
    }

    val catchupNav = LocalCatchupNav.current
    /** Il programma in onda, se si può rivedere dall'inizio. */
    fun restartable(): ChannelProgramme? {
        val t = System.currentTimeMillis()
        return nowNext.firstOrNull()?.takeIf { it.start <= t && it.stop > t && Catchup.isAvailable(current, it.start, t) }
    }
    val recState by app.recordings.state.collectAsState()
    val recording = recState.items.firstOrNull { it.channelId == current.id && it.status == RecStatus.RECORDING }
    var recNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recNotice) { if (recNotice != null) { delay(4_000); recNotice = null } }
    val liveActions = buildList<Pair<String, () -> Unit>> {
        restartable()?.let { p -> add(tr("⟲  Ricomincia dall'inizio ({0})", p.title) to { catchupNav.play(current.id, p.start, p.stop) }) }
        if (current.catchupDays > 0) add(tr("↺  Programmi precedenti") to { catchupNav.channel(current.id) })
        val fav = app.settingsState.value.isFavorite(current.id)
        add((if (fav) tr("☆  Togli dai preferiti") else tr("★  Aggiungi ai preferiti")) to {
            val ch = current
            scope.launch { app.settings.setFavorite(ch.id, !fav); recNotice = if (fav) tr("{0} tolto dai preferiti", ch.name) else tr("{0} aggiunto ai preferiti", ch.name) }
        })
        // Registra per ultima: con un doppio OK sul banner non deve partire per sbaglio.
        if (recording != null) add(tr("■  Ferma la registrazione") to { scope.launch { app.recordings.cancel(recording.id); recNotice = tr("Registrazione fermata: quanto registrato è sulla share") } })
        else add(tr("●  Registra") + (nowNext.firstOrNull()?.takeIf { it.start <= System.currentTimeMillis() }?.let { tr(" fino alle {0}", SimpleDateFormat("HH:mm", Lang.locale).format(Date(it.stop))) } ?: tr(" (un'ora)")) to {
            val ch = current
            // Se i flussi non bastano per guardare e registrare insieme, compare la domanda se chiudere il video.
            scope.launch { recNotice = app.recordings.recordNow(ch) }
        })
    }

    fun zap(step: Int) {
        if (list.size < 2) return
        val i = list.indexOfFirst { it.id == current.id }
        current = list[(i + step).mod(list.size)]
        overlay = LiveOverlay.Banner
        bannerTick++
    }

    val touch = LocalTouchUi.current
    Box(
        Modifier
            .fillMaxSize()
            .videoTouch(
                touch,
                onTap = {
                    when {
                        session.status is PlayStatus.Failed && overlay == LiveOverlay.None -> session.retry()
                        overlay == LiveOverlay.None -> { overlay = LiveOverlay.Banner; bannerTick++ }
                        else -> overlay = LiveOverlay.None
                    }
                },
                onVerticalSwipe = { zap(it) },
            )
            .focusRequester(rootFocus)
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                // Con un pannello aperto le frecce spostano il fuoco nel pannello, non cambiano canale.
                val panelOpen = overlay == LiveOverlay.Channels || overlay == LiveOverlay.History || overlay == LiveOverlay.Options
                if (panelOpen && ev.key in PanelKeys) return@onKeyEvent false
                digitOf(ev.key.nativeKeyCode)?.let { d ->
                    if (digits.length < 4) digits += d
                    return@onKeyEvent true
                }
                when (ev.key) {
                    Key.DirectionUp, Key.ChannelUp -> { zap(+1); true }
                    Key.DirectionDown, Key.ChannelDown -> { zap(-1); true }
                    Key.DirectionLeft, Key.Guide -> { overlay = LiveOverlay.Channels; true }
                    Key.DirectionRight -> { overlay = LiveOverlay.History; true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        when {
                            session.status is PlayStatus.Failed -> session.retry()
                            overlay == LiveOverlay.Banner -> overlay = LiveOverlay.Options
                            else -> { overlay = LiveOverlay.Banner; bannerTick++ }
                        }
                        true
                    }
                    Key.Info -> { overlay = LiveOverlay.Banner; bannerTick++; true }
                    Key.MediaRewind -> { restartable()?.let { p -> catchupNav.play(current.id, p.start, p.stop) }; true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        VideoSurface(session.player, aspect)

        when (val st = session.status) {
            PlayStatus.Loading, PlayStatus.Buffering -> Spinner(Modifier.align(Alignment.Center))
            is PlayStatus.Reconnecting -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Spacer(Modifier.height(14.dp))
                Text(tr("Riconnessione in corso… (tentativo {0})", st.attempt), color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(st.reason, color = AppColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            is PlayStatus.Failed -> CenterMessage(tr("Canale non disponibile"), st.message + if (touch) tr("\nTocca per riprovare, scorri in alto o in basso per cambiare canale.") else tr("\nPremi OK per riprovare, ▲▼ per cambiare canale."))
            else -> Unit
        }

        AnimatedVisibility(
            visible = overlay == LiveOverlay.Banner, enter = fadeIn(tween(150)), exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ChannelBanner(
                current, list, session.videoInfo, nowNext,
                touch = if (!touch) null else listOf(
                    TouchAction(Icons.Rounded.KeyboardArrowUp, tr("Canale +")) { zap(+1) },
                    TouchAction(Icons.Rounded.KeyboardArrowDown, tr("Canale −")) { zap(-1) },
                    TouchAction(Icons.Rounded.List, tr("Canali")) { overlay = LiveOverlay.Channels },
                    TouchAction(Icons.Rounded.History, tr("Recenti")) { overlay = LiveOverlay.History },
                    TouchAction(Icons.Rounded.Tune, tr("Opzioni")) { overlay = LiveOverlay.Options },
                ),
            )
        }

        if (digits.isNotEmpty()) NumberEntry(digits, digitsMiss, Modifier.align(Alignment.TopEnd).padding(36.dp))
        if (recording != null && digits.isEmpty()) Text(
            "● REC", style = MaterialTheme.typography.titleMedium, color = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(36.dp).background(AppColors.Live, AppShapes.Small).padding(horizontal = 12.dp, vertical = 4.dp),
        )
        recNotice?.let {
            Text(
                it, style = MaterialTheme.typography.titleSmall, color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 36.dp, start = 120.dp, end = 120.dp).background(Color.Black.copy(alpha = 0.8f), AppShapes.Card).padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }

        when (overlay) {
            LiveOverlay.Channels -> ChannelListPanel(current.sourceId, current, onPick = { ch ->
                current = ch
                overlay = LiveOverlay.Banner
                bannerTick++
            })
            LiveOverlay.History -> HistoryPanel(current.id, modifier = Modifier.align(Alignment.CenterEnd), onPick = { id ->
                scope.launch {
                    dao.channel(id)?.let { current = it }
                    overlay = LiveOverlay.Banner
                    bannerTick++
                }
            })
            LiveOverlay.Options -> OptionsPanel(session, aspect, onAspect = { aspect = it }, modifier = Modifier.align(Alignment.CenterEnd), actions = liveActions)
            else -> Unit
        }
    }
}

private val BannerScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))

/** Banner in basso: logo, numero, nome, gruppo, formato video e ora. */
@Composable
private fun ChannelBanner(ch: ChannelEntity, list: List<ChannelEntity>, videoInfo: String?, nowNext: List<ChannelProgramme>, touch: List<TouchAction>? = null) {
    val favorite = LocalContext.current.app.settingsState.collectAsState().value.isFavorite(ch.id)
    val clock = remember { SimpleDateFormat("HH:mm", Lang.locale) }
    val pos = list.indexOfFirst { it.id == ch.id }
    val t = System.currentTimeMillis()
    val on = nowNext.firstOrNull()?.takeIf { it.start <= t }
    val next = if (on != null) nowNext.getOrNull(1) else nowNext.firstOrNull()
    val extra = if (touch != null) 70.dp else 0.dp
    Box(Modifier.fillMaxWidth().height((if (on != null || next != null) 330.dp else 260.dp) + extra).background(BannerScrim), contentAlignment = Alignment.BottomStart) {
        Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(150.dp, 96.dp).background(Color.White.copy(alpha = 0.1f), AppShapes.Card), contentAlignment = Alignment.Center) {
                if (ch.logo.isNullOrBlank()) Text(ch.name.take(3).uppercase(), style = MaterialTheme.typography.headlineSmall, color = AppColors.TextSecondary)
                RemoteImage(ch.logo, 130.dp, 80.dp, Modifier.size(130.dp, 80.dp), contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (ch.number > 0) Text("${ch.number}", style = MaterialTheme.typography.headlineMedium, color = AppColors.Primary)
                    Text(ch.name, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip("LIVE", AppColors.Live)
                    if (videoInfo != null) Chip(videoInfo, Color.White.copy(alpha = 0.16f))
                    if (ch.catchupDays > 0) Chip(tr("Catchup {0} gg", ch.catchupDays), Color.White.copy(alpha = 0.16f))
                    if (favorite) Chip(tr("★ Preferito"), Color.White.copy(alpha = 0.16f))
                    Text(
                        groupTitle(ch.groupName) + if (pos >= 0 && list.size > 1) tr("  ·  {0} di {1}", pos + 1, list.size) else "",
                        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                    )
                }
                if (on != null) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(on.title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text("${clock.format(Date(on.start))} – ${clock.format(Date(on.stop))}", style = MaterialTheme.typography.titleSmall, color = AppColors.TextSecondary)
                    }
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(on.progress(t), Modifier.width(520.dp))
                }
                if (next != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Dopo  {0}  {1}", clock.format(Date(next.start)), next.title), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(8.dp))
                if (touch != null) TouchButtons(touch, Modifier.padding(top = 6.dp))
                else Text(tr("▲▼ cambia canale   ◀ elenco canali   ▶ recenti   OK opzioni"), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary)
            }
            Text(clock.format(Date()), style = MaterialTheme.typography.headlineSmall, color = Color.White)
        }
    }
}

@Composable
private fun Chip(text: String, bg: Color) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Color.White,
        modifier = Modifier.background(bg, AppShapes.Small).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun NumberEntry(digits: String, miss: Boolean, modifier: Modifier) {
    Column(modifier.background(Color.Black.copy(alpha = 0.75f), AppShapes.Card).padding(horizontal = 22.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
        Text(digits, style = MaterialTheme.typography.displaySmall, color = if (miss) AppColors.Live else Color.White)
        if (miss) Text(tr("Nessun canale"), style = MaterialTheme.typography.labelMedium, color = AppColors.TextSecondary)
    }
}
