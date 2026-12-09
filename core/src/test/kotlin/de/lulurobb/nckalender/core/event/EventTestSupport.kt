package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.RecordingReminderRefresher
import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addAccount
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.importing.ImportService
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.core.store.ReplaceGuard
import de.lulurobb.nckalender.core.store.StoredObject
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.ical.event.EventEditor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.NewEventBuilder
import de.lulurobb.nckalender.ical.event.SeriesEditor
import de.lulurobb.nckalender.ical.importing.IcsImportSplitter
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.store.db.NcDatabase
import java.time.Instant
import java.time.ZoneId

val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")

/** The address of the test user (account.user_addresses). */
const val ME = "mailto:me@example.org"

/** A VCALENDAR with one VEVENT; UID and DTSTAMP are added, [lines] are the other properties. */
fun eventIcs(uid: String, vararg lines: String): String =
    (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//Test//EN", "BEGIN:VEVENT", "UID:$uid", "DTSTAMP:20260101T000000Z") + lines + listOf("END:VEVENT", "END:VCALENDAR"))
        .joinToString("\r\n", postfix = "\r\n")

/** A single event in Berlin on 2026-02-10, 10:00 to 11:00. */
fun singleIcs(uid: String = "single-1", vararg extra: String): String =
    eventIcs(uid, "SUMMARY:Planning", "DTSTART;TZID=Europe/Berlin:20260210T100000", "DTEND;TZID=Europe/Berlin:20260210T110000", *extra)

/** A weekly series in Berlin from 2026-01-05 (Monday) 10:00 to 11:00, six occurrences (5, 12, 19, 26 Jan, 2 and 9 Feb). */
fun seriesIcs(uid: String = "series-1", rule: String = "FREQ=WEEKLY;COUNT=6", vararg extra: String): String =
    eventIcs(uid, "SUMMARY:Weekly", "DTSTART;TZID=Europe/Berlin:20260105T100000", "DTEND;TZID=Europe/Berlin:20260105T110000", "RRULE:$rule", *extra)

/** The recurrence key of the second occurrence of [seriesIcs] (12 Jan). */
const val SECOND = "20260112T100000"

/** The recurrence key of the first occurrence of [seriesIcs]. */
const val FIRST = "20260105T100000"

/** A 15 minutes before alarm as the app writes it. */
const val ALARM_15 = "BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:Reminder\r\nTRIGGER:-PT15M\r\nEND:VALARM"

/**
 * The event service and the import service over a real database in memory, wired like the final wiring: the occurrence
 * materializer is the store's write listener, so rows follow every write. Calendars are added by [calendar].
 */
class EventEnv(zone: ZoneId = BERLIN) : AutoCloseable {
    private var wired: OccurrenceMaterializer? = null

    /** While true, every write of an object text fails inside the transaction (a failing commit). */
    var failWrites = false

    /** While true, the reminder hook and the sync request throw (they run after the commit). */
    var failHooks = false

    val env = TestEnv(
        listener = { id, ics ->
            check(!failWrites) { "write failed" }
            wired?.objectWritten(id, ics)
        },
    )
    val db: NcDatabase get() = env.db
    val store: LocalStore get() = env.store
    val clock get() = env.clock
    val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
    val reader = EventReader(resolver)
    val reminders = RecordingReminderRefresher()
    val syncRequests = mutableListOf<SyncTrigger>()
    private val hook = object : ReminderRefresher {
        override fun objectsChanged(ids: Collection<ObjectId>) {
            check(!failHooks) { "hook failed" }
            reminders.objectsChanged(ids)
        }

        override fun allChanged() = reminders.allChanged()
    }
    private val sync: (SyncTrigger) -> Unit = {
        check(!failHooks) { "sync failed" }
        syncRequests += it
    }
    val settingsStore = InMemorySettingsStore()
    val settings = SettingsService(settingsStore, NoOpSyncScheduler)
    val chooser = DefaultCalendarChooser(env.store)

    private var uidCounter = 0
    private var fileCounter = 0
    private var objectCounter = 0

    val service: EventService
    val importer: ImportService
    val work: CalendarId

    init {
        env.clock.setZone(zone)
        wired = OccurrenceMaterializer(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
        service = EventService(
            store = env.store,
            reader = reader,
            editor = EventEditor(resolver, newUid = { "split-uid-${++uidCounter}" }),
            seriesEditor = SeriesEditor(resolver),
            builder = NewEventBuilder(newUid = { "new-uid-${++uidCounter}" }),
            chooser = chooser,
            settings = settings,
            reminders = hook,
            requestSync = sync,
            time = env.clock,
            newFileName = { "moved-${++fileCounter}.ics" },
        )
        importer = ImportService(
            store = env.store,
            splitter = IcsImportSplitter(resolver, newUid = { "import-uid-${++uidCounter}" }),
            chooser = chooser,
            reminders = hook,
            requestSync = sync,
            time = env.clock,
            newFileName = { "imported-${++fileCounter}.ics" },
        )
        env.db.addAccount()
        account(ME)
        work = calendar("work", sortOrder = 0)
    }

    /** The account row with the given addresses (one per line, as discovery stores them). */
    fun account(vararg addresses: String) {
        val account = env.db.accountQueries.selectAccount().executeAsOne()
        env.db.accountQueries.upsertAccount(
            serverUrl = account.server_url, loginName = account.login_name, userId = account.user_id, displayName = account.display_name,
            principalHref = account.principal_href, calendarHomeHref = account.calendar_home_href,
            userAddresses = addresses.joinToString("\n"), defaultCalendarHref = null, serverVersion = null, state = "ACTIVE", createdAt = 0,
        )
    }

    fun calendar(
        name: String,
        sortOrder: Long = 1,
        canCreate: Boolean = true,
        canModify: Boolean = true,
        canDelete: Boolean = true,
        kind: String = "OWN",
        components: String = "VEVENT",
    ): CalendarId =
        CalendarId(
            env.db.addCalendar(
                href = "/cal/$name/", name = name, sortOrder = sortOrder, canCreate = canCreate, canModify = canModify, canDelete = canDelete,
                kind = kind, components = components,
            ),
        )

    fun readOnlyCalendar(name: String, sortOrder: Long = 1): CalendarId =
        calendar(name, sortOrder, canCreate = false, canModify = false, canDelete = false, kind = "SHARED")

    /** An object as the server delivered it: state CLEAN with an ETag. */
    fun server(ics: String, calendarId: CalendarId = work): ObjectId {
        val n = ++objectCounter
        val uid = Regex("UID:(.*)").find(ics)!!.groupValues[1].trim()
        return store.insertServerObject(calendarId, "/cal/server-$n.ics", uid, ComponentType.VEVENT, "\"etag-$n\"", ics, ObjectDerived(), clock.now())
    }

    /** An object created on the device and not sent yet. */
    fun local(ics: String, calendarId: CalendarId = work): ObjectId {
        val n = ++objectCounter
        val uid = Regex("UID:(.*)").find(ics)!!.groupValues[1].trim()
        return store.insertLocalObject(calendarId, "/cal/local-$n.ics", uid, ics, ObjectDerived(), clock.now())
    }

    /** What the sync does after a successful PUT of the object. */
    fun uploaded(id: ObjectId) {
        val snapshot = store.objectSnapshot(id)!!
        store.confirmUpload(id, snapshot.localVersion, "\"uploaded-${snapshot.localVersion}\"")
    }

    /** What the sync does after a successful DELETE of a tombstone. */
    fun deleteConfirmed(id: ObjectId) {
        val obj = store.storedObject(id)!!
        check(obj.deleted) { "not a tombstone" }
        store.confirmDelete(id, obj.localVersion)
    }

    fun text(id: ObjectId): String = store.objectContent(id)!!

    fun obj(id: ObjectId): StoredObject? = store.storedObject(id)

    fun ref(id: ObjectId, key: String = ""): OccurrenceRef = OccurrenceRef(id, key)

    /** The ids of all objects, oldest first (tombstones included). */
    fun allObjects(): List<ObjectId> =
        env.db.calendarObjectQueries.selectEventObjectRefs().executeAsList().map { ObjectId(it.id) }.sortedBy { it.value }

    /** The waiting operations in upload order. */
    fun queue(): List<Pair<ObjectId, QueueOp>> =
        env.db.pendingOpQueries.nextOps().executeAsList().map { ObjectId(it.object_id) to QueueOp.valueOf(it.op) }

    /** The recurrence keys of the occurrences of [id] that the views show (a tombstone shows none). */
    fun visibleKeys(id: ObjectId): List<String> =
        store.occurrences(Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2100-01-01T00:00:00Z")).filter { it.ref.objectId == id }.map { it.ref.recurrenceKey }

    /** The fields the form shows for a timed event on [day] (a date text like 2026-03-10) from [from] to [to] hours in the device zone. */
    fun fields(
        title: String = "New",
        calendarId: CalendarId = work,
        time: EventTime = berlin("2026-03-10T09:00", "2026-03-10T10:00"),
        reminders: List<de.lulurobb.nckalender.model.event.ReminderSpec> = emptyList(),
        recurrence: RecurrenceChoice = RecurrenceChoice.None,
        description: String? = null,
        location: String? = null,
    ): EventFields = EventFields(title, time, calendarId, description, location, reminders, recurrence)

    /** A timed [EventTime] for local Berlin times such as `2026-03-10T09:00`. */
    fun berlin(start: String, end: String, zone: ZoneId = BERLIN): EventTime.Timed =
        EventTime.Timed(
            java.time.LocalDateTime.parse(start).atZone(BERLIN).toInstant(),
            java.time.LocalDateTime.parse(end).atZone(BERLIN).toInstant(),
            zone.id,
        )

    /** Puts a PENDING object into CONFLICT as an upload that met a changed server version does. */
    fun makeConflict(id: ObjectId) {
        check(store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, text(id), "\"server\"", clock.now())) { "not a pending object" }
    }

    /** What a sync does when the rights of a calendar change. */
    fun setRights(calendar: CalendarId, canCreate: Boolean, canModify: Boolean, canDelete: Boolean) {
        db.calendarQueries.updateCalendarRights(canCreate, canModify, canDelete, calendar.value)
    }

    fun hide(calendar: CalendarId) {
        db.calendarQueries.updateCalendarHidden(true, calendar.value)
    }

    /** What a download does to an object that is in sync: the server text replaces the local one. */
    fun downloaded(id: ObjectId, text: String) {
        val obj = store.storedObject(id)!!
        val etag = "\"server-" + clock.now().toEpochMilli() + "\""
        check(store.replaceFromServer(id, obj.uid, ComponentType.VEVENT, etag, text, ObjectDerived(), clock.now(), ReplaceGuard.CleanOnly)) { "not clean" }
    }

    override fun close() = env.close()
}

inline fun <T> withEvents(zone: ZoneId = BERLIN, block: (EventEnv) -> T): T = EventEnv(zone).use(block)

/** The token of a saved result; fails the test if the result has none. */
fun ChangeResult.token(): UndoToken = ((this as ChangeResult.Saved).undo) ?: error("no undo token in $this")

fun ChangeResult.isSavedWithoutToken(): Boolean = this is ChangeResult.Saved && undo == null

/** The instant of a Berlin local time. */
fun berlinInstant(local: String): Instant = java.time.LocalDateTime.parse(local).atZone(BERLIN).toInstant()
