package com.iptvapp.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.R
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Motion
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Barra superiore: Cerca · sezioni · Impostazioni, ognuna con la sua icona.
 *
 * Una sola capsula scorre (con una molla) sotto la voce a fuoco, che si allarga e mostra il nome;
 * le altre restano solo icona. Fuori dalla barra la capsula resta, più tenue, sulla sezione attiva.
 * Spostarsi su una sezione la seleziona (come Google TV); salendo dal contenuto si torna sempre
 * alla sezione attiva.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TopNav(
    sections: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    tabRequesters: List<FocusRequester>,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    contentRequester: FocusRequester,
    onUpdate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // La barra è sovrapposta al contenuto: la ricerca geometrica del focus non sa "scendere"
    // dentro una lista che le sta sotto, quindi il ▼ è esplicito.
    val down = Modifier.focusProperties { this.down = contentRequester }
    // Voci: 0 = Cerca, 1..n = sezioni, n+1 = Impostazioni.
    val settingsIndex = sections.size + 1
    var focusedItem by remember { mutableIntStateOf(-1) }
    val barFocused = focusedItem >= 0
    val highlighted = if (barFocused) focusedItem else selected + 1
    // Posizione e larghezza di ogni voce (px, rispetto alla riga), per far scorrere la capsula.
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }

    Box(
        modifier
            .fillMaxWidth()
            .height(Spacing.TopBarHeight)
            .padding(horizontal = Spacing.ScreenH),
        contentAlignment = Alignment.CenterStart,
    ) {
        Capsule(bounds[highlighted], barFocused)
        Row(
            // Entrando nella barra (da sotto) si arriva sempre sulla sezione attiva, non sull'icona
            // che per geometria è più vicina: le voci ora sono strette e la scelta cadrebbe a caso.
            Modifier.fillMaxWidth().focusProperties { enter = { tabRequesters[selected] } }.focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.logo), "TiVì", Modifier.height(34.dp), colorFilter = ColorFilter.tint(AppColors.Primary, BlendMode.Modulate))
            Spacer(Modifier.width(14.dp))
            fun item(i: Int) = Modifier.onPlaced { c -> bounds[i] = c.positionInParent().x to c.size.width.toFloat() }
            NavItem(
                Icons.Rounded.Search, "Cerca", expanded = highlighted == 0, onCapsule = highlighted == 0 && barFocused, selected = false,
                onFocusChange = { f -> focusedItem = if (f) 0 else if (focusedItem == 0) -1 else focusedItem },
                onClick = onSearch, modifier = down.then(item(0)),
            )
            Spacer(Modifier.width(10.dp))
            sections.forEachIndexed { i, title ->
                val idx = i + 1
                NavItem(
                    icons[i], title, expanded = highlighted == idx, onCapsule = highlighted == idx && barFocused, selected = i == selected,
                    onFocusChange = { f ->
                        if (f) onSelect(i)
                        focusedItem = if (f) idx else if (focusedItem == idx) -1 else focusedItem
                    },
                    onClick = { onSelect(i) },
                    modifier = down.then(item(idx)).focusRequester(tabRequesters[i]),
                )
            }
            Spacer(Modifier.weight(1f))
            if (onUpdate != null) {
                UpdateBadge(onUpdate, down)
                Spacer(Modifier.width(10.dp))
            }
            NavItem(
                Icons.Rounded.Settings, "Impostazioni", expanded = highlighted == settingsIndex, onCapsule = highlighted == settingsIndex && barFocused, selected = false,
                onFocusChange = { f -> focusedItem = if (f) settingsIndex else if (focusedItem == settingsIndex) -1 else focusedItem },
                onClick = onSettings, modifier = down.then(item(settingsIndex)),
            )
        }
    }
}

/** Molla della capsula e dei nomi: veloce, con un accenno di rimbalzo. */
private val NavSpring = spring<Float>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)

/**
 * La capsula sotto la voce evidenziata: piena e con ombra quando la barra ha il fuoco, tenue
 * fuori. Posizione e larghezza si animano in fase di layout, senza ricomporre la barra.
 */
@Composable
private fun Capsule(target: Pair<Float, Float>?, focused: Boolean) {
    val x = remember { Animatable(0f) }
    val w = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val (tx, tw) = target ?: return@LaunchedEffect
        if (w.value == 0f) { x.snapTo(tx); w.snapTo(tw); return@LaunchedEffect }
        kotlinx.coroutines.coroutineScope {
            launch { x.animateTo(tx, NavSpring) }
            launch { w.animateTo(tw, NavSpring) }
        }
    }
    val fill by animateColorAsState(if (focused) AppColors.FocusFill else AppColors.tint(0.14f), tween(Motion.Medium), label = "capsule")
    if (target == null) return
    Box(
        Modifier
            .layout { measurable, _ ->
                val width = w.value.roundToInt().coerceAtLeast(0)
                val height = NavItemHeight.roundToPx()
                val p = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { p.place(0, 0) }
            }
            .graphicsLayer { translationX = x.value }
            .shadow(if (focused) 12.dp else 0.dp, AppShapes.Pill, clip = false)
            .background(fill, AppShapes.Pill),
    )
}

private val NavItemHeight = 46.dp

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    expanded: Boolean,
    onCapsule: Boolean,
    selected: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { onFocusChange(focused) }
    val fg by animateColorAsState(
        when {
            onCapsule -> AppColors.OnFocusFill
            selected || expanded -> AppColors.TextPrimary
            else -> AppColors.TextSecondary
        },
        tween(Motion.Fast), label = "navFg",
    )
    Row(
        modifier
            .height(NavItemHeight)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(24.dp))
        AnimatedVisibility(
            expanded,
            enter = expandHorizontally(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Start) + fadeIn(tween(Motion.Medium)),
            exit = shrinkHorizontally(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium), shrinkTowards = Alignment.Start) + fadeOut(tween(Motion.Fast)),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, modifier = Modifier.padding(start = 9.dp))
        }
    }
}

/** Aggiornamento disponibile: freccia su un tondo del colore brillante del tema. */
@Composable
private fun UpdateBadge(onClick: () -> Unit, modifier: Modifier) {
    FocusSurface(onClick = onClick, modifier = modifier.size(33.dp), shape = AppShapes.Pill, focusedScale = 1.15f, ringWidth = 3.dp) { _ ->
        Box(Modifier.size(33.dp).background(AppColors.Bright, AppShapes.Pill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ArrowUpward, "Aggiornamento disponibile", tint = AppColors.OnBright, modifier = Modifier.size(20.dp))
        }
    }
}
