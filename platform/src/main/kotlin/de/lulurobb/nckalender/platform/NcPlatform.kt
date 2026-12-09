package de.lulurobb.nckalender.platform

import android.content.Context

/**
 * Facade of the Android glue. The app creates it once in NcApplication.onCreate and the
 * screens reach everything Android-specific through it (database driver, credentials,
 * settings, sync scheduling, reminders, update installer).
 *
 * Empty in the project skeleton (AP-01): AP-17 and AP-18 add the implementations of the
 * ports defined in :core.
 */
class NcPlatform private constructor(
    /** Application context, safe to keep for the life of the process. */
    val appContext: Context,
) {

    companion object {
        @Volatile
        private var instance: NcPlatform? = null

        /** Creates the facade on first use and returns the same instance afterwards. */
        fun init(context: Context): NcPlatform =
            instance ?: synchronized(this) {
                instance ?: NcPlatform(context.applicationContext).also { instance = it }
            }

        /** Returns the facade; creates it if [init] has not run yet (e.g. in a receiver). */
        fun get(context: Context): NcPlatform = init(context)
    }
}
