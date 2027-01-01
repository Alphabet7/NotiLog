package com.prabhjot.voltwatch

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.update.UpdateBanner
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val ink = Color(0xFF101413)
val panel = Color(0xFF1D2321)
val lime = Color(0xFFCCFB72)
val ice = Color(0xFF8AE1D8)
val muted = Color(0xFFACB9B2)
val white = Color(0xFFF5F7F2)

fun stamp(time: Long): String = SimpleDateFormat("MMM d, h:mm a", Locale.CANADA).format(Date(time))

class Main : ComponentActivity() {
    private var enabled by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status bar icons must always be light.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        schedule()
        setContent {
            MaterialTheme(darkColorScheme(primary = lime, onPrimary = ink, background = ink, surface = panel, onSurface = white)) { Dashboard() }
        }
    }

    override fun onResume() {
        super.onResume()
        enabled = getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    @Composable
    fun Dashboard() {
        var data by remember { mutableStateOf(saved()) }
        var weekly by remember { mutableStateOf(prefs.getBoolean("weekly", false)) }
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var expanded by rememberSaveable { mutableStateOf("") }
        val haptics = LocalHapticFeedback.current
        val scroll = rememberScrollState()
        fun touch() = haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        fun refresh() {
            if (busy) return
            busy = true
            io.execute {
                val ok = sync()
                mainExecutor.execute { data = saved(); busy = false; failed = !ok }
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            enabled = granted
            if (granted) io.execute { alerts(saved()) }
        }
        LaunchedEffect(Unit) {
            if (System.currentTimeMillis() - prefs.getLong("last", 0) >= (if (weekly) 7 else 1) * 86_400_000L) refresh()
            if (!prefs.getBoolean("asked", false) && Build.VERSION.SDK_INT >= 33) {
                prefs.edit().putBoolean("asked", true).apply()
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Back: close the open battery, then scroll to the top, then exit.
        ScrollToTopOnBack(scroll)
        BackHandler(expanded.isNotEmpty()) { expanded = "" }

        val deals = packs.count { p -> data.row(p)?.let { it.fresh() && it.optJSONObject("best") != null } == true }
        val at = packs.maxOf { data.row(it)?.optLong("at") ?: 0L }

        Column(
            Modifier.fillMaxSize().background(ink).safeDrawingPadding().verticalScroll(scroll).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UpdateBanner(slug = "voltwatch")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.volt), null, Modifier.size(27.dp))
                Text("VOLTWATCH", color = white, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { touch(); refresh() }, enabled = !busy) { Text(if (busy) "Syncing…" else "Sync now") }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(lime).padding(21.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("CNHL   /   CANADA", color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                    AnimatedContent(if (at == 0L) "Watchlist" else "$deals ${if (deals == 1) "deal" else "deals"}", label = "deals") { s ->
                        Text(s, color = ink, fontSize = 39.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.5).sp)
                    }
                    Text("${packs.size} batteries   ·   CAD", color = ink, fontSize = 14.sp)
                }
                // One bar per battery; a solid bar is a battery on sale.
                Canvas(Modifier.size(80.dp)) {
                    val u = size.width / 100
                    repeat(4) { i ->
                        drawRoundRect(
                            ink.copy(alpha = if (i < deals) 1f else 0.18f),
                            Offset((i * 23 + 4) * u, (64 - i * 15) * u), Size(17 * u, (27 + i * 15) * u), CornerRadius(5 * u),
                        )
                    }
                }
            }
            if (!enabled) {
                TextButton(onClick = {
                    touch()
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                }) { Text("Sale alerts are off  ·  Enable notifications") }
            }
            if (failed) Text("Sync failed. Showing saved prices.", color = Color(0xFFFFB98D))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (at == 0L) "Waiting for Canadian prices" else "Cloud check  ·  ${stamp(at)}", color = muted, fontSize = 13.sp)

            packs.forEach { p ->
                Battery(p, data.row(p), expanded == p.id, toggle = { touch(); expanded = if (expanded == p.id) "" else p.id }) { variant ->
                    touch()
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url(variant)))) }
                }
            }

            Text("Sale alerts", Modifier.padding(top = 8.dp), color = white, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(panel).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(false, true).forEach { w ->
                    Box(
                        Modifier.weight(1f).clip(CircleShape).background(if (w == weekly) lime else Color.Transparent)
                            .clickable { touch(); weekly = w; prefs.edit().putBoolean("weekly", w).apply(); schedule(force = true) }
                            .heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(if (w) "Weekly" else "Daily", color = if (w == weekly) ink else white, fontWeight = FontWeight.Bold) }
                }
            }
            Text("The cloud checks daily. Your phone checks for new offers on this schedule. Sync now reads the latest cloud check.", color = muted, fontSize = 14.sp)
            Text("Every discount counts. Alerts step up at 10%, 20%, 30%, 40% and 50%. Prices exclude shipping and tax.", color = muted, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun Battery(p: Pack, r: JSONObject?, open: Boolean, toggle: () -> Unit, shop: (String) -> Unit) {
    val verified = r != null && r.fresh()
    val best = if (verified) r.optJSONObject("best") else null
    val accent = if (p.cells == "6S") lime else ice
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(panel)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.size(49.dp).clip(RoundedCornerShape(15.dp)).background(accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Text(p.cells, color = accent, fontSize = 19.sp, fontWeight = FontWeight.Black)
                }
                Column(Modifier.weight(1f)) {
                    Text("${p.capacity} mAh", color = white, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(p.spec, color = muted, fontSize = 13.sp)
                }
                Canvas(Modifier.size(16.dp).rotate(rotation)) {
                    val tip = Offset(center.x, center.y * 1.5f)
                    drawLine(muted, Offset(0f, center.y * 0.65f), tip, 2.dp.toPx())
                    drawLine(muted, tip, Offset(size.width, center.y * 0.65f), 2.dp.toPx())
                }
            }
            if (best != null) {
                val n = best.getInt("n")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${percent(best.getDouble("pct"))} off",
                        Modifier.clip(CircleShape).background(accent).padding(horizontal = 10.dp, vertical = 5.dp),
                        color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(money(best.getDouble("total") / n) + if (n > 1) " each  ·  Buy $n" else " for one", Modifier.weight(1f), color = white, fontSize = 15.sp)
                }
            } else {
                Text(
                    when {
                        r == null || !verified -> "Awaiting a verified price"
                        !r.optBoolean("stock") -> "Sold out in Canada"
                        else -> "${money(r.getDouble("price"))}  ·  No verified deal"
                    },
                    color = muted,
                )
            }
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                HorizontalDivider(color = muted.copy(alpha = 0.2f))
                Text(
                    if (p.capacity == "5,000") "G+Plus  ·  22.2 V  ·  Soft pack" else "Racing Series  ·  ${if (p.cells == "6S") "22.2 V" else "14.8 V"}",
                    color = white,
                )
                if (r != null && r.has("price")) Details(r, verified, accent)
                Button(onClick = { shop(best?.optString("variant", p.id) ?: p.id) }, Modifier.fillMaxWidth()) { Text("View at CNHL Canada") }
            }
        }
    }
}

@Composable
private fun Details(r: JSONObject, verified: Boolean, accent: Color) {
    Text("Single  ${money(r.getDouble("price"))}   /   Reference  ${money(r.getDouble("ref"))}", color = muted, fontSize = 14.sp)
    if (verified) {
        val offers = r.getJSONArray("offers")
        for (i in 0 until offers.length()) offers.getJSONObject(i).let { o ->
            Text("${o.getInt("n")} × pack   ·   ${money(o.getDouble("total"))}   ·   ${percent(o.getDouble("pct"))} off", color = accent, fontWeight = FontWeight.SemiBold)
        }
        if (r.optInt("checks") < 4 && r.optBoolean("stock")) Text("Some cart quantities could not be verified.", color = muted)
    }
    val points = r.getJSONArray("points").let { a -> (0 until a.length()).map { a.getJSONObject(it).getDouble("price") } }
    if (points.isNotEmpty()) {
        Text("Single-pack history  ·  ${points.size} ${if (points.size == 1) "day" else "days"}", color = white, fontWeight = FontWeight.Bold)
        if (points.size > 1) {
            Canvas(Modifier.fillMaxWidth().height(66.dp).padding(5.dp)) {
                val low = points.min()
                val range = points.max() - low
                fun pos(i: Int) = Offset(
                    size.width * i / points.lastIndex,
                    if (range == 0.0) center.y else size.height * (1 - ((points[i] - low) / range).toFloat()),
                )
                for (i in 1..points.lastIndex) drawLine(accent, pos(i - 1), pos(i), 2.dp.toPx(), StrokeCap.Round)
                drawCircle(accent, 4.dp.toPx(), pos(points.lastIndex))
            }
        }
        Text(
            "Low  ${money(points.min())}" + if (r.isNull("median")) "  ·  Building history" else "  ·  90-day median¹  ${money(r.getDouble("median"))}",
            color = muted, fontSize = 13.sp,
        )
    }
    Text(
        "Reference uses the listed regular price or a higher starting or typical price adjusted for currency changes. ¹Median uses available prior days, up to 90.",
        color = muted, fontSize = 12.sp, lineHeight = 17.sp,
    )
}
