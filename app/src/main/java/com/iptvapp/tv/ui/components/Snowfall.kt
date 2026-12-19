package com.iptvapp.tv.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.sin
import kotlin.random.Random

/**
 * Nevicata leggera sopra le schermate principali (tema Natale).
 *
 * Pensata per GPU deboli: pochi fiocchi, semplici cerchi, aggiornati 30 volte al secondo e solo
 * nel disegno (nessuna ricomposizione). Si ferma quando la schermata non è in primo piano, sotto
 * il salvaschermo (che la copre) e sugli Android più vecchi di 10.
 */
@Composable
fun Snowfall(running: Boolean, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    val flakes = remember { Flakes(Count) }
    val time = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) withFrameNanos { now ->
                if (last == 0L) last = now
                val dt = (now - last) / 1e9f
                // 30 passi al secondo: la neve è lenta, non serve di più, e la GPU respira.
                if (dt >= 1f / 31f) {
                    time.floatValue += dt.coerceAtMost(0.1f)
                    last = now
                }
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = time.floatValue
        val unit = 1.dp.toPx()
        val h = size.height + 20 * unit
        for (i in 0 until flakes.n) {
            val r = flakes.radius[i] * unit
            val y = (flakes.y0[i] * h + flakes.speed[i] * unit * t) % h - 10 * unit
            val x = flakes.x0[i] * size.width + sin(t * flakes.swayFreq[i] + flakes.phase[i]) * flakes.sway[i] * unit
            drawCircle(Color.White.copy(alpha = flakes.alpha[i]), r, Offset(x, y))
        }
    }
}

private const val Count = 55

/** Fiocchi fissi (posizione di partenza, grandezza, velocità, oscillazione): i più grandi cadono più in fretta. */
private class Flakes(val n: Int) {
    private val rnd = Random(25_12)
    val x0 = FloatArray(n) { rnd.nextFloat() }
    val y0 = FloatArray(n) { rnd.nextFloat() }
    val radius = FloatArray(n) { 1.2f + rnd.nextFloat() * rnd.nextFloat() * 3.3f }
    val speed = FloatArray(n) { 18f + radius[it] * 9f + rnd.nextFloat() * 8f } // dp al secondo
    val alpha = FloatArray(n) { 0.25f + radius[it] / 4.5f * 0.5f }
    val sway = FloatArray(n) { 6f + rnd.nextFloat() * 16f }
    val swayFreq = FloatArray(n) { 0.3f + rnd.nextFloat() * 0.6f }
    val phase = FloatArray(n) { rnd.nextFloat() * 6.28f }
}
