package com.iptvapp.tv.ui.screensaver

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dehaze
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.VodEntity
import com.iptvapp.tv.data.meta.MetaEntity
import com.iptvapp.tv.data.meta.TitleCleaner
import com.iptvapp.tv.data.weather.Forecast
import com.iptvapp.tv.data.weather.WeatherClient
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.main.visibleRecentVod
import com.iptvapp.tv.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/**
 * Salvaschermo nei menu: parte dopo i minuti scelti senza usare il telecomando, mai sopra un video.
 * Il primo tasto lo chiude (lo gestisce MainActivity, così il tasto non arriva all'interfaccia sotto).
 */
@Composable
fun ScreensaverHost(video: Boolean) {
    val app = LocalContext.current.app
    val minutes = rememberAppSettings().screensaverMinutes
    val on by app.idle.screensaver.collectAsState()
    LaunchedEffect(minutes, video) {
        if (minutes <= 0 || video) {
            app.idle.screensaver.value = false
            return@LaunchedEffect
        }
        app.idle.lastInput.collectLatest { last ->
            delay(last + minutes * 60_000L - SystemClock.elapsedRealtime())
            app.idle.screensaver.value = true
        }
    }
    AnimatedVisibility(on && !video, enter = fadeIn(tween(900)), exit = fadeOut(tween(200))) { Screensaver() }
}

/** Avviso un minuto prima dello spegnimento, anche sopra il video. */
@Composable
fun SleepWarning() {
    val app = LocalContext.current.app
    val deadline by app.sleepTimer.deadline.collectAsState()
    val end = deadline ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) {
        while (true) { now = System.currentTimeMillis(); delay(1_000) }
    }
    val left = ((end - now + 999) / 1000).coerceAtLeast(0)
    if (left > 60) return
    ActionDialog(
        title = tr("La TV si spegne tra {0} s", left),
        subtitle = tr("Timer di spegnimento"),
        actions = listOf(
            DialogAction(tr("Altri 30 minuti"), Icons.Rounded.Snooze) { app.sleepTimer.extend(30) },
            DialogAction(tr("Annulla il timer"), Icons.Rounded.TimerOff) { app.sleepTimer.cancel() },
        ),
        onDismiss = {},
    )
}

/**
 * [soft]: la stessa immagine già sfocata (piccola, ingrandita in disegno): la transizione sfuma solo le immagini.
 * [upright]: c'è solo la locandina verticale, nell'angolo in basso a sinistra: i testi le stanno accanto.
 */
private class Slide(val vod: VodEntity, val meta: MetaEntity?, val image: ImageBitmap?, val soft: ImageBitmap?, val upright: Boolean = false)

/** Locandina verticale e margini dei testi, in dp su 960×540. */
private const val POSTER_W = 220
private const val POSTER_H = 330
private const val EDGE_X = 56
private const val EDGE_Y = 48

private const val SLIDE_MS = 12_000L
private const val FADE_MS = 1_800

@Composable
private fun Screensaver() {
    val context = LocalContext.current
    val app = context.app
    val settings = rememberAppSettings()

    // Ultime aggiunte (film e serie alternati), fuori dai gruppi nascosti e solo con copertina.
    val items by produceState(emptyList<VodEntity>(), settings.activeSourceId, settings.hiddenGroups, settings.hideAdult) {
        val src = settings.activeSource ?: return@produceState
        val dao = app.db.content()
        val films = dao.visibleRecentVod(src.id, ContentKind.MOVIE, 24, settings) { !it.poster.isNullOrBlank() }
        val series = dao.visibleRecentVod(src.id, ContentKind.SERIES, 24, settings) { !it.poster.isNullOrBlank() }
        value = (0 until maxOf(films.size, series.size)).flatMap { listOfNotNull(films.getOrNull(it), series.getOrNull(it)) }
    }

    var current by remember { mutableStateOf<Slide?>(null) }
    var previous by remember { mutableStateOf<Slide?>(null) }
    // Avanzamento della dissolvenza calcolato a ogni fotogramma: non dipende dalla scala delle
    // animazioni di sistema (spesso a 0 sulle TV per renderle più scattanti).
    var progress by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(items) {
        if (items.isEmpty()) return@LaunchedEffect
        var i = (items.indices).random()
        while (true) {
            val next = loadSlide(app, items[i % items.size])
            i++
            if (next.image == null) { delay(500); continue } // immagine non scaricabile: si passa alla prossima
            previous = current
            current = next
            progress = 0f
            val start = withFrameNanos { it }
            while (progress < 1f) {
                val t = withFrameNanos { it }
                progress = FastOutSlowInEasing.transform(((t - start) / 1e6f / FADE_MS).coerceIn(0f, 1f))
            }
            previous = null
            delay(SLIDE_MS - FADE_MS)
        }
    }

    // Sotto il salvaschermo l'interfaccia non si disegna più (vedi AppNavHost), appena è coperta.
    LaunchedEffect(Unit) { delay(1_000); app.idle.covering.value = true }
    DisposableEffect(Unit) { onDispose { app.idle.covering.value = false } }

    // La dissolvenza cambia solo trasparenze in fase di disegno: niente ricomposizione per fotogramma.
    // Al massimo due immagini a tutto schermo: nitida → sfocata, sfocata → nuova sfocata, nuova sfocata → nitida.
    val p = { progress }
    // Nero solo finché la prima immagine non è del tutto apparsa.
    Box(Modifier.fillMaxSize().drawBehind { if (current == null || (previous == null && progress < 1f)) drawRect(Color.Black) }) {
        previous?.let { old ->
            SlideImages(old, soft = { if (p() < 0.6f) 1f else 0f }, sharp = { (1f - p() / 0.4f).coerceIn(0f, 1f) })
        }
        current?.let { cur ->
            SlideImages(
                cur,
                // A dissolvenza finita resta solo la nitida.
                soft = { if (p() >= 1f) 0f else if (previous == null) p() else ((p() - 0.4f) / 0.2f).coerceIn(0f, 1f) },
                sharp = { if (previous == null) p() else ((p() - 0.6f) / 0.4f).coerceIn(0f, 1f) },
            )
        }
        fun infoMod(s: Slide) = Modifier.align(Alignment.BottomStart)
            .padding(start = (if (s.upright) EDGE_X + POSTER_W + 24 else EDGE_X).dp, bottom = EDGE_Y.dp, end = (if (s.upright) 116 else 360).dp)
        previous?.let { old -> SlideInfo(old, infoMod(old).graphicsLayer { alpha = (1f - p() / 0.4f).coerceIn(0f, 1f) }) }
        current?.let { cur -> SlideInfo(cur, infoMod(cur).graphicsLayer { alpha = if (previous == null) p() else ((p() - 0.6f) / 0.4f).coerceIn(0f, 1f) }) }
        ClockAndWeather(Modifier.align(Alignment.TopEnd))
    }
}

/**
 * Immagini di una diapositiva (16:9, con le ombre già "cotte" dentro): [soft] e [sharp] sono le
 * trasparenze della versione sfocata e di quella nitida.
 */
@Composable
private fun SlideImages(s: Slide, soft: () -> Float, sharp: () -> Float) {
    val img = s.image ?: return
    s.soft?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = soft() }, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.Low) }
    Image(img, null, Modifier.fillMaxSize().graphicsLayer { alpha = sharp() }, contentScale = ContentScale.FillBounds)
}

@Composable
private fun SlideInfo(s: Slide, modifier: Modifier) {
    val v = s.vod
    val m = s.meta
    val series = v.kind == ContentKind.SERIES
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (series) tr("SERIE TV · AGGIUNTA DI RECENTE") else tr("FILM · AGGIUNTO DI RECENTE"),
            style = MaterialTheme.typography.labelLarge, color = AppColors.Bright, fontWeight = FontWeight.SemiBold,
        )
        Text(
            m?.title ?: TitleCleaner.display(v.name),
            style = MaterialTheme.typography.displaySmall, color = Color.White, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val rating = m?.tmdbRating?.takeIf { it > 0 } ?: v.rating?.takeIf { it > 0 }
        val parts = listOfNotNull(
            (m?.year ?: v.year)?.toString(),
            if (series) m?.seasons?.let { if (it == 1) tr("1 stagione") else tr("{0} stagioni", it) } else m?.runtimeMin?.let(::formatRuntime),
            m?.genres?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(3)?.joinToString(", ")?.ifBlank { null },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rating != null) {
                Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text(String.format(Lang.locale, "%.1f", rating), style = MaterialTheme.typography.titleMedium, color = Color.White)
                if (parts.isNotEmpty()) Text("  ·  ", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.6f))
            }
            Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        m?.tagline?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Ora, data e meteo in alto a destra; si spostano di poco ogni minuto per non segnare lo schermo. */
@Composable
private fun ClockAndWeather(modifier: Modifier) {
    val app = LocalContext.current.app
    val place = rememberAppSettings().weather
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000 - now % 1_000)
        }
    }
    val forecast by produceState<Forecast?>(null, place) {
        val p = place ?: run { value = null; return@produceState }
        while (true) {
            runCatching { app.weather.forecast(p) }.onSuccess { value = it }
            delay(15 * 60_000L)
        }
    }
    val minute = (now / 60_000L).toInt()
    val drift = Drift[minute % Drift.size]
    val time = remember(minute) { SimpleDateFormat("HH:mm", Lang.locale).format(Date(now)) }
    val date = remember(minute / 60) { SimpleDateFormat("EEEE d MMMM", Lang.locale).format(Date(now)).replaceFirstChar { it.uppercase() } }
    Column(
        modifier.padding(top = 40.dp, end = 56.dp).offset(drift.first.dp, drift.second.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(time, color = Color.White, fontSize = 88.sp, fontWeight = FontWeight.Light, lineHeight = 92.sp)
        Text(date, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.85f))
        val f = forecast
        if (f != null && place != null) {
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(weatherIcon(f.code, f.isDay), null, tint = Color.White, modifier = Modifier.size(40.dp))
                Spacer(Modifier.width(10.dp))
                Text("${f.temp}°", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Light)
            }
            Text(
                listOf(WeatherClient.describe(f.code), place.name.substringBefore(",")).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                f.days.drop(1).take(3).forEach { d ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val day = runCatching { dayName(d.date) }.getOrDefault("")
                        Text(day.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f))
                        Icon(weatherIcon(d.code, true), null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(26.dp))
                        Text("${d.min}° / ${d.max}°", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
    }
}

private suspend fun loadSlide(app: IptvApp, v: VodEntity): Slide {
    val meta = app.meta.cached(v.id) ?: runCatching { app.meta.forVod(v) }.getOrNull()
    val wideUrl = meta?.backdrop?.takeIf { it.isNotBlank() }
    val url = wideUrl ?: meta?.poster?.takeIf { it.isNotBlank() } ?: v.poster
    val bitmap = url?.let {
        val req = ImageRequest.Builder(app).data(it).size(1280, 720).build()
        (SingletonImageLoader.get(app).execute(req) as? SuccessResult)?.image?.toBitmap()
    } ?: return Slide(v, meta, null, null)
    return withContext(Dispatchers.Default) {
        val baked = bake(bitmap.copy(Bitmap.Config.ARGB_8888, false), wide = wideUrl != null)
        Slide(v, meta, baked.asImageBitmap(), softCopy(baked).asImageBitmap(), upright = wideUrl == null)
    }
}

private const val BW = 1280
private const val BH = 720

/**
 * Diapositiva pronta da disegnare, 16:9: immagine (o locandina su sfondo sfocato) con le ombre
 * per i testi già dentro. A ogni fotogramma la GPU disegna così una sola immagine per strato.
 */
private fun bake(src: Bitmap, wide: Boolean): Bitmap {
    val out = Bitmap.createBitmap(BW, BH, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    c.drawColor(android.graphics.Color.BLACK)
    if (wide) drawCrop(c, src, RectF(0f, 0f, BW.toFloat(), BH.toFloat()), paint)
    else {
        // Solo locandina verticale: lei stessa, sfocata, come sfondo e nitida in basso a sinistra,
        // lontana da orologio e meteo (si disegna alla fine, sopra le ombre).
        paint.alpha = 150
        drawCrop(c, softCopy(src), RectF(0f, 0f, BW.toFloat(), BH.toFloat()), paint)
        paint.alpha = 255
    }
    fun shade(sh: Shader) = c.drawRect(0f, 0f, BW.toFloat(), BH.toFloat(), Paint().apply { shader = sh })
    // A sinistra per il titolo, in basso per i dati, in alto a destra per orologio e meteo.
    shade(LinearGradient(0f, 0f, BW.toFloat(), 0f, intArrayOf(0xC0000000.toInt(), 0x26000000, 0x59000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP))
    shade(LinearGradient(0f, BH * 0.5f, 0f, BH.toFloat(), 0x00000000, 0xB3000000.toInt(), Shader.TileMode.CLAMP))
    shade(RadialGradient(BW.toFloat(), 0f, BW * 0.42f, 0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP))
    if (!wide) {
        val k = BW / 960f // dp → pixel dell'immagine
        val w = POSTER_W * k; val h = POSTER_H * k
        val dst = RectF(EDGE_X * k, BH - EDGE_Y * k - h, EDGE_X * k + w, BH - EDGE_Y * k)
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(dst.width() / src.width, dst.height() / src.height)
        shader.setLocalMatrix(Matrix().apply {
            setScale(scale, scale)
            postTranslate(dst.left + (dst.width() - src.width * scale) / 2, dst.top + (dst.height() - src.height * scale) / 2)
        })
        c.drawRoundRect(dst, 16 * k, 16 * k, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
    }
    return out
}

private fun drawCrop(c: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
    val ratio = dst.width() / dst.height()
    val sw = src.width.toFloat(); val sh = src.height.toFloat()
    val crop = if (sw / sh > ratio) { val w = sh * ratio; Rect(((sw - w) / 2).toInt(), 0, ((sw + w) / 2).toInt(), sh.toInt()) }
    else { val h = sw / ratio; Rect(0, ((sh - h) / 2).toInt(), sw.toInt(), ((sh + h) / 2).toInt()) }
    c.drawBitmap(src, crop, dst, paint)
}

/** Copia piccola e sfocata (tre passate di media mobile): ingrandita in disegno resta morbida. */
private fun softCopy(src: Bitmap): Bitmap {
    val w = 160
    val h = (w * src.height / src.width.coerceAtLeast(1)).coerceIn(1, 240)
    val small = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    val tmp = IntArray(w * h)
    repeat(3) {
        boxBlur(px, tmp, w, h, 5, horizontal = true)
        boxBlur(tmp, px, w, h, 5, horizontal = false)
    }
    small.setPixels(px, 0, w, 0, 0, w, h)
    return small
}

private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    for (line in 0 until lines) {
        fun idx(i: Int) = if (horizontal) line * w + i.coerceIn(0, len - 1) else i.coerceIn(0, len - 1) * w + line
        var rs = 0; var gs = 0; var bs = 0
        for (i in -r..r) { val c = src[idx(i)]; rs += c shr 16 and 0xFF; gs += c shr 8 and 0xFF; bs += c and 0xFF }
        val n = 2 * r + 1
        for (i in 0 until len) {
            dst[idx(i)] = (0xFF shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
            val out = src[idx(i - r)]; val inn = src[idx(i + r + 1)]
            rs += (inn shr 16 and 0xFF) - (out shr 16 and 0xFF)
            gs += (inn shr 8 and 0xFF) - (out shr 8 and 0xFF)
            bs += (inn and 0xFF) - (out and 0xFF)
        }
    }
}

private fun formatRuntime(min: Int): String = when {
    min <= 0 -> ""
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    else -> "${min / 60} h ${min % 60} min"
}

private fun weatherIcon(code: Int, day: Boolean): ImageVector = when (code) {
    0 -> if (day) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay
    1, 2 -> if (day) Icons.Rounded.WbCloudy else Icons.Rounded.NightsStay
    3 -> Icons.Rounded.Cloud
    45, 48 -> Icons.Rounded.Dehaze
    51, 53, 55, 56, 57 -> Icons.Rounded.Grain
    61, 63, 65, 66, 67, 80, 81, 82 -> Icons.Rounded.WaterDrop
    71, 73, 75, 77, 85, 86 -> Icons.Rounded.AcUnit
    95, 96, 99 -> Icons.Rounded.FlashOn
    else -> Icons.Rounded.Cloud
}

/** Piccoli spostamenti (dp) di orologio e meteo, uno per minuto. */
private val Drift = listOf(0 to 0, -12 to 6, -24 to 0, -12 to -6, 0 to 8, -18 to 10, -6 to -4)

/** "2026-12-12" → "sab". Con SimpleDateFormat: java.time c'è solo da Android 8. */
private fun dayName(isoDate: String): String {
    val date = java.text.SimpleDateFormat("yyyy-MM-dd", Lang.locale).parse(isoDate) ?: return ""
    return java.text.SimpleDateFormat("EEE", Lang.locale).format(date)
}
