package com.iptvapp.tv.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.Motion
import com.iptvapp.tv.ui.theme.Spacing

/**
 * Scorrimento "a perno" stile Google TV: l'elemento a fuoco si ferma sempre nella stessa
 * posizione (in alto per le righe, a sinistra nelle righe orizzontali) invece di
 * sbattere contro il bordo dello schermo.
 */
@OptIn(ExperimentalFoundationApi::class)
class PivotBringIntoViewSpec(private val fraction: Float, private val minOffsetPx: Float = 0f) : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(Motion.Medium, easing = Motion.Emphasized)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val target = maxOf(containerSize * fraction, minOffsetPx)
            .coerceAtMost((containerSize - size).coerceAtLeast(0f))
        return offset - target
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberHorizontalPivot(): BringIntoViewSpec {
    val px = with(LocalDensity.current) { Spacing.ScreenH.toPx() }
    return remember(px) { PivotBringIntoViewSpec(0f, px) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberVerticalPivot(): BringIntoViewSpec {
    val px = with(LocalDensity.current) { 120.dp.toPx() }
    return remember(px) { PivotBringIntoViewSpec(0f, px) }
}

/**
 * Riga titolata con scorrimento orizzontale; rientrando nella riga torna all'ultimo elemento.
 * [firstFocus]: dove entra il fuoco la prima volta (altrimenti la voce più vicina).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ContentRow(
    title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null, firstFocus: FocusRequester? = null,
    /** Titolo più piccolo e meno margine: per una riga bassa, come "Continua a guardare" sopra il banner. */
    compact: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val titleStyle = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall
    Column(modifier) {
        if (action == null) Text(
            title, style = titleStyle,
            modifier = Modifier.padding(start = Spacing.ScreenH),
        ) else androidx.compose.foundation.layout.Row(
            Modifier.padding(start = Spacing.ScreenH),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = titleStyle)
            action()
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberHorizontalPivot()) {
            LazyRow(
                modifier = if (firstFocus != null) Modifier.focusRestorer(firstFocus) else Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = Spacing.ScreenH, vertical = if (compact) 10.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.CardGap),
                content = content,
            )
        }
    }
}
