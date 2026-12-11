package com.prabhjot.quota.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.prabhjot.quota.data.ThemeStyle

/*
 * "Claude × Perplexity": Claude's warm ivory paper, clay accent and bookish serif headings,
 * with Perplexity's deep teal as the second accent and its clean, quiet sans for everything else.
 */
object Brand {
    val Clay = Color(0xFFC96442)
    val ClayLight = Color(0xFFE08A6A)
    val Teal = Color(0xFF20808D)
    val TealLight = Color(0xFF4FC1CE)
    val Ivory = Color(0xFFFAF9F5)
    val Ink = Color(0xFF1F1E1D)
    val Night = Color(0xFF191918)
}

val BrandLight: ColorScheme = lightColorScheme(
    primary = Brand.Clay, onPrimary = Color.White,
    primaryContainer = Color(0xFFF6DCCF), onPrimaryContainer = Color(0xFF5A2412),
    secondary = Brand.Teal, onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEBEE), onSecondaryContainer = Color(0xFF0B3B41),
    tertiary = Color(0xFF5E6B9A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDDE1F5), onTertiaryContainer = Color(0xFF1B2446),
    background = Brand.Ivory, onBackground = Brand.Ink,
    surface = Brand.Ivory, onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFECEAE2), onSurfaceVariant = Color(0xFF5E5D59),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F4EE),
    surfaceContainer = Color(0xFFF0EEE6), surfaceContainerHigh = Color(0xFFEAE7DE),
    surfaceContainerHighest = Color(0xFFE4E1D7), surfaceBright = Color.White, surfaceDim = Color(0xFFE2DFD5),
    outline = Color(0xFFB9B5AA), outlineVariant = Color(0xFFE3E0D6),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF30302E), inverseOnSurface = Color(0xFFF1EFE8), inversePrimary = Brand.ClayLight,
)

val BrandDark: ColorScheme = darkColorScheme(
    primary = Brand.ClayLight, onPrimary = Color(0xFF3A1608),
    primaryContainer = Color(0xFF6B3420), onPrimaryContainer = Color(0xFFFFDBCD),
    secondary = Brand.TealLight, onSecondary = Color(0xFF00363C),
    secondaryContainer = Color(0xFF0E4E56), onSecondaryContainer = Color(0xFFC6F1F5),
    tertiary = Color(0xFFB8C3F2), onTertiary = Color(0xFF232C52),
    tertiaryContainer = Color(0xFF3A4570), onTertiaryContainer = Color(0xFFDDE1F5),
    background = Brand.Night, onBackground = Color(0xFFECEAE3),
    surface = Brand.Night, onSurface = Color(0xFFECEAE3),
    surfaceVariant = Color(0xFF33322F), onSurfaceVariant = Color(0xFFBDB9AE),
    surfaceContainerLowest = Color(0xFF121211), surfaceContainerLow = Color(0xFF1F1E1D),
    surfaceContainer = Color(0xFF262624), surfaceContainerHigh = Color(0xFF2E2D2A),
    surfaceContainerHighest = Color(0xFF383733), surfaceBright = Color(0xFF3B3A36), surfaceDim = Brand.Night,
    outline = Color(0xFF6E6B63), outlineVariant = Color(0xFF3A3935),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFFECEAE3), inverseOnSurface = Color(0xFF30302E), inversePrimary = Brand.Clay,
)

private val Serif = FontFamily.Serif
private val Sans = FontFamily.SansSerif

private fun quotaTypography(): Typography {
    val base = Typography()
    fun serif(s: TextStyle, w: FontWeight = FontWeight.Normal) = s.copy(fontFamily = Serif, fontWeight = w, letterSpacing = (-0.01).em)
    fun sans(s: TextStyle) = s.copy(fontFamily = Sans)
    return base.copy(
        displayLarge = serif(base.displayLarge), displayMedium = serif(base.displayMedium), displaySmall = serif(base.displaySmall),
        headlineLarge = serif(base.headlineLarge.copy(fontSize = 34.sp)), headlineMedium = serif(base.headlineMedium),
        headlineSmall = serif(base.headlineSmall),
        titleLarge = serif(base.titleLarge, FontWeight.Medium), titleMedium = sans(base.titleMedium.copy(fontWeight = FontWeight.SemiBold)),
        titleSmall = sans(base.titleSmall),
        bodyLarge = sans(base.bodyLarge), bodyMedium = sans(base.bodyMedium), bodySmall = sans(base.bodySmall),
        labelLarge = sans(base.labelLarge), labelMedium = sans(base.labelMedium), labelSmall = sans(base.labelSmall),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuotaTheme(style: ThemeStyle, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when (style) {
        ThemeStyle.BRAND -> if (dark) BrandDark else BrandLight
        ThemeStyle.DYNAMIC -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = quotaTypography(),
        content = content,
    )
}
