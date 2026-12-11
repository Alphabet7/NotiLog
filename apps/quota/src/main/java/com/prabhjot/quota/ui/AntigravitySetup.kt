package com.prabhjot.quota.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.keepVisibleWhenFocused
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.providers.AntigravitySource

/**
 * Antigravity gets a guided step before sign-in: what it is, the account risk, the exact steps,
 * and the one-time client secret if this build doesn't include it. Dialog handles back itself.
 */
@Composable
fun AntigravitySetupDialog(vm: QuotaViewModel, onContinue: () -> Unit, onDismiss: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var accepted by remember { mutableStateOf(s.antigravityAccepted) }
    var secret by remember { mutableStateOf("") }
    val builtIn = AntigravitySource.DEFAULT_CLIENT_SECRET.isNotBlank() || s.googleClientSecret.isNotBlank()
    val hx = haptics()

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { ProviderBadge(Provider.ANTIGRAVITY, 48.dp) },
        title = { Text("Connect Antigravity") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Antigravity is Google's AI coding app. Connect it only if you use Antigravity and want its model quotas. " +
                        "For the limits in the regular Gemini app, pick \"Gemini app\" instead.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.errorContainer).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(20.dp))
                        Text("Account risk", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                    Text(
                        "Google's terms don't allow Antigravity sign-ins in other apps, and Google has suspended some accounts " +
                            "that did this. Quota only reads your quota numbers, but Google may not tell the difference. " +
                            "Safest: use a Google account you could afford to lose access to.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { accepted = !accepted; hx.toggle(accepted) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = accepted, onCheckedChange = { accepted = it; hx.toggle(it) })
                        Text("I understand the risk", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }

                Text("How it works", style = MaterialTheme.typography.titleMedium)
                Step(1, "Tap Continue. A Google sign-in page opens.")
                Step(2, "Pick the Google account you use in Antigravity and tap Allow.")
                Step(3, "You come back here automatically and the card fills in.")
                Text(
                    "If it says there's no quota yet, open Antigravity once on a computer with that account, then refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (!builtIn) {
                    Text("One-time setup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "This copy of Quota doesn't include Antigravity's Google sign-in secret. Paste it once; it's stored encrypted on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it.trim() },
                        label = { Text("Client secret (GOCSPX-…)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = accepted && (builtIn || secret.startsWith("GOCSPX-")),
                onClick = {
                    vm.updateSettings {
                        it.copy(antigravityAccepted = true, googleClientSecret = if (builtIn) it.googleClientSecret else secret)
                    }
                    onContinue()
                },
            ) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "$n",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(top = 3.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
