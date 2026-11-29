package com.softwaremchaves.entraesai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.softwaremchaves.entraesai.R

/** Tokens de cor do protótipo (docs/prototipo/index.html, :root). */
@Immutable
data class AppColors(
    val bg: Color,
    val surface: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val warn: Color,
    val warnSoft: Color,
    val bad: Color,
    val badSoft: Color,
    val seg1: Color,
    val seg2: Color,
)

private val Light = AppColors(
    bg = Color(0xFFF3F4F1), surface = Color(0xFFFFFFFF), ink = Color(0xFF1A2421), muted = Color(0xFF5E6B66),
    line = Color(0xFFDDE2DD), accent = Color(0xFF12684E), accentSoft = Color(0xFFDCEBE4), onAccent = Color(0xFFFFFFFF),
    warn = Color(0xFF8F5400), warnSoft = Color(0xFFF8EBD2), bad = Color(0xFFB23A2F), badSoft = Color(0xFFF6DDD9),
    seg1 = Color(0xFF33413C), seg2 = Color(0xFF8A9C95),
)

private val Dark = AppColors(
    bg = Color(0xFF101513), surface = Color(0xFF19211E), ink = Color(0xFFE7EDEA), muted = Color(0xFF97A5A0),
    line = Color(0xFF2A3531), accent = Color(0xFF5BC8A0), accentSoft = Color(0xFF1C372D), onAccent = Color(0xFF0B1A14),
    warn = Color(0xFFE5AE55), warnSoft = Color(0xFF35290F), bad = Color(0xFFF28B7F), badSoft = Color(0xFF3B1F1B),
    seg1 = Color(0xFFC9D6D0), seg2 = Color(0xFF6F837B),
)

// CompositionLocal: valor disponível para qualquer Composable da árvore, sem passar por parâmetro.
val LocalAppColors = staticCompositionLocalOf { Light }

// Plex Sans é uma fonte variável: o mesmo arquivo atende os três pesos.
@OptIn(ExperimentalTextApi::class)
private fun plexSans(weight: FontWeight) =
    Font(R.font.ibmplexsans_variable, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val PlexSans = FontFamily(plexSans(FontWeight.Normal), plexSans(FontWeight.Medium), plexSans(FontWeight.SemiBold))
val PlexMono = FontFamily(
    Font(R.font.ibmplexmono_regular, FontWeight.Normal),
    Font(R.font.ibmplexmono_medium, FontWeight.Medium),
)

/** Números: monoespaçada com algarismos tabulares, como a classe .num do protótipo. */
val NumberStyle = TextStyle(fontFamily = PlexMono, fontFeatureSettings = "tnum")

private val BaseText = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, lineHeight = 22.sp)

private val AppTypography = Typography(
    bodyLarge = BaseText,
    bodyMedium = BaseText,
    bodySmall = BaseText.copy(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = BaseText.copy(fontWeight = FontWeight.Medium),
    labelMedium = BaseText.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    titleLarge = BaseText.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = BaseText.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    headlineSmall = BaseText.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun EntraTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSoft,
        onPrimaryContainer = c.accent,
        secondary = c.accent,
        background = c.bg,
        onBackground = c.ink,
        surface = c.surface,
        onSurface = c.ink,
        surfaceVariant = c.bg,
        onSurfaceVariant = c.muted,
        surfaceContainerHigh = c.surface,
        surfaceContainerHighest = c.bg,
        outline = c.line,
        outlineVariant = c.line,
        error = c.bad,
    )
    CompositionLocalProvider(LocalAppColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}

object AppTheme {
    val colors: AppColors @Composable get() = LocalAppColors.current
}
