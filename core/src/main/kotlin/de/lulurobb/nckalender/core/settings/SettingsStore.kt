package de.lulurobb.nckalender.core.settings

import de.lulurobb.nckalender.model.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Port for the device settings (ES-01 to ES-06, SY-06, DA-02, AN-06, AN-08). `:platform` implements it over
 * SharedPreferences (10.2); unknown stored values fall back to the defaults of [AppSettings] there.
 */
interface SettingsStore {
    /** The current settings. Always has a value. */
    val settings: StateFlow<AppSettings>

    /** Applies [transform] to the current settings and persists the result atomically. */
    fun update(transform: (AppSettings) -> AppSettings)
}

/**
 * Keeps the settings in memory only. The no-op form of the port for tests and for the UI-only phase; not persistent.
 * The final wiring must use the real store.
 */
class InMemorySettingsStore(initial: AppSettings = AppSettings()) : SettingsStore {
    private val state = MutableStateFlow(initial)

    override val settings: StateFlow<AppSettings> = state.asStateFlow()

    override fun update(transform: (AppSettings) -> AppSettings) {
        state.update(transform)
    }
}
