package com.veschud.studio.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.veschud.studio.model.AppThemeMode
import com.veschud.studio.model.HudStudioConfig

// Signature Showtime Expressive Tokens
val ShowtimePurple = Color(0xFFD63EE8)
val ShowtimeGold = Color(0xFFFDB927)
val ShowtimeEmerald = Color(0xFF22D39A)
val ShowtimeCrimson = Color(0xFFF43F5E)

@Immutable
data class StudioExtendedColors(
    val isDark: Boolean,
    val bgMain: Color,
    val bgCard: Color,
    val bgDeep: Color,
    val bgElevated: Color,
    val stageCanvas: Color,
    val borderSubtle: Color,
    val dividerHairline: Color,
    val textMain: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val statusGood: Color,
    val statusWarn: Color,
    val statusDanger: Color
) {
    val borderStrong: Color
        get() = if (isDark) Color(0x36FFFFFF) else Color(0x3014111D)
    val bgStage: Color get() = stageCanvas
    val good: Color get() = statusGood
    val warn: Color get() = statusWarn
    val bad: Color get() = statusDanger
    val accentOnPrimary: Color
        get() = Color(com.veschud.studio.engine.HudCanvasRenderer.getContrastTextOnColor(accentPrimary.toArgb()))
    val accentOnSecondary: Color
        get() = Color(com.veschud.studio.engine.HudCanvasRenderer.getContrastTextOnColor(accentSecondary.toArgb()))
}

val LocalStudioColors = staticCompositionLocalOf {
    StudioExtendedColors(
        isDark = true,
        bgMain = Color(0xFF08080D),
        bgCard = Color(0xFF111019),
        bgDeep = Color(0xFF191724),
        bgElevated = Color(0xFF232033),
        stageCanvas = Color(0xFF050508),
        borderSubtle = Color(0x1CFFFFFF),
        dividerHairline = Color(0x12FFFFFF),
        textMain = Color(0xFFF5F4FA),
        textMuted = Color(0xFF9891AC),
        accentPrimary = ShowtimePurple,
        accentSecondary = ShowtimeGold,
        statusGood = ShowtimeEmerald,
        statusWarn = ShowtimeGold,
        statusDanger = ShowtimeCrimson
    )
}

private val ShowtimeDarkColorScheme = darkColorScheme(
    primary = ShowtimePurple,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF391544),
    onPrimaryContainer = Color(0xFFFAD8FF),
    secondary = ShowtimeGold,
    onSecondary = Color(0xFF1A1200),
    secondaryContainer = Color(0xFF3A2C0A),
    onSecondaryContainer = Color(0xFFFFE29E),
    tertiary = ShowtimeEmerald,
    onTertiary = Color(0xFF002116),
    background = Color(0xFF08080D),
    onBackground = Color(0xFFF5F4FA),
    surface = Color(0xFF111019),
    onSurface = Color(0xFFF5F4FA),
    surfaceVariant = Color(0xFF1C1928),
    onSurfaceVariant = Color(0xFF9891AC),
    outline = Color(0xFF342E46),
    outlineVariant = Color(0xFF231F31),
    error = ShowtimeCrimson,
    onError = Color.White
)

private val ShowtimeLightColorScheme = lightColorScheme(
    primary = Color(0xFF9E1AB3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF8D8FF),
    onPrimaryContainer = Color(0xFF360040),
    secondary = Color(0xFFB57800),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEAB8),
    onSecondaryContainer = Color(0xFF2B1B00),
    tertiary = Color(0xFF09855C),
    onTertiary = Color.White,
    background = Color(0xFFF4F3F8),
    onBackground = Color(0xFF14111D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14111D),
    surfaceVariant = Color(0xFFECEAF3),
    onSurfaceVariant = Color(0xFF5C5472),
    outline = Color(0xFFD2CCE0),
    outlineVariant = Color(0xFFE4E0EE),
    error = Color(0xFFD92648),
    onError = Color.White
)

// Material 3 Expressive Expanded Radius Scale
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

val StudioTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.15).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        letterSpacing = 0.6.sp
    )
)

@Composable
private fun animateColor(target: Color, enabled: Boolean): Color {
    if (!enabled) return target
    return animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 240),
        label = "studioThemeColor"
    ).value
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun VescHudStudioTheme(
    config: HudStudioConfig,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (config.appThemeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }

    val context = LocalContext.current
    val view = LocalView.current

    // Keep system status bar & gesture navigation bar completely transparent and blended in both Dark & Light themes
    if (!view.isInEditMode) {
        SideEffect {
            val window = context.findActivity()?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    val baseScheme: ColorScheme = when {
        config.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> ShowtimeDarkColorScheme
        else -> ShowtimeLightColorScheme
    }

    val customPrimary = config.uiAccentOverrideArgb?.let { Color(it) } ?: baseScheme.primary
    val anim = config.enableUiAnimations

    val rawExtended = if (useDark) {
        StudioExtendedColors(
            isDark = true,
            bgMain = if (config.useDynamicColor) baseScheme.background else Color(0xFF08080D),
            bgCard = if (config.useDynamicColor) baseScheme.surfaceContainer else Color(0xFF111019),
            bgDeep = if (config.useDynamicColor) baseScheme.surfaceContainerHigh else Color(0xFF191724),
            bgElevated = if (config.useDynamicColor) baseScheme.surfaceVariant else Color(0xFF232033),
            stageCanvas = Color(0xFF050508),
            borderSubtle = if (config.useDynamicColor) baseScheme.outline.copy(alpha = 0.28f) else Color(0x1AFFFFFF),
            dividerHairline = Color(0x12FFFFFF),
            textMain = Color(0xFFF5F4FA),
            textMuted = Color(0xFF9891AC),
            accentPrimary = customPrimary,
            accentSecondary = ShowtimeGold,
            statusGood = ShowtimeEmerald,
            statusWarn = ShowtimeGold,
            statusDanger = ShowtimeCrimson
        )
    } else {
        StudioExtendedColors(
            isDark = false,
            bgMain = if (config.useDynamicColor) baseScheme.background else Color(0xFFF4F3F8),
            bgCard = if (config.useDynamicColor) baseScheme.surfaceContainerLowest else Color(0xFFFFFFFF),
            bgDeep = if (config.useDynamicColor) baseScheme.surfaceContainerHigh else Color(0xFFECEAF3),
            bgElevated = if (config.useDynamicColor) baseScheme.surfaceVariant else Color(0xFFE2DFF0),
            stageCanvas = Color(0xFF0D0C14),
            borderSubtle = if (config.useDynamicColor) baseScheme.outline.copy(alpha = 0.30f) else Color(0x1814111D),
            dividerHairline = Color(0x1214111D),
            textMain = Color(0xFF14111D),
            textMuted = Color(0xFF5C5472),
            accentPrimary = if (config.uiAccentOverrideArgb != null) customPrimary else Color(0xFF9E1AB3),
            accentSecondary = Color(0xFFB57800),
            statusGood = Color(0xFF09855C),
            statusWarn = Color(0xFFB57800),
            statusDanger = Color(0xFFD92648)
        )
    }

    val animatedExtended = StudioExtendedColors(
        isDark = rawExtended.isDark,
        bgMain = animateColor(rawExtended.bgMain, anim),
        bgCard = animateColor(rawExtended.bgCard, anim),
        bgDeep = animateColor(rawExtended.bgDeep, anim),
        bgElevated = animateColor(rawExtended.bgElevated, anim),
        stageCanvas = rawExtended.stageCanvas,
        borderSubtle = animateColor(rawExtended.borderSubtle, anim),
        dividerHairline = animateColor(rawExtended.dividerHairline, anim),
        textMain = animateColor(rawExtended.textMain, anim),
        textMuted = animateColor(rawExtended.textMuted, anim),
        accentPrimary = animateColor(rawExtended.accentPrimary, anim),
        accentSecondary = animateColor(rawExtended.accentSecondary, anim),
        statusGood = rawExtended.statusGood,
        statusWarn = rawExtended.statusWarn,
        statusDanger = rawExtended.statusDanger
    )

    val currentDensity = LocalDensity.current
    val scaledDensity = Density(
        density = currentDensity.density * config.uiScaleFactor.coerceIn(0.85f, 1.2f),
        fontScale = currentDensity.fontScale
    )

    CompositionLocalProvider(
        LocalStudioColors provides animatedExtended,
        LocalDensity provides scaledDensity
    ) {
        // Material 3 Expressive (springy motion scheme + expressive component defaults), same colours/shapes/type.
        @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
        androidx.compose.material3.MaterialExpressiveTheme(
            motionScheme = androidx.compose.material3.MotionScheme.expressive(),
            colorScheme = baseScheme.copy(
                primary = animatedExtended.accentPrimary,
                background = animatedExtended.bgMain,
                surface = animatedExtended.bgCard
            ),
            shapes = ExpressiveShapes,
            typography = StudioTypography,
            content = content
        )
    }
}

object StudioMotion {
    val playfulSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioLowBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val crispSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
}
