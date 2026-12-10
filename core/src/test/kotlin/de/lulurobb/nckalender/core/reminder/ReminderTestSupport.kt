package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.store.db.NcDatabase
import de.lulurobb.nckalender.store.db.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** Records the one alarm of the system; the last call is the alarm that is set now. */
class FakeAlarmScheduler : AlarmScheduler {
    val calls = mutableListOf<Instant?>()
    var failing = false

    /** The alarm that is set now, null if it was cancelled or never set. */
    val current: Instant? get() = calls.lastOrNull()

    override fun scheduleNext(at: Instant?) {
        if (failing) throw IllegalStateException("alarm manager failed")
        calls += at
    }

    override fun exactAllowed(): Boolean = true
}

/** Records the reminders it was asked to show. [failWhen] makes single reminders fail. */
class FakeReminderNotifier : ReminderNotifier {
    val shown = mutableListOf<DueReminder>()
    var cancelAllCalls = 0
    val summaries = mutableListOf<Int>()
    var failWhen: (DueReminder) -> Boolean = { false }

    /** Runs before a reminder is shown, e.g. to block a thread inside the notifier. */
    var beforeShow: (DueReminder) -> Unit = {}

    override fun show(reminder: DueReminder) {
        beforeShow(reminder)
        if (failWhen(reminder)) throw IllegalStateException("notification failed")
        shown += reminder
    }

    override fun showSummary(count: Int) {
        summaries += count
    }

    override fun cancelAll() {
        cancelAllCalls++
    }
}

class FakePermissionReader(var notificationsAllowed: Boolean = true) : PermissionReader {
    override fun read(): PermissionState = PermissionState(notificationsAllowed = notificationsAllowed, exactAlarmsAllowed = true)
}

/** A VALARM (ACTION:DISPLAY unless [lines] bring their own ACTION) as one text block for the helpers `vevent` and `eventText`. */
fun alarm(vararg lines: String): String =
    (listOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:Reminder") + lines + "END:VALARM").joinToString("\r\n")

/** A VALARM without any default property. */
fun rawAlarm(vararg lines: String): String = (listOf("BEGIN:VALARM") + lines + "END:VALARM").joinToString("\r\n")

/** Epoch milliseconds of a UTC text. */
fun ms(text: String): Long = Instant.parse(text).toEpochMilli()

/** A timed UTC event on one day with alarms; [alarms] are texts from [alarm]. */
fun timed(uid: String, start: String, end: String, vararg alarms: String, summary: String = "Meeting"): String =
    eventText(uid, "DTSTART:$start", "DTEND:$end", "SUMMARY:$summary", *alarms)

/**
 * What `OccEnv` is for the occurrence tests, but with the wiring the reminder planning requires: the store's write listener is
 * the materializer followed by the planner (`chainListeners`). Same members as `OccEnv` where the reminder tests use them.
 */
class ChainedOcc(zone: ZoneId = ZoneOffset.UTC) : AutoCloseable {
    val env = TestEnv(
        listener = chainListeners({ id, ics -> materializer.objectWritten(id, ics) }, { id, ics -> planner.objectWritten(id, ics) }),
    )
    val db: NcDatabase get() = env.db
    val store: LocalStore get() = env.store
    val clock get() = env.clock
    val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
    val reader = EventReader(resolver)
    val materializer: OccurrenceMaterializer
    val planner: ReminderPlanner
    val calendar: CalendarId
    private val counter = AtomicInteger()

    init {
        env.clock.setZone(zone)
        materializer = OccurrenceMaterializer(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
        planner = ReminderPlanner(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
        calendar = CalendarId(env.db.addCalendar())
    }

    /** A downloaded object (state CLEAN) in [calendarId]. */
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

    /** Rows of one object of the table `occurrence`. */
    fun rows(id: ObjectId) = db.occurrenceQueries.selectOccurrencesOfObject(id.value).executeAsList()

    override fun close() = env.close()
}

/**
 * The database, the clock, the materializer and the reminder parts around one [ChainedOcc] with fake ports. [sync] and [edit]
 * stand for what a sync run and the event service do: write the object and tell the refresher after the commit.
 */
class RemEnv(zone: ZoneId = ZoneOffset.UTC) : AutoCloseable {
    val occ = ChainedOcc(zone)
    val clock get() = occ.clock
    val scheduler = FakeAlarmScheduler()
    val notifier = FakeReminderNotifier()
    val permissions = FakePermissionReader()
    val planner get() = occ.planner
    val service = newService()

    /** A new service on the same database, as after an app restart. */
    fun newService(): ReminderService =
        ReminderService(occ.db, occ.clock, occ.planner, occ.materializer, notifier, scheduler, permissions)

    /** Sets the clock to [text] (UTC). */
    fun at(text: String) = occ.clock.set(Instant.parse(text))

    /** An object from the server, then the refresher call of the sync engine. */
    fun sync(ics: String, calendar: CalendarId = occ.calendar): ObjectId {
        val id = occ.server(ics, calendar)
        service.objectsChanged(listOf(id))
        return id
    }

    /** An event created here (state PENDING), then the refresher call of the event service. */
    fun create(ics: String, calendar: CalendarId = occ.calendar): ObjectId {
        val id = occ.local(ics, calendar)
        service.objectsChanged(listOf(id))
        return id
    }

    /** A local edit, then the refresher call of the event service. */
    fun edit(id: ObjectId, ics: String) {
        occ.store.applyLocalEdit(id, ics, ObjectDerived(), occ.clock.now())
        service.objectsChanged(listOf(id))
    }

    /** Moves the clock to [text] and runs the one function every trigger calls. */
    fun tick(text: String): DeliveryReport {
        at(text)
        return service.deliverDueAndSchedule()
    }

    fun rows(id: ObjectId): List<Reminder> =
        occ.db.reminderQueries.selectRemindersOfObject(id.value).executeAsList()
            .sortedWith(compareBy({ it.trigger_utc }, { it.recurrence_key }, { it.alarm_key }))

    /** The trigger times of the rows of [id], sorted, as UTC texts. */
    fun triggers(id: ObjectId): List<String> = rows(id).map { Instant.ofEpochMilli(it.trigger_utc).toString() }

    fun firedCount(): Long = occ.env.count("fired_reminder")

    override fun close() = occ.close()
}

inline fun <T> withRem(zone: ZoneId = ZoneOffset.UTC, block: (RemEnv) -> T): T = RemEnv(zone).use(block)
