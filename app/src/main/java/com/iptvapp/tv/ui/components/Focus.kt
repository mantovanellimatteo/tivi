package com.iptvapp.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.drawBeamEdge
import com.iptvapp.tv.ui.theme.glassLift
import androidx.compose.ui.draw.drawWithContent
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Motion

/**
 * Ricorda l'ultimo elemento a fuoco di una schermata (per chiave), così tornando
 * indietro da un dettaglio il focus riparte esattamente da lì.
 */
@Stable
class FocusMemory(initial: String? = null) {
    /** Volutamente non osservabile: aggiornarla a ogni spostamento non deve ricomporre nulla. */
    var last: String? = initial
    /** Chiave da rimettere a fuoco alla prossima composizione (consumata una volta). */
    var pending: String? = initial

    companion object {
        /** Con rememberSaveable: uscendo si salva l'elemento a fuoco, tornando lo riprende. */
        val Saver = androidx.compose.runtime.saveable.Saver<FocusMemory, String>(save = { it.last ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })
    }
}

val LocalFocusMemory = compositionLocalOf<FocusMemory?> { null }

/**
 * Base di ogni elemento selezionabile: scala leggera, anello di focus, un solo layer grafico.
 * Pensato per hardware TV debole: nessuna ombra, nessuna sfocatura, nessuna animazione di forma.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Card,
    focusedScale: Float = 1.08f,
    ringWidth: Dp = 3.dp,
    focusKey: String? = null,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val palette = com.iptvapp.tv.ui.theme.LocalPalette.current
    val glass = palette.glass
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = tween(Motion.Fast, easing = Motion.Emphasized),
        label = "focusScale",
    )
    val memory = LocalFocusMemory.current
    val requester = focusRequester ?: if (focusKey != null && memory != null) remember { FocusRequester() } else null

    LaunchedEffect(focused) {
        if (focused) {
            if (focusKey != null) memory?.last = focusKey
            onFocus?.invoke()
        }
    }
    if (focusKey != null && memory != null && requester != null) {
        LaunchedEffect(Unit) {
            if (memory.pending == focusKey) {
                withFrameNanos { } // aspetta che l'elemento sia misurato e posizionato
                if (requester.requestFocus(FocusDirection.Enter)) memory.pending = null
            }
        }
    }

    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                // Niente clip: su GPU deboli il ritaglio arrotondato per ogni card costa caro.
                // Ogni contenuto disegna da sé il proprio sfondo arrotondato.
            }
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .then(
                when {
                    palette.beam -> if (focused) Modifier.drawWithContent { drawContent(); drawBeamEdge() } else Modifier
                    // Vetro: solo la copertina a fuoco; tutto il resto è contenuto e non ha bordi.
                    glass && ringWidth > 0.dp -> if (focused) Modifier.glassLift(shape) else Modifier
                    ringWidth <= 0.dp -> Modifier
                    focused -> Modifier.border(ringWidth, AppColors.FocusRing, shape)
                    else -> Modifier
                },
            ),
        content = { content(focused) },
    )
}
