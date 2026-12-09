package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.occurrence.OccEnv
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.store.db.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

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
    var failWhen: (DueReminder) -> Boolean = { false }

    override fun show(reminder: DueReminder) {
        if (failWhen(reminder)) throw IllegalStateException("notification failed")
        shown += reminder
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
 * The database, the clock, the materializer and the reminder parts around one [OccEnv] with fake ports. [sync] and [edit]
 * stand for what a sync run and the event service do: write the object and tell the refresher.
 */
class RemEnv(zone: ZoneId = ZoneOffset.UTC) : AutoCloseable {
    val occ = OccEnv(zone)
    val clock get() = occ.clock
    val scheduler = FakeAlarmScheduler()
    val notifier = FakeReminderNotifier()
    val permissions = FakePermissionReader()
    val planner = ReminderPlanner(occ.db, occ.clock, occ.reader, occ.resolver) { occ.store.objectContent(it) }
    val service = newService()

    /** A new service on the same database, as after an app restart. */
    fun newService(): ReminderService =
        ReminderService(occ.db, occ.clock, planner, occ.materializer, notifier, scheduler, permissions)

    /** Sets the clock to [text] (UTC). */
    fun at(text: String) = occ.clock.set(Instant.parse(text))

    /** An object from the server, then the refresher call of the sync engine. */
    fun sync(ics: String, calendar: CalendarId = occ.calendar): ObjectId {
        val id = occ.server(ics, calendar)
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
