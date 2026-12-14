package com.cobralink.app.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cobralink.app.BuildConfig
import com.cobralink.app.ui.theme.CobraColors
import com.cobralink.app.ui.theme.CobraThemeConfig
import com.cobralink.app.ui.theme.CobraThemeMode
import com.cobralink.app.ui.theme.CobraThemeStyle
import com.cobralink.app.update.UpdateNotifier

@Composable
fun AppSettingsScreen(
    themeConfig: CobraThemeConfig,
    onUpdateTheme: ((CobraThemeConfig) -> CobraThemeConfig) -> Unit,
    activeIcon: AppIconOption,
    autoMatchIconWithTheme: Boolean,
    onToggleAutoMatchIcon: (Boolean) -> Unit,
    onSelectIcon: (AppIconOption) -> Unit,
    hapticsEnabled: Boolean,
    onToggleHaptics: (Boolean) -> Unit,
    autoScanOnLaunch: Boolean,
    onToggleAutoScanOnLaunch: (Boolean) -> Unit,
    hasUpdate: Boolean,
    latestVersionName: String?,
    onOpenUpdates: () -> Unit,
    onCopyDebugReport: () -> Unit,
    onOpenAboutDonate: () -> Unit,
    onOpenHobbyWingLab: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    var fastDevPoll by remember { mutableStateOf(UpdateNotifier.isFastPollEnabled(context)) }
    val isEd = CobraColors.IsEditorial
    val cardRadius = if (isEd) 2.dp else 14.dp

    val themeModeMeta = when (themeConfig.mode) {
        CobraThemeMode.DARK -> if (isEd) "BLACK · OLED" else if (themeConfig.amoledBlack) "AMOLED" else "Dark"
        CobraThemeMode.LIGHT -> if (isEd) "DAY · PAPER" else "White"
        CobraThemeMode.SYSTEM -> if (CobraColors.IsDark) "SYSTEM · DARK" else "SYSTEM · LIGHT"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CobraColors.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isEd) {
                        Brush.horizontalGradient(listOf(CobraColors.Background, CobraColors.Background))
                    } else {
                        Brush.horizontalGradient(listOf(CobraColors.HeaderTint, CobraColors.Surface, CobraColors.Surface))
                    }
                )
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        CobraHaptics.click(view)
                        onBack()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = CobraColors.TextPrimary
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App settings",
                        color = CobraColors.TextPrimary,
                        fontSize = 17.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${themeConfig.style.shortLabel.uppercase()} · $themeModeMeta",
                        fontFamily = FontFamily.Monospace,
                        color = CobraColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = CobraColors.Border)
        }

        val settingsListState = androidx.compose.foundation.lazy.rememberLazyListState()
        com.prabhjot.core.ui.ScrollToTopOnBack(settingsListState)
        LazyColumn(
            state = settingsListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 01 / THEME
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorialSectionHeader(
                        index = "01",
                        title = "Theme",
                        metadata = themeModeMeta
                    )
                    Surface(
                        shape = RoundedCornerShape(cardRadius),
                        color = CobraColors.Surface,
                        border = BorderStroke(1.dp, CobraColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Theme style",
                                fontFamily = FontFamily.Monospace,
                                color = CobraColors.TextMuted,
                                fontSize = 11.sp,
                                letterSpacing = 0.8.sp
                            )
                            EditorialSegmentedControl(
                                options = listOf(
                                    CobraThemeStyle.CLASSIC to "Classic (Default)",
                                    CobraThemeStyle.EDITORIAL to "Editorial (Exp.)"
                                ),
                                selected = themeConfig.style,
                                onSelect = { style ->
                                    if (themeConfig.style != style) {
                                        CobraHaptics.confirm(view)
                                        onUpdateTheme { it.copy(style = style) }
                                    }
                                }
                            )

                            Text(
                                text = "Appearance mode",
                                fontFamily = FontFamily.Monospace,
                                color = CobraColors.TextMuted,
                                fontSize = 11.sp,
                                letterSpacing = 0.8.sp
                            )
                            EditorialSegmentedControl(
                                options = listOf(
                                    CobraThemeMode.DARK to if (isEd) "Black Mode" else "Dark",
                                    CobraThemeMode.LIGHT to if (isEd) "Day Mode" else "White",
                                    CobraThemeMode.SYSTEM to "System"
                                ),
                                selected = themeConfig.mode,
                                onSelect = { mode ->
                                    if (themeConfig.mode != mode) {
                                        CobraHaptics.tick(view)
                                        onUpdateTheme { it.copy(mode = mode) }
                                    }
                                }
                            )

                            if (!isEd) {
                                HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DarkMode,
                                        contentDescription = null,
                                        tint = CobraColors.Amber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "AMOLED pure black",
                                            color = CobraColors.TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "True #000000 black in dark & system night mode",
                                            color = CobraColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Switch(
                                        checked = themeConfig.amoledBlack,
                                        onCheckedChange = { enabled ->
                                            CobraHaptics.switchToggle(view, enabled)
                                            onUpdateTheme { it.copy(amoledBlack = enabled) }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = CobraColors.OnPrimary,
                                            checkedTrackColor = CobraColors.Primary
                                        )
                                    )
                                }

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Contrast,
                                            contentDescription = null,
                                            tint = CobraColors.Primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Material You dynamic color",
                                                color = CobraColors.TextPrimary,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "Adapts chrome accents to your wallpaper",
                                                color = CobraColors.TextSecondary,
                                                fontSize = 12.sp
                                            )
                                        }
                                        Switch(
                                            checked = themeConfig.useDynamicColor,
                                            onCheckedChange = { enabled ->
                                                CobraHaptics.switchToggle(view, enabled)
                                                onUpdateTheme { it.copy(useDynamicColor = enabled) }
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = CobraColors.OnPrimary,
                                                checkedTrackColor = CobraColors.Primary
                                            )
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Movie,
                                    contentDescription = null,
                                    tint = CobraColors.Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Launch sequence (animation & audio)",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Experimental cobra camera dive & hiss on startup",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = themeConfig.launchSequenceEnabled,
                                    onCheckedChange = { enabled ->
                                        CobraHaptics.switchToggle(view, enabled)
                                        onUpdateTheme { it.copy(launchSequenceEnabled = enabled) }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CobraColors.OnPrimary,
                                        checkedTrackColor = CobraColors.Primary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (isEd) {
                item {
                    VisualStudyPlate(
                        studyNo = "01",
                        caption = "SPECIMEN NAJA · CH. 00"
                    )
                }
            }

            // 02 / PREFERENCES & BLUETOOTH
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorialSectionHeader(
                        index = "02",
                        title = "Bluetooth & preferences",
                        metadata = "v${BuildConfig.VERSION_NAME}"
                    )
                    Surface(
                        shape = RoundedCornerShape(cardRadius),
                        color = CobraColors.Surface,
                        border = BorderStroke(1.dp, CobraColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BluetoothSearching,
                                    contentDescription = null,
                                    tint = CobraColors.InfoBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Auto-Scan on app launch",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Off by default — Auto-Connect still links when you tap scan",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = autoScanOnLaunch,
                                    onCheckedChange = onToggleAutoScanOnLaunch,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CobraColors.OnPrimary,
                                        checkedTrackColor = CobraColors.Primary
                                    )
                                )
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Vibration,
                                    contentDescription = null,
                                    tint = CobraColors.Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Crisp tactile haptics",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "LRA primitive detents on controls, tabs & graphs",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = hapticsEnabled,
                                    onCheckedChange = onToggleHaptics,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CobraColors.OnPrimary,
                                        checkedTrackColor = CobraColors.Primary
                                    )
                                )
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    tint = CobraColors.Amber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Fast update checks (15m)",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (fastDevPoll) "Active Dev · 15m interval" else "Battery Saver · 6h interval",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Switch(
                                    checked = fastDevPoll,
                                    onCheckedChange = { enabled ->
                                        CobraHaptics.switchToggle(view, enabled)
                                        fastDevPoll = enabled
                                        UpdateNotifier.setFastPollEnabled(context, enabled)
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CobraColors.OnPrimary,
                                        checkedTrackColor = CobraColors.Primary
                                    )
                                )
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .editorialClickable {
                                        CobraHaptics.click(view)
                                        onOpenUpdates()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    tint = CobraColors.Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Software updates",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Text(
                                    text = if (hasUpdate && latestVersionName != null) "v$latestVersionName" else "Check",
                                    fontFamily = FontFamily.Monospace,
                                    color = if (hasUpdate) CobraColors.Amber else CobraColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(
                                            if (hasUpdate) CobraColors.AmberDark else CobraColors.SurfaceVariant,
                                            RoundedCornerShape(if (isEd) 2.dp else 8.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (hasUpdate) CobraColors.YellowBorder else CobraColors.Border,
                                            RoundedCornerShape(if (isEd) 2.dp else 8.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 03 / APP ICON
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorialSectionHeader(
                        index = "03",
                        title = "App icon",
                        metadata = activeIcon.displayName.uppercase()
                    )

                    Surface(
                        shape = RoundedCornerShape(cardRadius),
                        color = CobraColors.Surface,
                        border = BorderStroke(1.dp, CobraColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Contrast,
                                contentDescription = null,
                                tint = CobraColors.Primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Switch icon with theme",
                                    color = CobraColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "White Cobra in White / Day themes · Black Cobra in Dark themes",
                                    color = CobraColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = autoMatchIconWithTheme,
                                onCheckedChange = { enabled ->
                                    CobraHaptics.switchToggle(view, enabled)
                                    onToggleAutoMatchIcon(enabled)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CobraColors.OnPrimary,
                                    checkedTrackColor = CobraColors.Primary
                                )
                            )
                        }
                    }

                    IconCategoryGrid(
                        icons = AppIconManager.allIcons,
                        activeIconId = activeIcon.id,
                        cardRadius = cardRadius,
                        onSelectIcon = onSelectIcon
                    )
                }
            }

            // 04 / DIAGNOSTICS & SUPPORT
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorialSectionHeader(
                        index = "04",
                        title = "Diagnostics & support",
                        metadata = "04 / 04"
                    )
                    Surface(
                        shape = RoundedCornerShape(cardRadius),
                        color = CobraColors.Surface,
                        border = BorderStroke(1.dp, CobraColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .editorialClickable {
                                        CobraHaptics.click(view)
                                        onCopyDebugReport()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BugReport,
                                    contentDescription = null,
                                    tint = CobraColors.InfoBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Copy full debug report",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "BLE, ESC & curve diagnostic log to clipboard",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .editorialClickable {
                                        CobraHaptics.click(view)
                                        onOpenHobbyWingLab()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Science,
                                    contentDescription = null,
                                    tint = CobraColors.Amber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "HobbyWing ESC (Experimental)",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "BLE OTA (F1F0/F2F0) · classic + HBUS · 115+ car ESCs",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(if (isEd) 2.dp else 8.dp),
                                    color = CobraColors.PrimaryContainer,
                                    border = BorderStroke(1.dp, CobraColors.Primary.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = "LAB",
                                        fontFamily = FontFamily.Monospace,
                                        color = CobraColors.Primary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = CobraColors.Border.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .editorialClickable {
                                        CobraHaptics.click(view)
                                        onOpenAboutDonate()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = null,
                                    tint = CobraColors.Amber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "About & support CobraLink",
                                        color = CobraColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Project documentation & support links",
                                        color = CobraColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun IconCategoryGrid(
    icons: List<AppIconOption>,
    activeIconId: String,
    cardRadius: androidx.compose.ui.unit.Dp,
    onSelectIcon: (AppIconOption) -> Unit
) {
    val isEd = CobraColors.IsEditorial
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val rows = icons.chunked(2)
        rows.forEach { rowIcons ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowIcons.forEach { icon ->
                    val selected = icon.id == activeIconId
                    val borderCol by animateColorAsState(
                        targetValue = if (selected) CobraColors.PurpleFocusBorder else CobraColors.Border,
                        animationSpec = tween(150),
                        label = "iconBorder_${icon.id}"
                    )
                    val bgCol by animateColorAsState(
                        targetValue = if (selected) CobraColors.PrimaryContainer else CobraColors.Surface,
                        animationSpec = tween(150),
                        label = "iconBg_${icon.id}"
                    )
                    Surface(
                        shape = RoundedCornerShape(cardRadius),
                        color = bgCol,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderCol),
                        modifier = Modifier
                            .weight(1f)
                            .editorialClickable { onSelectIcon(icon) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Image(
                                painter = painterResource(id = icon.previewResId),
                                contentDescription = icon.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(if (isEd) 2.dp else 16.dp))
                                    .border(1.dp, CobraColors.Border, RoundedCornerShape(if (isEd) 2.dp else 16.dp))
                            )
                            Text(
                                text = icon.displayName,
                                color = CobraColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selected) "Active" else icon.category.shortLabel.uppercase(),
                                fontFamily = FontFamily.Monospace,
                                color = if (selected) CobraColors.Primary else CobraColors.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (rowIcons.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
