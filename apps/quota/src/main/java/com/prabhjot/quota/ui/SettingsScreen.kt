@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.ScrollToTopOnBack
import com.prabhjot.core.ui.keepVisibleWhenFocused
import com.prabhjot.quota.data.ThemeStyle

@Composable
fun SettingsScreen(vm: QuotaViewModel, onBack: () -> Unit, onWidgets: () -> Unit = {}) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    var advanced by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    val hx = haptics()
    // Back: open "advanced" section -> scroll to top -> home. The last step is a predictive back:
    // the page shrinks and rounds off under your thumb, and only leaves if you let go.
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler { events ->
        try {
            events.collect { backProgress = it.progress }
            hx.threshold()
            onBack()
        } catch (e: kotlinx.coroutines.CancellationException) {
            backProgress = 0f
            throw e
        }
    }
    ScrollToTopOnBack(scroll)
    BackHandler(enabled = advanced) { advanced = false }

    val barState = rememberTopAppBarState()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(barState)
    Scaffold(
        modifier = Modifier
            .graphicsLayer {
                val sc = 1f - 0.08f * backProgress
                scaleX = sc
                scaleY = sc
                shape = RoundedCornerShape(32.dp * backProgress)
                clip = backProgress > 0f
            }
            .nestedScroll(behavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                scrollBehavior = behavior,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).imePadding().verticalScroll(scroll).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Widgets") {
                Text(
                    "Change how the widget on your home screen looks, or add another one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.FilledTonalButton(onClick = { hx.tap(); onWidgets() }) { Text("Home-screen widgets") }
            }

            Section("Look") {
                Text("Style", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    ThemeStyle.entries.forEach { style ->
                        ToggleButton(
                            checked = s.themeStyle == style,
                            onCheckedChange = { hx.segment(); vm.updateSettings { it.copy(themeStyle = style) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (style == ThemeStyle.BRAND) "Claude × Perplexity" else "Material You") }
                    }
                }
                Text("Applies to the app and the widget.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Section("Refresh") {
                Text("Check limits every", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    listOf(15, 30, 60, 120).forEach { m ->
                        ToggleButton(
                            checked = s.refreshMinutes == m,
                            onCheckedChange = { hx.segment(); vm.updateSettings { it.copy(refreshMinutes = m) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (m < 60) "${m}m" else "${m / 60}h") }
                    }
                }
                Text(
                    "Android runs background checks no more often than every 15 minutes. Pull down in the app for an instant refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Feel & privacy") {
                SwitchRow("Haptic feedback", s.haptics) { on -> vm.updateSettings { it.copy(haptics = on) } }
                SwitchRow("Hide email addresses", s.hideEmails) { on -> vm.updateSettings { it.copy(hideEmails = on) } }
                Text(
                    "Masks emails in the app, widget and notifications. Handy for screenshots and screen recordings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Alerts") {
                SwitchRow("Notify me when a limit gets close", s.alerts) { on ->
                    if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    vm.updateSettings { it.copy(alerts = on) }
                }
                SwitchRow("Tell me when a used-up limit resets", s.resetAlerts) { on ->
                    if (on && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    vm.updateSettings { it.copy(resetAlerts = on) }
                }
                AnimatedVisibility(s.alerts || s.resetAlerts) {
                    Column {
                        var level by remember(s.alertAt) { mutableFloatStateOf(s.alertAt.toFloat()) }
                        Text("When a limit passes ${level.toInt()}% used", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = level,
                            onValueChange = { if (it.toInt() / 5 != level.toInt() / 5) hx.tick(); level = it },
                            onValueChangeFinished = { vm.updateSettings { it.copy(alertAt = level.toInt()) } },
                            valueRange = 50f..100f,
                            steps = 9,
                        )
                    }
                }
            }

            Section("API costs") {
                SwitchRow("Show API spend", s.showApiCosts) { on -> vm.updateSettings { it.copy(showApiCosts = on) } }
                Text(
                    "For developers: month-to-date spend from the official Admin APIs. Needs an admin key, not a normal API key. Off by default.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AnimatedVisibility(s.showApiCosts) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecretField("Anthropic admin key (sk-ant-admin…)", s.anthropicAdminKey, ImeAction.Next) { v -> vm.updateSettings { it.copy(anthropicAdminKey = v.trim()) } }
                        SecretField("OpenAI admin key", s.openAiAdminKey, ImeAction.Done) { v -> vm.updateSettings { it.copy(openAiAdminKey = v.trim()) } }
                    }
                }
            }

            Section("Advanced") {
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide Google sign-in client" else "Google sign-in client (Antigravity)") }
                AnimatedVisibility(advanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Antigravity sign-in needs Google's client secret for the Antigravity app. If it wasn't built in, paste it here. Leave the ID empty to use the built-in one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PlainField("Client ID", s.googleClientId, ImeAction.Next) { v -> vm.updateSettings { it.copy(googleClientId = v.trim()) } }
                        SecretField("Client secret", s.googleClientSecret, ImeAction.Done) { v -> vm.updateSettings { it.copy(googleClientSecret = v.trim()) } }
                    }
                }
            }

            Section("How this works") {
                Text(
                    "None of these companies offers an official usage API for subscriptions, so Quota reads the same private " +
                        "endpoints their own apps use. If a service changes one, that card shows an error until Quota is updated; " +
                        "the others keep working. Sign-ins stay on this phone, encrypted with the Android Keystore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        val hx = haptics()
        Switch(checked = checked, onCheckedChange = { hx.toggle(it); onChange(it) })
    }
}

@Composable
private fun SecretField(label: String, value: String, ime: ImeAction, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onSave(it) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ime),
        modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
    )
}

@Composable
private fun PlainField(label: String, value: String, ime: ImeAction, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onSave(it) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ime),
        modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
    )
}
