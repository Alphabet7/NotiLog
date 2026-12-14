package com.cobralink.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CobraThemeStyle(val shortLabel: String, val label: String) {
    CLASSIC("Classic", "CobraLink Classic (Magenta · Purple · Yellow)"),
    EDITORIAL("Editorial Lab", "Editorial Deep-Tech Minimalism (Experimental)")
}

enum class CobraThemeMode(val shortLabel: String, val label: String) {
    DARK("Dark", "Night Mode"),
    LIGHT("White", "White Mode"),
    SYSTEM("System", "Follow System Appearance")
}

data class CobraThemeConfig(
    val style: CobraThemeStyle = CobraThemeStyle.CLASSIC,
    val mode: CobraThemeMode = CobraThemeMode.SYSTEM,
    val amoledBlack: Boolean = false,
    val useDynamicColor: Boolean = false,
    val launchSequenceEnabled: Boolean = false
)

object CobraThemePrefs {
    private const val PREFS_NAME = "cobralink_theme_prefs"
    private const val KEY_STYLE = "theme_style"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_AMOLED = "amoled_black"
    private const val KEY_DYNAMIC = "material_you_dynamic"
    private const val KEY_LAUNCH_SEQ = "launch_sequence_enabled"
    private const val KEY_CLASSIC_DEFAULT_V091_MIGRATED = "classic_default_v091_migrated"

    private val _config = MutableStateFlow(CobraThemeConfig())
    val config: StateFlow<CobraThemeConfig> = _config.asStateFlow()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_CLASSIC_DEFAULT_V091_MIGRATED, false)) {
            val migrated = CobraThemeConfig(
                style = CobraThemeStyle.CLASSIC,
                mode = CobraThemeMode.SYSTEM,
                amoledBlack = false,
                useDynamicColor = false,
                launchSequenceEnabled = false
            )
            _config.value = migrated
            prefs.edit()
                .putString(KEY_STYLE, migrated.style.name)
                .putString(KEY_MODE, migrated.mode.name)
                .putBoolean(KEY_AMOLED, migrated.amoledBlack)
                .putBoolean(KEY_DYNAMIC, migrated.useDynamicColor)
                .putBoolean(KEY_LAUNCH_SEQ, migrated.launchSequenceEnabled)
                .putBoolean(KEY_CLASSIC_DEFAULT_V091_MIGRATED, true)
                .apply()
            return
        }
        val rawStyle = prefs.getString(KEY_STYLE, CobraThemeStyle.CLASSIC.name)
        val style = CobraThemeStyle.entries.firstOrNull { it.name == rawStyle } ?: CobraThemeStyle.CLASSIC
        val rawMode = prefs.getString(KEY_MODE, CobraThemeMode.SYSTEM.name)
        val mode = when (rawMode) {
            "DARK", "BLACK" -> CobraThemeMode.DARK
            "LIGHT", "DAY" -> CobraThemeMode.LIGHT
            else -> CobraThemeMode.SYSTEM
        }
        val amoled = prefs.getBoolean(KEY_AMOLED, false)
        val dynamic = prefs.getBoolean(KEY_DYNAMIC, false)
        val launchSeq = prefs.getBoolean(KEY_LAUNCH_SEQ, false)
        _config.value = CobraThemeConfig(
            style = style,
            mode = mode,
            amoledBlack = amoled,
            useDynamicColor = dynamic,
            launchSequenceEnabled = launchSeq
        )
    }

    fun update(context: Context, transform: (CobraThemeConfig) -> CobraThemeConfig) {
        val next = transform(_config.value)
        _config.value = next
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STYLE, next.style.name)
            .putString(KEY_MODE, next.mode.name)
            .putBoolean(KEY_AMOLED, next.amoledBlack)
            .putBoolean(KEY_DYNAMIC, next.useDynamicColor)
            .putBoolean(KEY_LAUNCH_SEQ, next.launchSequenceEnabled)
            .apply()
    }
}

/**
 * Reactive palette tokens for CobraLink.
 *
 * Supports both:
 * - **Classic** (default): Signature Magenta / Royal Purple & Cobra Yellow with Dark, AMOLED Black,
 *   White Mode, Follow System, and Material You Dynamic Color.
 * - **Editorial Lab (Experimental)**: Calibrated 85 / 10 / 5 Swiss Editorial Deep-Tech Minimalism
 *   with OLED Black Mode & Warm Archival Paper Day Mode.
 */
object CobraColors {
    var IsDark by mutableStateOf(true)
        internal set
    var IsEditorial by mutableStateOf(false)
        internal set

    var Background by mutableStateOf(Color(0xFF0A0612))
        internal set
    var Surface by mutableStateOf(Color(0xFF140E20))
        internal set
    var SurfaceVariant by mutableStateOf(Color(0xFF1F1630))
        internal set
    var SurfaceHighlight by mutableStateOf(Color(0xFF2B1F42))
        internal set
    var SurfaceDeep by mutableStateOf(Color(0xFF07040D))
        internal set
    var HeaderTint by mutableStateOf(Color(0xFF220E38))
        internal set
    var Border by mutableStateOf(Color(0xFF33264D))
        internal set

    var CobraGreen by mutableStateOf(Color(0xFFD946EF))
        internal set
    var CobraGreenDark by mutableStateOf(Color(0xFF341047))
        internal set
    var PurpleFocusBorder by mutableStateOf(Color(0xFFD946EF))
        internal set
    var OnPrimary by mutableStateOf(Color.White)
        internal set

    val Primary: Color get() = CobraGreen
    val PrimaryContainer: Color get() = CobraGreenDark

    var Amber by mutableStateOf(Color(0xFFFACC15))
        internal set
    var AmberDark by mutableStateOf(Color(0xFF362804))
        internal set
    var YellowBorder by mutableStateOf(Color(0xFFFACC15))
        internal set
    val Yellow: Color get() = Amber
    val YellowDark: Color get() = AmberDark

    var Purple by mutableStateOf(Color(0xFFA855F7))
        internal set
    var StatusGood by mutableStateOf(Color(0xFF22D39A))
        internal set

    var Danger by mutableStateOf(Color(0xFFF43F5E))
        internal set
    var DangerDark by mutableStateOf(Color(0xFF3D0F1C))
        internal set
    var InfoBlue by mutableStateOf(Color(0xFF38BDF8))
        internal set

    var TextPrimary by mutableStateOf(Color(0xFFF8F5FF))
        internal set
    var TextSecondary by mutableStateOf(Color(0xFFAEA2C4))
        internal set
    var TextMuted by mutableStateOf(Color(0xFF7D7096))
        internal set
    var ChartGrid by mutableStateOf(Color(0xFF211933))
        internal set

    val ChartVoltage = Color(0xFF38BDF8)
    val ChartCurrent = Color(0xFFF43F5E)
    val ChartPower = Color(0xFFFACC15)
    val ChartRpm = Color(0xFFD946EF)
    val ChartEscTemp = Color(0xFFFF9100)
    val ChartMotorTemp = Color(0xFFA855F7)
    val ChartRipple = Color(0xFF2DD4BF)
    val ChartBec = Color(0xFFA3E635)
    val ChartThrottle = Color(0xFF818CF8)
    val ChartPowerOut = Color(0xFFFB923C)
    val ChartMah = Color(0xFFE879F9)
}

private fun contrastOn(bg: Color): Color =
    if (bg.luminance() > 0.42f) Color(0xFF140D1C) else Color.White

private val ClassicDarkScheme = darkColorScheme(
    primary = Color(0xFFD946EF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF38104B),
    onPrimaryContainer = Color(0xFFFAD8FF),
    secondary = Color(0xFFFACC15),
    onSecondary = Color(0xFF1B1300),
    secondaryContainer = Color(0xFF3A2A04),
    onSecondaryContainer = Color(0xFFFEF08A),
    tertiary = Color(0xFFA855F7),
    onTertiary = Color.White,
    background = Color(0xFF0A0612),
    onBackground = Color(0xFFF8F5FF),
    surface = Color(0xFF140E20),
    onSurface = Color(0xFFF8F5FF),
    surfaceVariant = Color(0xFF1F1630),
    onSurfaceVariant = Color(0xFFAEA2C4),
    outline = Color(0xFF33264D),
    error = Color(0xFFF43F5E),
    onError = Color.White
)

private val ClassicAmoledScheme = ClassicDarkScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF0A0810),
    surfaceVariant = Color(0xFF141020),
    outline = Color(0xFF261C38)
)

private val ClassicLightScheme = lightColorScheme(
    primary = Color(0xFF9E1AB3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF7D6FF),
    onPrimaryContainer = Color(0xFF360040),
    secondary = Color(0xFFB57800),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEEBD),
    onSecondaryContainer = Color(0xFF2B1B00),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    background = Color(0xFFF6F4FA),
    onBackground = Color(0xFF161020),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161020),
    surfaceVariant = Color(0xFFEEEAF6),
    onSurfaceVariant = Color(0xFF5A4F70),
    outline = Color(0xFFD3C8E4),
    error = Color(0xFFD92648),
    onError = Color.White
)

private val EditorialBlackScheme = darkColorScheme(
    primary = Color(0xFFA18CE0),
    onPrimary = Color(0xFF0B0B0F),
    primaryContainer = Color(0x24A18CE0),
    onPrimaryContainer = Color(0xFFF2EFE9),
    secondary = Color(0xFFE0BC5A),
    onSecondary = Color(0xFF0B0B0F),
    secondaryContainer = Color(0x24E0BC5A),
    onSecondaryContainer = Color(0xFFE0BC5A),
    tertiary = Color(0xFF6E5BA8),
    onTertiary = Color(0xFFF2EFE9),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF2EFE9),
    surface = Color(0xFF0B0B0F),
    onSurface = Color(0xFFF2EFE9),
    surfaceVariant = Color(0xFF14141B),
    onSurfaceVariant = Color(0xFF8F8D99),
    outline = Color(0xFF252530),
    error = Color(0xFFD96B78),
    onError = Color(0xFF0B0B0F)
)

private val EditorialDayScheme = lightColorScheme(
    primary = Color(0xFF553F96),
    onPrimary = Color(0xFFF6F4EF),
    primaryContainer = Color(0x1A553F96),
    onPrimaryContainer = Color(0xFF121116),
    secondary = Color(0xFF9A7200),
    onSecondary = Color(0xFFF6F4EF),
    secondaryContainer = Color(0x1F9A7200),
    onSecondaryContainer = Color(0xFF9A7200),
    tertiary = Color(0xFF7C66BA),
    onTertiary = Color(0xFFF6F4EF),
    background = Color(0xFFF6F4EF),
    onBackground = Color(0xFF121116),
    surface = Color(0xFFEFECE5),
    onSurface = Color(0xFF121116),
    surfaceVariant = Color(0xFFE6E2D8),
    onSurfaceVariant = Color(0xFF5F5D68),
    outline = Color(0xFFD2CEC4),
    error = Color(0xFFB53848),
    onError = Color(0xFFF6F4EF)
)

private val ClassicShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val EditorialShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(3.dp),
    large = RoundedCornerShape(4.dp),
    extraLarge = RoundedCornerShape(4.dp)
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun anim(target: Color, label: String): Color =
    animateColorAsState(targetValue = target, animationSpec = tween(200), label = label).value

@Composable
fun CobraLinkTheme(
    config: CobraThemeConfig = CobraThemeConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (config.mode) {
        CobraThemeMode.DARK -> true
        CobraThemeMode.LIGHT -> false
        CobraThemeMode.SYSTEM -> systemDark
    }
    val isEditorial = config.style == CobraThemeStyle.EDITORIAL
    val useAmoled = !isEditorial && useDark && config.amoledBlack
    val useDynamic = !isEditorial && config.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val context = LocalContext.current
    val view = LocalView.current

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
        isEditorial -> if (useDark) EditorialBlackScheme else EditorialDayScheme
        useDynamic -> {
            val dyn = if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (useAmoled) dyn.copy(background = Color.Black, surface = Color(0xFF0A0A0D), surfaceVariant = Color(0xFF14141A)) else dyn
        }
        useAmoled -> ClassicAmoledScheme
        useDark -> ClassicDarkScheme
        else -> ClassicLightScheme
    }

    val targetBg: Color
    val targetSurface: Color
    val targetSurfaceVariant: Color
    val targetSurfaceHighlight: Color
    val targetSurfaceDeep: Color
    val targetHeaderTint: Color
    val targetBorder: Color
    val targetPrimary: Color
    val targetPrimaryContainer: Color
    val targetPurpleFocus: Color
    val targetOnPrimary: Color
    val targetYellow: Color
    val targetYellowDark: Color
    val targetYellowBorder: Color
    val targetPurple: Color
    val targetGood: Color
    val targetDanger: Color
    val targetDangerDark: Color
    val targetInfo: Color
    val targetTextPrimary: Color
    val targetTextSecondary: Color
    val targetTextMuted: Color
    val targetChartGrid: Color

    if (isEditorial) {
        // Lucid Machines archival print + editorial serif palette
        targetBg = if (useDark) Color(0xFF000000) else Color(0xFFEFEAE0)
        targetSurface = if (useDark) Color(0xFF0B0A0E) else Color(0xFFE7DFD2)
        targetSurfaceVariant = if (useDark) Color(0xFF14121A) else Color(0xFFDFD6C7)
        targetSurfaceHighlight = targetSurfaceVariant
        targetSurfaceDeep = if (useDark) Color(0xFF000000) else Color(0xFFE7DFD2)
        targetHeaderTint = targetBg
        targetBorder = if (useDark) Color(0xFF25232E) else Color(0xFFCFC7B8)
        targetPrimary = if (useDark) Color(0xFFA18CE0) else Color(0xFF362134)
        targetPrimaryContainer = if (useDark) Color(0x24A18CE0) else Color(0x18362134)
        targetPurpleFocus = if (useDark) Color(0xFF6E5BA8) else Color(0xFF553F96)
        targetOnPrimary = if (useDark) Color(0xFF0B0A0E) else Color(0xFFF3EDE2)
        targetYellow = if (useDark) Color(0xFFE0BC5A) else Color(0xFF9A7200)
        targetYellowDark = if (useDark) Color(0x24E0BC5A) else Color(0x1FC4A24D)
        targetYellowBorder = if (useDark) Color(0xFF9E8235) else Color(0xFFC4A24D)
        targetPurple = if (useDark) Color(0xFFA18CE0) else Color(0xFF7D5477)
        targetGood = if (useDark) Color(0xFF6BA88E) else Color(0xFF2F7A5C)
        targetDanger = if (useDark) Color(0xFFD96B78) else Color(0xFF9C422B)
        targetDangerDark = if (useDark) Color(0x24D96B78) else Color(0x1A9C422B)
        targetInfo = if (useDark) Color(0xFF8CA6D9) else Color(0xFF3B6099)
        targetTextPrimary = if (useDark) Color(0xFFF3EDE2) else Color(0xFF1E191A)
        targetTextSecondary = if (useDark) Color(0xFF9893A0) else Color(0xFF5E5659)
        targetTextMuted = if (useDark) Color(0xFF645F6E) else Color(0xFF877F82)
        targetChartGrid = if (useDark) Color(0xFF1E1C26) else Color(0xFFD7CFC0)
    } else {
        targetBg = when {
            useAmoled -> Color(0xFF000000)
            useDynamic -> baseScheme.background
            useDark -> Color(0xFF15171C)
            else -> Color(0xFFECEEF1)
        }
        targetSurface = when {
            useAmoled && useDynamic -> Color(0xFF0A0A0E)
            useAmoled -> Color(0xFF0B0812)
            useDynamic -> baseScheme.surface
            useDark -> Color(0xFF1E2128)
            else -> Color(0xFFFFFFFF)
        }
        targetSurfaceVariant = when {
            useAmoled && useDynamic -> Color(0xFF14141B)
            useAmoled -> Color(0xFF151021)
            useDynamic -> baseScheme.surfaceVariant
            useDark -> Color(0xFF272B34)
            else -> Color(0xFFF3F4F6)
        }
        targetSurfaceHighlight = when {
            useAmoled && useDynamic -> Color(0xFF1E1E28)
            useAmoled -> Color(0xFF211833)
            useDynamic -> baseScheme.secondaryContainer.copy(alpha = if (useDark) 0.55f else 0.7f)
            useDark -> Color(0xFF313642)
            else -> Color(0xFFE5E8EC)
        }
        targetSurfaceDeep = when {
            useAmoled -> Color(0xFF040307)
            useDynamic -> if (useDark) Color(0xFF07070A) else baseScheme.surfaceVariant
            useDark -> Color(0xFF101216)
            else -> Color(0xFFE6E9ED)
        }
        targetHeaderTint = when {
            useAmoled && !useDynamic -> Color(0xFF150724)
            useDynamic -> baseScheme.primaryContainer.copy(alpha = if (useDark) 0.45f else 0.55f)
            useDark -> Color(0xFF15171C)
            else -> Color(0xFFECEEF1)
        }
        targetBorder = when {
            useDynamic -> baseScheme.outline.copy(alpha = if (useDark) 0.42f else 0.45f)
            useAmoled -> Color(0xFF262A33)
            useDark -> Color(0xFF363B47)
            else -> Color(0xFFD3D8DF)
        }
        targetPrimary = when {
            useDynamic -> baseScheme.primary
            useDark -> Color(0xFFDD55F2)
            else -> Color(0xFF9D1BB0)
        }
        targetPrimaryContainer = when {
            useDynamic -> baseScheme.primaryContainer
            useDark -> Color(0xFF3B2244)
            else -> Color(0xFFF7E0FA)
        }
        targetPurpleFocus = targetPrimary
        targetOnPrimary = contrastOn(targetPrimary)
        targetYellow = when {
            useDynamic -> baseScheme.tertiary
            useDark -> Color(0xFFF5C518)
            else -> Color(0xFF9A7400)
        }
        targetYellowDark = when {
            useDynamic -> baseScheme.tertiaryContainer
            useDark -> Color(0xFF3A3212)
            else -> Color(0xFFFFF0C2)
        }
        targetYellowBorder = targetYellow.copy(alpha = 0.7f)
        targetPurple = when {
            useDynamic -> baseScheme.secondary
            useDark -> Color(0xFFB79CFF)
            else -> Color(0xFF6B46C1)
        }
        targetGood = if (useDark) Color(0xFF3FD08F) else Color(0xFF0B7A52)
        targetDanger = if (useDark) Color(0xFFFF6464) else Color(0xFFC62828)
        targetDangerDark = if (useDark) Color(0xFF3D1C1E) else Color(0xFFFDE6E6)
        targetInfo = if (useDark) Color(0xFF52C8E8) else Color(0xFF0A6F8F)
        targetTextPrimary = when {
            useDynamic -> baseScheme.onBackground
            useDark -> Color(0xFFECEEF2)
            else -> Color(0xFF14171C)
        }
        targetTextSecondary = when {
            useDynamic -> baseScheme.onSurfaceVariant
            useDark -> Color(0xFFA4AAB6)
            else -> Color(0xFF515866)
        }
        targetTextMuted = when {
            useDynamic -> baseScheme.onSurfaceVariant.copy(alpha = 0.72f)
            useDark -> Color(0xFF727986)
            else -> Color(0xFF828996)
        }
        targetChartGrid = if (useDark) Color(0xFF2A2E37) else Color(0xFFE2E5EA)
    }

    val aBg = anim(targetBg, "bg")
    val aSurface = anim(targetSurface, "surface")
    val aSurfaceVar = anim(targetSurfaceVariant, "surfaceVar")
    val aSurfaceHi = anim(targetSurfaceHighlight, "surfaceHi")
    val aSurfaceDeep = anim(targetSurfaceDeep, "surfaceDeep")
    val aHeaderTint = anim(targetHeaderTint, "headerTint")
    val aBorder = anim(targetBorder, "border")
    val aPrimary = anim(targetPrimary, "primary")
    val aPrimaryContainer = anim(targetPrimaryContainer, "primaryContainer")
    val aPurpleFocus = anim(targetPurpleFocus, "purpleFocus")
    val aOnPrimary = anim(targetOnPrimary, "onPrimary")
    val aYellow = anim(targetYellow, "yellow")
    val aYellowDark = anim(targetYellowDark, "yellowDark")
    val aYellowBorder = anim(targetYellowBorder, "yellowBorder")
    val aPurple = anim(targetPurple, "purple")
    val aGood = anim(targetGood, "good")
    val aDanger = anim(targetDanger, "danger")
    val aDangerDark = anim(targetDangerDark, "dangerDark")
    val aInfo = anim(targetInfo, "info")
    val aTextPrimary = anim(targetTextPrimary, "textPrimary")
    val aTextSecondary = anim(targetTextSecondary, "textSecondary")
    val aTextMuted = anim(targetTextMuted, "textMuted")
    val aChartGrid = anim(targetChartGrid, "chartGrid")

    CobraColors.IsDark = useDark
    CobraColors.IsEditorial = isEditorial
    CobraColors.Background = aBg
    CobraColors.Surface = aSurface
    CobraColors.SurfaceVariant = aSurfaceVar
    CobraColors.SurfaceHighlight = aSurfaceHi
    CobraColors.SurfaceDeep = aSurfaceDeep
    CobraColors.HeaderTint = aHeaderTint
    CobraColors.Border = aBorder
    CobraColors.CobraGreen = aPrimary
    CobraColors.CobraGreenDark = aPrimaryContainer
    CobraColors.PurpleFocusBorder = aPurpleFocus
    CobraColors.OnPrimary = aOnPrimary
    CobraColors.Amber = aYellow
    CobraColors.AmberDark = aYellowDark
    CobraColors.YellowBorder = aYellowBorder
    CobraColors.Purple = aPurple
    CobraColors.StatusGood = aGood
    CobraColors.Danger = aDanger
    CobraColors.DangerDark = aDangerDark
    CobraColors.InfoBlue = aInfo
    CobraColors.TextPrimary = aTextPrimary
    CobraColors.TextSecondary = aTextSecondary
    CobraColors.TextMuted = aTextMuted
    CobraColors.ChartGrid = aChartGrid

    // Type: Barlow for reading, Barlow Semi Condensed for names, numbers and headings — the narrow,
    // sturdy grotesque of RC decals and pit-board signage. Editorial keeps its serif headings.
    val body = if (isEditorial) FontFamily.SansSerif else CobraFonts.Barlow
    val display = if (isEditorial) FontFamily.Serif else CobraFonts.Condensed
    val typography = Typography(
        displaySmall = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 38.sp, color = aTextPrimary),
        headlineMedium = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp, color = aTextPrimary),
        headlineSmall = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp, color = aTextPrimary),
        titleLarge = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 26.sp, color = aTextPrimary),
        titleMedium = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, color = aTextPrimary),
        titleSmall = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, color = aTextPrimary),
        bodyLarge = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, color = aTextPrimary),
        bodySmall = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp, color = aTextSecondary),
        labelLarge = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
        labelSmall = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 14.sp)
    )

    // Material 3 Expressive (springy motion scheme + expressive component defaults), same colours/shapes/type.
    @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
    androidx.compose.material3.MaterialExpressiveTheme(
        motionScheme = androidx.compose.material3.MotionScheme.expressive(),
        colorScheme = baseScheme.copy(
            primary = aPrimary,
            onPrimary = aOnPrimary,
            primaryContainer = aPrimaryContainer,
            secondary = aYellow,
            background = aBg,
            onBackground = aTextPrimary,
            surface = aSurface,
            onSurface = aTextPrimary,
            surfaceVariant = aSurfaceVar,
            onSurfaceVariant = aTextSecondary,
            outline = aBorder,
            error = aDanger
        ),
        shapes = if (isEditorial) EditorialShapes else ClassicShapes,
        typography = typography,
        content = content
    )
}


object CobraFonts {
    val Barlow = FontFamily(
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_regular, FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_medium, FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_semibold, FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_semibold, FontWeight.Bold)
    )
    val Condensed = FontFamily(
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_sc_medium, FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_sc_medium, FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_sc_semibold, FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_sc_bold, FontWeight.Bold),
        androidx.compose.ui.text.font.Font(com.cobralink.app.R.font.barlow_sc_bold, FontWeight.ExtraBold)
    )
}
