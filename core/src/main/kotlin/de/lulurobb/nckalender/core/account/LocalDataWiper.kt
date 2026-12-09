package de.lulurobb.nckalender.core.account

/**
 * Port that removes everything stored on the device outside the database connection: database files, the
 * `objects/` folder, credentials, pending login, update cache (KO-06, 7.11). `:platform` implements it; it runs
 * after the database was closed.
 */
interface LocalDataWiper {
    /** Deletes the files. Does nothing for files that do not exist. */
    fun wipeFiles()
}

/** Wipes nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpLocalDataWiper : LocalDataWiper {
    override fun wipeFiles() = Unit
}
