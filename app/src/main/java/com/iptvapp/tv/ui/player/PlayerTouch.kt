package com.iptvapp.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppShapes
import kotlin.math.abs

/** true su telefono e tablet: nei lettori compaiono i comandi a tocco al posto dei suggerimenti del telecomando. */
val LocalTouchUi = staticCompositionLocalOf { false }

class TouchAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** Fila di pulsanti tondi per il tocco, sopra il video. */
@Composable
fun TouchButtons(actions: List<TouchAction>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
        actions.forEach { a ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(52.dp).clip(AppShapes.Pill).background(Color.White.copy(alpha = 0.16f)).clickable(onClick = a.onClick),
                    contentAlignment = Alignment.Center,
                ) { Icon(a.icon, a.label, tint = Color.White, modifier = Modifier.size(28.dp)) }
                Spacer(Modifier.height(4.dp))
                Text(a.label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

/**
 * Gesti sul video (solo con [enabled]): tocco singolo, doppio tocco sul terzo sinistro/destro
 * (dir −1/+1; al centro vale come tocco) e scorrimento verticale (+1 verso l'alto, −1 verso il basso).
 */
@Composable
fun Modifier.videoTouch(
    enabled: Boolean,
    onTap: () -> Unit,
    onDoubleTapSide: ((Int) -> Unit)? = null,
    onVerticalSwipe: ((Int) -> Unit)? = null,
): Modifier {
    if (!enabled) return this
    val tap by rememberUpdatedState(onTap)
    val side by rememberUpdatedState(onDoubleTapSide)
    val swipe by rememberUpdatedState(onVerticalSwipe)
    return this
        .pointerInput(onDoubleTapSide != null) {
            detectTapGestures(
                onTap = { tap() },
                onDoubleTap = if (onDoubleTapSide == null) null else { o ->
                    val third = size.width / 3f
                    when {
                        o.x < third -> side?.invoke(-1)
                        o.x > 2 * third -> side?.invoke(+1)
                        else -> tap()
                    }
                },
            )
        }
        .then(
            if (onVerticalSwipe == null) Modifier else Modifier.pointerInput(Unit) {
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { if (abs(acc) > 60.dp.toPx()) swipe?.invoke(if (acc < 0) +1 else -1) },
                ) { _, dy -> acc += dy }
            },
        )
}
