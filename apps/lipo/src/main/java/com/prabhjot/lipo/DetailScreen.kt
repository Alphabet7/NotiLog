package com.prabhjot.lipo

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.keepVisibleWhenFocused
import java.time.LocalDate

@Composable
fun DetailScreen(p: Pack, onBack: () -> Unit, onTarget: (Int?) -> Unit, onRemove: () -> Unit) {
    val today = remember { LocalDate.now().toEpochDay() }
    val v = p.verdict(today)
    val scroll = rememberScrollState()
    val context = LocalContext.current
    val view = LocalView.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    ScrollToTopOnBack(scroll)

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PackPhoto(p.image, 84.dp)
                Column(Modifier.weight(1f)) {
                    Text(p.name.main, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(p.name.detail, style = MaterialTheme.typography.bodyLarge, color = muted)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.price?.let { Text(money(it), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold) }
                if (p.name.count > 1) p.price?.let { Text("${money(it / p.name.count)} per pack", style = MaterialTheme.typography.bodyLarge, color = muted) }
                VerdictChip(v)
                Text(v.advice(p.price), style = MaterialTheme.typography.bodyLarge)
                p.error?.let { Text("$it. Showing the last price that came through.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
            Button(
                onClick = { view.tap(); runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.storeUrl))) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Open store", style = MaterialTheme.typography.titleMedium) }

            Panel {
                Text("Price history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                PriceChart(p.history, v.usual, today)
            }
            TargetPanel(p, onTarget)
            p.globalPrice?.let { g ->
                Panel {
                    Text("Ship from overseas instead", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val diff = p.price?.minus(g)
                    Text(
                        if (!p.globalAvailable) "CNHL's Global warehouse lists it at ${money(g)}, but it's sold out there."
                        else if (diff != null && diff > 0) "CNHL's Global warehouse has it for ${money(g)}, which is ${money(diff)} less before shipping and any import charges. Delivery takes weeks, not days."
                        else "CNHL's Global warehouse has it for ${money(g)} before shipping. No saving over Canada.",
                        style = MaterialTheme.typography.bodyLarge, color = muted,
                    )
                }
            }
            p.checkedAt?.let { Text("${checkedText(context, it)}. Checks run about every 6 hours.", style = MaterialTheme.typography.bodyMedium, color = muted) }
            TextButton(onClick = { view.tap(); confirmRemove = true }) { Text("Stop watching", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Stop watching ${p.name.main}?") },
            text = { Text("Its price history is deleted from this phone and can't be downloaded again.") },
            confirmButton = { Button(onClick = { confirmRemove = false; onRemove() }) { Text("Delete history") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun TargetPanel(p: Pack, onTarget: (Int?) -> Unit) {
    val focus = LocalFocusManager.current
    val view = LocalView.current
    var text by rememberSaveable(p.id) { mutableStateOf(p.target?.let { "%.2f".format(java.util.Locale.CANADA, it / 100.0) }.orEmpty()) }
    val cents = parseMoney(text)
    val changed = cents != p.target
    val bad = text.isNotBlank() && cents == null
    fun save() {
        if (bad) return
        onTarget(cents)
        view.confirm()
        focus.clearFocus()
    }
    Panel {
        Text("Target price", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            if (p.target != null) "You'll get an alert at ${money(p.target)} or less, and on any real sale."
            else "Optional. You get an alert on any real sale either way.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, prefix = { Text("$") }, label = { Text("CAD") }, isError = bad,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.weight(1f).keepVisibleWhenFocused(),
            )
            Button(onClick = { save() }, enabled = changed && !bad) { Text(if (text.isBlank() && p.target != null) "Clear" else "Save") }
        }
    }
}
