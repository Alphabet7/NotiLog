@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.prabhjot.notilog.ui

import com.prabhjot.core.ui.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.prabhjot.notilog.AskPhase
import com.prabhjot.notilog.AskState
import com.prabhjot.notilog.ai.AiStatus
import com.prabhjot.notilog.ai.aiFixFor
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.platform.LocalContext

private val suggestions = listOf(
    "What did I miss today?",
    "Did anyone message me last night?",
    "Any delivery or order updates?",
    "Summarize the last few hours",
)

@Composable
fun AskScreen(
    state: AskState,
    aiStatus: AiStatus,
    active: Boolean,
    recentQuestions: List<String>,
    actions: RowActions,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDownload: () -> Unit,
    onRetryAi: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    val sourceActions = remember(actions) { RowActions(onTogglePin = actions.onTogglePin) }
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val imeVisible = WindowInsets.isImeVisible

    // Chat-style layout: the input lives at the bottom and rides up with the keyboard (no page jumps,
    // no scrolling the field into view). Land on Ask AI -> keyboard up once the swipe has fully settled;
    // start swiping away -> keyboard down, so the swipe back always works.
    LaunchedEffect(active) {
        if (active && state.phase == AskPhase.Idle) {
            delay(250)
            try {
                focusRequester.requestFocus()
                keyboard?.show()
            } catch (_: IllegalStateException) {
                // Field not attached yet; harmless.
            }
        } else if (!active) {
            focus.clearFocus()
            keyboard?.hide()
        }
    }
    // Keep the newest part of the answer in view while it streams in.
    LaunchedEffect(state.answer.length, state.phase) {
        if (state.phase != AskPhase.Idle) scroll.animateScrollTo(scroll.maxValue)
    }
    val busy = state.phase == AskPhase.Searching || state.phase == AskPhase.Answering
    // Room for the floating tab bar when the keyboard is down; just a small gap above the keyboard otherwise.
    val bottomGap by animateDpAsState(if (imeVisible) 8.dp else 92.dp, Motion.smooth(), label = "gap")

    fun submit(q: String = input) {
        val question = q.trim()
        if (question.isEmpty() || busy) return
        input = ""
        focus.clearFocus()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onAsk(question)
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AiStatusCard(aiStatus, active, onDownload, onRetryAi)

            AnimatedVisibility(
                visible = state.phase == AskPhase.Idle,
                enter = fadeIn(Motion.smooth()) + expandVertically(Motion.smooth()),
                exit = fadeOut(Motion.snappy()) + shrinkVertically(Motion.smooth()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Try asking", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { s -> SuggestionChip(onClick = { submit(s) }, label = { Text(s) }) }
                    }
                    if (recentQuestions.isNotEmpty()) {
                        Text("Recent", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            recentQuestions.forEach { q -> SuggestionChip(onClick = { submit(q) }, label = { Text(q) }) }
                        }
                    }
                }
            }

            AnswerCard(state, onClear)

            if (state.sources.isNotEmpty() && state.phase != AskPhase.Searching) {
                Text(
                    text = "Matching notifications",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    state.sources.forEachIndexed { i, e ->
                        androidx.compose.runtime.key(state.question, e.id) {
                            NotificationRow(
                                entry = e,
                                shape = segmentShape(i, state.sources.size),
                                expanded = expandedId == e.id,
                                onClick = { expandedId = if (expandedId == e.id) null else e.id },
                                modifier = Modifier.staggeredEntrance(i, enabled = true),
                                actions = sourceActions,
                            )
                        }
                    }
                }
            }
        }

        TextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = bottomGap)
                .focusRequester(focusRequester),
            placeholder = { Text(if (state.phase == AskPhase.Done) "Ask a follow-up…" else "Ask anything about your notifications") },
            shape = RoundedCornerShape(28.dp),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            trailingIcon = {
                FilledIconButton(
                    onClick = { submit() },
                    enabled = input.isNotBlank() && !busy,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ask")
                }
            },
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun AiStatusCard(status: AiStatus, active: Boolean, onDownload: () -> Unit, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // Spins when you arrive on the page, then rests.
    var lively by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        lively = active
        delay(5_000)
        lively = false
    }
    when (status) {
        AiStatus.Checking -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            LoadingIndicator(Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Text("Checking for Gemini Nano…", style = MaterialTheme.typography.bodyMedium)
        }

        AiStatus.Ready -> Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    icon = Icons.Filled.Star,
                    spinning = lively,
                    container = scheme.tertiary,
                    content = scheme.onTertiary,
                    size = 48.dp,
                    shape = MaterialShapes.SoftBurst.toShape(),
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Gemini Nano is ready", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Runs on your phone. Nothing leaves the device.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        AiStatus.Downloadable -> Card(shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("One-time AI download", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Gemini Nano runs on-device through Android AICore. It needs to download once before you can ask questions.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onDownload) { Text("Download Gemini Nano") }
            }
        }

        is AiStatus.Downloading -> Card(shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val mb = status.bytes / (1024 * 1024)
                Text(
                    if (mb > 0) "Downloading Gemini Nano… $mb MB" else "Downloading Gemini Nano…",
                    style = MaterialTheme.typography.titleMedium,
                )
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("You can leave this screen; Android finishes the download in the background.", style = MaterialTheme.typography.bodySmall)
            }
        }

        is AiStatus.Unavailable -> Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHigh),
        ) {
            val context = LocalContext.current
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Info, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Gemini Nano isn't ready", style = MaterialTheme.typography.titleMedium)
                }
                Text(aiFixFor(status.reason), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Questions still work as a keyword search meanwhile.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val pkg = "com.google.android.aicore"
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Update AICore") }
                    FilledTonalButton(onClick = onRetry) { Text("Check again") }
                }
                // The exact error, so a wrong guess above can't hide the real cause.
                Text(
                    "Details: ${status.reason ?: "none"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.outline,
                )
            }
        }
    }
}

@Composable
private fun AnswerCard(state: AskState, onClear: () -> Unit) {
    // Searching -> answer -> error morph into each other: new card scales up from 92% and fades in.
    val stage = when (state.phase) {
        AskPhase.Idle -> AskPhase.Idle
        AskPhase.Searching -> AskPhase.Searching
        AskPhase.Answering, AskPhase.Done -> AskPhase.Done
        AskPhase.Error -> AskPhase.Error
    }
    AnimatedContent(
        targetState = stage,
        transitionSpec = {
            (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.92f))
                .togetherWith(fadeOut(Motion.snappy()) + scaleOut(Motion.snappy(), targetScale = 0.96f))
                .using(SizeTransform(clip = false))
        },
        label = "answer",
    ) { shown -> AnswerCardContent(state, shown, onClear) }
}

@Composable
private fun AnswerCardContent(state: AskState, shown: AskPhase, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    when (if (shown == AskPhase.Done) state.phase.let { if (it == AskPhase.Answering) AskPhase.Answering else AskPhase.Done } else shown) {
        AskPhase.Idle -> Unit

        AskPhase.Searching -> Card(shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                ContainedLoadingIndicator()
                Spacer(Modifier.width(16.dp))
                Text("Searching your notifications…", style = MaterialTheme.typography.bodyLarge)
            }
        }

        AskPhase.Answering, AskPhase.Done -> Card(
            shape = RoundedCornerShape(32.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier
                    .animateContentSize(Motion.smooth())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(state.question, style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer.copy(alpha = 0.75f))
                if (state.answer.isBlank() && state.phase == AskPhase.Answering) {
                    LoadingIndicator(Modifier.size(40.dp))
                } else {
                    Text(state.answer, style = MaterialTheme.typography.bodyLarge)
                }
                state.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (state.phase == AskPhase.Done) {
                    val context = LocalContext.current
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(privateClip("Answer", state.answer))
                        }) { Text("Copy") }
                        TextButton(onClick = {
                            context.startActivity(
                                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, state.answer), null)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }) { Text("Share") }
                        TextButton(onClick = onClear) { Text("New question") }
                    }
                }
            }
        }

        AskPhase.Error -> Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Couldn't answer that", style = MaterialTheme.typography.titleMedium)
                Text(state.note.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onClear) { Text("Try again") }
            }
        }
    }
}
