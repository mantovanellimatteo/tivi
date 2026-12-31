package com.iptvapp.tv.ui.theme

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import com.iptvapp.tv.data.settings.AppSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.transformLatest
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    /** Tema da decoder: blu sfumato con un taglio di luce, angoli vivi, voce a fuoco scura con cornice e bagliori. */
    val beam: Boolean = false,
) {
    /** Il fondo è un disegno ([glassBackdrop]) e non un colore pieno. */
    val drawn: Boolean get() = glass || beam
    /** Colore "inchiostro" per velature e superfici leggere: bianco sui temi scuri, quasi nero su quelli chiari. */
    val ink: Color get() = if (isLight) Color(0xFF0B1220) else Color.White
}

/**
 * I temi: tre Material (chiari o scuri, anche in automatico col sole), il vetro e quello da decoder.
 * Una versione chiara e la sua scura hanno lo stesso id: quale mostrare lo decide [resolve].
 */
object Palettes {
    val Viola = Palette(
        "viola", "Viola", false,
        background = Color(0xFF0E0F13), surface = Color(0xFF1A1B22), surfaceHigh = Color(0xFF262833), surfaceHighest = Color(0xFF33354A),
        primary = Color(0xFFB9A3FF), onPrimary = Color(0xFF21005D), accent = Color(0xFFFFB4A1),
        textPrimary = Color(0xFFF1EFF7), textSecondary = Color(0xFFB4B1C0), textTertiary = Color(0xFF928F9F),
        focusFill = Color(0xFFF7F4FF), onFocusFill = Color(0xFF14121C),
        bright = Color(0xFF7C4DFF), onBright = Color(0xFFFFFFFF),
    )
    private val ViolaLight = Palette(
        "viola", "Viola", true,
        background = Color(0xFFF8F5FF), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFEAE4F6), surfaceHighest = Color(0xFFDBD2EE),
        primary = Color(0xFF6A4BDB), onPrimary = Color(0xFFFFFFFF), accent = Color(0xFFB4553A),
        textPrimary = Color(0xFF1B1823), textSecondary = Color(0xFF4A4559), textTertiary = Color(0xFF615B70),
        focusFill = Color(0xFF6A4BDB), onFocusFill = Color(0xFFFFFFFF),
        bright = Color(0xFF7C4DFF), onBright = Color(0xFFFFFFFF),
    )
    val CartaDaZucchero = Palette(
        "zucchero", "Carta da zucchero", false,
        background = Color(0xFF0C1117), surface = Color(0xFF161E28), surfaceHigh = Color(0xFF202A36), surfaceHighest = Color(0xFF2C3846),
        primary = Color(0xFF93B4D8), onPrimary = Color(0xFF0A1E33), accent = Color(0xFFC9DAEC),
        textPrimary = Color(0xFFEDF2F7), textSecondary = Color(0xFFAAB6C3), textTertiary = Color(0xFF8693A1),
        focusFill = Color(0xFFEAF1F8), onFocusFill = Color(0xFF0F1720),
        bright = Color(0xFF5FB0FF), onBright = Color(0xFF041A33),
    )
    private val CartaDaZuccheroLight = Palette(
        "zucchero", "Carta da zucchero", true,
        background = Color(0xFFF2F6FA), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFDFE8F1), surfaceHighest = Color(0xFFCBD8E6),
        primary = Color(0xFF34618F), onPrimary = Color(0xFFFFFFFF), accent = Color(0xFF4E7FA8),
        textPrimary = Color(0xFF0F1926), textSecondary = Color(0xFF435262), textTertiary = Color(0xFF566575),
        focusFill = Color(0xFF34618F), onFocusFill = Color(0xFFFFFFFF),
        bright = Color(0xFF0A6FDB), onBright = Color(0xFFFFFFFF),
    )
    val Mattone = Palette(
        "mattone", "Mattone", false,
        background = Color(0xFF110D0C), surface = Color(0xFF1D1715), surfaceHigh = Color(0xFF29211F), surfaceHighest = Color(0xFF382D2A),
        primary = Color(0xFFE0866A), onPrimary = Color(0xFF3B0E03), accent = Color(0xFFF2B8A2),
        textPrimary = Color(0xFFF6EFEC), textSecondary = Color(0xFFBFB2AD), textTertiary = Color(0xFF968884),
        focusFill = Color(0xFFFCF3EF), onFocusFill = Color(0xFF1C110E),
        bright = Color(0xFFFF6B3D), onBright = Color(0xFF2A0A00),
    )
    private val MattoneLight = Palette(
        "mattone", "Mattone", true,
        background = Color(0xFFFCF6F3), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFF3E3DC), surfaceHighest = Color(0xFFE7CFC5),
        primary = Color(0xFFA3452A), onPrimary = Color(0xFFFFFFFF), accent = Color(0xFFB96A4C),
        textPrimary = Color(0xFF231511), textSecondary = Color(0xFF5B443C), textTertiary = Color(0xFF705850),
        focusFill = Color(0xFFA3452A), onFocusFill = Color(0xFFFFFFFF),
        bright = Color(0xFFC9400F), onBright = Color(0xFFFFFFFF),
    )
    /** Grigi neutri e bianco, come i sistemi Apple in scuro: il colore lo mettono le copertine. Blu solo per i dettagli. */
    val Vetro = Palette(
        "vetro", "Vetro liquido", false,
        background = Color(0xFF0B0B0D), surface = Color(0x33787880), surfaceHigh = Color(0x4D787880), surfaceHighest = Color(0x73787880),
        primary = Color(0xFF5EB0FF), onPrimary = Color(0xFF00182E), accent = Color(0xFFFF9F0A),
        textPrimary = Color(0xFFFFFFFF), textSecondary = Color(0xFFBCBCC4), textTertiary = Color(0xFF9C9CA4),
        focusFill = Color(0xFFFFFFFF), onFocusFill = Color(0xFF1C1C1E),
        bright = Color(0xFFD70015), onBright = Color(0xFFFFFFFF),
        glass = true,
    )
    val Satellite = Palette(
        "satellite", "Blu satellite", false,
        background = Color(0xFF0F2C9C), surface = Color(0xFF12339F), surfaceHigh = Color(0xFF1A43BE), surfaceHighest = Color(0xFF2B5CDE),
        primary = Color(0xFFA6D0FF), onPrimary = Color(0xFF04134F), accent = Color(0xFF7FE0FF),
        textPrimary = Color(0xFFFFFFFF), textSecondary = Color(0xFFD5E2FF), textTertiary = Color(0xFFB4C8FA),
        focusFill = Color(0xFF051352), onFocusFill = Color(0xFFFFFFFF),
        bright = Color(0xFFE4002B), onBright = Color(0xFFFFFFFF),
        beam = true,
    )

    private val light = mapOf("viola" to ViolaLight, "zucchero" to CartaDaZuccheroLight, "mattone" to MattoneLight)
    /** I temi da scegliere, nella versione scura. */
    val all = listOf(Viola, CartaDaZucchero, Mattone, Vetro, Satellite)
    val material = all.filter { it.id in light }
    val special = all - material.toSet()

    /**
     * Temi tolti con la 1.0 → il più vicino. Le impostazioni salvate non si riscrivono: le altre TV
     * potrebbero avere ancora una versione che li conosce.
     */
    private val retired = mapOf("azzurro" to "zucchero", "petrolio" to "zucchero", "natale" to "viola")

    /** Tema in uso per l'id salvato (anche di un tema tolto o sconosciuto). */
    fun idOf(saved: String?) = (retired[saved] ?: saved).takeIf { id -> all.any { it.id == id } } ?: Viola.id

    /** Modo salvato: chi non l'ha mai scelto resta com'era (scuro, chiaro solo se aveva «Chiaro e azzurro»). */
    fun modeOf(s: AppSettings) = when {
        s.theme == "azzurro" -> MODE_LIGHT
        s.themeMode in MODES -> s.themeMode
        else -> MODE_DARK
    }

    /** [day]: il sole è sorto, conta solo in automatico. */
    fun resolve(s: AppSettings, day: Boolean) = version(idOf(s.theme), when (modeOf(s)) { MODE_LIGHT -> true; MODE_AUTO -> day; else -> false })

    /** Palette giusta in questo momento. */
    fun now(s: AppSettings) = place(s).let { (lat, lon) -> resolve(s, Sun.isUp(System.currentTimeMillis(), lat, lon)) }

    /** Versione chiara o scura di un tema; vetro e decoder ne hanno una sola. */
    fun version(id: String, light: Boolean) = this.light[id]?.takeIf { light } ?: all.first { it.id == id }

    /** Coordinate per alba e tramonto: la località del meteo, se c'è, se no il fuso orario. */
    fun place(s: AppSettings) = s.weather?.let { it.lat to it.lon } ?: Sun.fromTimeZone()

    /** Palette da mostrare, che in automatico cambia da sola all'alba e al tramonto. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun flow(settings: Flow<AppSettings>): Flow<Palette> = settings.distinctUntilChangedBy { listOf(it.theme, it.themeMode, it.weather) }.transformLatest { s ->
        while (true) {
            val now = System.currentTimeMillis()
            val (lat, lon) = place(s)
            emit(now(s))
            if (modeOf(s) != MODE_AUTO) break
            // Mai più di un quarto d'ora: dopo lo standby o un cambio d'ora ci si riallinea presto.
            delay(((Sun.nextChange(now, lat, lon) ?: Long.MAX_VALUE) - now).coerceIn(1_000L, 15 * 60_000L))
        }
    }.distinctUntilChanged()

    const val MODE_AUTO = "auto"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    val MODES = setOf(MODE_AUTO, MODE_LIGHT, MODE_DARK)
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
     * del fuoco (tema chiaro, decoder) si usa una tinta più tenue, se no sembrano a fuoco due voci insieme.
     */
    val SelectedFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) Color(0x52FFFFFF) else if (it.isLight || it.beam) it.primary.copy(alpha = 0.32f).compositeOver(it.surfaceHigh) else it.primary }
    val OnSelectedFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass || it.isLight || it.beam) it.textPrimary else it.onPrimary }
    /** Programma in onda nella guida: si stacca da quelli futuri ([SurfaceHigh]) ma non quanto il fuoco. */
    val OnAirFill: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) Color(0x3DFFFFFF) else it.primary.copy(alpha = if (it.isLight) 0.35f else 0.28f).compositeOver(it.surfaceHigh) }
    /** Scritte piccole sopra ai titoli e targhette sulle card: col vetro il colore resta alle immagini. */
    val Overline: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) it.textSecondary else it.primary }
    val Badge: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) Color(0xCC48484C) else it.primary }
    val OnBadge: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) it.textPrimary else it.onPrimary }
    /** Barra di avanzamento sulle card. */
    val Progress: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.glass) Color.White else it.primary }
    /** Velatura leggera per superfici non a fuoco: si adatta a tema chiaro o scuro. */
    @Composable @ReadOnlyComposable
    fun tint(alpha: Float): Color = LocalPalette.current.ink.copy(alpha = if (LocalPalette.current.isLight) alpha * 0.9f else alpha)

    val Live = Color(0xFFFF5449)
    val Rating = Color(0xFFF5C518)
    val Scrim = Color(0x99000000)
}

object AppShapes {
    /** Forme del tema: [AppTheme] le imposta prima di disegnare il contenuto. */
    enum class Style(val card: Int, val cardLarge: Int, val small: Int, internal val pill: RoundedCornerShape) {
        Material(16, 28, 8, RoundedCornerShape(50)),
        /** Vetro: 18 su una card alta 110 (un sesto, come le icone di Apple TV); i pannelli hanno il raggio della riga più il margine attorno (concentrici). */
        Liquid(18, 36, 10, RoundedCornerShape(50)),
        /** Decoder: angoli vivi. */
        Sharp(2, 2, 2, RoundedCornerShape(2.dp)),
        ;
        internal val cardShape = RoundedCornerShape(card.dp)
        internal val cardLargeShape = RoundedCornerShape(cardLarge.dp)
        internal val smallShape = RoundedCornerShape(small.dp)
    }
    var style by mutableStateOf(Style.Material)
        internal set
    val square get() = style == Style.Sharp
    val Card get() = style.cardShape
    val CardLarge get() = style.cardLargeShape
    val Pill get() = style.pill
    val Small get() = style.smallShape
    /** Raggio per gli angoli delle immagini, pensato per il tema Material. */
    fun corner(material: Dp): Dp = when {
        material <= 0.dp || style == Style.Material -> material
        style == Style.Sharp -> 2.dp
        else -> material * (style.card / Style.Material.card.toFloat())
    }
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
    /** Sugli Android più vecchi di 10 (box TV economici, GPU deboli) copertine e righe si muovono in fretta. */
    private val smooth = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q

    /** Copertina che si solleva quando prende il fuoco: parte decisa e frena a lungo, come la capsula della barra. */
    val Focus: androidx.compose.animation.core.AnimationSpec<Float> =
        if (smooth) androidx.compose.animation.core.tween(300, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f))
        else androidx.compose.animation.core.tween(150, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))

    /** Righe che scorrono: una molla senza rimbalzo tiene la velocità anche tenendo premuta la freccia. */
    val Scroll: androidx.compose.animation.core.AnimationSpec<Float> =
        if (smooth) androidx.compose.animation.core.spring(stiffness = 300f)
        else androidx.compose.animation.core.tween(250, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))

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

/** Vetro: titoli in grassetto un po' stretti ed etichette senza spaziatura. */
private val glassTypography = typography.copy(
    displayMedium = typography.displayMedium.copy(letterSpacing = (-0.8).sp),
    headlineMedium = typography.headlineMedium.copy(letterSpacing = (-0.4).sp),
    headlineSmall = typography.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = typography.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    labelLarge = typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = typography.labelMedium.copy(letterSpacing = 0.1.sp),
)

@Composable
fun AppTheme(palette: Palette = Palettes.Viola, content: @Composable () -> Unit) {
    val scheme = remember(palette) { colorsFor(palette) }
    val style = if (palette.beam) AppShapes.Style.Sharp else if (palette.glass) AppShapes.Style.Liquid else AppShapes.Style.Material
    if (AppShapes.style != style) AppShapes.style = style
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = if (palette.glass) glassTypography else typography) {
            // I testi senza colore esplicito usano LocalContentColor, che fuori da una Surface è nero:
            // il colore predefinito è quindi il testo principale del tema.
            CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides palette.textPrimary) {
                // Fondo del tema sotto ogni schermata (la finestra di sistema ha un colore fisso).
                // Il fondo vetro sta in un livello a parte, disegnato una volta e poi riusato: se no ogni
                // fotogramma (anche solo la capsula della barra che scorre) ridipinge quattro sfumature a
                // tutto schermo, e su un Chromecast la GPU non ce la fa.
                Box(Modifier.fillMaxSize()) {
                    if (palette.drawn) Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.glassBackdrop(palette))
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
        val smoke = remember(p) { p.copy(surface = Color(0xD91C1C1E), surfaceHigh = Color(0xE62C2C2E), surfaceHighest = Color(0xF03A3A3C)) }
        CompositionLocalProvider(LocalPalette provides smoke) { body() }
        return
    }
    if (!p.isLight) body() else AppTheme(Palettes.version(p.id, light = false), body)
}

/**
 * Fondo del vetro: grafite quasi nero con un po' di luce in alto. Neutro di proposito: il vetro si vede
 * sopra le copertine, e un fondo colorato farebbe a gara con loro. Il fondo sta in un livello suo
 * (vedi [AppTheme]): si disegna una volta sola.
 */
fun Modifier.glassBackdrop(p: Palette): Modifier = if (p.beam) beamBackdrop() else drawWithCache {
    val w = size.width; val h = size.height
    val base = Brush.verticalGradient(listOf(Color(0xFF26272C), Color(0xFF151619), p.background))
    val light = Brush.radialGradient(listOf(Color(0xFF4A5468).copy(alpha = 0.45f), Color.Transparent), Offset(w * 0.18f, -h * 0.1f), w * 0.6f)
    onDrawBehind {
        drawRect(base)
        drawRect(light)
    }
}

/**
 * Lastra di vetro. Solo per ciò che sta sopra ai contenuti: barra, pannelli, menu, pulsanti su immagini e video.
 * Card, righe ed elenchi sono contenuto e restano senza bordo.
 */
fun Modifier.liquidGlass(shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.35f to Color.Transparent)
    val rim = glassRim(size.height)
    val line = Stroke(1.dp.toPx())
    onDrawWithContent {
        drawOutline(outline, sheen)
        drawContent()
        drawOutline(outline, rim, style = line)
    }
}

/** Bordo del vetro: un filo di luce, vivo in alto a sinistra, quasi assente a metà e riflesso in basso. */
fun glassRim(height: Float) = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.62f),
    0.35f to Color.White.copy(alpha = 0.16f),
    0.7f to Color.White.copy(alpha = 0.10f),
    1f to Color.White.copy(alpha = 0.34f),
    start = Offset.Zero, end = Offset(height * 0.35f, height),
)

/**
 * Copertina a fuoco, come su Apple TV: niente anello, si solleva. Ombra morbida sotto (tre sagome, senza
 * sfocature: la fa anche una GPU debole), un riflesso in alto e il bordo che prende luce.
 */
fun Modifier.glassLift(shape: Shape, /** Da 0 (a riposo) a 1 (a fuoco): si legge solo nel disegno. */ amount: () -> Float = { 1f }): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.20f), 0.45f to Color.Transparent)
    val rim = Brush.verticalGradient(0f to Color.White, 0.5f to Color.White.copy(alpha = 0.72f), 1f to Color.White.copy(alpha = 0.90f))
    val line = Stroke(2.dp.toPx())
    val radius = (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
    onDrawWithContent {
        val a = amount()
        for (k in 1..4) {
            val g = k * 2.dp.toPx()
            drawRoundRect(
                Color.Black.copy(alpha = 0.09f * a), Offset(-g, -g + 2.dp.toPx()), Size(size.width + 2 * g, size.height + 2 * g),
                androidx.compose.ui.geometry.CornerRadius(radius + g),
            )
        }
        drawContent()
        drawOutline(outline, sheen, alpha = a)
        drawOutline(outline, rim, alpha = a, style = line)
    }
}

/** Anello di fuoco dentro il bordo della copertina, che compare e sparisce con [amount]. */
fun Modifier.focusRing(width: androidx.compose.ui.unit.Dp, color: Color, shape: Shape, amount: () -> Float): Modifier = drawWithCache {
    val w = width.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    val radius = ((outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f) - w / 2
    val corner = androidx.compose.ui.geometry.CornerRadius(radius.coerceAtLeast(0f))
    val line = Stroke(w)
    onDrawWithContent {
        drawContent()
        drawRoundRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), corner, line, amount())
    }
}

/** Fondo "decoder": blu sfumato, un grande arco di luce in diagonale e qualche cerchio trasparente in alto a destra. */
private fun Modifier.beamBackdrop(): Modifier = drawWithCache {
    val w = size.width; val h = size.height
    val base = Brush.linearGradient(
        0f to Color(0xFF0A2186), 0.45f to Color(0xFF173BBB), 1f to Color(0xFF2B62EC), start = Offset(0f, 0f), end = Offset(w, h),
    )
    val arc = Offset(w * 1.02f, h * 1.05f); val arcR = w * 0.80f
    val light = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.01f)), Offset(w * 0.25f, h * 0.2f), Offset(w * 0.8f, h))
    val circles = listOf(Triple(0.99f, 0.02f, 0.13f), Triple(0.69f, 0.17f, 0.075f), Triple(0.77f, 0.10f, 0.032f))
    onDrawBehind {
        drawRect(base)
        drawCircle(light, arcR, arc)
        circles.forEach { (x, y, r) ->
            drawCircle(Color.White.copy(alpha = 0.045f), w * r, Offset(w * x, h * y))
            drawCircle(Color.White.copy(alpha = 0.08f), w * r, Offset(w * x, h * y), style = Stroke(1.dp.toPx()))
        }
    }
}

private val BeamEdge = Color(0xFF79AEFF)

// Bagliori larghi 1, creati una volta e poi scalati: la cornice si ridisegna a ogni passo della corsa della
// capsula, e creare gradienti nuovi ogni volta su un Chromecast fa perdere fotogrammi.
private val BeamLine by lazy {
    ShaderBrush(LinearGradientShader(Offset(-1f, 0f), Offset(1f, 0f), listOf(Color.Transparent, Color.White, Color.Transparent)))
}
private val BeamHalo by lazy { ShaderBrush(RadialGradientShader(Offset.Zero, 1f, listOf(Color.White.copy(alpha = 0.75f), Color.Transparent))) }

/** Cornice azzurra della voce a fuoco, con un bagliore bianco al centro dei lati sopra e sotto. */
fun DrawScope.drawBeamEdge(alpha: Float = 1f) {
    val line = 1.5.dp.toPx()
    drawRect(BeamEdge.copy(alpha = alpha), style = Stroke(line))
    val half = minOf(size.width * 0.38f, 90.dp.toPx())
    val r = half * 0.55f
    for (y in floatArrayOf(0f, size.height)) translate(size.width / 2, y) {
        scale(half, line, Offset.Zero) { drawRect(BeamLine, Offset(-1f, -1f), Size(2f, 2f), alpha) }
        // Alone: un cerchio di luce schiacciato sulla linea.
        scale(r, r * 0.16f, Offset.Zero) { drawCircle(BeamHalo, 1f, Offset.Zero, alpha) }
    }
}
