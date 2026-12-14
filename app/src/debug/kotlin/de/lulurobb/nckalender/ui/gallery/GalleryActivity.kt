package de.lulurobb.nckalender.ui.gallery

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import de.lulurobb.nckalender.ui.components.LocalHazeState
import de.lulurobb.nckalender.ui.components.NcSegmentedSwitch
import de.lulurobb.nckalender.ui.components.NcSwitch
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.ui.theme.AccentPalette
import de.lulurobb.nckalender.ui.theme.AccentSourceResolver
import de.lulurobb.nckalender.ui.theme.BarMaterial
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.ui.theme.SystemAccent
import de.lulurobb.nckalender.ui.theme.SystemAccentTones
import dev.chrisbanes.haze.rememberHazeState

/**
 * Debug-only gallery of all building blocks and states with synthetic data (9.10). Extras:
 * - `scenario`: id from [Scenarios] or `list` (the default, the overview)
 * - `theme`: `light`, `dark` or `system` (default)
 * - `glass`: `off` switches to the opaque fallback ("Transparenz reduzieren")
 * - `accent`: `default` (blue), `teal`, `violet`, `gold` (the wall palettes of the gallery), `system`, or a sample server colour
 *   run through the real resolver of the setting "Akzentfarbe" (DA-07): `nextcloud` (#00679E), `yellow`, `navy`, `red`, `grey` (neutral, falls back to blue)
 *
 * Not secure (no FLAG_SECURE), so screenshots work. Back from a scenario returns to the overview.
 */
class GalleryActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { it.configuration.isNight() }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        val startScenario = intent.getStringExtra("scenario")?.takeIf { it != "list" }
        val startTheme = intent.getStringExtra("theme") ?: "system"
        val startGlassOff = intent.getStringExtra("glass") == "off"
        val accentName = intent.getStringExtra("accent") ?: "default"
        val systemTones = if (accentName == "system") SystemAccent.read(this) else null
        setContent {
            var theme by rememberSaveable { mutableStateOf(startTheme) }
            var scenario by rememberSaveable { mutableStateOf(startScenario) }
            var glassOff by rememberSaveable { mutableStateOf(startGlassOff) }
            val systemDark = resources.configuration.isNight()
            val dark = when (theme) {
                "light" -> false
                "dark" -> true
                else -> systemDark
            }
            val view = LocalView.current
            SideEffect {
                window.setBackgroundDrawable(ColorDrawable(if (dark) AccentPalette.BG_DARK else AccentPalette.BG_LIGHT))
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NcTheme(
                dark = dark,
                accentTones = accentTones(accentName, systemTones),
                barMaterial = if (glassOff) BarMaterial.Opaque else BarMaterial.Translucent,
            ) {
                val current = scenario?.let { Scenarios.find(it) }
                if (current == null) {
                    GalleryHome(
                        theme = theme,
                        onTheme = { theme = it },
                        glassOff = glassOff,
                        onGlassOff = { glassOff = it },
                        onOpen = { scenario = it },
                    )
                } else {
                    BackHandler { scenario = null }
                    val hazeState = rememberHazeState()
                    CompositionLocalProvider(LocalHazeState provides hazeState) {
                        current.content { scenario = null }
                    }
                }
            }
        }
    }

    private fun Configuration.isNight(): Boolean = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** The tones of the wall palettes of the gallery (system accent tone 40 and tone 80). */
    private fun accentTones(name: String, system: SystemAccentTones?): SystemAccentTones? = when (name) {
        "teal" -> SystemAccentTones(0xFF006A60.toInt(), 0xFF53DBC9.toInt())
        "violet" -> SystemAccentTones(0xFF6750A4.toInt(), 0xFFD0BCFF.toInt())
        "gold" -> SystemAccentTones(0xFF765B00.toInt(), 0xFFE9C349.toInt())
        "system" -> system
        else -> SERVER_SAMPLES[name]?.let { AccentSourceResolver.resolve(AccentSource.NEXTCLOUD, it, null) }
    }

    private companion object {
        /** Sample server colours of the accent scenarios (DA-01): the Nextcloud default, a yellow, a navy, a red and a neutral grey. */
        val SERVER_SAMPLES: Map<String, Int> = mapOf(
            "nextcloud" to 0xFF00679E.toInt(),
            "yellow" to 0xFFF5C400.toInt(),
            "navy" to 0xFF0A1F5C.toInt(),
            "red" to 0xFFD0021B.toInt(),
            "grey" to 0xFF808080.toInt(),
        )
    }
}

private val themeOptions = listOf("system" to "System", "light" to "Hell", "dark" to "Dunkel")

@Composable
private fun GalleryHome(
    theme: String,
    onTheme: (String) -> Unit,
    glassOff: Boolean,
    onGlassOff: (Boolean) -> Unit,
    onOpen: (String) -> Unit,
) {
    val colors = NcTheme.colors
    LazyColumn(Modifier.fillMaxSize().background(colors.bg).navigationBarsPadding()) {
        item {
            Column(Modifier.statusBarsPadding().padding(16.dp)) {
                Text("NC Kalender Galerie", style = NcTheme.type.titleLarge, color = colors.label)
                Text(
                    "Alle Bausteine und Zustände mit erfundenen Beispieldaten. Zurück führt zur Liste.",
                    style = NcTheme.type.bodySmall,
                    color = colors.label2,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                NcSegmentedSwitch(
                    options = themeOptions.map { it.second },
                    selectedIndex = themeOptions.indexOfFirst { it.first == theme },
                    onSelect = { onTheme(themeOptions[it].first) },
                )
                GalleryRow(label = "Transparenz reduzieren") { NcSwitch(glassOff, onGlassOff) }
            }
        }
        Scenarios.all.groupBy { it.group }.forEach { (group, list) ->
            item(key = "h/$group") {
                Text(
                    group,
                    style = NcTheme.type.bodySmallMedium,
                    color = colors.label2,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                )
            }
            items(list, key = { it.id }) { scenario ->
                Text(
                    scenario.title,
                    style = NcTheme.type.body,
                    color = colors.label,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(scenario.id) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}
