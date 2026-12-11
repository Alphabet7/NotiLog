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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prabhjot.core.ui.Motion
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.ui.AddAccountSheet
import com.prabhjot.quota.ui.GeminiSignInScreen
import com.prabhjot.quota.ui.HomeScreen
import com.prabhjot.quota.ui.QuotaTheme
import com.prabhjot.quota.ui.QuotaViewModel
import com.prabhjot.quota.ui.SettingsScreen
import com.prabhjot.quota.ui.SignInDialogs
import com.prabhjot.quota.ui.SignInState

class MainActivity : ComponentActivity() {
    private val vm: QuotaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.getBooleanExtra("demo", false)) com.prabhjot.quota.data.Demo.seed(vm.store)
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            QuotaTheme(settings.themeStyle) { QuotaApp(vm) }
        }
    }
}

private enum class Screen { HOME, SETTINGS, GEMINI }

@Composable
private fun QuotaApp(vm: QuotaViewModel) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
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

    // A finished Gemini sign-in closes the web screen (a failed one stays, so you can retry).
    LaunchedEffect(signIn) {
        if (signIn is SignInState.Done && screen == Screen.GEMINI) screen = Screen.HOME
    }

    fun pick(p: Provider, replaceId: String? = null) {
        sheet = false
        if (p == Provider.GEMINI) {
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
                    onAdd = { sheet = true },
                    onReSignIn = { row -> pick(row.account.provider, row.account.id) },
                )
                Screen.SETTINGS -> SettingsScreen(vm, onBack = { screen = Screen.HOME })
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
        SignInDialogs(signIn, vm)
    }
}
