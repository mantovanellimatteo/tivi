package com.iptvapp.tv.ui.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.player.PlayerFactory
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.player.Spinner
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.delay

/** Lettore leggero dell'anteprima: nessuna riconnessione, si ferma appena il fuoco si sposta. */
class PreviewPlayer(val player: ExoPlayer) {
    var frame by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var channelId: String? = null

    fun stop() {
        player.stop(); player.clearMediaItems()
        frame = false; loading = false; channelId = null
    }
}

@Composable
fun rememberPreviewPlayer(userAgent: String?): PreviewPlayer {
    val context = LocalContext.current
    val preview = remember(userAgent) {
        val p = PlayerFactory.create(context, context.app.http, userAgent, live = true)
        // Riquadro piccolo: basta una qualità bassa dove il flusso ne offre più d'una.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(960, 540).build()
        PreviewPlayer(p)
    }
    DisposableEffect(preview) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { preview.frame = true; preview.loading = false }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_IDLE) preview.loading = false }
        }
        preview.player.addListener(l)
        onDispose { preview.player.removeListener(l); preview.player.release() }
    }
    return preview
}

/**
 * Avvia il canale a fuoco dopo una pausa: scorrendo veloce fra le righe non si apre ogni flusso.
 * Con [channel] null (guida non a fuoco) l'anteprima si ferma e libera la connessione.
 */
@Composable
fun PreviewEffect(preview: PreviewPlayer, channel: ChannelEntity?, audio: Boolean) {
    LaunchedEffect(preview, audio) {
        val p = preview.player
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !audio).build()
        p.volume = if (audio) 1f else 0f
    }
    // Con l'app in background l'anteprima si ferma subito, senza aspettare che l'interfaccia si ridisegni; al ritorno riparte.
    var visits by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { visits++ }
    LaunchedEffect(preview, channel?.id, visits) {
        if (channel == null) { preview.stop(); return@LaunchedEffect }
        if (preview.channelId == channel.id) return@LaunchedEffect
        preview.stop()
        delay(700)
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        preview.channelId = channel.id
        preview.loading = true
        preview.player.setMediaItem(MediaItem.fromUri(channel.url))
        preview.player.prepare()
        preview.player.playWhenReady = true
    }
}

/** Riquadro 16:9 in alto a destra: il video, oppure il logo del canale mentre si carica. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PreviewBox(preview: PreviewPlayer, ch: ChannelEntity?) {
    Box(Modifier.size(206.dp, 116.dp).clipToBounds().background(Color.Black)) {
        ContentFrame(preview.player, Modifier.fillMaxSize(), SURFACE_TYPE_SURFACE_VIEW)
        if (!preview.frame) {
            Box(Modifier.fillMaxSize().background(AppColors.Surface), contentAlignment = Alignment.Center) {
                if (preview.loading) Spinner(size = 32.dp)
                else if (ch != null) RemoteImage(ch.logo, 96.dp, 60.dp, Modifier.size(96.dp, 60.dp), contentScale = ContentScale.Fit)
            }
        }
    }
}

internal val GroupBarHeight = 46.dp

/**
 * Gruppi della guida in una fila di schede. ▲ dalla prima riga entra sul gruppo attuale,
 * ◀ ▶ lo cambiano (dopo una breve pausa), OK o ▼ tornano nella griglia.
 */
@Composable
fun GroupBar(options: List<String?>, selected: String?, current: FocusRequester, onFocusGroup: (String?) -> Unit, onPick: (String?) -> Unit) {
    val sel = options.indexOf(selected).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().height(GroupBarHeight)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.ScreenH, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, g ->
            val on = i == sel
            FocusSurface(
                onClick = { onPick(g) }, shape = AppShapes.Pill, focusedScale = 1.06f, ringWidth = 0.dp,
                onFocus = { onFocusGroup(g) },
                modifier = if (on) Modifier.focusRequester(current) else Modifier,
            ) { focused ->
                Text(
                    groupLabel(g), style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    color = when { focused -> AppColors.OnFocusFill; on -> AppColors.OnSelectedFill; else -> AppColors.TextSecondary },
                    modifier = Modifier
                        .background(when { focused -> AppColors.FocusFill; on -> AppColors.SelectedFill; else -> AppColors.tint(0.08f) }, AppShapes.Pill)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                )
            }
        }
    }
}
