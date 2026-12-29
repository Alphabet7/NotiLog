package com.prabhjot.lipo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

fun View.tap() { performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
fun View.confirm() { performHapticFeedback(HapticFeedbackConstants.CONFIRM) }

fun checkedText(context: Context, at: Long): String {
    val time = DateFormat.getTimeFormat(context).format(Date(at))
    return if (DateUtils.isToday(at)) "Checked at $time" else "Checked ${DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)}, $time"
}

private val memory = ConcurrentHashMap<String, Bitmap>()

/** Product photo from the store, kept on the phone after the first load. */
@Composable
fun PackPhoto(url: String?, size: Dp) {
    val context = LocalContext.current.applicationContext
    val bitmap by produceState(url?.let { memory[it] }, url) {
        if (url != null && value == null) value = withContext(Dispatchers.IO) { runCatching { load(context, url) }.getOrNull() }
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(Color.White), contentAlignment = Alignment.Center) {
        val b = bitmap
        if (b != null) Image(b.asImageBitmap(), null, Modifier.size(size), contentScale = ContentScale.Fit)
        else Icon(painterResource(R.drawable.ic_stat), null, Modifier.size(size * 0.45f), tint = Color(0xFF7A8794))
    }
}

private fun load(context: Context, url: String): Bitmap? {
    memory[url]?.let { return it }
    val file = File(context.cacheDir, "img-${url.hashCode()}")
    if (!file.exists()) {
        val c = URL(url + (if ("?" in url) "&" else "?") + "width=400").openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        try {
            val bytes = c.inputStream.use { it.readBytes() }
            val tmp = File(context.cacheDir, file.name + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(file)
        } finally { c.disconnect() }
    }
    val b = BitmapFactory.decodeFile(file.path)
    if (b == null) file.delete() else memory[url] = b
    return b
}

fun Verdict.label(): String = when (kind) {
    Kind.WAITING -> "Not checked yet"
    Kind.SOLD_OUT -> "Sold out"
    Kind.TARGET -> "At your target"
    Kind.SALE -> "$percentOff% off"
    Kind.FAKE_SALE -> "Usual price"
    Kind.HIGH -> "$percentOff% above usual"
    Kind.LEARNING -> "No sale"
    Kind.REGULAR -> "Usual price"
}

fun Verdict.advice(price: Int?): String = when (kind) {
    Kind.WAITING -> "The first price shows up after a check."
    Kind.SOLD_OUT -> "You'll get an alert when it's back."
    Kind.TARGET -> "It's at or under your target. Buy now."
    Kind.SALE -> if (record) "Lowest price logged so far. Good time to buy."
        else if (usual != null && price != null && price < usual) "Real drop from the usual ${money(usual)}. Good time to buy."
        else "Below the store's own list price. Good time to buy."
    Kind.FAKE_SALE -> "The store marks it as a sale, but this is what it normally costs. Wait."
    Kind.HIGH -> "It usually costs ${usual?.let(::money)}. Wait if you can."
    Kind.LEARNING -> "No discount right now. The usual price gets reliable after two weeks of checks."
    Kind.REGULAR -> "Nothing special. Wait for a sale unless you need it."
}

@Composable
fun VerdictChip(v: Verdict) {
    val s = MaterialTheme.colorScheme
    val (bg, fg) = when {
        v.isDeal -> s.primary to s.onPrimary
        v.kind == Kind.SOLD_OUT || v.kind == Kind.HIGH -> s.errorContainer to s.onErrorContainer
        else -> s.surfaceContainerHighest to s.onSurfaceVariant
    }
    Text(
        v.label(), color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}
