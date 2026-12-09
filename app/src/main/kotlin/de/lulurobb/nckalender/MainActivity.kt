package de.lulurobb.nckalender

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.ui.components.rememberBarMaterial
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.ApplyWindowTheme
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.ui.theme.SystemAccent
import de.lulurobb.nckalender.ui.theme.ThemeBootstrap
import de.lulurobb.nckalender.ui.theme.isDarkTheme
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The one activity of the app. It sets window background and system bar symbols for the theme setting before
 * `setContent`, so nothing flashes in the wrong colour in the first frame, and keeps them in step with the setting
 * and the system mode while it runs ([ApplyWindowTheme], DA-02, 9.5). The setting is read from the shared
 * preferences (`ThemeBootstrap`) and followed through a preference listener. The content is still a placeholder: the
 * screens, `AppViewModel` and `AppRoot` are wired to the real platform in the wiring package (AP-21); until then the
 * debug gallery shows the building blocks.
 */
class MainActivity : ComponentActivity() {

    private val themeMode = MutableStateFlow(ThemeMode.SYSTEM)

    // Strong reference: SharedPreferences holds its listeners weakly.
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ThemeBootstrap.KEY_THEME_MODE) themeMode.value = ThemeBootstrap.read(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themeMode.value = ThemeBootstrap.read(this)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val dark = isDarkTheme(themeMode.value, systemDark)
        window.setBackgroundDrawable(ColorDrawable(if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT))
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        getSharedPreferences(ThemeBootstrap.PREFS_NAME, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(themeListener)
        val accent = SystemAccent.read(this)
        setContent {
            val mode by themeMode.collectAsState()
            val currentDark = isDarkTheme(mode, isSystemInDarkTheme())
            ApplyWindowTheme(currentDark)
            NcTheme(
                dark = currentDark,
                accentTones = accent,
                barMaterial = rememberBarMaterial(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NcTheme.colors.bg)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.placeholder_title),
                        style = NcTheme.type.display,
                        color = NcTheme.colors.label,
                    )
                    Text(
                        text = stringResource(R.string.placeholder_body),
                        style = NcTheme.type.body,
                        color = NcTheme.colors.label2,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        getSharedPreferences(ThemeBootstrap.PREFS_NAME, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeListener)
        super.onDestroy()
    }
}
