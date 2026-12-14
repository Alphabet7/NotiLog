package com.cobralink.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.cobralink.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppIconCategory(val title: String, val shortLabel: String) {
    DARK("Dark Theme", "Dark"),
    LIGHT("Day / White Theme", "Light")
}

data class AppIconOption(
    val id: String,
    val aliasClassName: String,
    val displayName: String,
    val subtitle: String,
    val category: AppIconCategory,
    @DrawableRes val previewResId: Int,
    val accentColor: Color
)

object AppIconManager {

    private const val PREFS_NAME = "cobralink_app_settings"
    private const val KEY_SELECTED_ICON = "selected_app_icon_id"
    private const val KEY_AUTO_MATCH_THEME = "auto_match_icon_with_theme"

    val blackCobraIcon = AppIconOption(
        id = "official",
        aliasClassName = "com.cobralink.app.LauncherOfficial",
        displayName = "Black Cobra",
        subtitle = "Obsidian black snake · dark & black themes",
        category = AppIconCategory.DARK,
        previewResId = R.drawable.ic_app_preview_official,
        accentColor = Color(0xFFD946EF)
    )

    val officialIcon: AppIconOption = blackCobraIcon

    val whiteCobraIcon = AppIconOption(
        id = "white_cobra",
        aliasClassName = "com.cobralink.app.LauncherWhiteCobra",
        displayName = "White Cobra",
        subtitle = "Pearl white snake · white & day themes",
        category = AppIconCategory.LIGHT,
        previewResId = R.drawable.ic_app_preview_white_cobra,
        accentColor = Color(0xFF9333EA)
    )

    val allIcons: List<AppIconOption> = listOf(
        blackCobraIcon,
        whiteCobraIcon
    )

    val defaultIcon: AppIconOption = blackCobraIcon

    private val _selectedIcon = MutableStateFlow(defaultIcon)
    val selectedIcon: StateFlow<AppIconOption> = _selectedIcon.asStateFlow()

    private val _autoMatchTheme = MutableStateFlow(true)
    val autoMatchTheme: StateFlow<Boolean> = _autoMatchTheme.asStateFlow()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _autoMatchTheme.value = prefs.getBoolean(KEY_AUTO_MATCH_THEME, true)

        val pm = context.packageManager
        val anyEnabled = allIcons.any { option ->
            val state = pm.getComponentEnabledSetting(ComponentName(context.packageName, option.aliasClassName))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && option.id == defaultIcon.id)
        }
        if (!anyEnabled) {
            applyIcon(context, defaultIcon, disableAutoMatch = false)
            return
        }
        _selectedIcon.value = resolveActiveIcon(context)
    }

    fun setAutoMatchTheme(context: Context, enabled: Boolean) {
        _autoMatchTheme.value = enabled
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_MATCH_THEME, enabled)
            .apply()
    }

    fun syncWithTheme(context: Context, isDarkTheme: Boolean) {
        if (!_autoMatchTheme.value) return
        val target = if (isDarkTheme) blackCobraIcon else whiteCobraIcon
        if (_selectedIcon.value.id != target.id) {
            applyIcon(context, target, disableAutoMatch = false)
        }
    }

    fun resolveActiveIcon(context: Context): AppIconOption {
        val pm = context.packageManager
        val pmActive = allIcons.firstOrNull { option ->
            val state = pm.getComponentEnabledSetting(ComponentName(context.packageName, option.aliasClassName))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        if (pmActive != null) return pmActive

        val savedId = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_ICON, null)
        return allIcons.firstOrNull { it.id == savedId } ?: defaultIcon
    }

    fun applyIcon(
        context: Context,
        option: AppIconOption,
        disableAutoMatch: Boolean = true
    ): Boolean {
        return try {
            val pm = context.packageManager
            val pkg = context.packageName

            // Enable target alias FIRST so Android never sees zero launcher icons
            pm.setComponentEnabledSetting(
                ComponentName(pkg, option.aliasClassName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )

            for (other in allIcons) {
                if (other.id != option.id) {
                    pm.setComponentEnabledSetting(
                        ComponentName(pkg, other.aliasClassName),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }

            val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SELECTED_ICON, option.id)
            if (disableAutoMatch) {
                _autoMatchTheme.value = false
                editor.putBoolean(KEY_AUTO_MATCH_THEME, false)
            }
            editor.apply()

            _selectedIcon.value = option
            true
        } catch (_: Exception) {
            false
        }
    }
}
