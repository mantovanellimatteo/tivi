package com.iptvapp.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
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
import com.iptvapp.tv.ui.theme.focusRing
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
    // Si legge solo nel disegno: a ogni fotogramma non si ricompone nulla.
    val lift = animateFloatAsState(if (focused) 1f else 0f, Motion.Focus, label = "focusLift")
    // Vero finché la cornice si vede: lasciando la card sfuma invece di sparire di colpo.
    val framed by remember { derivedStateOf { lift.value > 0f } }
    val amount = remember(lift) { { lift.value } }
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
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            // Dopo il fuoco, non prima: le righe tengono ferma la card a fuoco misurandola, e se la misura cambiasse
            // con lo zoom tutta la pagina la inseguirebbe su e giù.
            .graphicsLayer {
                val s = 1f + (focusedScale - 1f) * lift.value
                scaleX = s
                scaleY = s
                // Niente clip: su GPU deboli il ritaglio arrotondato per ogni card costa caro.
                // Ogni contenuto disegna da sé il proprio sfondo arrotondato.
            }
            .then(
                when {
                    palette.beam -> if (framed) Modifier.drawWithContent { drawContent(); drawBeamEdge(amount()) } else Modifier
                    // Vetro: solo la copertina a fuoco; tutto il resto è contenuto e non ha bordi.
                    glass && ringWidth > 0.dp -> if (framed) Modifier.glassLift(shape, amount) else Modifier
                    ringWidth <= 0.dp -> Modifier
                    framed -> Modifier.focusRing(ringWidth, AppColors.FocusRing, shape, amount)
                    else -> Modifier
                },
            ),
        content = { content(focused) },
    )
}
