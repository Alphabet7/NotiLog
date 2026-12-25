@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.prabhjot.notilog.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.Motion
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.ShapeBadge
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.springPress
import com.prabhjot.notilog.learn.AboutState
import com.prabhjot.notilog.learn.AboutViewModel
import com.prabhjot.notilog.learn.Fact
import com.prabhjot.notilog.learn.Kind
import com.prabhjot.notilog.learn.ProfileFile
import kotlinx.coroutines.launch

@Composable
fun AboutScreen(vm: AboutViewModel, onBack: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    var showWatching by remember { mutableStateOf(false) }
    var confirmErase by remember { mutableStateOf(false) }

    // Back: fold an open fact, fold the watch list, scroll to the top, then leave. (Later handlers win.)
    BackHandler { onBack() }
    ScrollToTopOnBack(list)
    BackHandler(enabled = showWatching) { showWatching = false }
    BackHandler(enabled = open != null) { open = null }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri -> uri?.let(vm::fileChosen) }

    fun reject(f: Fact) {
        open = null
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        vm.reject(f)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar("Removed for good: ${f.label}", actionLabel = "Undo", withDismissAction = true) == SnackbarResult.ActionPerformed) vm.undoReject(f)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeTopAppBar(
                title = { Text("About me") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                scrollBehavior = bar,
            )
        },
    ) { pad ->
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 104.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (!s.loaded) return@LazyColumn
            item("status") { StatusCard(s, vm) }

            if (s.enabled || s.fileChosen) item("file") {
                Gap(9)
                Panel(if (s.fileChosen) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.secondaryContainer) {
                    Text("The file your AIs read", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            !s.fileChosen -> "Pick Google Drive and tap Save. NotiLog keeps that one small file up to date and can't see anything else in your Drive."
                            s.savedAt == 0L -> "Not saved yet."
                            else -> "Saved ${ago(s.savedAt)}" + (if (s.pendingSave) ". Newer changes are waiting to be saved." else ".") +
                                if (!s.inDrive) " It isn't in Google Drive, so your AIs can't read it." else ""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (s.fileChosen) TextButton(onClick = { pickFile.launch(ProfileFile.NAME) }) { Text("Choose another place") }
                    else Button(onClick = { pickFile.launch(ProfileFile.NAME) }) { Text("Choose where to save it") }
                }
            }

            if (s.fileChosen) item("ais") {
                Gap(9)
                Panel(MaterialTheme.colorScheme.surfaceContainer) {
                    Text("Tell your AIs about it", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Once per AI: connect Google Drive in Claude, ChatGPT and Gemini, then paste this into each one's personal instructions.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Instruction", ProfileFile.INSTRUCTION))
                        scope.launch { snackbar.showSnackbar("Copied") }
                    }) { Text("Copy the instruction") }
                }
            }

            if (s.enabled || s.known.isNotEmpty()) item("knownTitle") {
                Header(if (s.known.isEmpty()) "Nothing learned yet" else "What it knows")
                if (s.known.isEmpty()) Text(
                    "A fact needs to show up on at least 3 different days, so expect the first ones in a few days.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                )
            }
            Kind.entries.forEach { kind ->
                val rows = s.known.filter { it.kind == kind }
                if (rows.isNotEmpty()) {
                    item("k-${kind.id}") {
                        Text(kind.forScreen, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp))
                    }
                    itemsIndexed(rows, key = { _, f -> f.key }) { i, f ->
                        FactRow(f, segmentShape(i, rows.size), open == f.key, known = true, Modifier.animateItem(),
                            onClick = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); open = if (open == f.key) null else f.key },
                            onLock = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); vm.lock(f) }, onRemove = { reject(f) })
                    }
                }
            }

            if (s.watching.isNotEmpty()) {
                item("watchTitle") {
                    Header("Not sure yet")
                    Panel(MaterialTheme.colorScheme.surfaceContainerLow) {
                        Text("${s.watching.size} seen too few times to count. These are not in the file.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { showWatching = !showWatching }) { Text(if (showWatching) "Hide them" else "Show them") }
                    }
                }
                if (showWatching) itemsIndexed(s.watching.take(60), key = { _, f -> f.key }) { i, f ->
                    FactRow(f, segmentShape(i, minOf(60, s.watching.size)), open == f.key, known = false, Modifier.animateItem(),
                        onClick = { open = if (open == f.key) null else f.key }, onLock = { vm.lock(f) }, onRemove = { reject(f) })
                }
            }

            if (s.enabled || s.modelReady || s.known.isNotEmpty()) item("erase") {
                Gap(14)
                TextButton(onClick = { confirmErase = true }) { Text("Erase everything it learned", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    if (confirmErase) AlertDialog(
        onDismissRequest = { confirmErase = false },
        title = { Text("Erase everything?") },
        text = { Text("Turns this off, deletes everything it learned, empties the file and removes the 2.5 GB model from your phone. Your notification log stays.") },
        confirmButton = { TextButton(onClick = { confirmErase = false; vm.eraseAll() }) { Text("Erase") } },
        dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
    )
}

@Composable
private fun StatusCard(s: AboutState, vm: AboutViewModel) {
    val colors = MaterialTheme.colorScheme
    Panel(colors.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Filled.Person, spinning = s.running, container = colors.primary, content = colors.onPrimary, size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Text(
                when {
                    !s.enabled -> "Help your AIs know you"
                    s.running -> "Learning now"
                    !s.modelReady -> "Getting ready"
                    else -> "Learning while you sleep"
                },
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
            )
            if (s.enabled) Switch(checked = true, onCheckedChange = { vm.turnOff() })
        }
        if (!s.enabled) {
            Text(
                "NotiLog can learn what you're into from your notifications and keep it in one small file that Claude, ChatGPT and Gemini can read.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "It reads them on your phone, only while charging and not in use. Chats, ads, login codes and health, faith, dating, legal or debt topics are never read by the model. For chats, it only counts who writes to you often. Anyone who can open the file can see those names.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Needs a one-time 2.5 GB download, on Wi-Fi while charging.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { vm.turnOn() }) { Text("Turn on") }
            return@Panel
        }
        if (!s.modelReady) {
            Text(
                if (s.downloading) "Downloading the model: ${(s.downloaded * 100).toInt()}% of 2.5 GB."
                else if (s.charging) "The model download starts on Wi-Fi. ${(s.downloaded * 100).toInt()}% done."
                else "Plug in your phone on Wi-Fi to download the model (2.5 GB, one time). ${(s.downloaded * 100).toInt()}% done.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (s.downloading) LinearWavyProgressIndicator(progress = { s.downloaded }, modifier = Modifier.fillMaxWidth())
        } else {
            Text(if (s.waiting == 0) "It's caught up." else "${s.waiting} notification${if (s.waiting == 1) "" else "s"} waiting to be read.", style = MaterialTheme.typography.bodyMedium)
            if (s.running) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        }
        s.lastRun?.let { r ->
            Text(
                buildString {
                    append("Last run ${ago(r.at)}: ")
                    if (r.read > 0 || r.stopped == null) append("read ${r.read} in ${duration(r.ms)}, phone ${"%.0f".format(r.startTemp)}° to ${"%.0f".format(r.peakTemp)}°C")
                    else append("didn't start")
                    r.stopped?.let { append(if (r.read > 0) ". Stopped because $it" else " because $it") }
                    append('.')
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        s.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
        AnimatedVisibility(s.modelReady && !s.running && s.waiting > 0) {
            Column {
                FilledTonalButton(onClick = { vm.learnNow() }, enabled = s.charging) { Text(if (s.charging) "Learn now" else "Plug in to learn now") }
            }
        }
    }
}

@Composable
private fun FactRow(f: Fact, shape: Shape, open: Boolean, known: Boolean, modifier: Modifier, onClick: () -> Unit, onLock: () -> Unit, onRemove: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Surface(onClick = onClick, shape = shape, color = MaterialTheme.colorScheme.surfaceContainer, interactionSource = press, modifier = modifier.fillMaxWidth().springPress(press)) {
        Column(Modifier.animateContentSize(Motion.smooth()).padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.label, style = MaterialTheme.typography.bodyLarge)
                    if (!known) Text("${f.kind.forScreen} · ${f.days.size} of ${f.kind.needDays} days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (f.locked) Icon(Icons.Filled.Lock, contentDescription = "Kept", tint = MaterialTheme.colorScheme.primary)
            }
            if (open) {
                Spacer(Modifier.height(6.dp))
                if (f.days.isNotEmpty()) Text(
                    "Seen on ${f.days.size} day${if (f.days.size == 1) "" else "s"} in ${f.apps.sorted().joinToString()}. First ${ProfileFile.date(f.first)}, last ${ProfileFile.date(f.last)}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onLock) { Text(if (f.locked) "Unlock" else if (known) "Always keep" else "That's right") }
                    TextButton(onClick = onRemove) { Text("Wrong, remove", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun Panel(color: Color, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = color, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize(Motion.smooth()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun Header(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 4.dp))

@Composable
private fun Gap(dp: Int) = Spacer(Modifier.height(dp.dp))

private fun ago(t: Long): String = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }

private fun duration(ms: Long) = if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min ${ms / 1000 % 60} s"
