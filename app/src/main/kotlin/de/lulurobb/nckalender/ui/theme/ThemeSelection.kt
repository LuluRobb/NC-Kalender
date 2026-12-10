package de.lulurobb.nckalender.ui.theme

import android.content.Context
import de.lulurobb.nckalender.model.settings.ThemeMode

/**
 * Light or dark for the setting (DA-02, 9.5): System follows [systemDark], Light is `false`, Dark is `true`.
 * The override is app-local, there is no `UiModeManager.setApplicationNightMode`.
 */
fun isDarkTheme(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * Synchronous read of the theme setting before `setContent` (9.5), so window background and system bar
 * symbols are right in the first frame. The value is the enum name in the shared preferences file of the
 * app. The platform layer writes the same file and key when the setting changes; these constants are the one
 * definition inside `:app` (the platform module uses the same literal values `nck_settings` and `theme_mode`, which
 * must not change: `ThemeSelectionTest` pins them). Until the setting is written the default System applies.
 */
object ThemeBootstrap {
    const val PREFS_NAME = "nck_settings"
    const val KEY_THEME_MODE = "theme_mode"

    /** The mode for a stored value; null or an unknown name gives [ThemeMode.SYSTEM]. */
    fun parse(stored: String?): ThemeMode = ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.SYSTEM

    fun read(context: Context): ThemeMode =
        parse(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_THEME_MODE, null))
}
