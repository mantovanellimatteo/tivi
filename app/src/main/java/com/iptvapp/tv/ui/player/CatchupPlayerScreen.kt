package com.iptvapp.tv.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.LiveTv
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.player.Catchup
import com.iptvapp.tv.player.PlayStatus
import com.iptvapp.tv.player.PlaybackSession
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang

private class CatchupSetup(val channel: ChannelEntity, val userAgent: String?, val timezone: String?, val title: String?)

/**
 * Riproduce un programma già andato in onda. La posizione è "minuti dall'inizio del programma":
 * ogni salto apre un nuovo URL che parte dal minuto richiesto (i flussi timeshift .ts non sono navigabili).
 */
@Composable
fun CatchupPlayerScreen(channelId: String, start: Long, stop: Long, onExit: () -> Unit, onLive: (String) -> Unit) {
    val app = LocalContext.current.app
    val setup by produceState<CatchupSetup?>(null, channelId) {
        val ch = app.db.content().channel(channelId)
        if (ch == null) { onExit(); return@produceState }
        val src = app.settings.current().sources.firstOrNull { it.id == ch.sourceId }
        val tz = app.db.content().state(ch.sourceId)?.serverTimezone
        val title = app.epgDb.epg().at(ch.id, start + 1)?.title
        value = CatchupSetup(ch, src?.userAgent, tz, title)
    }
    val s = setup
    if (s == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { Spinner() }
        return
    }
    CatchupPlayer(s, start, stop, onExit, onLive)
}

private const val MIN = 60_000L

@Composable
private fun CatchupPlayer(setup: CatchupSetup, start: Long, stop: Long, onExit: () -> Unit, onLive: (String) -> Unit) {
    val ch = setup.channel
    val session = rememberPlaybackSession(live = false, userAgent = setup.userAgent)
    val player = session.player
    val length = (stop - start).coerceAtLeast(MIN)

    /** Inizio (ms dall'inizio del programma) dell'URL in riproduzione. */
    var base by remember { mutableLongStateOf(0L) }
    var controls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf(false) }
    var aspect by remember { mutableStateOf(AspectMode.Fit) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var seekTarget by remember { mutableStateOf<Long?>(null) }
    var seekPresses by remember { mutableIntStateOf(0) }
    var unavailable by remember { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }

    /** URL che parte da [offset] ms dopo l'inizio del programma (arrotondato al minuto, come vogliono i server). */
    fun itemAt(offset: Long): MediaItem? {
        val from = start + offset
        val aligned = from - Math.floorMod(from, MIN)
        val dur = ((stop - aligned + MIN - 1) / MIN).toInt() + 10 // margine per ritardi di messa in onda
        val url = Catchup.url(ch, aligned, dur.coerceAtLeast(5), setup.timezone) ?: return null
        base = aligned - start
        android.util.Log.i(PlaybackSession.TAG, "Catchup da ${formatTime(base)} (${durLabel(dur)})")
        return MediaItem.fromUri(url)
    }
    fun open(offset: Long) {
        val maxOffset = (System.currentTimeMillis() - start - 30_000).coerceAtLeast(0)
        val item = itemAt(offset.coerceIn(0, minOf(length - 5_000, maxOffset).coerceAtLeast(0)))
        if (item == null) { unavailable = true; return }
        session.play(item)
        position = base
    }

    LaunchedEffect(Unit) {
        // Dopo un errore si riapre dal minuto in corso (i server vogliono minuti interi). Se l'errore si
        // ripete nello stesso punto, ripartire ancora da lì creerebbe un giro infinito (stesso blocco
        // ripetuto ogni 30–40 s): si salta al minuto successivo.
        var lastFailAt = -1L
        session.resumeFactory = { rel ->
            val at = base + rel
            val again = lastFailAt >= 0 && kotlin.math.abs(at - lastFailAt) < 20_000
            lastFailAt = at
            val next = at + MIN - Math.floorMod(start + at, MIN)
            if (again && next < length - 5_000) {
                android.util.Log.i(PlaybackSession.TAG, "Errore di nuovo a ${formatTime(at)}: si salta al minuto successivo")
                itemAt(next)
            } else itemAt(at)
        }
        open(0)
    }
    LaunchedEffect(controls, seekTarget) {
        while (controls) {
            if (seekTarget == null) position = base + player.currentPosition
            playing = player.playWhenReady
            delay(500)
        }
    }
    LaunchedEffect(controls, interaction, playing, options) {
        if (controls && playing && !options && seekTarget == null) { delay(4_000); controls = false }
    }
    LaunchedEffect(seekTarget) {
        val t = seekTarget ?: return@LaunchedEffect
        delay(800)
        seekTarget = null
        seekPresses = 0
        open(t)
    }
    LaunchedEffect(session.status) { if (session.status == PlayStatus.Ended) onExit() }
    LaunchedEffect(options) { if (!options) { awaitFrame(); runCatching { rootFocus.requestFocus() } } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { session.pauseInBackground(); controls = true }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { session.foreground() }

    BackHandler(enabled = options || (controls && playing)) {
        if (options) options = false else controls = false
    }

    fun show() { controls = true; interaction++ }
    fun seekBy(dir: Int) {
        val cur = seekTarget ?: (base + player.currentPosition)
        seekPresses++
        val step = when { seekPresses > 12 -> 5 * MIN; seekPresses > 5 -> 2 * MIN; else -> 30_000L }
        var target = cur + dir * step
        // Il server parte solo da minuti interi: un salto avanti che resta nel minuto già aperto
        // ricomincerebbe da capo quel minuto (da 0:10, +30 s → si riparte da 0:00). Si va al minuto dopo.
        val minuteOf = { t: Long -> t - Math.floorMod(start + t, MIN) }
        if (dir > 0 && minuteOf(target) <= base) target = minuteOf(cur) + MIN
        seekTarget = target.coerceIn(0, length - 5_000)
        show()
    }
    fun togglePlay() {
        when {
            session.status is PlayStatus.Failed -> session.retry()
            player.isPlaying -> player.pause()
            else -> player.play()
        }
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
                    when {
                        options -> options = false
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
                if (options && ev.key in PanelKeys) return@onKeyEvent false // le frecce restano nel pannello opzioni
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> {
                        when {
                            session.status is PlayStatus.Failed -> session.retry()
                            player.isPlaying -> player.pause()
                            else -> player.play()
                        }
                        playing = player.playWhenReady
                        show(); true
                    }
                    Key.DirectionLeft, Key.MediaRewind -> { seekBy(-1); true }
                    Key.DirectionRight, Key.MediaFastForward -> { seekBy(+1); true }
                    Key.DirectionDown -> { if (controls) options = true else show(); true }
                    Key.DirectionUp, Key.Info -> { show(); true }
                    // CH+/CH−: torna alla diretta del canale.
                    Key.ChannelUp, Key.ChannelDown -> { onLive(ch.id); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        VideoSurface(player, aspect)

        when (val st = session.status) {
            PlayStatus.Loading, PlayStatus.Buffering -> if (seekTarget == null && !unavailable) Spinner(Modifier.align(Alignment.Center))
            is PlayStatus.Reconnecting -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner(); Spacer(Modifier.height(14.dp))
                Text(tr("Riconnessione in corso… (tentativo {0})", st.attempt), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            is PlayStatus.Failed -> CenterMessage(tr("Registrazione non disponibile"), st.message + tr("\nIl server potrebbe non avere ancora (o non più) questo programma. {0} per riprovare.", if (touch) tr("Tocca") else tr("Premi OK")))
            else -> Unit
        }
        if (unavailable) CenterMessage(tr("Catchup non disponibile"), tr("Questo canale non indica come rivedere i programmi passati."))

        AnimatedVisibility(
            visible = controls && !options, enter = fadeIn(tween(150)), exit = fadeOut(tween(300)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            CatchupControls(
                setup, start, stop, playing, seekTarget ?: position, seekTarget != null, length,
                touch = if (!touch) null else CatchupTouch(
                    playPause = { togglePlay() },
                    seekBy = { seekBy(it) },
                    seekTo = { f -> seekTarget = (f * length).toLong().coerceIn(0, length - 5_000); show() },
                    options = { options = true },
                    live = { onLive(ch.id) },
                ),
            )
        }
        if (options) OptionsPanel(session, aspect, onAspect = { aspect = it }, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

private fun durLabel(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"

private val Scrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))
private val clock by perLang { SimpleDateFormat("HH:mm", Lang.locale) }
private val day by perLang { SimpleDateFormat("EEEE d MMMM", Lang.locale) }

/** Comandi a tocco (solo su telefono e tablet). */
private class CatchupTouch(val playPause: () -> Unit, val seekBy: (Int) -> Unit, val seekTo: (Float) -> Unit, val options: () -> Unit, val live: () -> Unit)

@Composable
private fun CatchupControls(setup: CatchupSetup, start: Long, stop: Long, playing: Boolean, position: Long, seeking: Boolean, length: Long, touch: CatchupTouch?) {
    Column(Modifier.fillMaxWidth().background(Scrim).padding(start = 64.dp, end = 64.dp, top = 120.dp, bottom = 44.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "↺ CATCHUP", style = MaterialTheme.typography.labelMedium, color = AppColors.OnPrimary,
                modifier = Modifier.background(AppColors.Primary, AppShapes.Small).padding(horizontal = 6.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(setup.title ?: setup.channel.name, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "${setup.channel.name}  ·  ${day.format(Date(start)).replaceFirstChar { it.titlecase(Lang.locale) }}  ·  ${clock.format(Date(start))} – ${clock.format(Date(stop))}",
            style = MaterialTheme.typography.titleMedium, color = AppColors.TextSecondary, maxLines = 1,
        )
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(AppShapes.Pill).background(AppColors.FocusFill)
                    .then(if (touch != null) Modifier.clickable(onClick = touch.playPause) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = AppColors.OnFocusFill, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(20.dp))
            SeekBar(position.toFloat() / length, seeking, Modifier.weight(1f), onSeek = touch?.seekTo)
            Spacer(Modifier.width(20.dp))
            Text(
                "${clock.format(Date(start + position))}  ·  ${formatTime(position)} / ${formatTime(length)}",
                style = MaterialTheme.typography.titleSmall, color = if (seeking) AppColors.Primary else Color.White,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (touch != null) TouchButtons(listOf(
            TouchAction(Icons.Rounded.Replay30, "−30 s") { touch.seekBy(-1) },
            TouchAction(Icons.Rounded.Forward30, "+30 s") { touch.seekBy(+1) },
            TouchAction(Icons.Rounded.Tune, tr("Audio e sottotitoli"), touch.options),
            TouchAction(Icons.Rounded.LiveTv, tr("Diretta"), touch.live),
        ))
        else Text(tr("◀ ▶ indietro/avanti   OK pausa   ▼ opzioni   CH+/CH− torna in diretta"), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary)
    }
}
