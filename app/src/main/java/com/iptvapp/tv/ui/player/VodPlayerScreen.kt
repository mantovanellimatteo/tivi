package com.iptvapp.tv.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.app
import com.iptvapp.tv.data.user.ProgressEntity
import com.iptvapp.tv.player.PlayStatus
import com.iptvapp.tv.player.PlaybackSession
import com.iptvapp.tv.player.VodItem
import com.iptvapp.tv.player.VodItems
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.liquidGlass
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

@Composable
fun VodPlayerScreen(id: String, startMs: Long, onExit: () -> Unit) {
    val app = LocalContext.current.app
    val loaded by produceState<Pair<VodItem, String?>?>(null, id) {
        val item = VodItems.resolve(app, id, startMs)
        if (item == null) { onExit(); return@produceState }
        value = item to app.settings.current().sources.firstOrNull { it.id == item.sourceId }?.userAgent
    }
    val l = loaded
    if (l == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { Spinner() }
        return
    }
    VodPlayer(l.first, l.second, onExit)
}

/** Salva il punto di visione (fuori dalla composizione: deve completarsi anche uscendo). */
private fun saveProgress(app: IptvApp, item: VodItem, player: ExoPlayer, ended: Boolean = false) {
    val dur = player.duration
    if (dur == C.TIME_UNSET || dur <= 0) return
    val pos = if (ended) dur else player.currentPosition
    if (pos < 5_000 && !ended) return // aperto e chiuso subito: non conta
    val p = ProgressEntity(
        itemId = item.id, kind = item.kind, title = item.title, subtitle = item.subtitle, image = item.image,
        parentId = item.parentId, positionMs = pos, durationMs = dur, updatedAt = System.currentTimeMillis(),
        finished = ended || pos >= dur * VodItems.FINISHED_FRACTION,
    )
    android.util.Log.i(PlaybackSession.TAG, "Punto salvato ${item.id}: ${formatTime(pos)} / ${formatTime(dur)}${if (p.finished) " (visto)" else ""}")
    app.appScope.launch { app.userDb.user().upsertProgress(p) }
}

@Composable
private fun VodPlayer(initial: VodItem, userAgent: String?, onExit: () -> Unit) {
    val app = LocalContext.current.app
    var item by remember { mutableStateOf(initial) }
    val session = rememberPlaybackSession(live = false, userAgent = userAgent, beforeRelease = { saveProgress(app, item, it) })
    val player = session.player

    var controls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf(false) }
    /** ▼ in una serie: stagioni ed episodi (da lì anche audio, sottotitoli e formato). */
    var episodes by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(AspectMode.Fit) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(initial.startMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var seekTarget by remember { mutableStateOf<Long?>(null) }
    var seekPresses by remember { mutableIntStateOf(0) }
    var nextUp by remember { mutableStateOf<VodItem?>(null) }
    var countdown by remember { mutableIntStateOf(0) }
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(item.id) {
        nextUp = null
        session.play(MediaItem.fromUri(item.url), item.startMs)
        // Salvataggio periodico: anche uno spegnimento brusco perde al massimo 10 s.
        while (true) {
            delay(10_000)
            if (player.isPlaying) saveProgress(app, item, player)
        }
    }

    // Stato play/pausa e posizione: letti solo mentre i comandi sono visibili (niente lavoro a vuoto).
    LaunchedEffect(Unit) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying || player.playWhenReady }
        }
        player.addListener(l)
    }
    LaunchedEffect(controls, seekTarget) {
        while (controls) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
            delay(500)
        }
    }
    // Nascondi i comandi dopo 4 s se il video scorre.
    LaunchedEffect(controls, interaction, playing, options, episodes) {
        if (controls && playing && !options && !episodes && seekTarget == null) { delay(4_000); controls = false }
    }
    // Ricerca con accumulo: ogni pressione sposta il punto, il salto avviene a dita ferme.
    LaunchedEffect(seekTarget) {
        val t = seekTarget ?: return@LaunchedEffect
        delay(700)
        android.util.Log.i(PlaybackSession.TAG, "Salto a ${formatTime(t)}")
        player.seekTo(t)
        position = t
        seekTarget = null
        seekPresses = 0
    }
    // Fine: salva come visto; per le serie propone il prossimo episodio con un conto alla rovescia.
    LaunchedEffect(session.status) {
        if (session.status != PlayStatus.Ended) return@LaunchedEffect
        saveProgress(app, item, player, ended = true)
        val next = VodItems.next(app, item)
        if (next == null) { onExit(); return@LaunchedEffect }
        nextUp = next
        for (s in 10 downTo 1) { countdown = s; delay(1_000) }
        item = next
    }
    LaunchedEffect(options, episodes) { if (!options && !episodes) { awaitFrame(); runCatching { rootFocus.requestFocus() } } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        saveProgress(app, item, player)
        session.pauseInBackground()
        controls = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { session.foreground() }

    BackHandler(enabled = options || episodes || nextUp != null || (controls && playing)) {
        when {
            options -> options = false
            episodes -> episodes = false
            nextUp != null -> onExit()
            else -> controls = false
        }
    }

    fun show() { controls = true; interaction++ }
    fun seekBy(dir: Int) {
        val base = seekTarget ?: player.currentPosition
        seekPresses++
        val step = when { seekPresses > 15 -> 60_000L; seekPresses > 6 -> 30_000L; else -> 10_000L }
        val max = (player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE) - 1_000
        seekTarget = (base + dir * step).coerceIn(0, max.coerceAtLeast(0))
        show()
    }
    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        playing = player.playWhenReady
        show()
    }

    val touch = LocalTouchUi.current
    Box(
        Modifier
            .fillMaxSize()
            .videoTouch(
                touch,
                onTap = {
                    val n = nextUp
                    when {
                        n != null -> item = n
                        options -> options = false
                        episodes -> episodes = false
                        session.status is PlayStatus.Failed -> session.retry()
                        controls -> controls = false
                        else -> show()
                    }
                },
                onDoubleTapSide = { seekBy(it) },
            )
            .focusRequester(rootFocus)
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                if ((options || episodes) && ev.key in PanelKeys) return@onKeyEvent false // le frecce restano nel pannello aperto
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        val n = nextUp
                        when {
                            n != null -> item = n
                            session.status is PlayStatus.Failed -> session.retry()
                            else -> togglePlay()
                        }
                        true
                    }
                    Key.MediaPlay -> { player.play(); show(); true }
                    Key.MediaPause -> { player.pause(); show(); true }
                    Key.DirectionLeft, Key.MediaRewind -> { seekBy(-1); true }
                    Key.DirectionRight, Key.MediaFastForward -> { seekBy(+1); true }
                    Key.DirectionDown -> {
                        when {
                            !controls -> show()
                            item.parentId != null -> episodes = true
                            else -> options = true
                        }
                        true
                    }
                    Key.DirectionUp, Key.Info -> { show(); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        VideoSurface(player, aspect)

        when (val st = session.status) {
            PlayStatus.Loading, PlayStatus.Buffering -> if (seekTarget == null) Spinner(Modifier.align(Alignment.Center))
            is PlayStatus.Reconnecting -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner()
                Spacer(Modifier.height(14.dp))
                Text(tr("Riconnessione in corso… (tentativo {0})", st.attempt), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            is PlayStatus.Failed -> CenterMessage(tr("Impossibile riprodurre"), st.message + if (touch) tr("\nTocca per riprovare.") else tr("\nPremi OK per riprovare."))
            else -> Unit
        }

        AnimatedVisibility(
            visible = controls && !options && !episodes && nextUp == null, enter = fadeIn(tween(150)), exit = fadeOut(tween(300)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Controls(
                item, playing, seekTarget ?: position, seekTarget != null, duration,
                touch = if (!touch) null else VodTouch(
                    playPause = { togglePlay() },
                    seekBy = { seekBy(it) },
                    seekTo = { f -> if (duration > 0) { seekTarget = (f * duration).toLong().coerceIn(0, duration - 1_000); show() } },
                    options = { options = true },
                    episodes = if (item.parentId != null) ({ episodes = true }) else null,
                ),
            )
        }

        nextUp?.let { NextUpCard(it, countdown, Modifier.align(Alignment.BottomEnd).padding(48.dp)) }

        if (episodes) item.parentId?.let { seriesId ->
            EpisodesPanel(
                seriesId, item.id,
                onPick = { id ->
                    episodes = false
                    if (id == item.id) return@EpisodesPanel
                    saveProgress(app, item, player)
                    app.appScope.launch { VodItems.resolve(app, id, -1)?.let { item = it } }
                },
                onOptions = { episodes = false; options = true },
            )
        }
        if (options) OptionsPanel(session, aspect, onAspect = { aspect = it }, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

private val ControlsScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))

/** Comandi a tocco del lettore (solo su telefono e tablet). */
private class VodTouch(val playPause: () -> Unit, val seekBy: (Int) -> Unit, val seekTo: (Float) -> Unit, val options: () -> Unit, val episodes: (() -> Unit)? = null)

@Composable
private fun Controls(item: VodItem, playing: Boolean, position: Long, seeking: Boolean, duration: Long, touch: VodTouch?) {
    Column(
        Modifier.fillMaxWidth().background(ControlsScrim).padding(start = 64.dp, end = 64.dp, top = 120.dp, bottom = 44.dp),
    ) {
        Text(item.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.subtitle != null) Text(item.subtitle, style = MaterialTheme.typography.titleMedium, color = AppColors.TextSecondary, maxLines = 1)
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(AppShapes.Pill).playCircle()
                    .then(if (touch != null) Modifier.clickable(onClick = touch.playPause) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = playTint(), modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(20.dp))
            SeekBar(if (duration > 0) position.toFloat() / duration else 0f, seeking, Modifier.weight(1f), onSeek = touch?.seekTo)
            Spacer(Modifier.width(20.dp))
            Text(
                formatTime(position) + "  /  " + (if (duration > 0) formatTime(duration) else "--:--"),
                style = MaterialTheme.typography.titleSmall, color = if (seeking) AppColors.Primary else Color.White,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (touch != null) TouchButtons(listOfNotNull(
            TouchAction(Icons.Rounded.Replay10, "−10 s") { touch.seekBy(-1) },
            TouchAction(Icons.Rounded.Forward10, "+10 s") { touch.seekBy(+1) },
            touch.episodes?.let { TouchAction(Icons.Rounded.VideoLibrary, tr("Episodi"), it) },
            TouchAction(Icons.Rounded.Tune, tr("Audio e sottotitoli"), touch.options),
        ))
        else Text(tr("◀ ▶ indietro/avanti   OK pausa   ▼ ") + if (item.parentId != null) tr("episodi, audio e sottotitoli") else tr("audio, sottotitoli e formato"), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary)
    }
}

/** Tondo di pausa e riproduzione (non è a fuoco: indica lo stato): col vetro è trasparente. */
@Composable
internal fun Modifier.playCircle() = if (com.iptvapp.tv.ui.theme.LocalPalette.current.glass) background(Color.White.copy(alpha = 0.28f)).liquidGlass(AppShapes.Pill) else background(AppColors.FocusFill)
@Composable
internal fun playTint() = if (com.iptvapp.tv.ui.theme.LocalPalette.current.glass) Color.White else AppColors.OnFocusFill

@Composable
internal fun SeekBar(fraction: Float, seeking: Boolean, modifier: Modifier, onSeek: ((Float) -> Unit)? = null) {
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val f = fraction.coerceIn(0f, 1f)
    val seek by rememberUpdatedState(onSeek)
    // Col tocco: si tocca o si trascina sulla barra (area più alta della barra disegnata).
    val touch = if (onSeek == null) Modifier else Modifier
        .pointerInput(Unit) { detectTapGestures { o -> seek?.invoke((o.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> seek?.invoke((change.position.x / size.width).coerceIn(0f, 1f)) } }
    val glass = com.iptvapp.tv.ui.theme.LocalPalette.current.glass
    Box(modifier.height(if (onSeek != null) 36.dp else 18.dp).then(touch).onSizeChanged { widthPx = it.width }, contentAlignment = Alignment.CenterStart) {
        if (glass) {
            // Vetro: barra alta e trasparente, la parte vista più chiara e una lineetta bianca dove si è arrivati.
            Box(Modifier.fillMaxWidth().height(12.dp).clip(AppShapes.Pill).background(Color.White.copy(alpha = 0.28f)).liquidGlass(AppShapes.Pill)) {
                Box(Modifier.fillMaxWidth(f).height(12.dp).background(Color.White.copy(alpha = if (seeking) 0.75f else 0.5f)))
            }
            Box(Modifier.offset(x = with(density) { (widthPx * f).toDp() } - 1.5.dp).size(3.dp, 18.dp).background(Color.White, AppShapes.Pill))
            return@Box
        }
        Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = 0.25f), AppShapes.Pill))
        Box(Modifier.fillMaxWidth(f).height(6.dp).background(if (seeking) AppColors.Primary else Color.White, AppShapes.Pill))
        val x = with(density) { (widthPx * f).toDp() } - 9.dp
        Box(Modifier.offset(x = x).size(18.dp).background(if (seeking) AppColors.Primary else Color.White, AppShapes.Pill))
    }
}

@Composable
private fun NextUpCard(next: VodItem, seconds: Int, modifier: Modifier) {
    Row(
        modifier.width(560.dp).background(Color.Black.copy(alpha = 0.85f), AppShapes.CardLarge).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(192.dp, 108.dp).background(AppColors.Surface, AppShapes.Card)) {
            RemoteImage(next.image, 192.dp, 108.dp, Modifier.fillMaxHeight().fillMaxWidth(), radius = 16.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(tr("Prossimo episodio tra {0} s", seconds), style = MaterialTheme.typography.labelLarge, color = AppColors.Primary)
            Text(next.subtitle ?: next.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(if (LocalTouchUi.current) tr("Tocca per iniziare ora · Indietro per uscire") else tr("OK per iniziare ora · Indietro per uscire"), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary)
        }
    }
}
