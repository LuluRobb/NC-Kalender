package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addAccount
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.event.EventQueries
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.store.db.NcDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicInteger

val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

/** An instant from a UTC text such as `2026-03-10T09:00:00Z`. */
fun utc(text: String): Instant = Instant.parse(text)

/** A VEVENT block. UID and DTSTAMP are added; [lines] are the other properties. */
fun vevent(uid: String, vararg lines: String): String =
    (listOf("BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20260101T000000Z") + lines + "END:VEVENT").joinToString("\r\n")

/** A VCALENDAR with the given blocks (VEVENTs written by [vevent]). */
fun calendarText(vararg blocks: String): String =
    (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//Test//EN") + blocks + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")

/** A calendar object with one VEVENT. */
fun eventText(uid: String, vararg lines: String): String = calendarText(vevent(uid, *lines))

/** Number of k >= 0 with start + 7k < endExclusive. */
fun weeklyCount(start: LocalDate, endExclusive: LocalDate): Long = (ChronoUnit.DAYS.between(start, endExclusive) + 6) / 7

/** The database, a store wired with the materializer as its write listener (as the final wiring does), the queries. */
class OccEnv(
    zone: ZoneId = ZoneOffset.UTC,
    largeObjectBytes: Int = LocalStore.LARGE_OBJECT_BYTES,
    expanderOf: ((TimeZoneResolver) -> RecurrenceExpander)? = null,
) : AutoCloseable {
    private lateinit var wired: OccurrenceMaterializer

    val env = TestEnv(largeObjectBytes = largeObjectBytes, listener = { id, ics -> wired.objectWritten(id, ics) })
    val db: NcDatabase get() = env.db
    val store: LocalStore get() = env.store
    val clock get() = env.clock
    val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
    val reader = if (expanderOf == null) EventReader(resolver) else EventReader(resolver, expanderOf(resolver))

    /** Makes the content source of the materializer fail (a broken file), for the tests of a failing extension. */
    @Volatile var failContent = false
    val materializer: OccurrenceMaterializer
    val queries: EventQueries
    val calendar: CalendarId

    private val counter = AtomicInteger()

    init {
        env.clock.setZone(zone)
        materializer = OccurrenceMaterializer(env.db, env.clock, reader, resolver) {
            if (failContent) error("content source failed")
            env.store.objectContent(it)
        }
        wired = materializer
        queries = EventQueries(env.store, materializer, reader, env.clock)
        calendar = CalendarId(env.db.addCalendar())
    }

    /** A downloaded object (state CLEAN) in [calendarId]. The derived columns passed here are deliberately empty: the materializer fills them. */
    fun server(ics: String, calendarId: CalendarId = calendar, component: ComponentType = ComponentType.VEVENT): ObjectId {
        val n = counter.incrementAndGet()
        return store.insertServerObject(calendarId, "/cal/obj-$n.ics", "uid-$n", component, "\"etag-$n\"", ics, ObjectDerived(), env.clock.now())
    }

    /** A locally created object (state PENDING). */
    fun local(ics: String, calendarId: CalendarId = calendar): ObjectId {
        val n = counter.incrementAndGet()
        return store.insertLocalObject(calendarId, "/cal/local-$n.ics", "uid-l$n", ics, ObjectDerived(), env.clock.now())
    }

    fun addCalendar(name: String, canModify: Boolean = true, canDelete: Boolean = true, canCreate: Boolean = true): CalendarId =
        CalendarId(env.db.addCalendar(href = "/cal/$name/", name = name, canModify = canModify, canDelete = canDelete, canCreate = canCreate))

    /** The account row with the given addresses (one per line, as discovery stores them). */
    fun account(vararg addresses: String) {
        env.db.addAccount()
        val account = env.db.accountQueries.selectAccount().executeAsOne()
        env.db.accountQueries.upsertAccount(
            serverUrl = account.server_url, loginName = account.login_name, userId = account.user_id, displayName = account.display_name,
            principalHref = account.principal_href, calendarHomeHref = account.calendar_home_href,
            userAddresses = addresses.joinToString("\n"), defaultCalendarHref = null, serverVersion = null, state = "ACTIVE", createdAt = 0,
        )
    }

    /** Rows of one object as (recurrence key, start). */
    fun rows(id: ObjectId) = db.occurrenceQueries.selectOccurrencesOfObject(id.value).executeAsList()

    fun rowCount(): Long = env.count("occurrence")

    /** The marker `occurrences_incomplete` of an object. */
    fun incomplete(id: ObjectId): Boolean = db.calendarObjectQueries.selectOccurrencesIncomplete(id.value).executeAsOne()

    override fun close() = env.close()
}

inline fun <T> withOcc(
    zone: ZoneId = ZoneOffset.UTC,
    largeObjectBytes: Int = LocalStore.LARGE_OBJECT_BYTES,
    noinline expanderOf: ((TimeZoneResolver) -> RecurrenceExpander)? = null,
    block: (OccEnv) -> T,
): T = OccEnv(zone, largeObjectBytes, expanderOf).use(block)
