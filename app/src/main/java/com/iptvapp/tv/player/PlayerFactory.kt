package com.iptvapp.tv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Riprova i caricamenti falliti molte volte, con attese crescenti (0,5 → 4 s):
 * su reti lente o con server IPTV instabili un errore isolato non deve fermare la visione.
 */
@OptIn(UnstableApi::class)
private class PatientRetryPolicy : DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount = */ 8) {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = info.exception
        // Errori definitivi (credenziali, contenuto inesistente): inutile insistere.
        if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in setOf(401, 403, 404, 410)) return C.TIME_UNSET
        return (500L shl (info.errorCount - 1).coerceIn(0, 3)).coerceAtMost(4_000L)
    }
}

@OptIn(UnstableApi::class)
object PlayerFactory {
    fun create(context: Context, http: OkHttpClient, userAgent: String?, live: Boolean): ExoPlayer {
        val client = http.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
        val dataSource = OkHttpDataSource.Factory(client)
            .setUserAgent(userAgent?.takeIf { it.isNotBlank() } ?: "IptvApp/0.1 (Android TV)")

        // MPEG-TS dei server IPTV: si parte dal primo fotogramma utile senza aspettare un keyframe "perfetto".
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
            .setTsExtractorTimestampSearchBytes(600 * 188)
            .setConstantBitrateSeekingEnabled(true)

        // Le registrazioni (tivirec:///…) si leggono dalla share, tutto il resto dalla rete.
        val routing = RoutingDataSourceFactory(dataSource, context.applicationContext as com.iptvapp.tv.IptvApp)
        val mediaSources = DefaultMediaSourceFactory(routing, extractors)
            .setLoadErrorHandlingPolicy(PatientRetryPolicy())

        // Buffer: avvio rapido (1 s), poi accumula fino a ~50 s per assorbire cali di banda.
        // Tetto in byte per non esaurire i 2 GB di RAM della Chromecast con flussi 4K.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ if (live) 15_000 else 25_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .setTargetBufferBytes(48 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages("it", "ita", "und")
                .setPreferredTextLanguages("it", "ita")
                .setSelectUndeterminedTextLanguage(false)
                .build()
        }

        val renderers = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true) // se il decoder hardware rifiuta, prova il successivo
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        return ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(mediaSources)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(DefaultBandwidthMeter.Builder(context).setInitialBitrateEstimate(4_000_000).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
    }
}
