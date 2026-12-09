package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.SqlDriver
import de.lulurobb.nckalender.store.db.NcDatabase

/** File name of the database in the app's database directory, one database per installation (5.1). */
const val DATABASE_NAME: String = "nckalender.db"

/**
 * Wraps a driver into the typed database (5.1, 3.3).
 *
 * The driver is created by the caller, this module knows no Android and no JDBC classes:
 *
 * - Android (`:platform`, `platform.db`): `AndroidSqliteDriver(NcDatabase.Schema, context, DATABASE_NAME, callback = ...)`.
 *   The driver creates and migrates the schema itself. The callback switches `PRAGMA foreign_keys=ON` in `onConfigure`
 *   (the cascades depend on it) and enables WAL.
 * - JVM and tests (`:core`, `:store` tests): `JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })`.
 *   The JDBC driver does not manage versions, so pass `initializeSchema = true` for a fresh database (same as
 *   `NcDatabase.Schema.create(driver)`).
 *
 * @param initializeSchema create all tables and indexes (only for a new, empty database and only for drivers that do not
 * create the schema themselves).
 */
fun createDatabase(driver: SqlDriver, initializeSchema: Boolean = false): NcDatabase {
    if (initializeSchema) {
        NcDatabase.Schema.create(driver)
    }
    return NcDatabase(driver)
}
