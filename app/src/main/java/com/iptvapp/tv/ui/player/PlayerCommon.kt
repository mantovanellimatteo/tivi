package com.iptvapp.tv.ui.player

import androidx.compose.ui.input.key.Key
import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.player.PlaybackSession
import com.iptvapp.tv.player.PlayerFactory
import com.iptvapp.tv.ui.theme.AppColors
import java.util.Locale
import com.iptvapp.tv.i18n.tr

enum class AspectMode(private val text: String, val scale: ContentScale) {
    Fit("Adatta", ContentScale.Fit),
    Fill("Riempi", ContentScale.FillBounds),
    Zoom("Zoom", ContentScale.Crop);

    val label get() = tr(text)
}

/**
 * Crea il player per la durata della schermata. [beforeRelease] gira prima del rilascio
 * (serve al VOD per salvare il punto di visione mentre la posizione è ancora leggibile).
 */
@Composable
fun rememberPlaybackSession(live: Boolean, userAgent: String?, beforeRelease: (ExoPlayer) -> Unit = {}): PlaybackSession {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onRelease by rememberUpdatedState(beforeRelease)
    val session = remember {
        val app = context.app
        PlaybackSession(PlayerFactory.create(context, app.http, userAgent, live), scope, live) {
            // Blocchi ripetuti: il buffer automatico diventa ampio dal prossimo canale (vale per un paio di giorni).
            val now = System.currentTimeMillis()
            if (com.iptvapp.tv.player.StallWatch.onStall(now)) app.appScope.launch {
                val s = app.settings.current()
                if (s.bufferMode == "auto" && s.bufferBoostUntil < now) {
                    android.util.Log.i("IptvPlayer", "Blocchi ripetuti: buffer ampio per 48 ore")
                    app.settings.setBufferBoostUntil(now + com.iptvapp.tv.player.StallWatch.BOOST_MS)
                }
            }
        }
    }
    DisposableEffect(session) {
        onDispose {
            onRelease(session.player)
            session.release()
        }
    }
    // Durante la visione lo schermo non va mai in standby.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    return session
}

/** Video a schermo intero (SurfaceView: il compositore hardware lo disegna senza passare dalla GPU) + sottotitoli. */
@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(player: Player, aspect: AspectMode) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        ContentFrame(player, Modifier.fillMaxSize(), SURFACE_TYPE_SURFACE_VIEW, aspect.scale)
        Subtitles(player, Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp, start = 120.dp, end = 120.dp))
    }
}

@Composable
private fun Subtitles(player: Player, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                text = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    if (text.isNotBlank()) {
        Text(
            text, modifier = modifier.background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 4.dp),
            color = Color.White, fontSize = 30.sp, lineHeight = 38.sp, textAlign = TextAlign.Center,
        )
    }
}

/** Indicatore di caricamento leggero: un arco che ruota, disegnato solo quando è visibile. */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    val track = AppColors.tint(0.18f)
    // Col tema blu il fuoco è scuro e sul video l'arco sparirebbe.
    val arc = if (com.iptvapp.tv.ui.theme.LocalPalette.current.beam) AppColors.Primary else AppColors.FocusFill
    Canvas(modifier.size(size)) {
        drawArc(track, 0f, 360f, false, style = Stroke(5.dp.toPx()))
        drawArc(arc, angle, 100f, false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Messaggio centrale su sfondo scuro (errori, riconnessione). */
@Composable
fun CenterMessage(title: String, message: String?) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
}

/** Tasti numerici del telecomando (riga superiore e tastierino). */
fun digitOf(keyCode: Int): Int? = when (keyCode) {
    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> keyCode - android.view.KeyEvent.KEYCODE_0
    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - android.view.KeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

/** Tasti che, con un pannello aperto sopra il video, devono arrivare al pannello e non al lettore. */
internal val PanelKeys = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
