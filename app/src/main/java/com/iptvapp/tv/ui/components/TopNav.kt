package com.iptvapp.tv.ui.components

import androidx.compose.animation.Animatable as ColorAnimatable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import android.os.Build
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.R
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.drawBeamEdge
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.iptvapp.tv.i18n.tr

/**
 * Barra superiore: Cerca · sezioni · Impostazioni, ognuna con la sua icona.
 *
 * Una sola capsula scorre (lenta e morbida) sotto la voce a fuoco, che si allarga e mostra il nome;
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
    /** Novità della versione appena installata; null = nascosta. */
    onWhatsNew: (() -> Unit)? = null,
    /** Chiave della VPN in fondo a destra: collegata o no; null = nascosta. */
    vpnOn: Boolean? = null,
    onVpn: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // La barra è sovrapposta al contenuto: la ricerca geometrica del focus non sa "scendere"
    // dentro una lista che le sta sotto, quindi il ▼ è esplicito.
    val down = Modifier.focusProperties { this.down = contentRequester }
    // Voci: 0 = Cerca, 1..n = sezioni, n+1 = Impostazioni, n+2 = VPN.
    val settingsIndex = sections.size + 1
    val vpnIndex = sections.size + 2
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
        // Vetro: due capsule staccate, le sezioni e le impostazioni, larghe quanto le voci che contengono.
        if (com.iptvapp.tv.ui.theme.LocalPalette.current.glass) GlassBars(bounds, 0..sections.size, settingsIndex..(if (vpnOn != null) vpnIndex else settingsIndex))
        Capsule(bounds, highlighted, barFocused)
        Row(
            // Entrando nella barra (da sotto) si arriva sempre sulla sezione attiva, non sull'icona
            // che per geometria è più vicina: le voci ora sono strette e la scelta cadrebbe a caso.
            Modifier.fillMaxWidth().focusProperties { enter = { tabRequesters[selected] } }.focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.logo), "TiVì", Modifier.height(34.dp), colorFilter = ColorFilter.tint(if (com.iptvapp.tv.ui.theme.LocalPalette.current.glass) Color.White else AppColors.Primary, BlendMode.Modulate))
            Spacer(Modifier.width(14.dp))
            fun item(i: Int) = Modifier.onPlaced { c -> bounds[i] = c.positionInParent().x to c.size.width.toFloat() }
            NavItem(
                Icons.Rounded.Search, tr("Cerca"), expanded = highlighted == 0, onCapsule = highlighted == 0 && barFocused, selected = false,
                onFocusChange = { f -> focusedItem = if (f) 0 else if (focusedItem == 0) -1 else focusedItem },
                onClick = onSearch, modifier = down.then(item(0)),
            )
            Spacer(Modifier.width(10.dp))
            sections.forEachIndexed { i, title ->
                val idx = i + 1
                NavItem(
                    icons[i], title, expanded = highlighted == idx, onCapsule = highlighted == idx && barFocused, selected = i == selected,
                    onFocusChange = { f ->
                        focusedItem = if (f) idx else if (focusedItem == idx) -1 else focusedItem
                    },
                    onClick = { onSelect(i) },
                    // Subito, non al fotogramma dopo: un ▼ appena dietro al ▶ deve già sapere dove si è arrivati.
                    modifier = down.then(item(idx)).focusRequester(tabRequesters[i]).onFocusChanged { if (it.isFocused) onSelect(i) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (onUpdate != null) {
                UpdateBadge(onUpdate, down)
                Spacer(Modifier.width(10.dp))
            } else if (onWhatsNew != null) {
                WhatsNewPill(onWhatsNew, down)
                Spacer(Modifier.width(10.dp))
            }
            NavItem(
                Icons.Rounded.Settings, tr("Impostazioni"), expanded = highlighted == settingsIndex, onCapsule = highlighted == settingsIndex && barFocused, selected = false,
                onFocusChange = { f -> focusedItem = if (f) settingsIndex else if (focusedItem == settingsIndex) -1 else focusedItem },
                onClick = onSettings, modifier = down.then(item(settingsIndex)),
            )
            if (vpnOn != null) NavItem(
                vpnIcon(vpnOn), vpnLabel(vpnOn), expanded = highlighted == vpnIndex, onCapsule = highlighted == vpnIndex && barFocused, selected = false,
                onFocusChange = { f -> focusedItem = if (f) vpnIndex else if (focusedItem == vpnIndex) -1 else focusedItem },
                onClick = onVpn, modifier = down.then(item(vpnIndex)),
                iconTint = if (vpnOn) vpnYellow(focused = highlighted == vpnIndex && barFocused) else null,
            )
        }
    }
}

/**
 * Tempo e curva comuni a capsula e nomi, così si muovono insieme: partenza decisa e lunga frenata,
 * senza rimbalzi.
 */
private const val NavMillis = 450
private val NavEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
/**
 * Sugli Android più vecchi di 10 (box TV economici, GPU deboli) la barra non si anima: capsula, nomi
 * e colori vanno subito al loro posto.
 */
private val NavAnimated = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
private fun <T> navTween(millis: Int = NavMillis): AnimationSpec<T> = if (NavAnimated) tween(millis, easing = NavEasing) else snap()

/**
 * La barra si anima anche con le animazioni di sistema spente (opzioni sviluppatore a 0): lì Compose
 * salterebbe subito alla fine e la capsula si teletrasporterebbe da una voce all'altra.
 */
private object FullSpeed : MotionDurationScale { override val scaleFactor = 1f }

/** Come animateColorAsState, ma a velocità piena anche con le animazioni di sistema spente. */
@Composable
private fun navColor(target: Color, millis: Int = NavMillis): State<Color> {
    val c = remember { ColorAnimatable(target) }
    LaunchedEffect(target) { withContext(FullSpeed) { c.animateTo(target, navTween(millis)) } }
    return c.asState()
}

/** Le lastre dietro alle voci: seguono la loro larghezza leggendola solo nel disegno, senza ricomporre. */
@Composable
private fun GlassBars(bounds: Map<Int, Pair<Float, Float>>, vararg groups: IntRange) {
    Box(
        Modifier.fillMaxWidth().height(NavItemHeight + 10.dp).drawWithCache {
            // Sfumature solo in verticale: valgono per ogni larghezza e non si ricreano mentre le voci si aprono.
            val rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.50f), 0.4f to Color.White.copy(alpha = 0.12f), 0.75f to Color.White.copy(alpha = 0.08f), 1f to Color.White.copy(alpha = 0.26f))
            val fill = Brush.verticalGradient(listOf(Color(0xB84A4A50), Color(0xB8323236)))
            val line = 1.dp.toPx()
            val pad = 5.dp.toPx() // quanto la capsula dista dal bordo sopra e sotto: gli angoli restano concentrici
            onDrawBehind {
                for (g in groups) {
                    val a = bounds[g.first] ?: continue
                    val b = bounds[g.last] ?: continue
                    val left = a.first - pad
                    val width = b.first + b.second + pad - left
                    drawRoundRect(fill, Offset(left, 0f), Size(width, size.height), CornerRadius(size.height / 2))
                    drawRoundRect(rim, Offset(left + line / 2, line / 2), Size(width - line, size.height - line), CornerRadius(size.height / 2), style = Stroke(line))
                }
            }
        },
    )
}

/**
 * La capsula sotto la voce evidenziata: piena e con ombra quando la barra ha il fuoco, tenue fuori.
 *
 * Va dal punto in cui si trova a quello *attuale* della voce di destinazione, che intanto si allarga
 * per mostrare il nome: a fine corsa coincide con la voce, senza inseguimenti né scatti. Posizione e
 * larghezza si leggono solo in layout e disegno, quindi la barra non si ricompone a ogni fotogramma.
 */
@Composable
private fun Capsule(bounds: Map<Int, Pair<Float, Float>>, target: Int, focused: Boolean) {
    // Dove si trova la capsula ora: non è stato, cambia a ogni fotogramma.
    val now = remember { floatArrayOf(Float.NaN, 0f) }
    // Punto di partenza e avanzamento si fissano già nella composizione in cui cambia la voce: se si
    // aspettasse l'effetto, il primo fotogramma disegnerebbe la capsula già sulla voce nuova.
    val from = remember(target) { now.copyOf() }
    val progress = remember(target) { Animatable(0f) }
    LaunchedEffect(target) { withContext(FullSpeed) { progress.animateTo(1f, navTween()) } }
    fun rect(): Pair<Float, Float>? {
        val (tx, tw) = bounds[target] ?: return null
        val p = progress.value
        val x = if (from[0].isNaN()) tx else from[0] + (tx - from[0]) * p
        val w = if (from[0].isNaN()) tw else from[1] + (tw - from[1]) * p
        now[0] = x; now[1] = w
        return x to w
    }
    val fill = navColor(if (focused) AppColors.FocusFill else AppColors.tint(0.14f))
    val beam = com.iptvapp.tv.ui.theme.LocalPalette.current.beam
    // Material e vetro sono piatti: solo un filo d'ombra attaccato alla capsula, niente alone.
    val flat = !beam
    val shadow = remember { Animatable(if (focused) 1f else 0f) }
    LaunchedEffect(focused) { withContext(FullSpeed) { shadow.animateTo(if (focused) 1f else 0f, navTween()) } }
    Box(
        Modifier
            .layout { measurable, _ ->
                val width = (rect()?.second ?: 0f).roundToInt().coerceAtLeast(0)
                val height = NavItemHeight.roundToPx()
                val p = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { p.place(0, 0) }
            }
            .graphicsLayer { translationX = rect()?.first ?: 0f }
            .drawBehind {
                // Ombra morbida fatta di aloni sovrapposti, leggermente spostata in basso: quella vera
                // (elevazione) si ricalcola a ogni passo della corsa e su un Chromecast fa perdere fotogrammi.
                val s = shadow.value
                if (s > 0f && flat) drawRoundRect(
                    Color.Black.copy(alpha = 0.16f * s), topLeft = Offset(0f, 1.dp.toPx()), size = size,
                    cornerRadius = CornerRadius(size.height / 2),
                ) else if (s > 0f) for (k in 1..5) {
                    val g = k * 2.5.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.075f * s),
                        topLeft = Offset(-g, -g + 4.dp.toPx()),
                        size = Size(size.width + 2 * g, size.height + 2 * g),
                        cornerRadius = CornerRadius(if (beam) g else size.height / 2 + g),
                    )
                }
                drawRoundRect(fill.value, cornerRadius = CornerRadius(if (beam) 2.dp.toPx() else size.height / 2))
                if (beam && s > 0f) drawBeamEdge(s)
            },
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
    iconTint: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { onFocusChange(focused) }
    val fg = navColor(
        when {
            onCapsule -> AppColors.OnFocusFill
            selected || expanded -> AppColors.TextPrimary
            else -> AppColors.TextSecondary
        },
        NavMillis * 2 / 3,
    )
    Row(
        modifier
            .height(NavItemHeight)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val painter = rememberVectorPainter(icon)
        Box(
            Modifier.size(24.dp).semantics { contentDescription = label }
                .drawBehind { with(painter) { draw(size, colorFilter = ColorFilter.tint(iconTint ?: fg.value)) } },
        )
        // Il nome si apre e si chiude con lo stesso passo della capsula; il testo compare a metà corsa.
        // Larghezza, trasparenza e colore si leggono solo in layout e disegno: nessuna ricomposizione per fotogramma.
        val open = remember { Animatable(if (expanded) 1f else 0f) }
        LaunchedEffect(expanded) { withContext(FullSpeed) { open.animateTo(if (expanded) 1f else 0f, navTween()) } }
        BasicText(
            label, style = MaterialTheme.typography.labelLarge, color = { fg.value }, maxLines = 1, softWrap = false,
            modifier = Modifier
                .graphicsLayer { clip = true; alpha = ((open.value - 0.3f) / 0.7f).coerceIn(0f, 1f) }
                .layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                    val w = (p.width * open.value).roundToInt()
                    layout(w, p.height) { p.place(0, 0) }
                }
                .padding(start = 9.dp),
        )
    }
}

/** L'app è appena stata aggiornata: apre le novità. */
@Composable
private fun WhatsNewPill(onClick: () -> Unit, modifier: Modifier) {
    FocusSurface(onClick = onClick, modifier = modifier.height(33.dp), shape = AppShapes.Pill, focusedScale = 1.08f, ringWidth = 3.dp) { _ ->
        Row(Modifier.height(33.dp).background(AppColors.Bright, AppShapes.Pill).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = AppColors.OnBright, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
            Text(tr("Novità"), style = MaterialTheme.typography.labelLarge, color = AppColors.OnBright, maxLines = 1)
        }
    }
}

/** Aggiornamento disponibile: freccia su un tondo del colore brillante del tema. */
@Composable
private fun UpdateBadge(onClick: () -> Unit, modifier: Modifier) {
    FocusSurface(onClick = onClick, modifier = modifier.size(33.dp), shape = AppShapes.Pill, focusedScale = 1.15f, ringWidth = 3.dp) { _ ->
        Box(Modifier.size(33.dp).background(AppColors.Bright, AppShapes.Pill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ArrowUpward, tr("Aggiornamento disponibile"), tint = AppColors.OnBright, modifier = Modifier.size(20.dp))
        }
    }
}
