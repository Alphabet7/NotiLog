package com.cobralink.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cobralink.app.BuildConfig
import com.cobralink.app.R
import com.cobralink.app.decoder.ParsedLogSession
import com.cobralink.app.ui.theme.CobraColors
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt

object CobraCredits {
    const val CREATOR_NAME = "Prabhjot Lidhar"
    const val CREATOR_DISPLAY_BADGE = "\uD83C\uDDE8\uD83C\uDDE6  Prabhjot Lidhar  \u262C"
    const val DONATE_PAYPAL_URL = "https://www.paypal.com/qrcodes/p2pqrc/A7C5GN5LSV256"
}

private fun openDonatePayPalUrl(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(CobraCredits.DONATE_PAYPAL_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "PayPal link: ${CobraCredits.DONATE_PAYPAL_URL}", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun SmallCanadianFlagBadge(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .size(width = 24.dp, height = 16.dp)
            .clip(RoundedCornerShape(3.dp))
    ) {
        val w = size.width
        val h = size.height
        val barW = w * 0.25f
        val flagRed = Color(0xFFD80621)

        drawRoundRect(
            color = Color.White,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawRect(color = flagRed, topLeft = Offset.Zero, size = Size(barW, h))
        drawRect(color = flagRed, topLeft = Offset(w - barW, 0f), size = Size(barW, h))

        val cx = w * 0.5f
        val cy = h * 0.52f
        val s = h * 0.36f
        val leaf = Path().apply {
            moveTo(cx, cy - s * 1.05f)
            lineTo(cx + s * 0.19f, cy - s * 0.55f)
            lineTo(cx + s * 0.48f, cy - s * 0.65f)
            lineTo(cx + s * 0.36f, cy - s * 0.20f)
            lineTo(cx + s * 0.85f, cy - s * 0.34f)
            lineTo(cx + s * 0.72f, cy - s * 0.08f)
            lineTo(cx + s * 0.94f, cy + s * 0.05f)
            lineTo(cx + s * 0.48f, cy + s * 0.35f)
            lineTo(cx + s * 0.55f, cy + s * 0.52f)
            lineTo(cx + s * 0.07f, cy + s * 0.44f)
            lineTo(cx + s * 0.07f, cy + s * 0.98f)
            lineTo(cx - s * 0.07f, cy + s * 0.98f)
            lineTo(cx - s * 0.07f, cy + s * 0.44f)
            lineTo(cx - s * 0.55f, cy + s * 0.52f)
            lineTo(cx - s * 0.48f, cy + s * 0.35f)
            lineTo(cx - s * 0.94f, cy + s * 0.05f)
            lineTo(cx - s * 0.72f, cy - s * 0.08f)
            lineTo(cx - s * 0.85f, cy - s * 0.34f)
            lineTo(cx - s * 0.36f, cy - s * 0.20f)
            lineTo(cx - s * 0.48f, cy - s * 0.65f)
            lineTo(cx - s * 0.19f, cy - s * 0.55f)
            close()
        }
        drawPath(leaf, color = flagRed)
    }
}

@Composable
private fun CreatorCreditBadgeRow(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Canadian flag Prabhjot Lidhar Khanda symbol"
        }
    ) {
        SmallCanadianFlagBadge()
        Text(
            text = CobraCredits.CREATOR_NAME,
            fontSize = 20.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed,
            fontWeight = FontWeight.ExtraBold,
            color = CobraColors.TextPrimary,
            maxLines = 1
        )
        Text(
            text = "\u262C",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFFACC15),
            fontFamily = FontFamily.SansSerif
        )
    }
}

/**
 * VESC HUD Studio-style About & PayPal Donate modal dialog.
 */
@Composable
fun SupportProjectDialog(
    onDismiss: () -> Unit,
    onCopiedLink: () -> Unit,
    updateAvailable: Boolean = false,
    updateVersionName: String? = null,
    hapticsEnabled: Boolean = true,
    onToggleHaptics: (Boolean) -> Unit = {},
    onCheckUpdates: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = CobraColors.Surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CobraColors.Border),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val aboutActiveIcon by AppIconManager.selectedIcon.collectAsState()
                        Image(
                            painter = painterResource(id = aboutActiveIcon.previewResId),
                            contentDescription = "CobraLink Emblem",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        )
                        Column {
                            Text(
                                text = "About CobraLink",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = CobraColors.TextPrimary
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} • Build ${BuildConfig.VERSION_CODE}",
                                fontSize = 12.sp,
                                color = CobraColors.CobraGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            CobraHaptics.click(view)
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(CobraColors.Background)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close About",
                            tint = CobraColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Creator Credit Card (exact VESC HUD Studio style with Canadian flag + Khanda)
                Surface(
                    color = CobraColors.Background,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color(0xFFA855F7).copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "CREATED & CREDITED TO",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp,
                            color = Color(0xFFFACC15)
                        )
                        CreatorCreditBadgeRow()
                        Text(
                            text = "Offline-first Castle Creations B-Link BLE programmer, interactive 16-bit curve editor, PSOC telemetry analyzer, and trackside pit suite.",
                            fontSize = 12.sp,
                            color = CobraColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp
                        )
                    }
                }

                // PayPal Donate Support Card (exact VESC HUD Studio style)
                Surface(
                    color = Color(0xFF0A1628),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color(0xFF0070BA).copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Support development",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                        Text(
                            text = "Enjoying CobraLink? Donations help fund hardware testing, new Castle ESC profiles, and ongoing app updates.",
                            fontSize = 12.sp,
                            color = Color(0xFFB8C7E0),
                            lineHeight = 17.sp
                        )

                        Button(
                            onClick = {
                                CobraHaptics.confirm(view)
                                openDonatePayPalUrl(context)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0070BA),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Donate via PayPal",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                CobraHaptics.click(view)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("CobraLink PayPal donation", CobraCredits.DONATE_PAYPAL_URL))
                                onCopiedLink()
                            },
                            border = BorderStroke(0.75.dp, Color(0xFF38BDF8).copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = Color(0xFF93C5FD),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Copy PayPal Link",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFDBEAFE)
                            )
                        }
                    }
                }

                // Release & Update Check Card
                Surface(
                    color = CobraColors.Background,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(0.75.dp, CobraColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Credit", fontSize = 12.sp, color = CobraColors.TextMuted)
                            Text(CobraCredits.CREATOR_DISPLAY_BADGE, fontSize = 12.sp, color = CobraColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Release", fontSize = 12.sp, color = CobraColors.TextMuted)
                            Text(
                                "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = CobraColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Tactile haptics", fontSize = 12.sp, color = CobraColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("Crisp feedback on swipes, steppers & apply", fontSize = 11.sp, color = CobraColors.TextMuted)
                            }
                            Switch(
                                checked = hapticsEnabled,
                                onCheckedChange = onToggleHaptics,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = CobraColors.OnPrimary,
                                    checkedTrackColor = CobraColors.CobraGreen
                                )
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                CobraHaptics.click(view)
                                onCheckUpdates()
                            },
                            border = BorderStroke(
                                0.85.dp,
                                if (updateAvailable) CobraColors.CobraGreen else CobraColors.Border
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = if (updateAvailable) CobraColors.CobraGreen else CobraColors.TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (updateAvailable && !updateVersionName.isNullOrBlank()) {
                                    "Update Available: v$updateVersionName"
                                } else {
                                    "Check for App Updates"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (updateAvailable) CobraColors.CobraGreen else CobraColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact 2x2 Pit Tools launch card for ConnectScreen.
 */
@Composable
fun PitToolsLaunchCard(
    onOpenTool: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.Surface, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Build,
                contentDescription = null,
                tint = CobraColors.CobraGreen,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Pit tools",
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = CobraColors.TextSecondary
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PitToolPill(
                label = "Speed & gear",
                icon = Icons.Default.Speed,
                accent = CobraColors.InfoBlue,
                modifier = Modifier.weight(1f),
                onClick = { onOpenTool(0) }
            )
            PitToolPill(
                label = "LiPo check",
                icon = Icons.Default.BatteryChargingFull,
                accent = CobraColors.CobraGreen,
                modifier = Modifier.weight(1f),
                onClick = { onOpenTool(1) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PitToolPill(
                label = "Charge & run",
                icon = Icons.Default.Bolt,
                accent = Color(0xFFA78BFA),
                modifier = Modifier.weight(1f),
                onClick = { onOpenTool(2) }
            )
            PitToolPill(
                label = "ESC codes",
                icon = Icons.Default.NotificationsActive,
                accent = CobraColors.Amber,
                modifier = Modifier.weight(1f),
                onClick = { onOpenTool(3) }
            )
        }
        // Pack log: full width, and it says when a pack has sat full or flat too long.
        val context = LocalContext.current
        val packsVersion by PackStore.version.collectAsState()
        val packs = remember(packsVersion) { PackStore.load(context) }
        val needCare = packs.count { PackStore.attention(it) != null }
        PitToolPill(
            label = when {
                packs.isEmpty() -> "Battery pack log"
                needCare > 0 -> "Packs · $needCare need attention"
                else -> "Packs · ${packs.size} tracked"
            },
            icon = Icons.Default.BatteryChargingFull,
            accent = if (needCare > 0) CobraColors.Amber else CobraColors.InfoBlue,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onOpenTool(4) }
        )
    }
}

@Composable
private fun PitToolPill(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .springClickable(pressedScale = 0.94f, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * ModalBottomSheet content for the 4 Trackside Pit Tools.
 */
@Composable
fun PitToolsSheetContent(
    initialTab: Int,
    onDismiss: () -> Unit
) {
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 4)) }
    // Back first returns to the tab the sheet opened on, then closes the sheet.
    androidx.activity.compose.BackHandler(enabled = activeTab != initialTab.coerceIn(0, 4)) { activeTab = initialTab.coerceIn(0, 4) }
    val tabLabels = listOf("Speed", "LiPo", "Charge", "Codes", "Packs")
    val view = LocalView.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
            .padding(horizontal = 16.dp)
            .padding(bottom = 22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Trackside pit tools",
                color = CobraColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp, fontFamily = com.cobralink.app.ui.theme.CobraFonts.Condensed
            )
            TextButton(onClick = onDismiss) {
                Text("Done", color = CobraColors.CobraGreen, fontWeight = FontWeight.Bold)
            }
        }

        // Animated segmented tab row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.Background, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabLabels.forEachIndexed { idx, title ->
                val sel = activeTab == idx
                val bg by animateColorAsState(
                    if (sel) CobraColors.CobraGreenDark else Color.Transparent,
                    tween(180),
                    label = "pitTabBg_$idx"
                )
                val border by animateColorAsState(
                    if (sel) CobraColors.CobraGreen.copy(alpha = 0.65f) else Color.Transparent,
                    tween(180),
                    label = "pitTabBorder_$idx"
                )
                val textColor by animateColorAsState(
                    if (sel) CobraColors.CobraGreen else CobraColors.TextSecondary,
                    tween(180),
                    label = "pitTabTxt_$idx"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .clickable {
                            if (activeTab != idx) {
                                CobraHaptics.tick(view)
                                activeTab = idx
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        fontSize = 12.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "pitToolsTab"
        ) { tab ->
            when (tab) {
                0 -> GearingSpeedCalculatorPanel()
                1 -> LipoCalculatorPanel()
                2 -> ChargeAndRuntimePanel()
                3 -> CastleBeepLedReferencePanel()
                else -> PackLogPanel()
            }
        }
    }
}

private data class RigPreset(
    val name: String,
    val kv: Int,
    val cells: Int,
    val pinion: Int,
    val spur: Int,
    val centerTransRatio: Double,
    val diffRatio: Double,
    val tireMm: Int,
    val note: String
)

@Composable
private fun GearingSpeedCalculatorPanel() {
    val presets = remember {
        listOf(
            // Latest ARRMA Kraton 8S EXB V2 RTR (ARA5808V2T1): 1100Kv, 23T/39T Mod 1.5, Internal 9.06:1 (2.79 center x 3.25 diff 39T/12T), 203mm Copperhead 2
            RigPreset("Kraton 8S EXB V2", kv = 1100, cells = 8, pinion = 23, spur = 39, centerTransRatio = 2.79, diffRatio = 3.25, tireMm = 203, note = "ARA5808V2T1 · Stock 23/39 (30T opt.) · Internal 9.06:1 (15.36 FDR)"),
            // Latest ARRMA Kraton 6S V6 (ARA8608V6): 2050Kv, 16T/50T Mod 1, Direct center diff (1.00) x 4.30 diff (43T/10T), 169mm Copperhead 2
            RigPreset("Kraton 6S V6", kv = 2050, cells = 6, pinion = 16, spur = 50, centerTransRatio = 1.00, diffRatio = 4.30, tireMm = 169, note = "ARA8608V6 · Stock 16/50 · Direct 1.00 × 4.30 diff (13.44 FDR)"),
            // Latest ARRMA Notorious 6S V6 (ARA8611V6): 2050Kv, 16T/50T Mod 1, Direct center diff (1.00) x 4.30 diff (43T/10T), 172mm Backflip MT
            RigPreset("Notorious 6S V6", kv = 2050, cells = 6, pinion = 16, spur = 50, centerTransRatio = 1.00, diffRatio = 4.30, tireMm = 172, note = "ARA8611V6 · Stock 16/50 · Direct 1.00 × 4.30 diff (13.44 FDR)"),
            // Latest ARRMA Infraction 6S V2 (ARA7615V2): 2050Kv, 15T/46T Mod 1 (27T speed opt.), Direct 1.00 x 2.80 diff (42T/15T), 100mm Hoons
            RigPreset("Infraction 6S V2", kv = 2050, cells = 6, pinion = 15, spur = 46, centerTransRatio = 1.00, diffRatio = 2.80, tireMm = 100, note = "ARA7615V2 · Stock 15/46 (27T speed opt.) · 2.80 diff (8.59 FDR)"),
            // Latest Traxxas X-Maxx 8S Belted (77096-4): 1275Kv, 15T/54T stock (18/46 speed opt.), Internal 8.11:1 (2.51 center x 3.23 diff 42T/13T), 203mm Belted Sledgehammer
            RigPreset("X-Maxx 8S Belted", kv = 1275, cells = 8, pinion = 15, spur = 54, centerTransRatio = 2.51, diffRatio = 3.23, tireMm = 203, note = "77096-4 · Stock 15/54 (18/46 speed opt.) · Internal 8.11:1 (29.20 FDR)"),
            // Latest Traxxas XRT 8S (78086-4): 1275Kv, 20T/50T stock (23/46 speed opt.), Internal 8.11:1 (2.51 center x 3.23 diff 42T/13T), 188mm Gravix
            RigPreset("XRT 8S", kv = 1275, cells = 8, pinion = 20, spur = 50, centerTransRatio = 2.51, diffRatio = 3.23, tireMm = 188, note = "78086-4 · Stock 20/50 (23/46 speed opt.) · Internal 8.11:1 (20.28 FDR)"),
            // Losi 1/5 5IVE-TE 3.0 Electric 4WD: Firma 70120 560Kv, 12S (8S-12S), 17T/67T Mod 1.5, Direct center diff (1.00) x 3.58 diff (43T/12T), 216mm (8.5") Pro-Line Mirage TT
            RigPreset("Losi 5IVE-TE 3.0", kv = 560, cells = 12, pinion = 17, spur = 67, centerTransRatio = 1.00, diffRatio = 3.58, tireMm = 216, note = "560Kv · 8S–12S · Stock 17/67 Mod 1.5 · Direct 1.00 × 3.58 diff (43/12, 14.12 FDR) · 216mm Mirage TT")
        )
    }

    var selectedPresetName by remember { mutableStateOf("Kraton 8S EXB V2") }
    var kvText by remember { mutableStateOf("1100") }
    var cellsText by remember { mutableStateOf("8") }
    var pinionText by remember { mutableStateOf("23") }
    var spurText by remember { mutableStateOf("39") }
    var centerRatioText by remember { mutableStateOf("2.79") }
    var diffRatioText by remember { mutableStateOf("3.25") }
    var tireMmText by remember { mutableStateOf("203") }
    var balloonPct by remember { mutableIntStateOf(0) } // 0 = Belted, 10 = Unbelted, 20 = High-speed
    var useFreshPack by remember { mutableStateOf(false) } // false = 3.7V nominal, true = 4.15V loaded fresh

    val kv = (kvText.toIntOrNull() ?: 1100).coerceIn(100, 12000)
    val cells = (cellsText.toIntOrNull() ?: 8).coerceIn(1, 16)
    val pinion = (pinionText.toIntOrNull() ?: 20).coerceIn(5, 80)
    val spur = (spurText.toIntOrNull() ?: 46).coerceIn(15, 120)
    val centerRatio = (centerRatioText.toDoubleOrNull() ?: 1.0).coerceIn(0.5, 10.0)
    val diffRatio = (diffRatioText.toDoubleOrNull() ?: 3.33).coerceIn(0.5, 10.0)
    val tireMm = (tireMmText.toDoubleOrNull() ?: 203.0).coerceIn(30.0, 300.0)

    val voltsPerCell = if (useFreshPack) 4.10 else 3.70
    val packVolts = cells * voltsPerCell
    val internalRatio = centerRatio * diffRatio
    val fdr = (spur.toDouble() / pinion.toDouble()) * internalRatio
    val peakMotorRpm = (kv * packVolts).roundToInt()
    val wheelRpm = peakMotorRpm / fdr.coerceAtLeast(0.1)
    val effectiveTireMm = tireMm * (1.0 + balloonPct / 100.0)
    val wheelCircMeters = (effectiveTireMm / 1000.0) * PI
    val theoreticalKmh = (wheelRpm * wheelCircMeters * 60.0) / 1000.0
    val theoreticalMph = theoreticalKmh * 0.621371
    // Real-world efficiency under aerodynamic drag & drivetrain friction (~88% of nominal voltage RPM)
    val realWorldMph = theoreticalMph * 0.88
    val realWorldKmh = theoreticalKmh * 0.88
    val animMph by animateFloatAsState(
        targetValue = realWorldMph.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "animMph"
    )
    val animKmh by animateFloatAsState(
        targetValue = realWorldKmh.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "animKmh"
    )
    val view = LocalView.current
    val rpmHigh = peakMotorRpm > 50000

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Vehicle preset chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (p in presets) {
                val isSel = selectedPresetName == p.name
                val bg by animateColorAsState(
                    if (isSel) CobraColors.InfoBlue.copy(alpha = 0.22f) else CobraColors.SurfaceVariant,
                    tween(160),
                    label = "presetBg_${p.name}"
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(bg)
                        .border(
                            1.dp,
                            if (isSel) CobraColors.InfoBlue else CobraColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .springClickable(pressedScale = 0.94f) {
                            CobraHaptics.tick(view)
                            selectedPresetName = p.name
                            kvText = p.kv.toString()
                            cellsText = p.cells.toString()
                            pinionText = p.pinion.toString()
                            spurText = p.spur.toString()
                            centerRatioText = String.format(Locale.US, "%.2f", p.centerTransRatio)
                            diffRatioText = String.format(Locale.US, "%.2f", p.diffRatio)
                            tireMmText = p.tireMm.toString()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = p.name,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSel) CobraColors.InfoBlue else CobraColors.TextSecondary
                    )
                }
            }
        }

        // Active preset spec summary note
        presets.firstOrNull { it.name == selectedPresetName }?.let { activePreset ->
            Text(
                text = activePreset.note,
                fontSize = 12.sp,
                color = CobraColors.InfoBlue,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp
            )
        }

        // Result Dashboard Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.Background, RoundedCornerShape(16.dp))
                .border(1.dp, CobraColors.InfoBlue.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "Est. real-world speed",
                        fontSize = 11.sp,
                        color = CobraColors.TextMuted,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f mph", animMph),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = CobraColors.CobraGreen
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "%.1f km/h", animKmh),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = CobraColors.TextPrimary
                    )
                    Text(
                        text = String.format(Locale.US, "No-load: %.1f mph", theoreticalMph),
                        fontSize = 12.sp,
                        color = CobraColors.TextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PitMetricTile("Internal", String.format(Locale.US, "%.2f:1", internalRatio), CobraColors.TextPrimary, Modifier.weight(1f))
                PitMetricTile("Final FDR", String.format(Locale.US, "%.2f:1", fdr), CobraColors.InfoBlue, Modifier.weight(1f))
                PitMetricTile(
                    "MOTOR RPM",
                    String.format(Locale.US, "%,d", peakMotorRpm),
                    if (rpmHigh) CobraColors.Amber else CobraColors.CobraGreen,
                    Modifier.weight(1.1f)
                )
            }

            if (rpmHigh) {
                Text(
                    text = "Heads-up: >50,000 RPM — check motor rotor/bearing rating before full-throttle passes.",
                    fontSize = 12.sp,
                    color = CobraColors.Amber
                )
            }
        }

        // Voltage & Tire Ballooning quick toggles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MiniSelectChip(
                label = if (useFreshPack) "Fresh (4.1V/c)" else "Nominal (3.7V/c)",
                selected = useFreshPack,
                accent = CobraColors.CobraGreen,
                modifier = Modifier.weight(1f),
                onClick = { useFreshPack = !useFreshPack }
            )
            MiniSelectChip(
                label = when (balloonPct) {
                    0 -> "Tire: Belted (0%)"
                    10 -> "Balloon: +10%"
                    else -> "Balloon: +20%"
                },
                selected = balloonPct > 0,
                accent = CobraColors.Amber,
                modifier = Modifier.weight(1f),
                onClick = {
                    balloonPct = when (balloonPct) {
                        0 -> 10
                        10 -> 20
                        else -> 0
                    }
                }
            )
        }

        // Clean 2-column typed numeric inputs with - / + steppers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NumericStepperInput(
                label = "Motor KV",
                value = kvText,
                onValueChange = { selectedPresetName = "Custom"; kvText = it.filter(Char::isDigit).take(5) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((kvText.toIntOrNull() ?: 1100) + delta * 50).coerceIn(200, 10000)
                    kvText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
            NumericStepperInput(
                label = "Battery (S)",
                value = cellsText,
                onValueChange = { selectedPresetName = "Custom"; cellsText = it.filter(Char::isDigit).take(2) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((cellsText.toIntOrNull() ?: 8) + delta).coerceIn(2, 12)
                    cellsText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NumericStepperInput(
                label = "Pinion (T)",
                value = pinionText,
                onValueChange = { selectedPresetName = "Custom"; pinionText = it.filter(Char::isDigit).take(2) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((pinionText.toIntOrNull() ?: 20) + delta).coerceIn(8, 60)
                    pinionText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
            NumericStepperInput(
                label = "Spur (T)",
                value = spurText,
                onValueChange = { selectedPresetName = "Custom"; spurText = it.filter(Char::isDigit).take(3) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((spurText.toIntOrNull() ?: 46) + delta).coerceIn(20, 100)
                    spurText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NumericStepperInput(
                label = "Center trans",
                value = centerRatioText,
                isDecimal = true,
                onValueChange = { selectedPresetName = "Custom"; centerRatioText = filterDecimal(it) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((centerRatioText.toDoubleOrNull() ?: 1.0) + delta * 0.05).coerceIn(1.0, 6.0)
                    centerRatioText = String.format(Locale.US, "%.2f", next)
                },
                modifier = Modifier.weight(1f)
            )
            NumericStepperInput(
                label = "F/R diff ratio",
                value = diffRatioText,
                isDecimal = true,
                onValueChange = { selectedPresetName = "Custom"; diffRatioText = filterDecimal(it) },
                onStep = { delta ->
                    selectedPresetName = "Custom"
                    val next = ((diffRatioText.toDoubleOrNull() ?: 3.33) + delta * 0.05).coerceIn(1.0, 6.0)
                    diffRatioText = String.format(Locale.US, "%.2f", next)
                },
                modifier = Modifier.weight(1f)
            )
        }

        NumericStepperInput(
            label = "Tire diameter (mm)",
            value = tireMmText,
            onValueChange = { selectedPresetName = "Custom"; tireMmText = it.filter(Char::isDigit).take(3) },
            onStep = { delta ->
                selectedPresetName = "Custom"
                val next = ((tireMmText.toIntOrNull() ?: 203) + delta * 5).coerceIn(50, 260)
                tireMmText = next.toString()
            },
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = "FDR = (Spur ÷ Pinion) × Center Trans × F/R Diff. Use 1.00 for direct center diff (6S rigs); 2.51 for X-Maxx/XRT; 2.79 for Kraton 8S.",
            fontSize = 12.sp,
            color = CobraColors.TextMuted,
            lineHeight = 15.sp
        )
    }
}

private fun filterDecimal(raw: String): String {
    val sb = StringBuilder()
    var hasDot = false
    for (ch in raw) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if (ch == '.' && !hasDot) {
            hasDot = true
            sb.append(ch)
        }
        if (sb.length >= 5) break
    }
    return sb.toString()
}

@Composable
private fun NumericStepperInput(
    label: String,
    value: String,
    isDecimal: Boolean = false,
    onValueChange: (String) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    Column(
        modifier = modifier
            .background(CobraColors.SurfaceVariant, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = CobraColors.TextMuted,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(CobraColors.Background)
                    .springClickable(pressedScale = 0.88f) {
                        CobraHaptics.tick(view)
                        onStep(-1)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease $label", tint = CobraColors.TextPrimary, modifier = Modifier.size(16.dp))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number
                ),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CobraColors.TextPrimary,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(CobraColors.CobraGreen),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(CobraColors.Background)
                    .springClickable(pressedScale = 0.88f) {
                        CobraHaptics.tick(view)
                        onStep(1)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = "Increase $label", tint = CobraColors.CobraGreen, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun MiniSelectChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val view = LocalView.current
    val bg by animateColorAsState(
        if (selected) accent.copy(alpha = 0.18f) else CobraColors.SurfaceVariant,
        tween(160),
        label = "miniChipBg_$label"
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, if (selected) accent else CobraColors.Border, RoundedCornerShape(8.dp))
            .springClickable(pressedScale = 0.94f) {
                CobraHaptics.tick(view)
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) accent else CobraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChargeAndRuntimePanel() {
    var mahText by remember { mutableStateOf("8000") }
    var cellsText by remember { mutableStateOf("4") }
    var cRate by remember { mutableIntStateOf(1) }
    var avgAmpsText by remember { mutableStateOf("55") }

    val mah = (mahText.toIntOrNull() ?: 8000).coerceIn(500, 30000)
    val cells = (cellsText.toIntOrNull() ?: 4).coerceIn(1, 12)
    val avgAmps = (avgAmpsText.toDoubleOrNull() ?: 55.0).coerceIn(5.0, 300.0)

    val chargeAmps = (mah / 1000.0) * cRate
    val requiredWatts = chargeAmps * (cells * 4.2)
    val estChargeMins = ((60.0 / cRate) * 0.85 + 12.0).roundToInt() // 80% depth + CV balance tail
    // Usable capacity ~80% of rated mAh so you don't over-discharge below 3.4V/cell
    val usableAh = (mah / 1000.0) * 0.80
    val estRuntimeMins = (usableAh / avgAmps) * 60.0

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Summary Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.Background, RoundedCornerShape(16.dp))
                .border(1.dp, Color(0xFFA78BFA).copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PitMetricTile("Charge amps", String.format(Locale.US, "%.1f A", chargeAmps), CobraColors.CobraGreen, Modifier.weight(1f))
                PitMetricTile("Charger power", String.format(Locale.US, "%.0f W", requiredWatts), Color(0xFFA78BFA), Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PitMetricTile("Charge time", "~$estChargeMins min", CobraColors.InfoBlue, Modifier.weight(1f))
                PitMetricTile("Est. runtime", String.format(Locale.US, "~%.1f min", estRuntimeMins), CobraColors.Amber, Modifier.weight(1f))
            }
        }

        // Charge C-Rate selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (c in listOf(1, 2, 3, 5)) {
                MiniSelectChip(
                    label = "${c}C${if (c == 1) " Safe" else ""}",
                    selected = cRate == c,
                    accent = if (c <= 2) CobraColors.CobraGreen else CobraColors.Amber,
                    modifier = Modifier.weight(1f),
                    onClick = { cRate = c }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NumericStepperInput(
                label = "Capacity (mAh)",
                value = mahText,
                onValueChange = { mahText = it.filter(Char::isDigit).take(5) },
                onStep = { delta ->
                    val next = ((mahText.toIntOrNull() ?: 8000) + delta * 500).coerceIn(1000, 25000)
                    mahText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
            NumericStepperInput(
                label = "Pack cells (S)",
                value = cellsText,
                onValueChange = { cellsText = it.filter(Char::isDigit).take(2) },
                onStep = { delta ->
                    val next = ((cellsText.toIntOrNull() ?: 4) + delta).coerceIn(2, 12)
                    cellsText = next.toString()
                },
                modifier = Modifier.weight(1f)
            )
        }

        NumericStepperInput(
            label = "Avg driving draw (Amps)",
            value = avgAmpsText,
            onValueChange = { avgAmpsText = it.filter(Char::isDigit).take(3) },
            onStep = { delta ->
                val next = ((avgAmpsText.toIntOrNull() ?: 55) + delta * 5).coerceIn(10, 250)
                avgAmpsText = next.toString()
            },
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MiniSelectChip("Light (30A)", avgAmpsText == "30", CobraColors.InfoBlue, Modifier.weight(1f)) { avgAmpsText = "30" }
            MiniSelectChip("Bash (55A)", avgAmpsText == "55", CobraColors.CobraGreen, Modifier.weight(1f)) { avgAmpsText = "55" }
            MiniSelectChip("Hard (90A)", avgAmpsText == "90", CobraColors.Amber, Modifier.weight(1f)) { avgAmpsText = "90" }
        }

        Text(
            text = "Runtime assumes 80% usable capacity (stopping at ~3.4V/cell). If your charger is rated below the required Watts, it will throttle charge amps.",
            fontSize = 12.sp,
            color = CobraColors.TextMuted,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun LipoCalculatorPanel() {
    val cellOptions = listOf(2, 3, 4, 6, 8, 12)
    var cells by remember { mutableIntStateOf(8) }
    var isLiHv by remember { mutableStateOf(false) }
    val maxPerCell = if (isLiHv) 4.35f else 4.20f
    val minPerCell = 3.20f
    var perCellV by remember { mutableFloatStateOf(3.85f) }

    val clampedPerCell = perCellV.coerceIn(minPerCell, maxPerCell)
    val packV = clampedPerCell * cells
    val fullV = maxPerCell * cells
    val storageV = 3.85f * cells
    val cutoff34V = 3.40f * cells
    val cutoff32V = 3.20f * cells
    val socPct = remember(clampedPerCell, isLiHv) {
        val curved = if (clampedPerCell >= 3.80f) {
            40f + 60f * ((clampedPerCell - 3.80f) / (maxPerCell - 3.80f)).coerceIn(0f, 1f)
        } else {
            40f * ((clampedPerCell - 3.30f) / 0.50f).coerceIn(0f, 1f)
        }
        curved.roundToInt().coerceIn(0, 100)
    }
    val socColor by animateColorAsState(
        targetValue = when {
            socPct >= 50 -> CobraColors.CobraGreen
            socPct >= 20 -> CobraColors.Amber
            else -> CobraColors.Danger
        },
        animationSpec = tween(180),
        label = "socColor"
    )

    val view = LocalView.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                cellOptions.forEachIndexed { idx, s ->
                    val sel = cells == s
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) CobraColors.CobraGreenDark else CobraColors.SurfaceVariant)
                            .border(1.dp, if (sel) CobraColors.CobraGreen else CobraColors.Border, RoundedCornerShape(8.dp))
                            .clickable {
                                // Progressive Taptic feel: 2S = light whisper, 12S = crisp high-voltage punch
                                CobraHaptics.sliderDetent(view, idx / (cellOptions.lastIndex.coerceAtLeast(1)).toFloat())
                                cells = s
                            }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${s}S",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (sel) CobraColors.CobraGreen else CobraColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isLiHv) CobraColors.AmberDark else CobraColors.SurfaceVariant)
                    .border(1.dp, if (isLiHv) CobraColors.Amber else CobraColors.Border, RoundedCornerShape(8.dp))
                    .clickable {
                        CobraHaptics.switchToggle(view, !isLiHv)
                        isLiHv = !isLiHv
                    }
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (isLiHv) "LiHV" else "LiPo",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isLiHv) CobraColors.Amber else CobraColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        // Live pack meter
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.Background, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("Pack voltage", fontSize = 11.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.Bold)
                    Text(
                        text = String.format(Locale.US, "%.2f V", packV),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = socColor
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "%.2f V/cell", clampedPerCell),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = CobraColors.TextPrimary
                    )
                    Text(
                        text = "~$socPct% remaining",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = socColor
                    )
                }
            }
            var lastDetentStep by remember { mutableIntStateOf(-1) }
    Slider(
        value = clampedPerCell,
        onValueChange = { v ->
            perCellV = v
            val frac = ((v - minPerCell) / (maxPerCell - minPerCell)).coerceIn(0f, 1f)
            val step = (frac * 20f).roundToInt()
            if (step != lastDetentStep) {
                lastDetentStep = step
                CobraHaptics.sliderDetent(view, frac)
            }
        },
        valueRange = minPerCell..maxPerCell,
                colors = SliderDefaults.colors(
                    thumbColor = socColor,
                    activeTrackColor = socColor,
                    inactiveTrackColor = CobraColors.SurfaceVariant
                )
            )
        }

        // Reference Voltages Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PitMetricTile("Full charge", String.format(Locale.US, "%.1fV", fullV), CobraColors.CobraGreen, Modifier.weight(1f))
            PitMetricTile("Storage", String.format(Locale.US, "%.1fV", storageV), CobraColors.InfoBlue, Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PitMetricTile("SAFE LVC (3.4V)", String.format(Locale.US, "%.1fV", cutoff34V), CobraColors.Amber, Modifier.weight(1f))
            PitMetricTile("MIN LVC (3.2V)", String.format(Locale.US, "%.1fV", cutoff32V), CobraColors.Danger, Modifier.weight(1f))
        }
    }
}

@Composable
private fun CastleBeepLedReferencePanel() {
    val codes = remember {
        listOf(
            Triple("Solid Yellow", CobraColors.Amber, "Armed & at neutral — ready to drive."),
            Triple("Solid Green", CobraColors.CobraGreen, "Full Throttle detected."),
            Triple("Solid Red", CobraColors.Danger, "Full Brake / Reverse detected."),
            Triple("Flashing Green + Yellow", CobraColors.Amber, "Low-Voltage Cutoff (LVC) triggered. Stop driving and recharge LiPo."),
            Triple("Flashing Red + Yellow", CobraColors.Danger, "Over-Temperature Warning / Shutdown (>100°C / 212°F). Let ESC cool & check gearing."),
            Triple("Flashing R + Y + G (All 3)", CobraColors.InfoBlue, "No valid receiver signal (continuous beeps). Check RX plug polarity, binding & radio power."),
            Triple("Flashing Green or Red (Neutral)", CobraColors.Amber, "ESC not calibrated or throttle trim is off zero. Zero trim & recalibrate."),
            Triple("B-Link Blue Flash / Solid", CobraColors.InfoBlue, "Flashing Blue = Waiting for BLE · Solid Blue = Connected to CobraLink.")
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "CASTLE ESC LED & ERROR CODES",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = CobraColors.TextMuted
        )
        for ((pattern, color, desc) in codes) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CobraColors.Background, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(pattern, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color)
                    Text(desc, fontSize = 12.sp, color = CobraColors.TextSecondary, lineHeight = 16.sp)
                }
            }
        }

        HorizontalDivider(color = CobraColors.Border, modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = "Castle throttle calibration",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = CobraColors.CobraGreen
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.DangerDark.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                .border(1.dp, CobraColors.Danger.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = CobraColors.Danger, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = "SAFETY: Remove pinion gear (or lift all wheels off the ground) before calibrating!",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = CobraColors.Danger,
                lineHeight = 15.sp
            )
        }
        Text(
            text = "Prep: Radio ON, throttle trim & sub-trim at 0, EPA/ATV at 100% (Futaba: set throttle channel to REVERSE).\n\n" +
                "1. Hold FULL THROTTLE on radio → turn ESC ON (or plug in battery) → wait for startup & LiPo cell beeps → Red LED flashes.\n" +
                "2. Hold FULL BRAKE / REVERSE → wait for confirmation tones → Yellow LED flashes.\n" +
                "3. Release to NEUTRAL → wait for confirmation tones → All 3 LEDs (R/Y/G) flash → final double chime = Armed & Calibrated.",
            fontSize = 12.sp,
            color = CobraColors.TextPrimary,
            lineHeight = 18.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(CobraColors.SurfaceVariant, RoundedCornerShape(14.dp))
                .padding(10.dp)
        )
    }
}

@Composable
private fun PitMetricTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(CobraColors.SurfaceVariant, RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 11.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class RunHealthMetrics(
    val maxEscTempC: Double,
    val maxRippleV: Double,
    val maxRipplePct: Double,
    val voltageSagV: Double,
    val peakWatts: Double,
    val peakHp: Double
)

/**
 * Automatic Run Health & Power Diagnosis card for DataLogScreen (single-pass O(N) memoized).
 * Uses Castle Creations official thresholds: ESC max 100°C (212°F) and Ripple < 10% of pack voltage (< 5% ideal).
 */
@Composable
fun RunHealthDiagnosisCard(
    session: ParsedLogSession,
    useFahrenheit: Boolean
) {
    if (session.points.size < 2) return

    val m = remember(session.id) {
        var maxTemp = -Double.MAX_VALUE
        var maxRip = 0.0
        var maxV = -Double.MAX_VALUE
        var minV = Double.MAX_VALUE
        var maxW = 0.0
        for (pt in session.points) {
            if (pt.escTempC > maxTemp) maxTemp = pt.escTempC
            if (pt.rippleV > maxRip) maxRip = pt.rippleV
            if (pt.voltageV > maxV) maxV = pt.voltageV
            if (pt.voltageV < minV) minV = pt.voltageV
            val w = pt.voltageV * pt.currentA
            if (w > maxW) maxW = w
        }
        val safeMaxV = if (maxV > 1.0) maxV else 0.0
        RunHealthMetrics(
            maxEscTempC = if (maxTemp == -Double.MAX_VALUE) 0.0 else maxTemp,
            maxRippleV = maxRip,
            maxRipplePct = if (safeMaxV > 0.0) (maxRip / safeMaxV) * 100.0 else 0.0,
            voltageSagV = (maxV - minV).coerceAtLeast(0.0),
            peakWatts = maxW,
            peakHp = maxW / 745.7
        )
    }
    val maxEscTempC = m.maxEscTempC
    val maxRippleV = m.maxRippleV
    val maxRipplePct = m.maxRipplePct
    val voltageSagV = m.voltageSagV
    val peakWatts = m.peakWatts
    val peakHp = m.peakHp

    // Castle official hard limit: 100°C (212°F) max ESC temperature
    val tempStatus = when {
        maxEscTempC >= 95.0 -> "HOT" to CobraColors.Danger
        maxEscTempC >= 80.0 -> "WARM" to CobraColors.Amber
        else -> "COOL" to CobraColors.CobraGreen
    }
    // Castle official guideline: Ripple < 10% of pack voltage (ideally < 5%)
    val rippleStatus = when {
        maxRipplePct >= 10.0 -> "HIGH" to CobraColors.Danger
        maxRipplePct >= 5.0 -> "WATCH" to CobraColors.Amber
        else -> "CLEAN" to CobraColors.CobraGreen
    }
    val sagStatus = when {
        voltageSagV >= 4.0 -> "HEAVY" to CobraColors.Danger
        voltageSagV >= 2.2 -> "MOD" to CobraColors.Amber
        else -> "STIFF" to CobraColors.CobraGreen
    }
    val hasWarning = tempStatus.first == "HOT" || rippleStatus.first == "HIGH"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CobraColors.Surface)
            .machinedTopHighlight(tint = tempStatus.second, alpha = if (hasWarning) 0.45f else 0.20f)
            .border(
                1.dp,
                if (hasWarning) CobraColors.Danger.copy(alpha = 0.6f) else CobraColors.CobraGreen.copy(alpha = 0.4f),
                RoundedCornerShape(16.dp)
            )
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ThermalHeatsinkGlowBar(maxEscTempC = maxEscTempC)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (hasWarning) Icons.Default.Warning else Icons.Default.HealthAndSafety,
                    contentDescription = null,
                    tint = if (hasWarning) CobraColors.Danger else CobraColors.CobraGreen,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Run health diagnosis",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = CobraColors.TextPrimary
                )
            }
            Text(
                text = String.format(Locale.US, "Peak %.0f W (%.1f HP)", peakWatts, peakHp),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = CobraColors.CobraGreen
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val tempDisplay = if (useFahrenheit) {
                String.format(Locale.US, "%.0f°F", maxEscTempC * 9.0 / 5.0 + 32.0)
            } else {
                String.format(Locale.US, "%.0f°C", maxEscTempC)
            }
            HealthBadgeTile("ESC temp", "$tempDisplay · ${tempStatus.first}", tempStatus.second, Modifier.weight(1f))
            HealthBadgeTile("Ripple", String.format(Locale.US, "%.2fV · %s", maxRippleV, rippleStatus.first), rippleStatus.second, Modifier.weight(1f))
            HealthBadgeTile("SAG", String.format(Locale.US, "-%.1fV · %s", voltageSagV, sagStatus.first), sagStatus.second, Modifier.weight(1f))
        }

        if (rippleStatus.first == "HIGH") {
            Text(
                text = String.format(Locale.US, "Tip: High ripple (%.1f%% of pack V — Castle max is 10%%) stresses ESC caps. Add a Castle Cap Pack, shorten battery leads, or use higher-C packs.", maxRipplePct),
                fontSize = 12.sp,
                color = CobraColors.Amber,
                lineHeight = 15.sp
            )
        } else if (tempStatus.first == "HOT") {
            Text(
                text = "Tip: ESC approaching Castle's 100°C (212°F) max — drop 1–2 pinion teeth or verify ESC cooling fan airflow.",
                fontSize = 12.sp,
                color = CobraColors.Danger,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun HealthBadgeTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(accent.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label, fontSize = 11.sp, color = CobraColors.TextMuted, fontWeight = FontWeight.Bold)
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Concise trackside Pro Tip for common Castle ESC settings (VESC-style built-in tuning help).
 */
fun tuningProTipForSetting(title: String): String? {
    val t = title.lowercase(Locale.US)
    return when {
        "punch" in t -> "Higher % softens initial acceleration to protect diffs, driveshafts, and reduce wheelies. 0% = full instant torque."
        "cutoff" in t && "volt" in t -> "3.4V/cell is the safest basher setting for long LiPo life; 3.2V/cell gives slightly longer runtime."
        "bec" in t -> "Match your steering servo's max voltage (6.0V standard, 7.4V/8.4V for HV servos) for faster steering torque."
        "drag brake" in t -> "Automatically brakes when you release throttle to neutral. 0–10% for bashers; 30–100% for crawlers."
        "brake" in t && "amount" in t -> "50–60% prevents nose-diving on jumps; raise to 75–100% for heavy rigs or high-grip asphalt."
        "timing" in t || "cheat" in t -> "Extra timing boosts top speed on straightaways but increases motor & ESC heat—monitor temps after raising."
        "pwm" in t -> "Lower PWM (8 kHz) runs cooler with punchier low-end; higher PWM (16 kHz) feels smoother & quieter."
        "reverse" in t && "amount" in t -> "30–50% keeps reverse controllable and prevents accidental backflips."
        "max forward" in t || "max power" in t -> "Great for handing the radio to a friend or beginner—caps peak power without changing throttle feel."
        else -> null
    }
}

@Composable
fun SettingProTipBox(tip: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CobraColors.CobraGreenDark.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .border(1.dp, CobraColors.CobraGreen.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Default.Lightbulb,
            contentDescription = null,
            tint = CobraColors.CobraGreen,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(15.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = tip,
            fontSize = 12.sp,
            color = CobraColors.TextPrimary,
            lineHeight = 15.sp
        )
    }
}
