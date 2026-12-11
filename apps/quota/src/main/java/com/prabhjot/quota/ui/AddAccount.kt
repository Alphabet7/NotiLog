@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.prabhjot.core.ui.keepVisibleWhenFocused
import com.prabhjot.core.ui.segmentShape
import com.prabhjot.core.ui.springPress
import com.prabhjot.quota.data.Provider
import kotlinx.coroutines.delay

/** Bottom sheet listing the services. The sheet handles back itself (closes first). */
@Composable
fun AddAccountSheet(onPick: (Provider) -> Unit, onClaudeCode: () -> Unit, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text("Connect an account", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
            Text(
                "You sign in on the service's own page. Add the same service again for a second account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 14.dp),
            )
            val all = Provider.entries
            all.forEachIndexed { i, p ->
                val interaction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { onPick(p) },
                    interactionSource = interaction,
                    shape = segmentShape(i, all.size),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().springPress(interaction),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProviderBadge(p)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(p.title, style = MaterialTheme.typography.titleMedium)
                                if (p == Provider.ANTIGRAVITY) Pill("Account risk", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                            }
                            Text(p.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(howItConnects(p), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
            TextButton(onClick = onClaudeCode, modifier = Modifier.padding(top = 8.dp)) {
                Text("Claude sign-in not coming back? Use a code instead")
            }
            Text(
                "ChatGPT's normal chat message caps aren't published by OpenAI, so ChatGPT shows its Codex limits, which share your plan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 24.dp),
            )
        }
    }
}

/** Dialogs for each sign-in state. Dialogs consume back themselves. */
@Composable
fun SignInDialogs(state: SignInState, vm: QuotaViewModel) {
    when (state) {
        SignInState.Idle -> Unit
        is SignInState.Waiting -> AlertDialog(
            onDismissRequest = {},
            icon = { LoadingIndicator(Modifier.size(48.dp)) },
            title = { Text("Finish in your browser") },
            text = {
                Text(
                    "Sign in to ${state.provider.title} in the tab that just opened. When it says you're signed in, " +
                        "you'll come straight back here.",
                )
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = vm::cancelSignIn) { Text("Cancel") } },
        )
        is SignInState.ClaudeCode -> ClaudeCodeDialog(state, vm)
        is SignInState.Failed -> AlertDialog(
            onDismissRequest = vm::dismissSignIn,
            title = { Text("${state.provider.title} didn't connect") },
            text = { Text(state.message) },
            confirmButton = {
                if (state.provider != Provider.GEMINI) TextButton(onClick = { vm.startSignIn(state.provider) }) { Text("Try again") }
            },
            dismissButton = { TextButton(onClick = vm::dismissSignIn) { Text("Close") } },
        )
        is SignInState.Done -> {
            LaunchedEffect(state) { delay(1600); vm.dismissSignIn() }
            AlertDialog(
                onDismissRequest = vm::dismissSignIn,
                title = { Text(if (state.replaced) "Signed in again" else "Connected") },
                text = { Text("${state.account.provider.title} · ${state.account.displayName}") },
                confirmButton = { TextButton(onClick = vm::dismissSignIn) { Text("Done") } },
            )
        }
    }
}

@Composable
private fun ClaudeCodeDialog(state: SignInState.ClaudeCode, vm: QuotaViewModel) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = vm::cancelSignIn,
        title = { Text("Paste the Claude code") },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("After you approve, Anthropic shows a code. Copy it and paste it here.")
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Code") },
                    singleLine = true,
                    isError = state.error != null,
                    supportingText = state.error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (code.isNotBlank()) vm.finishClaudeManual(code) }),
                    modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                )
                if (state.busy) LoadingIndicator(Modifier.size(36.dp).align(Alignment.CenterHorizontally))
            }
        },
        confirmButton = { TextButton(onClick = { vm.finishClaudeManual(code) }, enabled = code.isNotBlank() && !state.busy) { Text("Connect") } },
        dismissButton = { TextButton(onClick = vm::cancelSignIn) { Text("Cancel") } },
    )
}

private fun howItConnects(p: Provider) = when (p) {
    Provider.CLAUDE -> "Sign in on claude.ai in your browser · comes back automatically"
    Provider.CHATGPT -> "Sign in on chatgpt.com in your browser · comes back automatically"
    Provider.GEMINI -> "Sign in to Google on a page inside Quota"
    Provider.ANTIGRAVITY -> "Shows a short guide first, then Google sign-in"
}
