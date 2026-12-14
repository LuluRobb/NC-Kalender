package de.lulurobb.nckalender.platform.sync

import android.content.Context
import de.lulurobb.nckalender.core.sync.SyncVersionStore
import de.lulurobb.nckalender.platform.settings.KeyValueStore
import de.lulurobb.nckalender.platform.settings.SharedPreferencesValues

/**
 * [SyncVersionStore] on a private preferences file: the app version of the last sync run (M5, 7.5). A new version forces
 * one full comparison of every calendar. [remember] is committed synchronously, so a run that is killed right after does
 * not repeat the full comparison forever. The file holds no secret and no account data, and the backup rules exclude it
 * (SE-04). There is one file per account slot (`nck_sync_state_a<k>`, architektur 16.2); the account teardown of the slot
 * deletes it with the rest of the data of the account.
 */
class PrefsSyncVersionStore internal constructor(
    private val values: KeyValueStore,
) : SyncVersionStore {

    /** The store on the preferences file [fileName]: the file of the account slot (see `AccountSlotNames`). */
    constructor(context: Context, fileName: String) : this(
        SharedPreferencesValues(context.getSharedPreferences(fileName, Context.MODE_PRIVATE)),
    )

    /** The store on the preferences file [FILE_NAME] of the single-account version. */
    constructor(context: Context) : this(context, FILE_NAME)

    override fun lastSeen(): String? = values.snapshot()[KEY_LAST_SEEN] as? String

    override fun remember(version: String) {
        values.write(mapOf(KEY_LAST_SEEN to version))
    }

    companion object {
        /** The preferences file of the single-account version; only the one-time cleanup of the old data still uses it (KO-11). */
        const val FILE_NAME = "nck_sync_state"
        const val KEY_LAST_SEEN = "last_seen_version"
    }
}
