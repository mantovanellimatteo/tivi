package com.iptvapp.tv.ui.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import coil3.size.Size
import coil3.transform.Transformation
import com.iptvapp.tv.ui.theme.AppColors

/**
 * Sfondo della scheda già "cotto": immagine, velatura e sfumature disegnate una volta sola
 * in una bitmap opaca. A schermo resta un'unica immagine senza trasparenze da miscelare
 * a ogni fotogramma (la GPU del Chromecast è il collo di bottiglia).
 */
class BakedBackdrop : Transformation() {
    override val cacheKey = "baked-backdrop-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = W
        val h = H
        val bg = AppColors.Background.toArgb()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(bg)
        // Ritaglio centrato (riempie 16:9), un po' velato.
        val scale = maxOf(w.toFloat() / input.width, h.toFloat() / input.height)
        val sw = (w / scale).toInt()
        val sh = (h / scale).toInt()
        val sx = (input.width - sw) / 2
        val src = Rect(sx, 0, sx + sw, sh)
        c.drawBitmap(input, src, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 230 })
        val transparent = bg and 0x00FFFFFF
        fun alpha(a: Float) = (bg and 0x00FFFFFF) or ((a * 255).toInt() shl 24)
        val side = Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(bg, alpha(0.75f), transparent), floatArrayOf(0f, 0.35f, 0.75f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), side)
        val bottom = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(transparent, transparent, bg), floatArrayOf(0f, 0.35f, 0.66f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bottom)
        out.setHasAlpha(false)
        return out
    }

    companion object {
        const val W = 1280
        const val H = 720
    }
}
