package de.lulurobb.nckalender.core

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.time.MutableClock
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.store.createDatabase
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.Properties

const val HOUR_MS: Long = 3_600_000L
const val DAY_MS: Long = 24 * HOUR_MS

/** Fixed start of the test clock: 2026-01-15 10:00 UTC, a Thursday. */
val T0: Instant = Instant.parse("2026-01-15T10:00:00Z")

/**
 * Real SQLite in memory (docs 5.6), a temporary objects folder, a clock and a [LocalStore] that runs its flows on
 * the calling thread. Closing deletes the folder.
 */
class TestEnv(
    largeObjectBytes: Int = LocalStore.LARGE_OBJECT_BYTES,
    listener: ObjectWriteListener = ObjectWriteListener.None,
) : AutoCloseable {
    val driver: SqlDriver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
    )
    val db: NcDatabase = createDatabase(driver, initializeSchema = true)
    val objectsDir: File = Files.createTempDirectory("nck-core-objects").toFile().resolve("objects")
    val clock = MutableClock(T0)
    val store = LocalStore(db, objectsDir, Dispatchers.Unconfined, listener, largeObjectBytes)

    /** Names of the files in the objects folder, sorted. */
    fun objectFiles(): List<String> = objectsDir.list()?.sorted().orEmpty()

    /** Row count of a table, for cascade and rollback checks. */
    fun count(table: String): Long =
        driver.executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM $table",
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(cursor.getLong(0) ?: 0L)
            },
            parameters = 0,
        ).value

    override fun close() {
        driver.close()
        objectsDir.parentFile.deleteRecursively()
    }
}

inline fun <T> withEnv(largeObjectBytes: Int = LocalStore.LARGE_OBJECT_BYTES, block: (TestEnv) -> T): T =
    TestEnv(largeObjectBytes).use(block)

/** Records what the reminder hook was told. */
class RecordingReminderRefresher : ReminderRefresher {
    val changedObjects = mutableListOf<Collection<ObjectId>>()
    var allChangedCount = 0

    override fun objectsChanged(ids: Collection<ObjectId>) {
        changedObjects += ids
    }

    override fun allChanged() {
        allChangedCount++
    }
}

/** Adds a calendar row like the discovery does and returns its id. */
fun NcDatabase.addCalendar(
    href: String = "/remote.php/dav/calendars/user/work/",
    name: String = "Work",
    serverColor: Long? = 0xFF3366CC,
    sortOrder: Long = 0,
    kind: String = "OWN",
    canCreate: Boolean = true,
    canModify: Boolean = true,
    canDelete: Boolean = true,
    components: String = "VEVENT",
    hidden: Boolean = false,
): Long {
    calendarQueries.upsertCalendar(
        href = href, displayName = name, serverColor = serverColor, sortOrder = sortOrder, kind = kind,
        shareKind = if (kind == "OWN") "NONE" else "UNKNOWN", ownerDisplayName = null,
        canCreate = canCreate, canModify = canModify, canDelete = canDelete, components = components, syncEnabled = true,
    )
    val id = calendarQueries.selectCalendarByHref(href).executeAsOne().id
    if (hidden) calendarQueries.updateCalendarHidden(hidden = true, id = id)
    return id
}

/** Adds the single account row. */
fun NcDatabase.addAccount(defaultCalendarHref: String? = null, state: String = "ACTIVE") {
    accountQueries.upsertAccount(
        serverUrl = "https://cloud.example.org", loginName = "user", userId = "user", displayName = "Test User",
        principalHref = "/remote.php/dav/principals/users/user/", calendarHomeHref = "/remote.php/dav/calendars/user/",
        userAddresses = "", defaultCalendarHref = defaultCalendarHref, serverVersion = null, state = state, createdAt = 0,
    )
}

/** Adds a materialized occurrence row (the materializer of part 2 normally does this). */
fun NcDatabase.addOccurrence(
    objectId: Long,
    calendarId: Long,
    startUtc: Long,
    endUtc: Long,
    recurrenceKey: String = "",
    allDay: Boolean = false,
    startDay: Long = Math.floorDiv(startUtc, DAY_MS),
    endDay: Long = Math.floorDiv(maxOf(startUtc, endUtc - 1), DAY_MS),
) {
    occurrenceQueries.insertOccurrence(
        objectId = objectId, recurrenceKey = recurrenceKey, calendarId = calendarId, startUtc = startUtc, endUtc = endUtc,
        allDay = allDay, startDay = startDay, endDay = endDay, zoneDependent = allDay, summary = null, location = null,
        isOverride = false,
    )
}

/** A small valid iCalendar text; the tests of this module do not parse it. */
fun sampleIcs(summary: String = "Test event", filler: Int = 0): String =
    "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:sample\r\nSUMMARY:$summary\r\n" +
        "X-FILL:" + "x".repeat(filler) + "\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
