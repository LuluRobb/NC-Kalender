package de.lulurobb.nckalender.platform.settings

import android.content.Context
import de.lulurobb.nckalender.core.settings.SettingsStore
import de.lulurobb.nckalender.model.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * [SettingsStore] on a private SharedPreferences file (10.2, ES-01 to ES-06). The file is read once at construction;
 * [update] persists all values in one synchronous `commit()` and only then changes the state: the teardown marker
 * (`teardownPending`) and the notice flags must survive an immediate process restart. Updates are rare. A failed write
 * throws and leaves the state unchanged. Callers that update often (for example a zoom gesture) should debounce. Unknown or damaged values read as the defaults ([SettingsMapping]).
 *
 * The file `nck_settings.xml` holds only device settings, no secrets; it falls under the `sharedpref` exclusion of
 * the backup rules (SE-04).
 */
class PrefsSettingsStore internal constructor(
    private val values: KeyValueStore,
) : SettingsStore {

    /** The store of the app on the preferences file [FILE_NAME]. */
    constructor(context: Context) : this(context, FILE_NAME)

    /** A store on another preferences file, for device tests that must not touch the real settings. */
    internal constructor(context: Context, fileName: String) : this(
        SharedPreferencesValues(context.getSharedPreferences(fileName, Context.MODE_PRIVATE)),
    )

    private val lock = Any()
    private val state = MutableStateFlow(SettingsMapping.read(values.snapshot()))

    override val settings: StateFlow<AppSettings> = state.asStateFlow()

    override fun update(transform: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            val next = transform(state.value)
            if (next != state.value) {
                values.write(SettingsMapping.toValues(next))
                state.value = next
            }
        }
    }

    companion object {
        /** Name of the preferences file; `ThemeBootstrap` in `:app` reads the theme key from the same file. */
        const val FILE_NAME = "nck_settings"
    }
}
