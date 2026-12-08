package com.prabhjot.bambu

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews

/**
 * Circular home-screen widget: a Material You ring that fills 0 → 100% with the percentage in the middle
 * and time left underneath. The monitor service pushes every change; between prints it shows the last state.
 */
class PrintWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids, lastKnown(context))
    }

    companion object {
        private const val P = "widget"
        private var lastKey = ""

        data class Snapshot(val printing: Boolean, val percent: Int, val line: String, val connected: Boolean)

        /** Called by the service on every status change; redraws only when what's shown changes. */
        fun push(context: Context, s: PrinterStatus) {
            val line = when {
                !s.connected && s.isPrinting -> "Offline"
                s.gcodeState == "PAUSE" -> "Paused"
                s.isPrinting && s.remainingMin > 0 -> formatMinutes(s.remainingMin)
                s.isPrinting -> s.stateLabel
                s.gcodeState == "FINISH" -> "Done"
                else -> s.stateLabel
            }
            val snap = Snapshot(s.isPrinting || s.gcodeState == "FINISH", if (s.gcodeState == "FINISH") 100 else s.percent, line, s.connected)
            val key = snap.toString()
            if (key == lastKey) return
            lastKey = key
            context.getSharedPreferences(P, 0).edit()
                .putBoolean("printing", snap.printing).putInt("percent", snap.percent)
                .putString("line", snap.line).putBoolean("connected", snap.connected).apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PrintWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids, snap)
        }

        private fun lastKnown(context: Context): Snapshot {
            val p = context.getSharedPreferences(P, 0)
            return Snapshot(p.getBoolean("printing", false), p.getInt("percent", 0), p.getString("line", "Idle") ?: "Idle", p.getBoolean("connected", false))
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray, s: Snapshot) {
            val views = RemoteViews(context.packageName, R.layout.print_widget).apply {
                setImageViewBitmap(R.id.ring, ring(context, if (s.printing) s.percent else 0, s.printing))
                setTextViewText(R.id.percent, if (s.printing) "${s.percent}%" else "—")
                setTextViewText(R.id.sub, s.line)
                setOnClickPendingIntent(
                    R.id.root,
                    PendingIntent.getActivity(
                        context, 0, Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        /** Draws the round background, the faint track and the progress arc in wallpaper colors. */
        private fun ring(context: Context, percent: Int, active: Boolean): Bitmap {
            val size = 480
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val stroke = 40f
            val pad = stroke / 2 + 18f
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.widget_bg) }
            c.drawCircle(size / 2f, size / 2f, size / 2f, bg)
            val oval = RectF(pad, pad, size - pad, size - pad)
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
                color = context.getColor(R.color.widget_track)
            }
            c.drawArc(oval, 0f, 360f, false, track)
            if (active && percent > 0) {
                val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
                    color = context.getColor(R.color.widget_ring)
                }
                c.drawArc(oval, -90f, 360f * percent.coerceIn(0, 100) / 100f, false, arc)
            }
            return bmp
        }
    }
}
