package de.lulurobb.nckalender.platform.sync

import android.content.Context
import de.lulurobb.nckalender.core.sync.SyncVersionStore
import de.lulurobb.nckalender.platform.settings.KeyValueStore
import de.lulurobb.nckalender.platform.settings.SharedPreferencesValues

/**
 * [SyncVersionStore] on a private preferences file: the app version of the last sync run (M5, 7.5). A new version forces
 * one full comparison of every calendar. [remember] is committed synchronously, so a run that is killed right after does
 * not repeat the full comparison forever. The file holds no secret and no account data; it stays across logout like the
 * device settings, and the backup rules exclude it (SE-04).
 */
class PrefsSyncVersionStore internal constructor(
    private val values: KeyValueStore,
) : SyncVersionStore {

    /** The store of the app on the preferences file [FILE_NAME]. */
    constructor(context: Context) : this(
        SharedPreferencesValues(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)),
    )

    override fun lastSeen(): String? = values.snapshot()[KEY_LAST_SEEN] as? String

    override fun remember(version: String) {
        values.write(mapOf(KEY_LAST_SEEN to version))
    }

    companion object {
        const val FILE_NAME = "nck_sync_state"
        const val KEY_LAST_SEEN = "last_seen_version"
    }
}
