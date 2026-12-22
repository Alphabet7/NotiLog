package com.prabhjot.quota.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM with a key that never leaves the Android Keystore. Used for tokens, cookies and admin keys. */
private object SecureBox {
    private const val ALIAS = "quota-secrets"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val body = c.doFinal(plain.toByteArray())
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }

    fun decrypt(text: String): String {
        val (iv, body) = text.split(":", limit = 2)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(body, Base64.NO_WRAP)))
    }
}

enum class ThemeStyle(val title: String) { BRAND("Claude × Perplexity"), DYNAMIC("Material You (wallpaper)") }

data class Settings(
    val themeStyle: ThemeStyle = ThemeStyle.BRAND,
    val refreshMinutes: Int = 30,
    val alerts: Boolean = true,
    val alertAt: Int = 90,
    val resetAlerts: Boolean = true,
    val haptics: Boolean = true,
    val antigravityAccepted: Boolean = false,
    val hideEmails: Boolean = false,
    val showApiCosts: Boolean = false,
    val anthropicAdminKey: String = "",
    val openAiAdminKey: String = "",
    val googleClientId: String = "",
    val googleClientSecret: String = "",
)

/**
 * Everything the app keeps: accounts (encrypted), latest snapshots, cost readings and settings.
 * One process-wide instance so the UI, the background worker and the widget always agree.
 */
class Store private constructor(private val context: Context) {
    private val dir = context.filesDir
    private val accountsFile = File(dir, "accounts.enc")
    private val secretsFile = File(dir, "secrets.enc")
    private val snapshotsFile = File(dir, "snapshots.json")
    private val costsFile = File(dir, "costs.json")
    private val historyFile = File(dir, "history.json")
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _snapshots = MutableStateFlow(loadSnapshots())
    val snapshots: StateFlow<Map<String, Snapshot>> = _snapshots.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    /** Account id -> how much of its main limit was used per day. */
    val history: StateFlow<Map<String, UsageHistory>> = _history.asStateFlow()

    private val _costs = MutableStateFlow(loadCosts())
    val costs: StateFlow<List<CostReading>> = _costs.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings().also { Privacy.hideEmails = it.hideEmails })
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    // ---- accounts -------------------------------------------------------------------------------

    @Synchronized
    fun upsertAccount(account: Account) {
        val list = _accounts.value.toMutableList()
        val i = list.indexOfFirst { it.id == account.id }
        if (i >= 0) list[i] = account else list += account
        saveAccounts(list)
    }

    @Synchronized
    fun removeAccount(id: String) {
        saveAccounts(_accounts.value.filterNot { it.id == id })
        _snapshots.value = _snapshots.value - id
        writeSnapshots()
        putHistory(_history.value - id)
    }

    @Synchronized
    fun moveAccount(id: String, delta: Int) {
        val list = _accounts.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        saveAccounts(list)
    }

    private fun saveAccounts(list: List<Account>) {
        _accounts.value = list
        val json = JSONArray(list.map { it.toJson() }).toString()
        accountsFile.writeText(SecureBox.encrypt(json))
    }

    private fun loadAccounts(): List<Account> = runCatching {
        if (!accountsFile.exists()) return emptyList()
        val arr = JSONArray(SecureBox.decrypt(accountsFile.readText()))
        (0 until arr.length()).mapNotNull { runCatching { Account.fromJson(arr.getJSONObject(it)) }.getOrNull() }
    }.getOrDefault(emptyList())

    // ---- snapshots ------------------------------------------------------------------------------

    @Synchronized
    fun putSnapshot(s: Snapshot) {
        _snapshots.value = _snapshots.value + (s.accountId to s)
        writeSnapshots()
        if (s.error == null) {
            val next = (_history.value[s.accountId] ?: UsageHistory()).plus(s)
            if (next != null) putHistory(_history.value + (s.accountId to next))
        }
    }

    @Synchronized
    fun putHistory(all: Map<String, UsageHistory>) {
        _history.value = all
        val o = JSONObject()
        all.forEach { (id, h) -> o.put(id, h.toJson()) }
        historyFile.writeText(o.toString())
    }

    private fun loadHistory(): Map<String, UsageHistory> = runCatching {
        if (!historyFile.exists()) return emptyMap()
        val o = JSONObject(historyFile.readText())
        o.keys().asSequence().associateWith { UsageHistory.fromJson(o.getJSONObject(it)) }
    }.getOrDefault(emptyMap())

    private fun writeSnapshots() {
        snapshotsFile.writeText(JSONArray(_snapshots.value.values.map { it.toJson() }).toString())
    }

    private fun loadSnapshots(): Map<String, Snapshot> = runCatching {
        if (!snapshotsFile.exists()) return emptyMap()
        val arr = JSONArray(snapshotsFile.readText())
        (0 until arr.length()).map { Snapshot.fromJson(arr.getJSONObject(it)) }.associateBy { it.accountId }
    }.getOrDefault(emptyMap())

    // ---- API costs ------------------------------------------------------------------------------

    @Synchronized
    fun putCosts(list: List<CostReading>) {
        _costs.value = list
        costsFile.writeText(JSONArray(list.map { it.toJson() }).toString())
    }

    private fun loadCosts(): List<CostReading> = runCatching {
        if (!costsFile.exists()) return emptyList()
        val arr = JSONArray(costsFile.readText())
        (0 until arr.length()).map { CostReading.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    // ---- settings (secrets encrypted separately) -------------------------------------------------

    @Synchronized
    fun updateSettings(transform: (Settings) -> Settings) {
        val s = transform(_settings.value)
        Privacy.hideEmails = s.hideEmails
        _settings.value = s
        prefs.edit()
            .putString("theme", s.themeStyle.name)
            .putInt("refresh", s.refreshMinutes)
            .putBoolean("alerts", s.alerts)
            .putInt("alertAt", s.alertAt)
            .putBoolean("resetAlerts", s.resetAlerts)
            .putBoolean("haptics", s.haptics)
            .putBoolean("agyAccepted", s.antigravityAccepted)
            .putBoolean("hideEmails", s.hideEmails)
            .putBoolean("costs", s.showApiCosts)
            .apply()
        val secrets = JSONObject()
            .put("anthropicAdmin", s.anthropicAdminKey).put("openaiAdmin", s.openAiAdminKey)
            .put("googleId", s.googleClientId).put("googleSecret", s.googleClientSecret)
        secretsFile.writeText(SecureBox.encrypt(secrets.toString()))
    }

    private fun loadSettings(): Settings {
        val secrets = runCatching { JSONObject(SecureBox.decrypt(secretsFile.readText())) }.getOrDefault(JSONObject())
        return Settings(
            themeStyle = runCatching { ThemeStyle.valueOf(prefs.getString("theme", "BRAND")!!) }.getOrDefault(ThemeStyle.BRAND),
            refreshMinutes = prefs.getInt("refresh", 30),
            alerts = prefs.getBoolean("alerts", true),
            alertAt = prefs.getInt("alertAt", 90),
            resetAlerts = prefs.getBoolean("resetAlerts", true),
            haptics = prefs.getBoolean("haptics", true),
            antigravityAccepted = prefs.getBoolean("agyAccepted", false),
            hideEmails = prefs.getBoolean("hideEmails", false),
            showApiCosts = prefs.getBoolean("costs", false),
            anthropicAdminKey = secrets.optString("anthropicAdmin"),
            openAiAdminKey = secrets.optString("openaiAdmin"),
            googleClientId = secrets.optString("googleId"),
            googleClientSecret = secrets.optString("googleSecret"),
        )
    }

    // ---- small per-key memory for alerts --------------------------------------------------------

    fun alertSent(key: String): Boolean = prefs.getBoolean("alert:$key", false)
    fun markAlertSent(key: String) = prefs.edit().putBoolean("alert:$key", true).apply()

    fun lastReset(account: String, kind: String): Long = prefs.getLong("reset:$account|$kind", 0L)
    fun markReset(account: String, kind: String) = prefs.edit().putLong("reset:$account|$kind", System.currentTimeMillis()).apply()

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also { instance = it }
        }
    }
}
