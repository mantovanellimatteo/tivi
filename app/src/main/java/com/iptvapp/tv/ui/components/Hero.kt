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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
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
import com.iptvapp.tv.ui.theme.LocalPalette
import com.iptvapp.tv.ui.theme.Spacing
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.tr

data class HeroInfo(
    val id: String,
    val title: String,
    val meta: List<String>,
    val rating: Float?,
    val plot: String?,
    val image: String?,
    /** Etichetta sopra il titolo. */
    val label: String = tr("IN EVIDENZA"),
)


/**
 * Sfondo a tutta larghezza. L'immagine (di solito una locandina verticale) viene decodificata
 * minuscola e poi ingrandita: si ottiene una sfocatura morbida senza effetti costosi sulla GPU.
 * Il tutto è disegnato una volta in una texture (CompositingStrategy.Offscreen).
 */
@Composable
fun Backdrop(image: String?, seedLabel: String, modifier: Modifier = Modifier, fadeTop: Boolean = false) {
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
        // Con un fondo sfumato (vetro, decoder) sfumare verso un colore pieno lascerebbe un taglio netto in basso:
        // si dissolve l'immagine stessa e sotto si vede il fondo vero.
        val palette = LocalPalette.current
        if (!fadeTop && palette.drawn) Box(Modifier.fillMaxSize().drawBehind { drawRect(FadeBottomMask, blendMode = BlendMode.DstIn) })
        else if (!fadeTop) Box(Modifier.fillMaxSize().background(fades.second))
        // Banner compatto in mezzo alla pagina: si dissolve sopra e sotto nel fondo del tema (anche se
        // sfumato), senza bordi netti. Maschera nel livello già disegnato una volta: nessun costo per fotogramma.
        else Box(Modifier.fillMaxSize().drawBehind { drawRect(FadeMask, blendMode = BlendMode.DstIn) })
    }
}

/** Alcuni fornitori scrivono le trame con entità HTML (&quot; &amp; …): si mostrano i caratteri veri. */
private fun plainText(s: String): String = if ('&' !in s) s else s
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")

private val FadeBottomMask = Brush.verticalGradient(0.4f to Color.Black, 1f to Color.Transparent)
private val FadeMask = Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent)

@Composable
fun MetaLine(rating: Float?, parts: List<String>, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rating != null && rating > 0f) {
            Icon(Icons.Rounded.Star, null, tint = AppColors.Rating, modifier = Modifier.size(16.dp))
            Text("%.1f".format(Lang.locale, rating), style = MaterialTheme.typography.titleSmall)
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
    /** Versione bassa, sotto "Continua a guardare": titolo più piccolo, senza trama, locandina ridotta. */
    compact: Boolean = false,
    // Compatto: lascia spuntare la riga sotto, così ▼ dal banner ci arriva (la lista carica solo ciò che si vede).
    height: Dp = if (compact) 172.dp else 400.dp,
    onFocus: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxWidth().height(height)) {
        Backdrop(info.image, info.title, Modifier.fillMaxSize(), fadeTop = compact)
        if (!info.image.isNullOrBlank()) {
            val (pw, ph) = if (compact) 100.dp to 150.dp else 180.dp to 270.dp
            RemoteImage(
                info.image, pw, ph,
                Modifier.align(Alignment.BottomEnd).padding(end = Spacing.ScreenH + 24.dp, bottom = if (compact) 10.dp else 16.dp).size(pw, ph),
                radius = if (compact) 16.dp else 20.dp,
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = Spacing.ScreenH, bottom = 8.dp)
                .width(520.dp),
        ) {
            Text(info.label, style = MaterialTheme.typography.labelMedium, color = AppColors.Overline)
            Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
            Text(
                info.title, style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
            MetaLine(info.rating, info.meta)
            if (!compact && !info.plot.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(plainText(info.plot), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(tr("Riproduci"), Icons.Rounded.PlayArrow, onPlay, focusKey = "$focusKeyPrefix/play", onMedia = true, onFocus = onFocus)
                PillButton(tr("Dettagli"), Icons.Rounded.Info, onInfo, focusKey = "$focusKeyPrefix/info", onMedia = true, onFocus = onFocus)
            }
        }
    }
}
