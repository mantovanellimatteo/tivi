package com.iptvapp.tv.player

import android.os.SystemClock
import com.iptvapp.tv.data.diag.EventLog as Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

sealed interface PlayStatus {
    data object Loading : PlayStatus
    data object Playing : PlayStatus
    data object Buffering : PlayStatus
    data class Reconnecting(val attempt: Int, val reason: String) : PlayStatus
    data class Failed(val message: String) : PlayStatus
    data object Ended : PlayStatus
}

/**
 * Avvolge il player con la logica che rende lo streaming "a prova di rete":
 * riconnessione automatica con attese crescenti, ripresa dal punto giusto,
 * controllo degli stalli (flusso fermo ma connessione aperta) e misura del tempo di avvio.
 */
@OptIn(UnstableApi::class)
class PlaybackSession(
    val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val live: Boolean,
    /** Un blocco a visione avviata (il buffer si è svuotato): serve all'ottimizzazione automatica. */
    private val onStall: () -> Unit = {},
) {
    private val statusState = mutableStateOf<PlayStatus>(PlayStatus.Loading)
    var status: PlayStatus
        get() = statusState.value
        private set(value) {
            if (value is PlayStatus.Failed && statusState.value != value) Log.w(TAG, "Riproduzione fallita: ${value.message}")
            statusState.value = value
        }
    var videoInfo: String? by mutableStateOf(null); private set
    /** Tempo dall'avvio del canale al primo fotogramma, in ms (per diagnostica). */
    var lastStartupMs: Long? by mutableStateOf(null); private set
    var tracks: Tracks by mutableStateOf(Tracks.EMPTY); private set

    private var item: MediaItem? = null

    /**
     * Per i flussi che non permettono di saltare (catchup in .ts): invece di riprendere dentro
     * lo stesso URL, se ne chiede uno nuovo che parte dalla posizione raggiunta.
     */
    var resumeFactory: ((positionMs: Long) -> MediaItem?)? = null
    private var startedAt = 0L
    private var attempts = 0
    private var reconnectJob: Job? = null
    private var stallJob: Job? = null
    private var firstFrameSeen = false
    private var lastSeekAt = 0L
    /** Il dispositivo dichiara di non saper decodificare nessuna traccia video del flusso. */
    private var videoUnsupported = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> {
                    // Un salto avanti/indietro svuota il buffer per scelta: non è un blocco.
                    if (firstFrameSeen && status is PlayStatus.Playing && SystemClock.elapsedRealtime() - lastSeekAt > 3_000) onStall()
                    if (status !is PlayStatus.Loading && status !is PlayStatus.Reconnecting) status = PlayStatus.Buffering
                    watchStall()
                }
                Player.STATE_READY -> {
                    stallJob?.cancel()
                    attempts = 0
                    status = PlayStatus.Playing
                }
                Player.STATE_ENDED -> {
                    stallJob?.cancel()
                    // Un canale live non "finisce": il server ha chiuso il flusso, si riapre.
                    if (live) reconnect(tr("Il flusso si è interrotto")) else status = PlayStatus.Ended
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) lastSeekAt = SystemClock.elapsedRealtime()
        }

        override fun onRenderedFirstFrame() {
            if (!firstFrameSeen) {
                firstFrameSeen = true
                lastStartupMs = SystemClock.elapsedRealtime() - startedAt
                Log.i(TAG, "Primo fotogramma in ${lastStartupMs} ms (${videoInfo ?: "?"})")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Errore ${error.errorCodeName}: ${error.message}")
            if (live && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            if (isFatal(error)) {
                status = PlayStatus.Failed(describe(error))
                return
            }
            reconnect(describe(error))
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) = updateInfo()
        override fun onTracksChanged(tracks: Tracks) {
            this@PlaybackSession.tracks = tracks
            val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
            videoUnsupported = video.isNotEmpty() && video.none { g -> (0 until g.length).any { g.isTrackSupported(it) } }
            if (videoUnsupported) {
                Log.w(TAG, "Nessuna traccia video supportata: ${video.firstOrNull()?.getTrackFormat(0)?.codecs}")
                if (player.playbackState == Player.STATE_BUFFERING) watchStall() // riparte con l'attesa breve
            }
            updateInfo()
        }
    }

    init { player.addListener(listener) }

    fun play(mediaItem: MediaItem, startMs: Long = 0L) {
        item = mediaItem
        attempts = 0
        reconnectJob?.cancel()
        stallJob?.cancel()
        firstFrameSeen = false
        startedAt = SystemClock.elapsedRealtime()
        status = PlayStatus.Loading
        videoInfo = null
        videoUnsupported = false
        // Nel log solo server e nome file: il percorso può contenere le credenziali.
        mediaItem.localConfiguration?.uri?.let { u -> Log.i(TAG, "Avvio ${u.scheme}://${u.host}:${u.port}/…/${u.lastPathSegment} da ${startMs / 1000}s") }
        if (startMs > 0) player.setMediaItem(mediaItem, startMs) else player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = !background
    }

    /** Dopo un errore definitivo: l'utente preme "Riprova". */
    fun retry() {
        val i = item ?: return
        val pos = if (live) 0L else player.currentPosition
        resumeFactory?.invoke(pos)?.let { play(it); return }
        play(i, pos)
    }

    /** App in background: si ferma il flusso e anche la riconnessione in attesa, che se no lo riaprirebbe. */
    fun stop() {
        reconnectJob?.cancel()
        stallJob?.cancel()
        player.stop()
    }

    private var background = false

    /** Film e catchup con l'app in background: in pausa, e nulla di ciò che era in attesa può far ripartire l'audio. */
    fun pauseInBackground() {
        background = true
        player.pause()
    }

    /** App di nuovo visibile: resta in pausa finché non si preme play. */
    fun foreground() { background = false }

    private fun reconnect(reason: String) {
        val i = item ?: return
        if (reconnectJob?.isActive == true) return
        attempts++
        if (attempts > MAX_ATTEMPTS) {
            status = PlayStatus.Failed(reason)
            return
        }
        status = PlayStatus.Reconnecting(attempts, reason)
        var resumeAt = if (live) 0L else player.currentPosition
        val fresh = resumeFactory?.invoke(resumeAt)
        if (fresh != null) { item = fresh; resumeAt = 0 }
        val target = fresh ?: i
        reconnectJob = scope.launch {
            delay((attempts * 1_000L).coerceAtMost(8_000L))
            Log.i(TAG, "Riconnessione #$attempts ($reason)")
            firstFrameSeen = true // non conta come avvio
            if (resumeAt > 0) player.setMediaItem(target, resumeAt) else player.setMediaItem(target)
            // Senza toccare playWhenReady: ciò che era in pausa resta in pausa anche dopo la riconnessione.
            player.prepare()
        }
    }

    /** Se resta in buffering troppo a lungo, la connessione è probabilmente morta: si riapre. */
    private fun watchStall() {
        stallJob?.cancel()
        stallJob = scope.launch {
            delay(if (videoUnsupported) 6_000 else if (live) 12_000 else 30_000)
            if (player.playbackState != Player.STATE_BUFFERING) return@launch
            // Video in un formato che il decoder non regge: riprovare non serve, lo si dice subito.
            if (videoUnsupported) {
                player.stop()
                status = PlayStatus.Failed(tr("Formato video non supportato da questo dispositivo ({0})", player.videoFormat?.codecs ?: tr("sconosciuto")))
            } else reconnect(tr("Il flusso non riceve dati"))
        }
    }

    private fun updateInfo() {
        val f = player.videoFormat ?: return
        val res = when {
            f.height >= 2000 -> "4K"
            f.height >= 1000 -> "1080p"
            f.height >= 700 -> "720p"
            f.height > 0 -> "${f.height}p"
            else -> null
        }
        val codec = f.sampleMimeType?.substringAfter('/')?.uppercase()?.replace("AVC", "H.264")?.replace("HEVC", "H.265")
        val fps = f.frameRate.takeIf { it > 0 }?.let { "${Math.round(it)} fps" }
        videoInfo = listOfNotNull(res, codec, fps).joinToString(" · ").ifBlank { null }
    }

    private fun isFatal(e: PlaybackException): Boolean {
        val http = e.cause as? HttpDataSource.InvalidResponseCodeException
        return http?.responseCode in setOf(401, 403) ||
            e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
    }

    private fun describe(e: PlaybackException): String {
        val http = e.cause as? HttpDataSource.InvalidResponseCodeException
        return when {
            http?.responseCode == 401 || http?.responseCode == 403 -> tr("Il server ha negato l'accesso (abbonamento scaduto o troppe connessioni?)")
            http?.responseCode == 404 -> tr("Contenuto non disponibile sul server")
            http != null -> tr("Il server ha risposto con errore {0}", http.responseCode)
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> tr("Connessione al server non riuscita")
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> tr("Il server non risponde")
            e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> tr("Formato non supportato da questo dispositivo")
            else -> tr("Problema di riproduzione ({0})", e.errorCodeName)
        }
    }

    fun release() {
        reconnectJob?.cancel()
        stallJob?.cancel()
        player.removeListener(listener)
        player.release()
    }

    companion object {
        const val TAG = "IptvPlayer"
        private const val MAX_ATTEMPTS = 12
    }
}
