package de.lulurobb.nckalender.platform.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import de.lulurobb.nckalender.store.DATABASE_NAME
import de.lulurobb.nckalender.store.db.NcDatabase

/**
 * The Android SQLDelight driver of the app (5.1): `nckalender.db` in the app's database folder (excluded from backup
 * and device transfer, SE-04), schema creation and migration by the driver, foreign keys on and write-ahead logging.
 */
internal object AndroidDatabase {

    /** Opens the driver. [name] is [DATABASE_NAME] except in tests. */
    fun openDriver(context: Context, name: String = DATABASE_NAME): SqlDriver =
        AndroidSqliteDriver(
            schema = NcDatabase.Schema,
            context = context,
            name = name,
            callback = NcDatabaseCallback(NcDatabase.Schema),
        )
}

/**
 * Open helper callback that configures every connection before use: `PRAGMA foreign_keys=ON` (the cascades of the
 * schema and `createDatabase` depend on it) and write-ahead logging (readers do not block the sync writer).
 *
 * Note for the first migration (`onUpgrade`): the helper runs it inside a transaction, where `PRAGMA foreign_keys` is
 * ignored, so foreign keys stay on while tables are rebuilt. A migration that drops or renames a parent table must use
 * `PRAGMA defer_foreign_keys = ON` (checked at commit) or copy in the right order, or the cascades of the schema would
 * delete child rows (occurrences, queue, conflicts, reminders). Test every migration with data in all tables.
 */
internal class NcDatabaseCallback(schema: SqlSchema<QueryResult.Value<Unit>>) : AndroidSqliteDriver.Callback(schema) {

    override fun onConfigure(db: SupportSQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }
}
