package com.prabhjot.quota.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prabhjot.quota.data.Account
import com.prabhjot.quota.data.Provider
import com.prabhjot.quota.data.Refresher
import com.prabhjot.quota.data.Settings
import com.prabhjot.quota.data.Store
import com.prabhjot.quota.providers.ChatGptSource
import com.prabhjot.quota.providers.ClaudeSource
import com.prabhjot.quota.providers.GeminiAppSource
import androidx.glance.appwidget.updateAll
import com.prabhjot.quota.widget.updateAllWidgets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface SignInState {
    data object Idle : SignInState
    data class Waiting(val provider: Provider) : SignInState
    data class ClaudeCode(val manual: ClaudeSource.Manual, val busy: Boolean = false, val error: String? = null) : SignInState
    data class Failed(val provider: Provider, val message: String) : SignInState
    data class Done(val account: Account, val replaced: Boolean) : SignInState
}

class QuotaViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store.get(app)
    val accounts = store.accounts
    val snapshots = store.snapshots
    val costs = store.costs
    val history = store.history
    val settings = store.settings
    val busy = Refresher.busy

    private val _signIn = MutableStateFlow<SignInState>(SignInState.Idle)
    val signIn: StateFlow<SignInState> = _signIn.asStateFlow()
    private var signInJob: Job? = null

    init {
        Refresher.schedule(app, settings.value.refreshMinutes)
    }

    /** Called whenever the app comes to the front, not only on a cold start. */
    fun refreshIfStale() {
        val last = maxOf(Refresher.lastRunAt, snapshots.value.values.maxOfOrNull { it.fetchedAt } ?: 0L)
        if (accounts.value.isNotEmpty() && !busy.value && System.currentTimeMillis() - last > 2 * 60_000) refresh()
    }

    fun refresh(only: String? = null) {
        viewModelScope.launch { Refresher.refreshAll(getApplication<Application>(), only) }
    }

    // ---- sign-in --------------------------------------------------------------------------------

    private fun openBrowser(url: String) {
        val ctx = getApplication<Application>()
        val dark = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bar = if (dark) BrandDark.surface else BrandLight.surface
        val tab = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(CustomTabColorSchemeParams.Builder().setToolbarColor(bar.toArgb()).build())
            .setShowTitle(true)
            .build()
        tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(ctx, Uri.parse(url))
    }

    /** Claude, ChatGPT and Antigravity: browser sign-in that redirects back to the phone. */
    fun startSignIn(provider: Provider, replaceId: String? = null) {
        signInJob?.cancel()
        _signIn.value = SignInState.Waiting(provider)
        signInJob = viewModelScope.launch {
            try {
                val open: (String) -> Unit = { url -> viewModelScope.launch(Dispatchers.Main) { openBrowser(url) } }
                val account = when (provider) {
                    Provider.CLAUDE -> ClaudeSource.signIn(open)
                    Provider.CHATGPT -> ChatGptSource.signIn(open)
                    Provider.ANTIGRAVITY -> Refresher.antigravity(settings.value).signIn(open)
                    Provider.GEMINI -> error("Gemini signs in inside the app")
                }
                save(account, replaceId = replaceId)
            } catch (e: CancellationException) {
                if (_signIn.value is SignInState.Waiting) _signIn.value = SignInState.Idle
                throw e
            } catch (e: Exception) {
                _signIn.value = SignInState.Failed(provider, e.message ?: "Sign-in failed")
            }
        }
    }

    /** Claude fallback: Anthropic shows a code; the user pastes it back. */
    fun startClaudeManual() {
        signInJob?.cancel()
        val manual = ClaudeSource.startManual()
        _signIn.value = SignInState.ClaudeCode(manual)
        openBrowser(manual.url)
    }

    fun finishClaudeManual(code: String) {
        val state = _signIn.value as? SignInState.ClaudeCode ?: return
        _signIn.value = state.copy(busy = true, error = null)
        signInJob = viewModelScope.launch {
            try {
                save(ClaudeSource.finishManual(state.manual, code))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _signIn.value = state.copy(busy = false, error = e.message ?: "That code didn't work")
            }
        }
    }

    fun saveGemini(cookie: String, email: String, replaceId: String? = null) {
        viewModelScope.launch {
            try {
                // Check the cookie works before keeping it.
                val draft = GeminiAppSource.newAccount(cookie, email)
                val result = withContext(Dispatchers.IO) { GeminiAppSource.fetch(draft) {} }
                val saved = save(result.updatedAccount ?: draft, refreshNow = false, replaceId = replaceId)
                store.putSnapshot(result.snapshot.copy(accountId = saved.id))
                updateAllWidgets(getApplication<Application>())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _signIn.value = SignInState.Failed(Provider.GEMINI, e.message ?: "Couldn't read Gemini usage with that sign-in")
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        _signIn.value = SignInState.Idle
    }

    fun dismissSignIn() {
        _signIn.value = SignInState.Idle
    }

    /** Same provider + same email = sign the existing account in again instead of adding a duplicate. */
    private fun save(account: Account, refreshNow: Boolean = true, replaceId: String? = null): Account {
        val existing = accounts.value.firstOrNull { it.id == replaceId }
            ?: accounts.value.firstOrNull {
                it.provider == account.provider && account.email.isNotBlank() && it.email.equals(account.email, true)
            }
        val final = existing?.copy(auth = account.auth, email = existing.email.ifBlank { account.email }) ?: account
        store.upsertAccount(final)
        _signIn.value = SignInState.Done(final, replaced = existing != null)
        if (refreshNow) refresh(final.id)
        return final
    }

    // ---- account management ---------------------------------------------------------------------

    fun rename(id: String, label: String) {
        accounts.value.firstOrNull { it.id == id }?.let { store.upsertAccount(it.copy(label = label.trim())) }
    }

    fun remove(id: String) {
        store.removeAccount(id)
        viewModelScope.launch { updateAllWidgets(getApplication<Application>()) }
    }
    fun move(id: String, delta: Int) = store.moveAccount(id, delta)

    fun updateSettings(transform: (Settings) -> Settings) {
        val before = settings.value
        store.updateSettings(transform)
        val after = settings.value
        if (before.refreshMinutes != after.refreshMinutes) Refresher.schedule(getApplication<Application>(), after.refreshMinutes, replace = true)
        if (before.themeStyle != after.themeStyle || before.showApiCosts != after.showApiCosts || before.hideEmails != after.hideEmails) {
            viewModelScope.launch { updateAllWidgets(getApplication<Application>()) }
        }
        if (!before.showApiCosts && after.showApiCosts) refresh()
    }
}
