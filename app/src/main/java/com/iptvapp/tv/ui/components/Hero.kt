package com.iptvapp.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.Spacing

data class HeroInfo(
    val id: String,
    val title: String,
    val meta: List<String>,
    val rating: Float?,
    val plot: String?,
    val image: String?,
)


/**
 * Sfondo a tutta larghezza. L'immagine (di solito una locandina verticale) viene decodificata
 * minuscola e poi ingrandita: si ottiene una sfocatura morbida senza effetti costosi sulla GPU.
 * Il tutto è disegnato una volta in una texture (CompositingStrategy.Offscreen).
 */
@Composable
fun Backdrop(image: String?, seedLabel: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val req = remember(image) { image?.let { ImageRequest.Builder(context).data(it).size(24, 36).build() } }
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        ArtPlaceholder(seedLabel.hashCode(), seedLabel, Modifier.fillMaxSize(), showLabel = false)
        if (req != null) AsyncImage(req, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.85f)
        val bg = AppColors.Background
        val fades = remember(bg) {
            Brush.horizontalGradient(0f to bg.copy(alpha = 0.9f), 0.65f to bg.copy(alpha = 0.2f)) to
                Brush.verticalGradient(0.4f to Color.Transparent, 1f to bg)
        }
        Box(Modifier.fillMaxSize().background(fades.first))
        Box(Modifier.fillMaxSize().background(fades.second))
    }
}

@Composable
fun MetaLine(rating: Float?, parts: List<String>, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rating != null && rating > 0f) {
            Icon(Icons.Rounded.Star, null, tint = AppColors.Rating, modifier = Modifier.size(16.dp))
            Text("%.1f".format(rating), style = MaterialTheme.typography.titleSmall)
        }
        if (parts.isNotEmpty()) {
            Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.titleSmall, color = AppColors.TextSecondary, maxLines = 1)
        }
    }
}

/** Banner in evidenza in cima alle sezioni (stile Apple TV): testo a sinistra, locandina nitida a destra. */
@Composable
fun FeaturedHero(
    info: HeroInfo,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    focusKeyPrefix: String,
    modifier: Modifier = Modifier,
    height: Dp = 400.dp,
    onFocus: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxWidth().height(height)) {
        Backdrop(info.image, info.title, Modifier.fillMaxSize())
        if (!info.image.isNullOrBlank()) {
            RemoteImage(
                info.image, 180.dp, 270.dp,
                Modifier.align(Alignment.BottomEnd).padding(end = Spacing.ScreenH + 24.dp, bottom = 16.dp).size(180.dp, 270.dp),
                radius = 20.dp,
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = Spacing.ScreenH, bottom = 8.dp)
                .width(520.dp),
        ) {
            Text("IN EVIDENZA", style = MaterialTheme.typography.labelMedium, color = AppColors.Primary)
            Spacer(Modifier.height(6.dp))
            Text(info.title, style = MaterialTheme.typography.displayMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            MetaLine(info.rating, info.meta)
            if (!info.plot.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(info.plot, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Riproduci", Icons.Rounded.PlayArrow, onPlay, focusKey = "$focusKeyPrefix/play", onFocus = onFocus)
                PillButton("Dettagli", Icons.Rounded.Info, onInfo, focusKey = "$focusKeyPrefix/info", onFocus = onFocus)
            }
        }
    }
}
