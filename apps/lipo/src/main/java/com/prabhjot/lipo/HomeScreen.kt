@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.prabhjot.lipo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.springPress
import com.prabhjot.core.update.UpdateBanner
import java.time.LocalDate

@Composable
fun HomeScreen(packs: List<Pack>?, busy: Boolean, list: LazyListState, onOpen: (Long) -> Unit, onAdd: () -> Unit, onRefresh: () -> Unit) {
    val view = LocalView.current
    val today = LocalDate.now().toEpochDay()
    ScrollToTopOnBack(list)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { view.tap(); onAdd() }, icon = { Icon(Icons.Filled.Add, "Add battery") }, text = { Text("Add battery") })
        },
    ) { inner ->
        PullToRefreshBox(isRefreshing = busy, onRefresh = { view.tap(); onRefresh() }, modifier = Modifier.fillMaxSize().padding(top = inner.calculateTopPadding())) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = inner.calculateBottomPadding() + 104.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                item("banner") { UpdateBanner(slug = "lipo") }
                item("header") { Header(packs, busy, today) }
                val shown = packs.orEmpty()
                itemsIndexed(shown, key = { _, p -> p.id }) { i, p ->
                    PackRow(p, p.verdict(today), segmentShape(i, shown.size), Modifier.animateItem()) { view.tap(); onOpen(p.id) }
                }
            }
        }
    }
}

@Composable
private fun Header(packs: List<Pack>?, busy: Boolean, today: Long) {
    val context = LocalContext.current
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("LiPo Watch", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (packs == null) return@Column
        val deals = packs.count { it.verdict(today).isDeal }
        val checked = packs.mapNotNull { it.checkedAt }.minOrNull()
        val headline = when {
            packs.isEmpty() -> "No batteries yet"
            deals == 1 -> "1 good price now"
            deals > 1 -> "$deals good prices now"
            packs.all { it.checkedAt == null } -> if (busy) "Checking prices" else "No prices yet"
            else -> "No sales right now"
        }
        Text(headline, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
        val sub = when {
            packs.isEmpty() -> "Add a battery with its chinahobbyline.com link, or share the page here from Chrome."
            busy -> "Checking CNHL's store…"
            checked != null -> "${checkedText(context, checked)}. Prices in CAD."
            else -> packs.firstNotNullOfOrNull { it.error }?.plus(". Pull down to try again.").orEmpty()
        }
        Text(sub, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PackRow(p: Pack, v: Verdict, shape: androidx.compose.ui.graphics.Shape, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = if (v.isDeal) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).springPress(press).clip(shape)
            .clickable(interactionSource = press, indication = androidx.compose.material3.ripple(), onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PackPhoto(p.image, 68.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(p.name.main, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(p.name.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    p.price?.let { Text(money(it), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                    VerdictChip(v)
                }
                p.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
fun AddDialog(state: AddState.Open, onEdit: (String) -> Unit, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add battery") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Paste one or more chinahobbyline.com links. From Chrome you can also use Share, then LiPo Watch.")
                OutlinedTextField(
                    value = state.text, onValueChange = onEdit, enabled = !state.busy, label = { Text("Link") }, maxLines = 4,
                    isError = state.message != null, supportingText = state.message?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSubmit(state.text) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { Button(onClick = { onSubmit(state.text) }, enabled = !state.busy && state.text.isNotBlank()) { Text(if (state.busy) "Adding…" else "Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
