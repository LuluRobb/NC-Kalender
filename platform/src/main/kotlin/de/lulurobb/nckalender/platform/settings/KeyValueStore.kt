package de.lulurobb.nckalender.platform.settings

import android.content.SharedPreferences
import java.io.IOException

/**
 * The narrow key-value interface the settings mapping works on (10.2), so the mapping runs on the JVM with a map.
 * Values are String, Boolean, Int or Long.
 */
internal interface KeyValueStore {
    /** All stored values. */
    fun snapshot(): Map<String, Any?>

    /**
     * Applies all [changes] together and durably (the call returns after the data is on the disk); a null value removes
     * the key. Throws when the data could not be written.
     */
    fun write(changes: Map<String, Any?>)
}

/**
 * [KeyValueStore] on a private SharedPreferences file; the changes of one call are one edit, written with `commit()`
 * (synchronous): some settings, such as the teardown marker, must survive an immediate process restart.
 */
internal class SharedPreferencesValues(private val prefs: SharedPreferences) : KeyValueStore {

    override fun snapshot(): Map<String, Any?> = prefs.all

    override fun write(changes: Map<String, Any?>) {
        val editor = prefs.edit()
        for ((key, value) in changes) {
            when (value) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                else -> throw IllegalArgumentException("Unsupported value type for $key")
            }
        }
        if (!editor.commit()) throw IOException("Settings could not be written")
    }
}
