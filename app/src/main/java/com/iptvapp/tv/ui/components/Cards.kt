package com.iptvapp.tv.ui.components

import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Scale
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes

object CardSize {
    val PosterW = 124.dp
    val PosterH = 186.dp
    val WideW = 232.dp
    val WideH = 130.dp
    /** Card 16:9 più bassa, per "Continua a guardare" sopra il banner. */
    val SmallWideW = 176.dp
    val SmallWideH = 99.dp
    /** Pulsantini sotto la card a fuoco ([CardAction]). */
    val ActionH = 32.dp
    val ChannelW = 196.dp
    val ChannelH = 110.dp
    val CardRadius = 16.dp
}

private val palettes = listOf(
    Color(0xFF3B2A77) to Color(0xFFB0476E),
    Color(0xFF0F4C5C) to Color(0xFF5FA8A0),
    Color(0xFF5B2333) to Color(0xFFE07A5F),
    Color(0xFF22313F) to Color(0xFF6C8EAD),
    Color(0xFF3D348B) to Color(0xFF7678ED),
    Color(0xFF283618) to Color(0xFF8A9A5B),
    Color(0xFF6A040F) to Color(0xFFDC2F02),
    Color(0xFF1B263B) to Color(0xFF778DA9),
    Color(0xFF432818) to Color(0xFFBB9457),
    Color(0xFF2D00F7) to Color(0xFF8900F2),
)

fun artBrush(seed: Int): Brush {
    val (a, b) = palettes[Math.floorMod(seed, palettes.size)]
    return Brush.linearGradient(listOf(a, b))
}

/** Segnaposto colorato con iniziali: resta visibile se l'immagine manca o non si carica. */
@Composable
fun ArtPlaceholder(seed: Int, label: String, modifier: Modifier = Modifier, showLabel: Boolean = true, shape: Shape = RectangleShape) {
    val brush = remember(seed) { artBrush(seed) }
    Box(modifier.background(brush, shape), contentAlignment = Alignment.Center) {
        if (showLabel) {
            Text(
                remember(label) { label.split(" ").filter { it.length > 2 }.take(2).joinToString("") { it.first().uppercase() } },
                fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White.copy(alpha = 0.22f),
            )
        }
    }
}

/**
 * Immagine remota decodificata alla misura esatta, con angoli arrotondati "cotti" nella bitmap
 * (una volta sola, in cache) invece di ritagliarla a ogni fotogramma.
 */
@Composable
fun RemoteImage(
    url: String?,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    radius: Dp = 0.dp,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val density = LocalDensity.current
    // Angoli arrotondati "cotti" nell'immagine (in background) e non ritagliati in disegno:
    // sulla GPU della Chromecast il ritaglio arrotondato crea un livello fuori schermo per ogni card.
    val corner = AppShapes.corner(radius)
    // Fit = logo di un canale (le locandine riempiono il riquadro).
    val palette = com.iptvapp.tv.ui.theme.LocalPalette.current
    val plate = if (palette.isLight && contentScale == ContentScale.Fit) com.iptvapp.tv.ui.theme.Palettes.version(palette.id, light = false).surfaceHighest.toArgb() else null
    val request = remember(url, width, height, corner, plate) {
        val w = with(density) { width.roundToPx() }
        val h = with(density) { height.roundToPx() }
        ImageRequest.Builder(context)
            .data(url)
            .size(w, h)
            .scale(if (contentScale == ContentScale.Fit) Scale.FIT else Scale.FILL)
            .apply {
                if (corner > 0.dp) transformations(RoundedCornersTransformation(with(density) { corner.toPx() }))
                else if (plate != null) transformations(LogoPlate(plate))
            }
            .build()
    }
    AsyncImage(model = request, contentDescription = null, contentScale = contentScale, modifier = modifier)
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = AppColors.Primary) {
    Box(modifier.height(4.dp).background(Color.White.copy(alpha = 0.25f), AppShapes.Pill)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color, AppShapes.Pill))
    }
}

@Composable
fun PosterCard(
    title: String, image: String?, focusKey: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null, focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(modifier.width(CardSize.PosterW)) {
        FocusSurface(onClick = onClick, onLongClick = onLongClick, focusKey = focusKey, focusRequester = focusRequester, modifier = Modifier.size(CardSize.PosterW, CardSize.PosterH)) {
            ArtPlaceholder(title.hashCode(), title, Modifier.fillMaxSize(), shape = AppShapes.Card)
            RemoteImage(image, CardSize.PosterW, CardSize.PosterH, Modifier.fillMaxSize(), radius = CardSize.CardRadius)
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = AppColors.TextSecondary)
    }
}

/** Pulsantino sotto una card: solo icona, a fuoco si allarga e mostra il nome. */
@Composable
fun CardAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    /** Nome visibile anche senza fuoco. */
    alwaysLabel: Boolean = false,
) {
    FocusSurface(onClick = onClick, modifier = modifier.height(CardSize.ActionH), shape = AppShapes.Pill, focusedScale = 1f, ringWidth = 0.dp) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxHeight().background(if (focused) AppColors.FocusFill else AppColors.tint(0.12f), AppShapes.Pill).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.tv.material3.Icon(icon, label, tint = fg, modifier = Modifier.size(18.dp))
            if (focused || alwaysLabel) Text(
                label, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, softWrap = false,
                modifier = Modifier.padding(start = 6.dp, end = 5.dp),
            )
        }
    }
}

/** Card 16:9 con avanzamento: "Continua a guardare", catchup, episodi. */
@Composable
fun WideCard(
    title: String, subtitle: String?, image: String?, progress: Float?, focusKey: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    small: Boolean = false,
) {
    val w = if (small) CardSize.SmallWideW else CardSize.WideW
    val h = if (small) CardSize.SmallWideH else CardSize.WideH
    Column(modifier.width(w)) {
        FocusSurface(onClick = onClick, onLongClick = onLongClick, focusKey = focusKey, focusRequester = focusRequester, focusedScale = if (small) 1.08f else 1.06f, modifier = Modifier.size(w, h)) {
            ArtPlaceholder(title.hashCode(), title, Modifier.fillMaxSize(), shape = AppShapes.Card)
            RemoteImage(image, w, h, Modifier.fillMaxSize(), radius = CardSize.CardRadius)
            if (progress != null) {
                ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(if (small) 8.dp else 10.dp))
            }
        }
        Spacer(Modifier.height(if (small) 6.dp else 8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ChannelCard(
    name: String,
    number: Int,
    logo: String?,
    subtitle: String?,
    focusKey: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    badge: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** Dimensione rispetto alla card normale (es. 0.7 per i canali recenti). */
    scale: Float = 1f,
) {
    Column(modifier.width(CardSize.ChannelW * scale)) {
        FocusSurface(onClick = onClick, onLongClick = onLongClick, focusKey = focusKey, focusedScale = 1.06f, modifier = Modifier.size(CardSize.ChannelW * scale, CardSize.ChannelH * scale)) {
            Box(Modifier.fillMaxSize().background(AppColors.SurfaceHigh, AppShapes.Card))
            if (logo.isNullOrBlank()) {
                Box(
                    Modifier.align(Alignment.Center).size(72.dp * scale, 44.dp * scale).background(remember(name) { artBrush(name.hashCode()) }, AppShapes.Small),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name.take(3).uppercase(), fontWeight = FontWeight.Black, fontSize = 16.sp, color = Color.White, maxLines = 1)
                }
            } else {
                RemoteImage(logo, 120.dp * scale, 64.dp * scale, Modifier.align(Alignment.Center).size(120.dp * scale, 64.dp * scale), contentScale = ContentScale.Fit)
            }
            Text(
                number.toString(), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
            )
            if (badge != null) {
                Text(
                    badge, style = MaterialTheme.typography.labelMedium, color = AppColors.OnPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(AppColors.Primary, AppShapes.Pill).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
