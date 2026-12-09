package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.SeriesScope
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Parses a stored object and opens an edit on it; null if it cannot be read as an event. */
internal fun openEngine(
    resolver: TimeZoneResolver,
    reader: EventReader,
    newUid: () -> String,
    ics: String,
    deviceZone: ZoneId,
    now: Instant,
    nanoClock: () -> Long = System::nanoTime,
): EditEngine? {
    val document = try {
        IcsParser.parse(ics)
    } catch (_: IcsParseException) {
        return null
    }
    val parsed = reader.parse(document, deviceZone) ?: return null
    return EditEngine(resolver, reader, newUid, document, parsed, deviceZone, now, nanoClock)
}

/**
 * Changes a stored calendar object with the smallest intervention (TE-13, TE-12, WH-05, WH-06, GE-03, ER-01,
 * docs/architektur.md 6.3, 6.6, 6.7). Only the nodes of the edited fields are replaced, everything else is written
 * back with its original lines; a change with equal content gives [EditResult.Unchanged].
 *
 * What an edit does:
 * - `SUMMARY`, `LOCATION`, `DESCRIPTION`: the value is replaced, parameters stay; an empty value removes the property;
 *   a changed description removes `X-ALT-DESC` and `ALTREP`
 * - times: the time zone comes from the stored event, never from the form (TE-12): a zoned event stays in its zone
 *   (same TZID, VTIMEZONE untouched), floating stays floating, UTC stays UTC; an event with `DURATION` keeps `DURATION`;
 *   a zone that could not be resolved exactly, or a change from all-day, writes the changed times in the device zone with
 *   a generated VTIMEZONE (6.3). All-day to timed and back switches the form
 * - `DTSTAMP` and `LAST-MODIFIED` are set to now on every changed component, `SEQUENCE` plus one if time or
 *   recurrence changed (a missing one becomes 1)
 * - reminders: removed ones are deleted, new ones appended as DISPLAY alarms, all others untouched
 * - attendees (TN-01, only if [EventFields.attendees] is not null): removed lines are deleted, new ones appended, the others stay
 *   untouched ([AttendeeLines]); the first attendee brings the `ORGANIZER` of the user, the last one takes an own organizer with it; a change
 *   of a whole series goes to the overrides as a delta. `SEQUENCE` stays
 * - never touched: attendees and organizer otherwise, attachments, categories, X- properties, VTIMEZONE, unknown components
 * - [EventFields.calendarId] is not used (moving between calendars is a delete and a create of the caller)
 *
 * Scopes for a series (6.7): THIS creates an override (or changes the existing one), the recurrence of the form is
 * ignored; ALL changes the master (a moved start moves EXDATE, RDATE, the RECURRENCE-ID of overrides and their own
 * times with it; the weekdays, day of month and n-th weekday of a representable rule follow a day shift);
 * THIS_AND_FOLLOWING splits the series like the Nextcloud web calendar ([EditResult.Split]), or acts like ALL on the
 * first occurrence.
 *
 * Refusals are typed ([EditResult.Rejected]): an invitation (`READ_ONLY`), an unknown occurrence (`NOT_FOUND`), an end
 * before the start, or equal to it when the event had a length, or a recurrence end before the start
 * (`END_BEFORE_START`; a stored zero-length event may keep its length of zero), a day shift of a series whose rule the form
 * cannot show while the recurrence stays unchanged (WH-07: setting it anew is allowed), a weekly rule with an
 * interval above 1 whose weekdays would cross the week start, an n-th weekday that becomes the fifth, or a
 * recurrence that cannot be written (`SCOPE_NOT_ALLOWED`).
 *
 * `SEQUENCE` goes up when the time, the recurrence or the location changes.
 *
 * A split carries the exceptions from the chosen occurrence on into the new series (EXDATE, RDATE, overrides with
 * the new UID, all moved like the series) and prunes them from the old one. All form values are written onto the
 * new series, also those that equal the override the user saw, so an overridden occurrence keeps its content.
 *
 * @param newUid creates the UID of the new series of a split; tests pass a fixed one
 */
class EventEditor(
    private val resolver: TimeZoneResolver,
    expander: RecurrenceExpander = LibRecurExpander(resolver),
    private val newUid: () -> String = { UUID.randomUUID().toString() },
    private val nanoClock: () -> Long = System::nanoTime,
) {
    private val reader = EventReader(resolver, expander)

    /**
     * @param ics the stored text of the object
     * @param recurrenceKey the occurrence that is edited ("" for a single event)
     * @param fields the form values (the zone of a timed time is ignored: it comes from the stored event)
     * @param scope for a series; ignored for single events
     * @param userAddresses the addresses of the account: an invitation cannot be edited (14.1 Nr. 7); pass an empty list only if the account has none
     * @param organizer TN-01: the user as `ORGANIZER` (mail address and display name), written when the first attendee is added to an event
     *   without organizer; null writes none
     */
    fun apply(
        ics: String,
        recurrenceKey: String,
        fields: EventFields,
        scope: SeriesScope,
        now: Instant,
        deviceZone: ZoneId,
        userAddresses: Collection<String>,
        organizer: Attendee? = null,
    ): EditResult {
        val engine = openEngine(resolver, reader, newUid, ics, deviceZone, now, nanoClock) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        engine.organizer = organizer
        engine.userAddresses = userAddresses
        return try {
            run(engine, recurrenceKey, fields, scope, deviceZone, userAddresses)
        } catch (refused: EditEngine.Refused) {
            EditResult.Rejected(refused.reason)
        }
    }

    /** `Set` with the rule that is there already is no change. */
    private fun effective(choice: RecurrenceChoice, info: RecurrenceInfo): RecurrenceChoice =
        if (choice is RecurrenceChoice.Set && info is RecurrenceInfo.Representable && info.spec == choice.spec) RecurrenceChoice.Unchanged else choice

    private fun run(engine: EditEngine, key: String, fields: EventFields, scope: SeriesScope, deviceZone: ZoneId, userAddresses: Collection<String>): EditResult {
        val parsed = engine.parsed
        val original = engine.text()
        val spec = reader.occurrence(parsed, key, deviceZone) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        val old = reader.content(parsed, spec.source, spec.time, deviceZone, userAddresses)
        if (old.isInvitation) return EditResult.Rejected(ChangeRejection.READ_ONLY)
        val timeChanged = !EditEngine.sameTime(old.time, fields.time)
        if (timeChanged && EditEngine.invalidEnd(fields.time, old.time)) return EditResult.Rejected(ChangeRejection.END_BEFORE_START)
        val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride

        val result = when {
            !recurring -> editInPlace(engine, spec, spec.source, old, fields, timeChanged, series = false, recurrenceApplies = true)
            scope == SeriesScope.THIS ->
                if (spec.isOverride) editInPlace(engine, spec, spec.source, old, fields, timeChanged, series = false, recurrenceApplies = false)
                else createOverride(engine, spec, old, fields, timeChanged)
            scope == SeriesScope.THIS_AND_FOLLOWING ->
                if (engine.isFirstOccurrence(spec)) editInPlace(engine, spec, parsed.master, old, fields, timeChanged, series = true, recurrenceApplies = true)
                else split(engine, spec, old, fields, deviceZone)
            else -> editInPlace(engine, spec, parsed.master, old, fields, timeChanged, series = true, recurrenceApplies = true)
        }
        return when (result) {
            is EditResult.Changed -> if (result.text == original) EditResult.Unchanged else result
            else -> result
        }
    }

    // ---- one component: a single event, the master (ALL) or an existing override ----

    private fun editInPlace(
        engine: EditEngine,
        spec: OccurrenceSpec,
        target: IcsComponent,
        old: EventContent,
        fields: EventFields,
        timeChanged: Boolean,
        series: Boolean,
        recurrenceApplies: Boolean,
    ): EditResult {
        val ownStart = target.property("DTSTART")?.let { startOf(it) }
        val frame = if (target === engine.parsed.master) engine.masterFrame else TimeFrame.of(ownStart, engine.document, resolver, engine.zone)
        val choice = effective(fields.recurrence, old.recurrence)
        var changed = engine.applyFieldsAndAlarms(target, old, fields)
        val locationChanged = engine.locationChanged
        var recurrenceChanged = false
        if (timeChanged) {
            val plan = engine.plan(frame, ownStart, old.time, fields.time, EditEngine.Mode.SHIFT, true)
            if (series) engine.requireDayShiftAllowed(plan, old.recurrence, choice)
            engine.writeTimes(target, plan)
            if (series) {
                engine.shiftSeries(target, plan, shiftUntilToo = choice == RecurrenceChoice.Unchanged)
                val newStart = target.property("DTSTART")?.let { startOf(it) }
                if (newStart != null && choice == RecurrenceChoice.Unchanged) {
                    val occurrenceDate = engine.keyLocal(spec.recurrenceKey).toLocalDate().plusDays(plan.ruleDayShift)
                    engine.followDayShift(target, old.recurrence, plan, newStart, occurrenceDate)
                }
            }
            changed = true
        }
        if (recurrenceApplies) {
            val newStart = target.property("DTSTART")?.let { startOf(it) }
            recurrenceChanged = engine.applyRecurrence(target, choice, old.recurrence, newStart)
        }
        if (series && target === engine.parsed.master && engine.applyAttendeesToOverrides(old.attendees, fields.attendees)) changed = true
        if (!changed && !recurrenceChanged) return EditResult.Unchanged
        engine.touch(target, bumpSequence = timeChanged || recurrenceChanged || locationChanged)
        return EditResult.Changed(engine.text())
    }

    // ---- THIS on a regular instance: a new override (6.7) ----

    private fun createOverride(engine: EditEngine, spec: OccurrenceSpec, old: EventContent, fields: EventFields, timeChanged: Boolean): EditResult {
        val parsed = engine.parsed
        val base = spec.source.deepCopy()
        for (name in listOf("RRULE", "RDATE", "EXDATE", "RECURRENCE-ID")) base.removeProperties(name)
        val absolute = engine.absoluteAlarms(base)
        base.addProperty(engine.masterFrame.valueOf(engine.keyLocal(spec.recurrenceKey)).toProperty("RECURRENCE-ID"))
        val changed = engine.applyFieldsAndAlarms(base, old, fields)
        val locationChanged = engine.locationChanged
        if (!changed && !timeChanged) return EditResult.Unchanged
        // An absolute alarm belongs to one instant: it is not copied to another occurrence.
        base.children.removeAll { child -> absolute.any { it === child } }
        val plan = engine.plan(engine.masterFrame, null, old.time, fields.time, EditEngine.Mode.DIRECT, timeChanged)
        engine.writeTimes(base, plan)
        engine.touch(base, bumpSequence = timeChanged || locationChanged)
        val root = parsed.document.root
        val index = root.children.indexOfLast { it is IcsComponent && it.name == "VEVENT" } + 1
        root.children.add(index, base)
        return EditResult.Changed(engine.text())
    }

    // ---- THIS_AND_FOLLOWING: split the series (6.7) ----

    private fun split(engine: EditEngine, spec: OccurrenceSpec, old: EventContent, fields: EventFields, deviceZone: ZoneId): EditResult {
        val parsed = engine.parsed
        val master = parsed.master
        val masterStart = parsed.masterStart ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        val frame = engine.masterFrame
        val choice = effective(fields.recurrence, old.recurrence)
        if (!EditEngine.fieldsDiffer(old, fields) && choice == RecurrenceChoice.Unchanged) return EditResult.Unchanged

        val chosen = engine.keyLocal(spec.recurrenceKey)
        val masterLocal = frame.localOf(masterStart)
        // The regular slot of the chosen occurrence (the master's start and length), not what an override of it shows:
        // the form time is compared with the slot, and the form values are written unconditionally (M2).
        val masterTime = reader.ownTime(parsed, master, deviceZone) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        val slot = slotAt(frame, masterTime, masterLocal, chosen)
        val masterContent = reader.content(parsed, master, slot, deviceZone, emptyList())
        val timeChanged = !EditEngine.sameTime(slot, fields.time)

        val fresh = master.deepCopy()
        fresh.removeProperties("RECURRENCE-ID")
        val absolute = engine.absoluteAlarms(fresh)
        engine.applyFieldsAndAlarms(fresh, masterContent, fields)
        fresh.children.removeAll { child -> absolute.any { it === child } }
        val plan = engine.plan(frame, frame.valueOf(chosen), slot, fields.time, EditEngine.Mode.SHIFT, timeChanged)
        engine.requireDayShiftAllowed(plan, old.recurrence, choice)
        engine.writeTimes(fresh, plan, addVTimezone = false)
        val newStartValue = fresh.property("DTSTART")?.let { startOf(it) }

        val uid = engine.newUid()
        val carried = if (choice == RecurrenceChoice.None) {
            for (name in listOf("EXDATE", "RDATE")) fresh.removeProperties(name)
            emptyList()
        } else {
            engine.carryExceptions(master, fresh, chosen, plan, uid)
        }
        when (choice) {
            RecurrenceChoice.Unchanged -> {
                for (rule in fresh.properties("RRULE")) {
                    val text = engine.rebasedRule(rule.value, chosen, masterLocal)
                    if (text != rule.value) engine.replaceNode(fresh, rule, rule.replaced(rule.params, text))
                }
                engine.shiftUntil(fresh, plan)
                if (newStartValue != null) engine.followDayShift(fresh, old.recurrence, plan, newStartValue, chosen.toLocalDate().plusDays(plan.ruleDayShift))
            }
            // None removes the rule, Set writes a new one, for the new series only.
            else -> engine.applyRecurrence(fresh, choice, old.recurrence, newStartValue, dropOverrides = false)
        }

        fresh.setProperty(IcsProperty("UID", value = uid))
        for (name in listOf("CREATED", "DTSTAMP", "LAST-MODIFIED")) fresh.setProperty(IcsProperty(name, value = engine.stampText()))
        fresh.setProperty(IcsProperty("SEQUENCE", value = "0"))
        engine.addSibling(fresh, parsed.uid)
        engine.requestReplies(fresh)
        carried.forEach { engine.requestReplies(it) }

        // The old series ends before the chosen occurrence (UNTIL by the table of 6.7, COUNT removed).
        for (rule in master.properties("RRULE")) engine.replaceNode(master, rule, rule.replaced(rule.params, engine.truncatedRule(rule.value, chosen)))
        engine.pruneFrom(master, chosen)
        engine.addSibling(master, uid)
        engine.touch(master, bumpSequence = true)

        val newDocument = engine.newObjectDocument(listOf(fresh) + carried)
        return EditResult.Split(engine.text(), NewEvent(uid, newDocument, IcsWriter.write(newDocument)))
    }

    /** The time of the regular instance at [chosen]: the master's length from the start of that instance. */
    private fun slotAt(frame: TimeFrame, masterTime: EventTime, masterLocal: java.time.LocalDateTime, chosen: java.time.LocalDateTime): EventTime =
        when (masterTime) {
            is EventTime.Timed -> {
                val start = frame.instantOfLocal(chosen)
                EventTime.Timed(start, start.plus(java.time.Duration.between(masterTime.start, masterTime.end)), masterTime.zoneId)
            }
            is EventTime.AllDay -> {
                val start = chosen.toLocalDate()
                EventTime.AllDay(start, start.plusDays(java.time.temporal.ChronoUnit.DAYS.between(masterTime.start, masterTime.endInclusive)))
            }
        }

    private fun startOf(property: IcsProperty): IcsDateTime? =
        IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true))
}
