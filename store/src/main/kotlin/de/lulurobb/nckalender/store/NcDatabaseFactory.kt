package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.QueryResult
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
 * The function checks that `PRAGMA foreign_keys` is on and fails fast otherwise: without it, deleting an object or a
 * calendar leaves occurrences, queue rows, conflicts and reminders behind.
 *
 * Writing and observing (SY-03):
 *
 * - The UI observes `selectInRange` and the counts as flows. Every write to `calendar_object` or `occurrence` notifies
 *   these queries, and inside a transaction the notification is sent once, after the commit. `:core` therefore wraps
 *   every logical step in one `database.transaction { ... }`: one local edit (object, occurrences, reminders, queue row),
 *   one downloaded object, or one batch of objects of a calendar per `multiget` package. Single writes in a loop would
 *   re-run the range queries after each statement.
 * - SQLDelight does not follow foreign key cascades when it notifies observers. Queries that an observer may use
 *   and whose rows disappear only through a cascade are therefore joined to the parent table (see `conflictCount`).
 *
 * Conventions of the columns (no adapters, `:store` does not know `:model`):
 *
 * - Occurrence overrides: `occurrence.summary` and `occurrence.location` are NULL for "inherit the value of the object"
 *   and an empty string for an explicitly empty value. The writer must store the empty string, not NULL, because the
 *   queries take the title and location with `COALESCE(override, object)`.
 * - Times are epoch milliseconds (UTC), days are epoch days, flags are `Boolean`, enums are their name as text.
 * - Reminder keys: write `fired_reminder.fire_key` only with [fireKey].
 *
 * @param initializeSchema create all tables and indexes (only for a new, empty database and only for drivers that do not
 * create the schema themselves).
 * @throws IllegalStateException when foreign keys are not enabled on the connection.
 */
fun createDatabase(driver: SqlDriver, initializeSchema: Boolean = false): NcDatabase {
    check(foreignKeysEnabled(driver)) {
        "PRAGMA foreign_keys is off: enable it on every connection (JDBC property foreign_keys=true, " +
            "Android onConfigure), the cascades of the schema depend on it"
    }
    if (initializeSchema) {
        NcDatabase.Schema.create(driver)
    }
    return NcDatabase(driver)
}

private fun foreignKeysEnabled(driver: SqlDriver): Boolean =
    driver.executeQuery(
        identifier = null,
        sql = "PRAGMA foreign_keys",
        mapper = { cursor ->
            QueryResult.Value(if (cursor.next().value) cursor.getLong(0) else null)
        },
        parameters = 0,
    ).value == 1L
