package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.VTimeZoneBuilder
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.ReminderSpec
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

/** A new calendar object: the tree, the text that is stored and uploaded, and the UID that names it (`<uid>.ics`). */
class NewEvent(val uid: String, val document: IcsDocument, val text: String) {
    /** The name of the resource in the calendar collection (6.10: `<calendar href><UID>.ics`). */
    val fileName: String get() = "$uid.ics"
}

/**
 * Builds the iCalendar text of a new event (TE-01, TE-02, TE-03, TE-07, WH-01 to WH-04, ER-01, ER-10, TE-12,
 * docs/architektur.md 6.10).
 *
 * Timed events are written in the device zone with `TZID` and a VTIMEZONE (written before the VEVENT) from
 * `VTimeZoneBuilder`; all-day events as `VALUE=DATE` without VTIMEZONE (the end is exclusive). Only a device zone
 * with the offset zero and a UTC name (`UTC`, `GMT`, `Etc/UTC`, ...) or a bare [ZoneOffset] is written as UTC time
 * with `Z`, without VTIMEZONE; every other zone, fixed ones such as `Etc/GMT-5` included, gets its name as TZID and a
 * VTIMEZONE (STANDARD only if it has no DST). A bare offset text is never written as TZID.
 * A recurrence is written with the weekdays shifted into the rule's frame if that has another date for the start
 * than the device zone (UTC start near midnight); an n-th weekday cannot be written then ([check]).
 * For a zone with irregular rules the VTIMEZONE holds the transitions of the year of the start only (6.3), which is
 * right for a single event; later occurrences of a recurring event may then be off by the irregular change.
 * Reminders are always `ACTION:DISPLAY` (ER-10) and must fit the kind of the event: `BeforeStart` for timed events,
 * `AllDayAt` for all-day events (absolute ones fit both); [check] reports a mismatch.
 *
 * @param appVersion the app version for the PRODID (`-//NC Kalender//NC Kalender <version>//DE`)
 * @param newUid creates the UID of an event; the default is a random UUID. Tests pass a fixed one.
 *
 * No state besides the two parameters; safe to share between threads.
 */
class NewEventBuilder(
    private val appVersion: String = DEFAULT_APP_VERSION,
    private val newUid: () -> String = { UUID.randomUUID().toString() },
) {

    /** Why a form cannot be written as a new event; [check] reports it, [build] throws for it. */
    enum class Problem { END_BEFORE_START, REMINDER_DOES_NOT_FIT_EVENT, RECURRENCE_NOT_WRITABLE }

    /** The reason [build] would refuse [fields], or null if they can be written. */
    fun check(fields: EventFields, deviceZone: ZoneId): Problem? {
        when (val time = fields.time) {
            is EventTime.AllDay -> if (time.endInclusive.isBefore(time.start)) return Problem.END_BEFORE_START
            is EventTime.Timed -> if (time.end.isBefore(time.start)) return Problem.END_BEFORE_START
        }
        val allDay = fields.time is EventTime.AllDay
        for (reminder in fields.reminders) {
            if (reminder is ReminderSpec.BeforeStart && allDay) return Problem.REMINDER_DOES_NOT_FIT_EVENT
            if (reminder is ReminderSpec.AllDayAt && !allDay) return Problem.REMINDER_DOES_NOT_FIT_EVENT
        }
        val choice = fields.recurrence
        if (choice is RecurrenceChoice.Set) {
            val times = timeProperties(fields.time, deviceZone)
            if (RecurrenceCodec.write(choice.spec, times.seriesStart) is RecurrenceCodec.WriteResult.Refused) return Problem.RECURRENCE_NOT_WRITABLE
        }
        return null
    }

    /**
     * @param fields the form values; [EventFields.calendarId] and the zone of a timed [EventFields.time] are not
     * used (new events get the device zone, 6.3)
     * @param now creation time: DTSTAMP, CREATED and LAST-MODIFIED (UTC, whole seconds)
     * @param deviceZone the zone the event is written in
     * @throws IllegalArgumentException if [check] finds a problem
     */
    fun build(fields: EventFields, now: Instant, deviceZone: ZoneId): NewEvent {
        check(fields, deviceZone)?.let { throw IllegalArgumentException("Cannot write the event: $it") }
        val uid = newUid()
        val stamp = IcsDateTime.Utc(now.truncatedTo(ChronoUnit.SECONDS)).format()

        val event = IcsComponent("VEVENT")
        event.addProperty(IcsProperty("UID", value = uid))
        event.addProperty(IcsProperty("DTSTAMP", value = stamp))
        event.addProperty(IcsProperty("CREATED", value = stamp))
        event.addProperty(IcsProperty("LAST-MODIFIED", value = stamp))
        event.addProperty(IcsProperty("SEQUENCE", value = "0"))
        if (fields.title.isNotBlank()) event.setText("SUMMARY", fields.title)

        val times = timeProperties(fields.time, deviceZone)
        times.properties.forEach { event.addProperty(it) }
        fields.location?.takeIf { it.isNotEmpty() }?.let { event.setText("LOCATION", it) }
        fields.description?.takeIf { it.isNotEmpty() }?.let { event.setText("DESCRIPTION", it) }
        fields.color?.trim()?.takeIf { it.isNotEmpty() }?.let { event.addProperty(IcsProperty("COLOR", value = it)) }
        if (fields.visibility != EventVisibility.PUBLIC) event.addProperty(IcsProperty("CLASS", value = fields.visibility.icsValue))
        val choice = fields.recurrence
        if (choice is RecurrenceChoice.Set) {
            event.addProperty(IcsProperty("RRULE", value = RecurrenceCodec.format(choice.spec, times.seriesStart)))
        }
        for (reminder in fields.reminders) AlarmCodec.build(reminder)?.let { event.children.add(it) }

        val calendar = IcsComponent("VCALENDAR")
        calendar.addProperty(IcsProperty("VERSION", value = "2.0"))
        calendar.addProperty(IcsProperty("PRODID", value = prodId()))
        calendar.addProperty(IcsProperty("CALSCALE", value = "GREGORIAN"))
        times.zone?.let { calendar.children.add(VTimeZoneBuilder.build(it, times.referenceYear)) }
        calendar.children.add(event)

        val document = IcsDocument(calendar)
        return NewEvent(uid, document, IcsWriter.write(document))
    }

    /** The PRODID line value of new objects. */
    fun prodId(): String = "-//NC Kalender//NC Kalender $appVersion//DE"

    private class Times(val properties: List<IcsProperty>, val seriesStart: SeriesStart, val zone: ZoneId?, val referenceYear: Int)

    private fun timeProperties(time: EventTime, deviceZone: ZoneId): Times =
        when (time) {
            is EventTime.AllDay -> {
                require(!time.endInclusive.isBefore(time.start)) { "End is before start" }
                val start = IcsDateTime.Date(time.start)
                Times(
                    listOf(start.toProperty("DTSTART"), IcsDateTime.Date(time.endInclusive.plusDays(1)).toProperty("DTEND")),
                    SeriesStart.of(start, null, deviceZone),
                    null,
                    time.start.year,
                )
            }
            is EventTime.Timed -> {
                require(!time.end.isBefore(time.start)) { "End is before start" }
                if (isUtcLike(deviceZone)) {
                    val start = IcsDateTime.Utc(time.start.truncatedTo(ChronoUnit.SECONDS))
                    val end = IcsDateTime.Utc(time.end.truncatedTo(ChronoUnit.SECONDS))
                    Times(
                        listOf(start.toProperty("DTSTART"), end.toProperty("DTEND")),
                        SeriesStart.of(start, null, deviceZone),
                        null,
                        0,
                    )
                } else {
                    val startLocal = time.start.atZone(deviceZone).toLocalDateTime().truncatedTo(ChronoUnit.SECONDS)
                    val endLocal = time.end.atZone(deviceZone).toLocalDateTime().truncatedTo(ChronoUnit.SECONDS)
                    val start = IcsDateTime.Zoned(startLocal, deviceZone.id)
                    Times(
                        listOf(start.toProperty("DTSTART"), IcsDateTime.Zoned(endLocal, deviceZone.id).toProperty("DTEND")),
                        SeriesStart.of(start, deviceZone, deviceZone),
                        deviceZone,
                        startLocal.year,
                    )
                }
            }
        }

    private fun isUtcLike(zone: ZoneId): Boolean = TimeFrame.isUtcLike(zone)

    companion object {
        /** The version in the PRODID until the app passes its own. */
        const val DEFAULT_APP_VERSION = "0.1.0"
    }
}
