package com.prabhjot.lipo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat

object Alerts {
    private const val CHANNEL = "deals"

    fun deal(context: Context, p: Pack, v: Verdict) {
        val price = p.price ?: return
        val why = buildList {
            if (v.kind == Kind.TARGET) p.target?.let { add("At or under your ${money(it)} target.") }
            if (v.percentOff > 0) add("${v.percentOff}% below ${v.usual?.takeIf { price < it }?.let { "the usual ${money(it)}" } ?: "the store's list price"}.")
            if (v.record) add("Lowest price logged so far.")
        }.joinToString(" ")
        post(context, p, "${p.name.main} is ${money(price)}", why)
    }

    fun backInStock(context: Context, p: Pack) =
        post(context, p, "${p.name.main} is back in stock", "${p.price?.let(::money)} from the ${warehouse(p.variant)} warehouse.")

    private fun post(context: Context, p: Pack, title: String, text: String) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sales and restocks", NotificationManager.IMPORTANCE_HIGH))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = Intent(context, MainActivity::class.java).putExtra("pack", p.id)
        val store = Intent(Intent.ACTION_VIEW, Uri.parse(p.storeUrl))
        nm.notify(
            p.id.toInt(),
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, p.id.toInt(), open, flags))
                .addAction(0, "Open store", PendingIntent.getActivity(context, 100_000 + p.id.toInt(), store, flags))
                .setAutoCancel(true)
                .build(),
        )
    }
}
