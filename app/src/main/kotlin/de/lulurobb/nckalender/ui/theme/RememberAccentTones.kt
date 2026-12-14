package de.lulurobb.nckalender.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import de.lulurobb.nckalender.model.settings.AppSettings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/**
 * The accent tones for the theme of an activity (DA-01, DA-07): follows the setting "Akzentfarbe" and the cached server colour, so
 * a change recolours the app at once. The first value is computed from the current values of both state flows (synchronously
 * read at start-up), so the first frame already has the right colour and nothing flashes blue. [wallpaper] is the system accent,
 * read once by the activity.
 */
@Composable
internal fun rememberAccentTones(
    settings: StateFlow<AppSettings>,
    serverColor: StateFlow<Int?>,
    wallpaper: SystemAccentTones?,
): State<SystemAccentTones?> {
    val initial = remember(settings, serverColor, wallpaper) {
        AccentSourceResolver.resolve(settings.value.accentSource, serverColor.value, wallpaper)
    }
    val flow = remember(settings, serverColor, wallpaper) {
        AccentSourceResolver.flow(settings.map { it.accentSource }, serverColor, wallpaper)
    }
    return flow.collectAsState(initial)
}
