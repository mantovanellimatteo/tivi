package com.iptvapp.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import coil3.size.Size
import coil3.transform.Transformation

/**
 * Loghi dei canali sui temi chiari: molti sono bianchi con lo sfondo trasparente e sul bianco sparirebbero.
 * Solo a quelli si mette dietro una targhetta scura; gli altri restano come sono. Fatto una volta, in cache.
 */
class LogoPlate(private val color: Int) : Transformation() {
    override val cacheKey = "logo-plate-$color"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width; val h = input.height
        val pixels = IntArray(w * h).also { input.getPixels(it, 0, w, 0, 0, w, h) }
        if (!needsPlate(pixels)) return input
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(out).apply {
            paint.color = color
            val r = h * 0.18f
            drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
            paint.color = -0x1000000
            val m = h * 0.10f
            val k = minOf((w - 2 * m) / w, (h - 2 * m) / h)
            val dw = w * k; val dh = h * k
            drawBitmap(input, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), paint)
        }
        return out
    }

    companion object {
        /** Sfondo trasparente, e almeno un terzo di ciò che si vede quasi bianco. */
        fun needsPlate(pixels: IntArray): Boolean {
            var seen = 0; var white = 0
            for (p in pixels) {
                if (p ushr 24 < 128) continue
                seen++
                if (minOf(p shr 16 and 255, p shr 8 and 255, p and 255) > 205) white++
            }
            return seen > 0 && seen < pixels.size * 0.95 && white * 3 >= seen
        }
    }
}
