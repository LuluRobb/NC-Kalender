package de.lulurobb.nckalender.core.update

import de.lulurobb.nckalender.store.db.NcDatabase

/** The update the last check found (UP-02): the version as shown ("0.2.0") and the size of the APK. */
data class StoredUpdate(val version: String, val sizeBytes: Long?)

/**
 * Keeps the result "update available" across a restart, so the hint does not vanish while the 24 hour throttle of the check
 * (UP-01) keeps the next check away. The state is only a hint: it is dropped if the installed version has caught up.
 */
interface AvailableUpdateStore {
    fun load(): StoredUpdate?

    fun save(update: StoredUpdate)

    fun clear()
}

/** Keeps the hint in memory only (tests, UI-only phase). */
class InMemoryAvailableUpdateStore : AvailableUpdateStore {
    @Volatile
    private var value: StoredUpdate? = null

    override fun load(): StoredUpdate? = value

    override fun save(update: StoredUpdate) {
        value = update
    }

    override fun clear() {
        value = null
    }
}

/** Keeps the hint in the table `available_update` of the local database (one row; the logout wipe removes it with the database). */
class DatabaseAvailableUpdateStore(private val database: NcDatabase) : AvailableUpdateStore {
    private val queries get() = database.availableUpdateQueries

    override fun load(): StoredUpdate? = queries.selectAvailableUpdate().executeAsOneOrNull()?.let { StoredUpdate(it.version, it.size_bytes) }

    override fun save(update: StoredUpdate) {
        queries.upsertAvailableUpdate(update.version, update.sizeBytes)
    }

    override fun clear() {
        queries.deleteAvailableUpdate()
    }
}
