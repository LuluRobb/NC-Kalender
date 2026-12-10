package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.store.db.NcDatabase
import java.util.Properties

const val HOUR: Long = 3_600_000L
const val DAY_MS: Long = 24 * HOUR

/** In-memory database like in docs/architektur.md 5.6: foreign keys on, schema from the same .sq files as on Android. */
class TestDb : AutoCloseable {
    val driver: SqlDriver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
    )
    val db: NcDatabase = createDatabase(driver, initializeSchema = true)

    /** Runs a statement without parameters, for constraint checks that have no query. */
    fun execute(sql: String) {
        driver.execute(null, sql, 0)
    }

    fun <T> scalar(sql: String, read: (app.cash.sqldelight.db.SqlCursor) -> T): T =
        driver.executeQuery(
            identifier = null,
            sql = sql,
            mapper = { cursor ->
                cursor.next()
                QueryResult.Value(read(cursor))
            },
            parameters = 0,
        ).value

    fun count(table: String): Long = scalar("SELECT COUNT(*) FROM $table") { it.getLong(0) ?: 0L }

    override fun close() {
        driver.close()
    }
}

inline fun <T> withDb(block: (TestDb) -> T): T = TestDb().use(block)

fun NcDatabase.addCalendar(
    href: String = "/remote.php/dav/calendars/user/work/",
    name: String = "Work",
    hidden: Boolean = false,
    canModify: Boolean = true,
): Long {
    calendarQueries.upsertCalendar(
        href = href,
        displayName = name,
        serverColor = 0xFF3366CC,
        sortOrder = 0,
        kind = "OWN",
        shareKind = "NONE",
        ownerDisplayName = null,
        canCreate = true,
        canModify = canModify,
        canDelete = true,
        components = "VEVENT",
        syncEnabled = true,
    )
    val id = calendarQueries.selectCalendarByHref(href).executeAsOne().id
    if (hidden) calendarQueries.updateCalendarHidden(hidden = true, id = id)
    return id
}

fun NcDatabase.addObject(
    calendarId: Long,
    href: String = "/remote.php/dav/calendars/user/work/event-1.ics",
    uid: String = "uid-1",
    state: String = "CLEAN",
    etag: String? = "\"etag-1\"",
    ics: String? = "BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n",
    summary: String? = "Object title",
    location: String? = "Object place",
    isRecurring: Boolean = false,
    localVersion: Long = 0,
): Long {
    calendarObjectQueries.insertObject(
        calendarId = calendarId,
        href = href,
        uid = uid,
        component = "VEVENT",
        etag = etag,
        ics = ics,
        icsFile = null,
        state = state,
        localVersion = localVersion,
        suppressScheduling = false,
        summary = summary,
        location = location,
        description = null,
        isRecurring = isRecurring,
        isInvitation = false,
        firstStartUtc = null,
        lastEndUtc = null,
        updatedAt = 1L,
    )
    return calendarObjectQueries.selectObjectIdByHref(calendarId, href).executeAsOne()
}

fun NcDatabase.addOccurrence(
    objectId: Long,
    calendarId: Long,
    startUtc: Long,
    endUtc: Long,
    recurrenceKey: String = "",
    allDay: Boolean = false,
    summary: String? = null,
    location: String? = null,
    isOverride: Boolean = false,
    zoneId: String? = null,
) {
    occurrenceQueries.insertOccurrence(
        objectId = objectId,
        recurrenceKey = recurrenceKey,
        calendarId = calendarId,
        startUtc = startUtc,
        endUtc = endUtc,
        allDay = allDay,
        startDay = startUtc / DAY_MS,
        endDay = maxOf(startUtc, endUtc - 1) / DAY_MS,
        zoneDependent = allDay,
        zoneId = zoneId,
        summary = summary,
        location = location,
        isOverride = isOverride,
    )
}

fun NcDatabase.addReminder(
    objectId: Long,
    triggerUtc: Long,
    occurrenceStartUtc: Long = triggerUtc + 15 * 60_000L,
    occurrenceEndUtc: Long = occurrenceStartUtc + HOUR,
    plannedAt: Long = 0L,
    recurrenceKey: String = "",
    alarmKey: String = "alarm-a",
) {
    reminderQueries.upsertReminder(
        objectId = objectId,
        recurrenceKey = recurrenceKey,
        alarmKey = alarmKey,
        triggerUtc = triggerUtc,
        occurrenceStartUtc = occurrenceStartUtc,
        occurrenceEndUtc = occurrenceEndUtc,
        plannedAt = plannedAt,
    )
}
