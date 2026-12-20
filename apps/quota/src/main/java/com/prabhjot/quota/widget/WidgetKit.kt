package com.prabhjot.quota.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.appwidget.updateAll
import com.prabhjot.quota.data.Meter
import com.prabhjot.quota.data.Provider

/** What a widget instance shows. Stored per home-screen widget (by its appWidgetId). */
data class WidgetConfig(
    /** Overview: accounts to include, in this order; empty = all. Single: the one account. */
    val accountIds: List<String> = emptyList(),
    val mode: Mode = Mode.BOTH,
    /** Background opacity 0..100. Launchers don't let apps blur behind a widget, so this is the "glass" control. */
    val opacity: Int = 100,
) {
    enum class Mode(val title: String) { BOTH("Both"), SESSION("Session"), WEEK("Weekly") }
}

object WidgetPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** Bumped on every save so running widgets re-read their settings. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    fun get(c: Context, appWidgetId: Int): WidgetConfig? {
        val p = prefs(c)
        if (!p.contains("w$appWidgetId.ids")) return null
        return WidgetConfig(
            accountIds = p.getString("w$appWidgetId.ids", "").orEmpty().split(',').filter { it.isNotBlank() },
            mode = runCatching { WidgetConfig.Mode.valueOf(p.getString("w$appWidgetId.mode", "BOTH")!!) }.getOrDefault(WidgetConfig.Mode.BOTH),
            opacity = p.getInt("w$appWidgetId.opacity", 100),
        )
    }

    fun put(c: Context, appWidgetId: Int, cfg: WidgetConfig) {
        prefs(c).edit()
            .putString("w$appWidgetId.ids", cfg.accountIds.joinToString(","))
            .putString("w$appWidgetId.mode", cfg.mode.name)
            .putInt("w$appWidgetId.opacity", cfg.opacity)
            .commit()
        changes.value++
    }

    fun remove(c: Context, ids: IntArray) {
        val e = prefs(c).edit()
        ids.forEach { e.remove("w$it.ids").remove("w$it.mode").remove("w$it.opacity") }
        e.apply()
    }
}

/** Redraw every Quota widget (both kinds). */
suspend fun updateAllWidgets(context: Context) {
    runCatching { QuotaWidget().updateAll(context) }
    runCatching { AccountWidget().updateAll(context) }
}

object WidgetColors {
    val Amber = Color(0xFFE8A33D)
    val Red = Color(0xFFE5484D)

    /** Provider colour, amber from 80 %, red from 95 %: the same rule as the app's bars. */
    fun fill(provider: Provider, used: Double): Color = when {
        used >= 95 -> Red
        used >= 80 -> Amber
        else -> Color(provider.accent)
    }
}

/**
 * Rings are drawn as bitmaps (widgets can't draw arcs). Outer ring = session, inner ring = week.
 * The track is a translucent tint of the provider colour, so it reads on light and dark wallpapers
 * and in both themes without knowing which one is active.
 */
object Rings {
    fun draw(context: Context, sizeDp: Float, provider: Provider, outer: Meter?, inner: Meter?): Bitmap {
        val d = context.resources.displayMetrics.density
        val px = (sizeDp * d).toInt().coerceIn(24, 420)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val both = outer != null && inner != null
        val stroke = px * (if (both) 0.105f else 0.13f)
        val gap = px * 0.045f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke }
        val track = Color(provider.accent).copy(alpha = 0.22f).toArgb()

        fun ring(inset: Float, m: Meter?) {
            val r = RectF(inset, inset, px - inset, px - inset)
            p.color = track
            c.drawArc(r, 0f, 360f, false, p)
            val f = ((m?.usedPercent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f)
            if (m != null && f > 0.004f) {
                p.color = WidgetColors.fill(provider, m.usedPercent).toArgb()
                c.drawArc(r, -90f, (360f * f).coerceAtLeast(2f), false, p)
            }
        }
        val first = stroke / 2 + 1
        when {
            both -> { ring(first, outer); ring(first + stroke + gap, inner) }
            else -> ring(first, outer ?: inner)
        }
        return bmp
    }
}
