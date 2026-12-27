package com.iptvapp.tv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

/** Combinazione di colori dell'interfaccia. I contenuti video restano sempre su nero. */
@Immutable
data class Palette(
    val id: String,
    val name: String,
    val isLight: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val surfaceHighest: Color,
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val focusFill: Color,
    val onFocusFill: Color,
    /** Colore brillante per gli avvisi (es. aggiornamento disponibile) e testo che ci sta sopra. */
    val bright: Color,
    val onBright: Color,
    /** Tema "vetro": sfondo sfumato, superfici trasparenti con bordo luminoso, sfocatura dietro i menu. */
    val glass: Boolean = false,
    /** Tema delle feste: fondo con riflessi colorati e una leggera nevicata nelle schermate principali. */
    val festive: Boolean = false,
) {
    /** Colore "inchiostro" per velature e superfici leggere: bianco sui temi scuri, quasi nero su quelli chiari. */
    val ink: Color get() = if (isLight) Color(0xFF0B1220) else Color.White
}

object Palettes {
    val Viola = Palette(
        "viola", "Viola", false,
        background = Color(0xFF0E0F13), surface = Color(0xFF1A1B22), surfaceHigh = Color(0xFF262833), surfaceHighest = Color(0xFF33354A),
        primary = Color(0xFFB9A3FF), onPrimary = Color(0xFF21005D), accent = Color(0xFFFFB4A1),
        textPrimary = Color(0xFFF1EFF7), textSecondary = Color(0xFFB4B1C0), textTertiary = Color(0xFF928F9F),
        focusFill = Color(0xFFF7F4FF), onFocusFill = Color(0xFF14121C),
        bright = Color(0xFF9B6BFF), onBright = Color(0xFFFFFFFF),
    )
    val Azzurro = Palette(
        "azzurro", "Chiaro e azzurro", true,
        background = Color(0xFFF3F6FA), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFE4EBF4), surfaceHighest = Color(0xFFD2DDEA),
        primary = Color(0xFF0A7CFF), onPrimary = Color(0xFFFFFFFF), accent = Color(0xFF00A3E0),
        textPrimary = Color(0xFF0E1726), textSecondary = Color(0xFF4A5668), textTertiary = Color(0xFF5D697B),
        focusFill = Color(0xFF0A7CFF), onFocusFill = Color(0xFFFFFFFF),
        bright = Color(0xFF00B2FF), onBright = Color(0xFFFFFFFF),
    )
    val CartaDaZucchero = Palette(
        "zucchero", "Carta da zucchero", false,
        background = Color(0xFF0C1117), surface = Color(0xFF161E28), surfaceHigh = Color(0xFF202A36), surfaceHighest = Color(0xFF2C3846),
        primary = Color(0xFF93B4D8), onPrimary = Color(0xFF0A1E33), accent = Color(0xFFC9DAEC),
        textPrimary = Color(0xFFEDF2F7), textSecondary = Color(0xFFAAB6C3), textTertiary = Color(0xFF8693A1),
        focusFill = Color(0xFFEAF1F8), onFocusFill = Color(0xFF0F1720),
        bright = Color(0xFF5FB0FF), onBright = Color(0xFF041A33),
    )
    val Petrolio = Palette(
        "petrolio", "Nero e petrolio", false,
        background = Color(0xFF000000), surface = Color(0xFF0A0E0F), surfaceHigh = Color(0xFF131A1B), surfaceHighest = Color(0xFF1D2729),
        primary = Color(0xFF3FAEB5), onPrimary = Color(0xFF001A1C), accent = Color(0xFF7FD0D4),
        textPrimary = Color(0xFFECEFEF), textSecondary = Color(0xFFA6AFB0), textTertiary = Color(0xFF7A8586),
        focusFill = Color(0xFFE6F3F4), onFocusFill = Color(0xFF041314),
        bright = Color(0xFF19D3DA), onBright = Color(0xFF002224),
    )
    val Mattone = Palette(
        "mattone", "Mattone", false,
        background = Color(0xFF110D0C), surface = Color(0xFF1D1715), surfaceHigh = Color(0xFF29211F), surfaceHighest = Color(0xFF382D2A),
        primary = Color(0xFFE0866A), onPrimary = Color(0xFF3B0E03), accent = Color(0xFFF2B8A2),
        textPrimary = Color(0xFFF6EFEC), textSecondary = Color(0xFFBFB2AD), textTertiary = Color(0xFF968884),
        focusFill = Color(0xFFFCF3EF), onFocusFill = Color(0xFF1C110E),
        bright = Color(0xFFFF6B3D), onBright = Color(0xFF2A0A00),
    )
    val Vetro = Palette(
        "vetro", "Vetro", false,
        background = Color(0xFF080A16),
        surface = Color(0x14FFFFFF), surfaceHigh = Color(0x1FFFFFFF), surfaceHighest = Color(0x2EFFFFFF),
        primary = Color(0xFF9AD8FF), onPrimary = Color(0xFF00263D), accent = Color(0xFFC9B8FF),
        textPrimary = Color(0xFFF6F8FF), textSecondary = Color(0xFFC6CCDC), textTertiary = Color(0xFF8F97AD),
        focusFill = Color(0xEBFFFFFF), onFocusFill = Color(0xFF0A0F24),
        bright = Color(0xFFFFA24C), onBright = Color(0xFF2A1200),
        glass = true,
    )
    val Natale = Palette(
        "natale", "Natale", false,
        background = Color(0xFF05130C), surface = Color(0xFF0D2318), surfaceHigh = Color(0xFF153222), surfaceHighest = Color(0xFF20432F),
        primary = Color(0xFFE6C36A), onPrimary = Color(0xFF2B1D00), accent = Color(0xFFE0645C),
        textPrimary = Color(0xFFF8F3E6), textSecondary = Color(0xFFC9CDBB), textTertiary = Color(0xFF909886),
        focusFill = Color(0xFFF4E2A8), onFocusFill = Color(0xFF1C1505),
        bright = Color(0xFFC8262E), onBright = Color(0xFFFFFFFF),
        festive = true,
    )
    val all = listOf(Viola, Azzurro, CartaDaZucchero, Petrolio, Mattone, Vetro, Natale)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: Viola
}

val LocalPalette = staticCompositionLocalOf { Palettes.Viola }

/** Colori del tema in uso (da [LocalPalette]): si leggono solo dentro una funzione @Composable. */
object AppColors {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
    val SurfaceHigh: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surfaceHigh
    val SurfaceHighest: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surfaceHighest
    val Primary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.primary
    val OnPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onPrimary
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textSecondary
    val TextTertiary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textTertiary
    /** Anello di focus e pulsante a fuoco (pieno con testo a contrasto). */
    val FocusRing: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.focusFill
    val FocusFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.focusFill
    val OnFocusFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onFocusFill
    val Bright: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bright
    val OnBright: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onBright
    /**
     * Voce scelta ma non a fuoco (gruppo, stagione, giorno…). Dove il colore principale somiglia troppo a quello
     * del fuoco (tema chiaro, Natale) si usa una tinta più tenue, se no sembrano a fuoco due voci insieme.
     */
    val SelectedFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.isLight || it.festive) it.primary.copy(alpha = 0.32f).compositeOver(it.surfaceHigh) else it.primary }
    val OnSelectedFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.isLight || it.festive) it.textPrimary else it.onPrimary }
    /** Programma in onda nella guida: si stacca da quelli futuri ([SurfaceHigh]) ma non quanto il fuoco. */
    val OnAirFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { it.primary.copy(alpha = if (it.isLight) 0.35f else 0.28f).compositeOver(it.surfaceHigh) }
    /** Velatura leggera per superfici non a fuoco: si adatta a tema chiaro o scuro. */
    @Composable @ReadOnlyComposable
    fun tint(alpha: Float): Color = LocalPalette.current.ink.copy(alpha = if (LocalPalette.current.isLight) alpha * 0.9f else alpha)

    val Live = Color(0xFFFF5449)
    val Rating = Color(0xFFF5C518)
    val Scrim = Color(0x99000000)
}

object AppShapes {
    val Card = RoundedCornerShape(16.dp)
    val CardLarge = RoundedCornerShape(24.dp)
    val Pill = RoundedCornerShape(50)
    val Small = RoundedCornerShape(8.dp)
}

object Spacing {
    /** Margine orizzontale "overscan safe" dello schermo (5% di 960dp). */
    val ScreenH = 48.dp
    val ScreenV = 27.dp
    val RowGap = 20.dp
    val CardGap = 16.dp
    val TopBarHeight = 72.dp
}

object Motion {
    const val Fast = 150
    const val Medium = 250
    /** Curva "emphasized" di Material 3 Expressive. */
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

private fun colorsFor(p: Palette) = if (p.isLight) lightColorScheme(
    primary = p.primary, onPrimary = p.onPrimary, secondary = p.accent, background = p.background, surface = p.surface,
    surfaceVariant = p.surfaceHigh, onBackground = p.textPrimary, onSurface = p.textPrimary, onSurfaceVariant = p.textSecondary, error = AppColors.Live,
) else darkColorScheme(
    primary = p.primary, onPrimary = p.onPrimary, secondary = p.accent, background = p.background, surface = p.surface,
    surfaceVariant = p.surfaceHigh, onBackground = p.textPrimary, onSurface = p.textPrimary, onSurfaceVariant = p.textSecondary, error = AppColors.Live,
)

private val typography = Typography(
    displayMedium = TextStyle(fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
    // Senza una misura nostra varrebbe quella di Material (11 sp): da tre metri non si legge.
    labelSmall = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun AppTheme(palette: Palette = Palettes.Viola, content: @Composable () -> Unit) {
    val scheme = remember(palette) { colorsFor(palette) }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            // I testi senza colore esplicito usano LocalContentColor, che fuori da una Surface è nero:
            // il colore predefinito è quindi il testo principale del tema.
            CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides palette.textPrimary) {
                // Fondo del tema sotto ogni schermata (la finestra di sistema ha un colore fisso).
                // Il fondo vetro sta in un livello a parte, disegnato una volta e poi riusato: se no ogni
                // fotogramma (anche solo la capsula della barra che scorre) ridipinge quattro sfumature a
                // tutto schermo, e su un Chromecast la GPU non ce la fa.
                Box(Modifier.fillMaxSize()) {
                    if (palette.glass || palette.festive) Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.glassBackdrop(palette))
                    else Box(Modifier.fillMaxSize().background(palette.background))
                    content()
                }
            }
        }
    }
}

/** Sopra il video (lettori, pannelli rapidi) il tema chiaro non è leggibile: si usa la sua variante scura. */
@Composable
fun VideoTheme(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    // Un contenuto solo per tutti i rami: cambiando tema il lettore si sposta, non si ricrea (se no il canale
    // ripartirebbe da capo, anche con l'app in background: il tema può cambiare dal launcher o dalla share).
    val current by rememberUpdatedState(content)
    val body = remember { movableContentOf { current() } }
    // Sopra il video il vetro trasparente non si leggerebbe: vetro fumé, quasi opaco.
    if (p.glass) {
        val smoke = remember(p) { p.copy(surface = Color(0xD9101322), surfaceHigh = Color(0xE61A1E30), surfaceHighest = Color(0xF0262B40)) }
        CompositionLocalProvider(LocalPalette provides smoke) { body() }
        return
    }
    if (!p.isLight) body() else AppTheme(Palettes.Viola.copy(primary = Color(0xFF5AAEFF), onPrimary = Color(0xFF00213F), accent = p.accent), body)
}

/**
 * Fondo dei temi vetro e Natale: alcune macchie di colore molto sfumate (blu e viola per il vetro;
 * rosso scuro, verde e un bagliore d'oro per il Natale). Disegnate una volta
 * (gradienti radiali in cache, nessuna animazione): costano quanto un fondo pieno.
 */
fun Modifier.glassBackdrop(p: Palette): Modifier = drawWithCache {
    val w = size.width; val h = size.height; val r = maxOf(w, h)
    val blobs = (if (p.festive) listOf(
        Triple(Offset(w * 0.10f, h * 0.05f), r * 0.55f, Color(0xFF8A1520)),
        Triple(Offset(w * 0.95f, h * 0.20f), r * 0.50f, Color(0xFF0F6A3A)),
        Triple(Offset(w * 0.72f, h * 1.00f), r * 0.55f, Color(0xFF7A5A12)),
        Triple(Offset(w * 0.02f, h * 0.95f), r * 0.40f, Color(0xFF6E0F18)),
    ) else listOf(
        Triple(Offset(w * 0.12f, h * 0.08f), r * 0.55f, Color(0xFF3B2B9E)),
        Triple(Offset(w * 0.92f, h * 0.18f), r * 0.50f, Color(0xFF0E6E8C)),
        Triple(Offset(w * 0.70f, h * 1.00f), r * 0.60f, Color(0xFF6A1F7A)),
        Triple(Offset(w * 0.05f, h * 0.95f), r * 0.40f, Color(0xFF123E6B)),
    )).map { (c, rad, col) -> Brush.radialGradient(listOf(col.copy(alpha = 0.55f), col.copy(alpha = 0f)), c, rad) }
    onDrawBehind {
        drawRect(p.background)
        blobs.forEach { drawRect(it) }
    }
}

/** Bordo "riflesso" del vetro: più luminoso in alto a sinistra, quasi invisibile in basso a destra. */
fun glassEdgeBrush(strong: Boolean = false) = Brush.linearGradient(
    0f to Color.White.copy(alpha = if (strong) 0.95f else 0.38f),
    0.5f to Color.White.copy(alpha = if (strong) 0.55f else 0.10f),
    1f to Color.White.copy(alpha = if (strong) 0.75f else 0.20f),
)
