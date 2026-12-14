package com.veschud.studio.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.veschud.studio.BuildConfig
import com.veschud.studio.model.StudioCredits
import com.veschud.studio.ui.theme.LocalStudioColors

fun openDonatePayPalUrl(context: android.content.Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(StudioCredits.DONATE_PAYPAL_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "PayPal link: ${StudioCredits.DONATE_PAYPAL_URL}", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun SmallCanadianFlagBadge(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .size(width = 24.dp, height = 16.dp)
            .clip(RoundedCornerShape(3.dp))
    ) {
        val w = size.width
        val h = size.height
        val barW = w * 0.25f
        val flagRed = Color(0xFFD80621)

        // White center field & crimson side bands
        drawRoundRect(
            color = Color.White,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawRect(color = flagRed, topLeft = Offset.Zero, size = Size(barW, h))
        drawRect(color = flagRed, topLeft = Offset(w - barW, 0f), size = Size(barW, h))

        // Crisp centered Canadian maple leaf polygon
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
fun CreatorCreditBadgeRow(
    modifier: Modifier = Modifier
) {
    val colors = LocalStudioColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Canadian flag Prabhjot Lidhar Khanda symbol"
        }
    ) {
        SmallCanadianFlagBadge()
        Text(
            text = StudioCredits.CREATOR_NAME,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = colors.textMain,
            maxLines = 1
        )
        Text(
            text = "\u262C",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = colors.accentSecondary,
            fontFamily = FontFamily.SansSerif
        )
    }
}

@Composable
fun AboutStudioDialog(
    onDismiss: () -> Unit,
    updateAvailable: Boolean = false,
    updateVersionName: String? = null,
    onCheckUpdates: () -> Unit = {}
) {
    val colors = LocalStudioColors.current
    val haptics = LocalStudioHaptics.current
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.bgCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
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
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.accentPrimary.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = colors.accentPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "About VESC HUD Studio",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.textMain
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} • Build ${BuildConfig.VERSION_CODE}",
                                fontSize = 11.5.sp,
                                color = colors.accentPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            haptics.click()
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(colors.bgDeep)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close About",
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Creator Credit Card
                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, colors.accentSecondary.copy(alpha = 0.45f)),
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
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp,
                            color = colors.accentSecondary
                        )
                        CreatorCreditBadgeRow()
                        Text(
                            text = "High-speed VESC telemetry parser, real-time compositing HUD stage, and GPU-accelerated HEVC/Alpha exporter.",
                            fontSize = 12.sp,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp
                        )
                    }
                }

                // Donate Support Card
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
                                text = "Support Development",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                        Text(
                            text = "Enjoying VESC HUD Studio? Donations help fund hardware testing, new HUD layouts, and cross-platform updates.",
                            fontSize = 12.sp,
                            color = Color(0xFFB8C7E0),
                            lineHeight = 17.sp
                        )

                        Button(
                            onClick = {
                                haptics.success()
                                openDonatePayPalUrl(context)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0070BA),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .studioPressScale(0.96f)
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
                                haptics.click()
                                clipboard.setText(AnnotatedString(StudioCredits.DONATE_PAYPAL_URL))
                                Toast.makeText(context, "Copied PayPal donation link", Toast.LENGTH_SHORT).show()
                            },
                            border = BorderStroke(0.75.dp, Color(0xFF38BDF8).copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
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

                // Engine & Font Summary
                Surface(
                    color = colors.bgDeep,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.75.dp, colors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        CleanMetricRow("Studio Credit", StudioCredits.CREATOR_DISPLAY_BADGE, monospaceValue = false)
                        CleanMetricRow("Release", "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", monospaceValue = true)
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                haptics.click()
                                onCheckUpdates()
                            },
                            border = BorderStroke(
                                0.85.dp,
                                if (updateAvailable) colors.good else colors.accentPrimary.copy(alpha = 0.6f)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = if (updateAvailable) colors.good else colors.accentPrimary,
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
                                color = if (updateAvailable) colors.good else colors.textMain
                            )
                        }
                    }
                }
            }
        }
    }
}
