package com.iptvapp.tv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

object AppColors {
    val Background = Color(0xFF0E0F13)
    val Surface = Color(0xFF1A1B22)
    val SurfaceHigh = Color(0xFF262833)
    val SurfaceHighest = Color(0xFF33354A)
    val Primary = Color(0xFFB9A3FF)
    val OnPrimary = Color(0xFF21005D)
    val Accent = Color(0xFFFFB4A1)
    val Live = Color(0xFFFF5449)
    val Rating = Color(0xFFF5C518)
    val TextPrimary = Color(0xFFF1EFF7)
    val TextSecondary = Color(0xFFB4B1C0)
    val TextTertiary = Color(0xFF7D7A8A)

    /** Anello di focus: bianco caldo, leggibile su qualsiasi copertina (stile Apple TV). */
    val FocusRing = Color(0xFFF7F4FF)
    /** Pulsante a fuoco: pieno chiaro con testo scuro. */
    val FocusFill = Color(0xFFF7F4FF)
    val OnFocusFill = Color(0xFF14121C)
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

private val colors = darkColorScheme(
    primary = AppColors.Primary,
    onPrimary = AppColors.OnPrimary,
    secondary = AppColors.Accent,
    background = AppColors.Background,
    surface = AppColors.Surface,
    surfaceVariant = AppColors.SurfaceHigh,
    onBackground = AppColors.TextPrimary,
    onSurface = AppColors.TextPrimary,
    onSurfaceVariant = AppColors.TextSecondary,
    error = AppColors.Live,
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
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography) {
        // I testi senza colore esplicito usano LocalContentColor, che fuori da una Surface è nero:
        // su sfondo scuro diventano illeggibili. Il colore predefinito è quindi il testo principale.
        CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides AppColors.TextPrimary, content = content)
    }
}
