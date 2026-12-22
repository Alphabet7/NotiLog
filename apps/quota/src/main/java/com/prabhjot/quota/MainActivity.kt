package com.prabhjot.quota

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.Motion
import com.prabhjot.quota.data.Provider
import androidx.compose.runtime.CompositionLocalProvider
import com.prabhjot.quota.ui.AddAccountSheet
import com.prabhjot.quota.ui.AntigravitySetupDialog
import com.prabhjot.quota.ui.LocalHaptics
import com.prabhjot.quota.ui.haptics
import com.prabhjot.quota.ui.rememberHaptics
import com.prabhjot.quota.ui.GeminiSignInScreen
import com.prabhjot.quota.ui.HomeScreen
import com.prabhjot.quota.ui.QuotaTheme
import com.prabhjot.quota.ui.QuotaViewModel
import com.prabhjot.quota.ui.SettingsScreen
import com.prabhjot.quota.ui.SignInDialogs
import com.prabhjot.quota.ui.SignInState

class MainActivity : ComponentActivity() {
    private val vm: QuotaViewModel by viewModels()

    /** Set by launcher shortcuts ("add", "refresh"); consumed once by the UI. */
    private val shortcut = mutableStateOf<String?>(null)

    /** Launcher shortcuts, a widget tap on one account, or the widgets page (CI screenshots). */
    private fun requestFrom(intent: android.content.Intent): String? =
        intent.getStringExtra("openAccount")?.let { "open:$it" }
            ?: intent.getStringExtra("screen")
            ?: intent.getStringExtra("shortcut")

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        shortcut.value = requestFrom(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("demo", false)) com.prabhjot.quota.data.Demo.seed(vm.store)
        shortcut.value = requestFrom(intent)
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            QuotaTheme(settings.themeStyle) {
                val hx = rememberHaptics { vm.settings.value.haptics }
                CompositionLocalProvider(LocalHaptics provides hx) {
                    QuotaApp(vm, shortcut.value, onShortcutHandled = { shortcut.value = null })
                }
            }
        }
    }
}

private enum class Screen { HOME, SETTINGS, GEMINI, WIDGETS }

@Composable
private fun QuotaApp(vm: QuotaViewModel, shortcut: String?, onShortcutHandled: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var widgetsFromHome by rememberSaveable { mutableStateOf(true) }
    var focus by remember { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var geminiTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val signIn by vm.signIn.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()

    // Ask for notifications once there's something to alert about.
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(accounts.isNotEmpty()) {
        if (accounts.isNotEmpty() && vm.settings.value.alerts &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val hx = haptics()
    // A finished Gemini sign-in closes the web screen (a failed one stays, so you can retry).
    LaunchedEffect(signIn) {
        when (signIn) {
            is SignInState.Done -> { hx.confirm(); if (screen == Screen.GEMINI) screen = Screen.HOME }
            is SignInState.Failed -> hx.reject()
            else -> Unit
        }
    }
    LaunchedEffect(shortcut) {
        when (shortcut) {
            "add" -> { screen = Screen.HOME; sheet = true }
            "refresh" -> { screen = Screen.HOME; vm.refresh() }
            "widgets" -> { widgetsFromHome = true; screen = Screen.WIDGETS }
            else -> if (shortcut?.startsWith("open:") == true) { screen = Screen.HOME; focus = shortcut.removePrefix("open:") }
        }
        if (shortcut != null) onShortcutHandled()
    }

    var antigravitySetup by rememberSaveable { mutableStateOf<String?>(null) } // null = closed, "" = new account

    fun pick(p: Provider, replaceId: String? = null) {
        sheet = false
        hx.tap()
        if (p == Provider.ANTIGRAVITY) {
            antigravitySetup = replaceId.orEmpty()
        } else if (p == Provider.GEMINI) {
            geminiTarget = replaceId
            screen = Screen.GEMINI
        } else {
            vm.startSignIn(p, replaceId)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = { (fadeIn(Motion.smooth()) + scaleIn(Motion.smooth(), initialScale = 0.96f)) togetherWith fadeOut(Motion.smooth()) },
            label = "screen",
        ) { s ->
            when (s) {
                Screen.HOME -> HomeScreen(
                    vm = vm,
                    onSettings = { screen = Screen.SETTINGS },
                    onWidgets = { widgetsFromHome = true; screen = Screen.WIDGETS },
                    focusAccount = focus,
                    onFocusHandled = { focus = null },
                    onAdd = { sheet = true },
                    onReSignIn = { row -> pick(row.account.provider, row.account.id) },
                )
                Screen.SETTINGS -> SettingsScreen(vm, onBack = { screen = Screen.HOME }, onWidgets = { widgetsFromHome = false; screen = Screen.WIDGETS })
                Screen.WIDGETS -> com.prabhjot.quota.ui.WidgetsScreen(onBack = { screen = if (widgetsFromHome) Screen.HOME else Screen.SETTINGS })
                Screen.GEMINI -> GeminiSignInScreen(
                    onSave = { cookie, email -> vm.saveGemini(cookie, email, geminiTarget) },
                    onClose = { screen = Screen.HOME },
                )
            }
        }
        if (sheet) {
            AddAccountSheet(
                onPick = { pick(it) },
                onClaudeCode = { sheet = false; vm.startClaudeManual() },
                onDismiss = { sheet = false },
            )
        }
        antigravitySetup?.let { target ->
            AntigravitySetupDialog(
                vm = vm,
                onContinue = { antigravitySetup = null; vm.startSignIn(Provider.ANTIGRAVITY, target.ifBlank { null }) },
                onDismiss = { antigravitySetup = null },
            )
        }
        SignInDialogs(signIn, vm)
    }
}
