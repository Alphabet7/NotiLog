@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.quota.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.prabhjot.core.ui.keepVisibleWhenFocused
import com.prabhjot.quota.providers.Http

private const val GEMINI = "https://gemini.google.com"

/**
 * Signs in to gemini.google.com inside the app and keeps its session cookies for this one account.
 * Cookies are cleared first, so each Gemini account gets its own session.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GeminiSignInScreen(onSave: (cookie: String, email: String) -> Unit, onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }

    // Back: dialog (handles itself) -> page history -> close this screen.
    BackHandler { onClose() }
    BackHandler(enabled = canGoBack) {
        // Going back to the start page would just redirect to sign-in again, so close instead.
        val history = web?.copyBackForwardList()
        val prev = history?.getItemAtIndex(history.currentIndex - 1)?.url
        if (prev == null || prev.startsWith("$GEMINI/usage")) onClose() else web?.goBack()
    }

    fun check(view: WebView?) {
        val c = CookieManager.getInstance().getCookie(GEMINI).orEmpty()
        signedIn = c.contains("__Secure-1PSID=") || c.contains("SID=")
        canGoBack = view?.canGoBack() == true
    }

    fun save() {
        val view = web ?: return
        val cookie = CookieManager.getInstance().getCookie(GEMINI).orEmpty()
        // The account button's label holds the email: "Google Account: Name (me@gmail.com)".
        view.evaluateJavascript(
            "(function(){var a=[...document.querySelectorAll('[aria-label]')].map(e=>e.getAttribute('aria-label')).join(' ');" +
                "var m=a.match(/[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+/);return m?m[0]:''})()",
        ) { raw ->
            onSave(cookie, raw.orEmpty().trim('"'))
        }
    }

    DisposableEffect(Unit) {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        onDispose {
            // Don't leave this account's session behind for the next sign-in.
            cm.removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to Gemini") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
                actions = {
                    TextButton(onClick = { pasting = true }) { Text("Paste cookie") }
                    Button(onClick = ::save, enabled = signedIn, modifier = Modifier.padding(end = 8.dp)) { Text("Save") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { inner ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(inner),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Look like regular Chrome; Google refuses sign-in from pages that say "WebView".
                    settings.userAgentString = Http.CHROME_UA
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    // Let the Android autofill service (Google Password Manager) fill the sign-in fields.
                    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
                    // No file or content access; this page only ever shows Google sign-in.
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        // Stay on Google: anything else opens in the real browser instead of inside the sign-in page.
                        override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                            val host = request?.url?.host.orEmpty()
                            // Google sign-in also hops through country domains (google.ca) and youtube.com to set cookies.
                            val google = Regex("(^|\\.)(google\\.[a-z.]+|youtube\\.com|gstatic\\.com|googleusercontent\\.com)$").containsMatchIn(host)
                            if (google && request?.url?.scheme == "https") return false
                            runCatching {
                                view?.context?.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, request?.url).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            check(view)
                            if (url?.startsWith(GEMINI) == true && signedIn) CookieManager.getInstance().flush()
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            check(view)
                        }
                    }
                    loadUrl("$GEMINI/usage")
                    web = this
                }
            },
            onRelease = { it.destroy() },
        )
    }

    if (pasting) PasteCookieDialog(onDone = { cookie, email -> pasting = false; onSave(cookie, email) }, onDismiss = { pasting = false })
}

@Composable
private fun PasteCookieDialog(onDone: (String, String) -> Unit, onDismiss: () -> Unit) {
    var cookie by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paste a Cookie header") },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "If Google blocks sign-in here: on a computer, open gemini.google.com/usage, copy the request's Cookie header " +
                        "from the browser's developer tools, and paste it.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = cookie, onValueChange = { cookie = it }, label = { Text("Cookie") }, maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                )
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, label = { Text("Account name or email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().keepVisibleWhenFocused(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onDone(cookie.trim().removePrefix("Cookie:").trim(), email.trim()) }, enabled = cookie.contains("=")) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
