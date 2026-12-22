package com.prabhjot.quota.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Redraws the widgets every few minutes so "2h 14m" counts down. The alarm never wakes the phone: while it
 * sleeps nothing runs, and the overdue redraw happens as it wakes up.
 */
object Ticker {
    private const val EVERY = 5 * 60_000L

    private fun intent(c: Context) = PendingIntent.getBroadcast(
        c, 0, Intent(c, TickReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun start(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        if (anyWidget(c)) am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + EVERY, EVERY, intent(c))
        else am.cancel(intent(c))
    }

    fun anyWidget(c: Context): Boolean = runCatching {
        val mgr = AppWidgetManager.getInstance(c)
        listOf(QuotaWidgetReceiver::class.java, AccountWidgetReceiver::class.java).any { mgr.getAppWidgetIds(ComponentName(c, it)).isNotEmpty() }
    }.getOrDefault(false)
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!Ticker.anyWidget(app)) { Ticker.start(app); return }
        val pending = goAsync()
        MainScope().launch { try { updateAllWidgets(app) } finally { pending.finish() } }
    }
}
