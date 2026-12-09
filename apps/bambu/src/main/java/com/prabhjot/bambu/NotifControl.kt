package com.prabhjot.bambu

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** How the print notification shows up. */
enum class NotifStyle(val label: String) {
    LIVE("Live Update"),      // status-bar chip + lock screen + top of the shade
    COMPACT("Compact"),       // quiet normal notification with a progress bar
    HIDDEN("Hidden"),         // only a tiny collapsed line at the bottom of the shade; alerts still come
}

/** What happens to the notification while the printer has nothing to print. */
enum class IdleMode(val label: String) {
    HIDE("Hide it"),          // no notification at all; it comes back by itself when a print starts
    QUIET("Quiet line"),      // a tiny "Watching your printer" line; swipe it away and it stays gone until the next print
}

/**
 * Remembers the default style, plus per-print choices: Minimize / Hide buttons on the notification,
 * or swiping it away, apply to the current print only. The next print starts with the default again.
 */
object NotifPrefs {
    private const val P = "notif"
    const val DISMISSED = "DISMISSED"

    fun default(c: Context): NotifStyle =
        runCatching { NotifStyle.valueOf(c.getSharedPreferences(P, 0).getString("default", "LIVE")!!) }.getOrDefault(NotifStyle.LIVE)

    fun setDefault(c: Context, s: NotifStyle) {
        c.getSharedPreferences(P, 0).edit().putString("default", s.name).apply()
        MonitorService.refresh()
    }

    fun idleMode(c: Context): IdleMode =
        runCatching { IdleMode.valueOf(c.getSharedPreferences(P, 0).getString("idle", "HIDE")!!) }.getOrDefault(IdleMode.HIDE)

    fun setIdleMode(c: Context, m: IdleMode) {
        c.getSharedPreferences(P, 0).edit().putString("idle", m.name).putBoolean("idleDismissed", false).apply()
        MonitorService.onSettingsChanged(c)
    }

    /** Show the idle line right now? Not if it's off, or you swiped it away since the last print. */
    fun wantsIdleLine(c: Context) = idleMode(c) == IdleMode.QUIET && !idleDismissed(c)

    /** You swiped the idle line away: keep it gone until the printer starts a new print. */
    fun idleDismissed(c: Context) = c.getSharedPreferences(P, 0).getBoolean("idleDismissed", false)

    fun setIdleDismissed(c: Context, v: Boolean) {
        if (idleDismissed(c) != v) c.getSharedPreferences(P, 0).edit().putBoolean("idleDismissed", v).apply()
    }

    /** Override for this print: a NotifStyle name, DISMISSED, or null. */
    fun override(c: Context, job: String): String? {
        val p = c.getSharedPreferences(P, 0)
        return if (p.getString("job", null) == job) p.getString("override", null) else null
    }

    fun setOverride(c: Context, job: String, value: String?) {
        c.getSharedPreferences(P, 0).edit().putString("job", job).putString("override", value).apply()
        MonitorService.refresh()
    }
}

/** Handles the notification's buttons and the user swiping it away. */
class NotifActionReceiver : BroadcastReceiver() {
    companion object {
        const val MINIMIZE = "com.prabhjot.bambu.MINIMIZE"
        const val HIDE = "com.prabhjot.bambu.HIDE"
        const val SHOW = "com.prabhjot.bambu.SHOW"
        const val DISMISSED = "com.prabhjot.bambu.DISMISSED"
        const val IDLE_DISMISSED = "com.prabhjot.bambu.IDLE_DISMISSED"

        fun intent(c: Context, action: String, job: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            c, code,
            Intent(c, NotifActionReceiver::class.java).setAction(action).putExtra("job", job),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == IDLE_DISMISSED) {
            NotifPrefs.setIdleDismissed(context, true)
            MonitorService.onDismissed()
            MonitorService.refresh() // behave like "Hide it" until the next print, so a restart can't bring it back
            return
        }
        val job = intent.getStringExtra("job") ?: return
        val value = when (intent.action) {
            MINIMIZE -> NotifStyle.COMPACT.name
            HIDE -> NotifStyle.HIDDEN.name
            SHOW -> NotifStyle.LIVE.name
            DISMISSED -> NotifPrefs.DISMISSED
            else -> return
        }
        if (intent.action == DISMISSED) MonitorService.onDismissed()
        NotifPrefs.setOverride(context, job, value)
    }
}
