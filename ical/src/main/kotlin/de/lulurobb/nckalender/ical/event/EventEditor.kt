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
): EditEngine? {
    val document = try {
        IcsParser.parse(ics)
    } catch (_: IcsParseException) {
        return null
    }
    val parsed = reader.parse(document, deviceZone) ?: return null
    return EditEngine(resolver, reader, newUid, document, parsed, deviceZone, now)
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
 * - never touched: attendees, organizer, attachments, class, colour, categories, X- properties, VTIMEZONE, unknown components
 * - [EventFields.calendarId] is not used (moving between calendars is a delete and a create of the caller)
 *
 * Scopes for a series (6.7): THIS creates an override (or changes the existing one), the recurrence of the form is
 * ignored; ALL changes the master (a moved start moves EXDATE, RDATE, the RECURRENCE-ID of overrides and their own
 * times with it; the weekdays, day of month and n-th weekday of a representable rule follow a day shift);
 * THIS_AND_FOLLOWING splits the series like the Nextcloud web calendar ([EditResult.Split]), or acts like ALL on the
 * first occurrence.
 *
 * Refusals are typed ([EditResult.Rejected]): an invitation (`READ_ONLY`), an unknown occurrence (`NOT_FOUND`), an end
 * not after the start or a recurrence end before the start (`END_BEFORE_START`), a day shift of a series whose rule the
 * form cannot show with scope ALL, or a recurrence that cannot be written (`SCOPE_NOT_ALLOWED`).
 *
 * @param newUid creates the UID of the new series of a split; tests pass a fixed one
 */
class EventEditor(
    private val resolver: TimeZoneResolver,
    expander: RecurrenceExpander = LibRecurExpander(resolver),
    private val newUid: () -> String = { UUID.randomUUID().toString() },
) {
    private val reader = EventReader(resolver, expander)

    /**
     * @param ics the stored text of the object
     * @param recurrenceKey the occurrence that is edited ("" for a single event)
     * @param fields the form values (the zone of a timed time is ignored: it comes from the stored event)
     * @param scope for a series; ignored for single events
     * @param userAddresses the addresses of the account: an invitation cannot be edited (14.1 Nr. 7)
     */
    fun apply(
        ics: String,
        recurrenceKey: String,
        fields: EventFields,
        scope: SeriesScope,
        now: Instant,
        deviceZone: ZoneId,
        userAddresses: Collection<String> = emptyList(),
    ): EditResult {
        val engine = openEngine(resolver, reader, newUid, ics, deviceZone, now) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        return try {
            run(engine, recurrenceKey, fields, scope, deviceZone, userAddresses)
        } catch (refused: EditEngine.Refused) {
            EditResult.Rejected(refused.reason)
        }
    }

    private fun run(engine: EditEngine, key: String, fields: EventFields, scope: SeriesScope, deviceZone: ZoneId, userAddresses: Collection<String>): EditResult {
        val parsed = engine.parsed
        val original = engine.text()
        val spec = reader.occurrence(parsed, key, deviceZone) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        val old = reader.content(parsed, spec.source, spec.time, deviceZone, userAddresses)
        if (old.isInvitation) return EditResult.Rejected(ChangeRejection.READ_ONLY)
        val timeChanged = !EditEngine.sameTime(old.time, fields.time)
        if (timeChanged && EditEngine.endNotAfterStart(fields.time)) return EditResult.Rejected(ChangeRejection.END_BEFORE_START)
        val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride

        val result = when {
            !recurring -> editInPlace(engine, spec.source, old, fields, timeChanged, series = false, recurrenceApplies = true)
            scope == SeriesScope.THIS ->
                if (spec.isOverride) editInPlace(engine, spec.source, old, fields, timeChanged, series = false, recurrenceApplies = false)
                else createOverride(engine, spec, old, fields, timeChanged)
            scope == SeriesScope.THIS_AND_FOLLOWING ->
                if (engine.isFirstOccurrence(spec)) editInPlace(engine, parsed.master, old, fields, timeChanged, series = true, recurrenceApplies = true)
                else split(engine, spec, old, fields, timeChanged)
            else -> editInPlace(engine, parsed.master, old, fields, timeChanged, series = true, recurrenceApplies = true)
        }
        return when (result) {
            is EditResult.Changed -> if (result.text == original) EditResult.Unchanged else result
            else -> result
        }
    }

    // ---- one component: a single event, the master (ALL) or an existing override ----

    private fun editInPlace(
        engine: EditEngine,
        target: IcsComponent,
        old: EventContent,
        fields: EventFields,
        timeChanged: Boolean,
        series: Boolean,
        recurrenceApplies: Boolean,
    ): EditResult {
        val ownStart = target.property("DTSTART")?.let { startOf(it) }
        val frame = if (target === engine.parsed.master) engine.masterFrame else TimeFrame.of(ownStart, engine.document, resolver, deviceZoneOf(engine))
        var changed = engine.applyFieldsAndAlarms(target, old, fields)
        var recurrenceChanged = false
        if (timeChanged) {
            val plan = engine.plan(frame, ownStart, old.time, fields.time, EditEngine.Mode.SHIFT, true)
            if (series && plan.dayShift != 0L && old.recurrence is RecurrenceInfo.Custom) {
                return EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED)
            }
            engine.referenceYear = plan.start.year
            engine.writeTimes(target, plan)
            if (series) {
                engine.shiftSeries(target, plan)
                val newStart = target.property("DTSTART")?.let { startOf(it) }
                if (newStart != null && fields.recurrence == RecurrenceChoice.Unchanged) engine.followDayShift(target, old.recurrence, plan, newStart)
            }
            changed = true
        }
        if (recurrenceApplies) {
            val newStart = target.property("DTSTART")?.let { startOf(it) }
            recurrenceChanged = engine.applyRecurrence(target, fields.recurrence, old.recurrence, newStart)
        }
        if (!changed && !recurrenceChanged) return EditResult.Unchanged
        engine.touch(target, bumpSequence = timeChanged || recurrenceChanged)
        return EditResult.Changed(engine.text())
    }

    // ---- THIS on a regular instance: a new override (6.7) ----

    private fun createOverride(engine: EditEngine, spec: OccurrenceSpec, old: EventContent, fields: EventFields, timeChanged: Boolean): EditResult {
        val parsed = engine.parsed
        val base = spec.source.deepCopy()
        for (name in listOf("RRULE", "RDATE", "EXDATE", "RECURRENCE-ID")) base.removeProperties(name)
        base.addProperty(engine.masterFrame.valueOf(engine.keyLocal(spec.recurrenceKey)).toProperty("RECURRENCE-ID"))
        val changed = engine.applyFieldsAndAlarms(base, old, fields)
        if (!changed && !timeChanged) return EditResult.Unchanged
        val plan = engine.plan(engine.masterFrame, null, old.time, fields.time, EditEngine.Mode.DIRECT, timeChanged)
        engine.referenceYear = plan.start.year
        engine.writeTimes(base, plan)
        engine.touch(base, bumpSequence = timeChanged)
        val root = parsed.document.root
        val index = root.children.indexOfLast { it is IcsComponent && it.name == "VEVENT" } + 1
        root.children.add(index, base)
        return EditResult.Changed(engine.text())
    }

    // ---- THIS_AND_FOLLOWING: split the series (6.7) ----

    private fun split(engine: EditEngine, spec: OccurrenceSpec, old: EventContent, fields: EventFields, timeChanged: Boolean): EditResult {
        val parsed = engine.parsed
        val master = parsed.master
        val masterStart = parsed.masterStart ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        val frame = engine.masterFrame
        val chosen = engine.keyLocal(spec.recurrenceKey)
        val masterLocal = frame.localOf(masterStart)

        // The new series: a copy of the master from the chosen occurrence on, with the changes.
        val fresh = master.deepCopy()
        for (name in listOf("RECURRENCE-ID", "RDATE", "EXDATE")) fresh.removeProperties(name)
        val changed = engine.applyFieldsAndAlarms(fresh, old, fields)
        val choice = fields.recurrence
        if (!changed && !timeChanged && choice == RecurrenceChoice.Unchanged) return EditResult.Unchanged
        val plan = engine.plan(frame, frame.valueOf(chosen), old.time, fields.time, EditEngine.Mode.SHIFT, timeChanged)
        engine.referenceYear = plan.start.year
        engine.writeTimes(fresh, plan, addVTimezone = false)
        val newStartValue = fresh.property("DTSTART")?.let { startOf(it) }
        when (choice) {
            RecurrenceChoice.Unchanged -> {
                for (rule in fresh.properties("RRULE")) {
                    val text = engine.rebasedRule(rule.value, chosen, masterLocal)
                    if (text != rule.value) fresh.children[fresh.children.indexOf(rule)] = rule.replaced(rule.params, text)
                }
                if (newStartValue != null) engine.followDayShift(fresh, old.recurrence, plan, newStartValue)
            }
            // None removes the rule, Set writes a new one, for the new series only.
            else -> engine.applyRecurrence(fresh, choice, old.recurrence, newStartValue, dropOverrides = false)
        }

        val uid = engine.newUid()
        fresh.setProperty(IcsProperty("UID", value = uid))
        for (name in listOf("CREATED", "DTSTAMP", "LAST-MODIFIED")) fresh.setProperty(IcsProperty(name, value = engine.stampText()))
        fresh.setProperty(IcsProperty("SEQUENCE", value = "0"))
        engine.addSibling(fresh, parsed.uid)
        engine.requestReplies(fresh)

        // The old series ends before the chosen occurrence (UNTIL by the table of 6.7, COUNT removed).
        for (rule in master.properties("RRULE")) engine.replaceNode(master, rule, rule.replaced(rule.params, engine.truncatedRule(rule.value, chosen)))
        engine.pruneFrom(master, chosen)
        engine.addSibling(master, uid)
        engine.touch(master, bumpSequence = true)

        val newDocument = engine.newObjectDocument(fresh)
        return EditResult.Split(engine.text(), NewEvent(uid, newDocument, IcsWriter.write(newDocument)))
    }

    private fun deviceZoneOf(engine: EditEngine): ZoneId = engine.zone

    private fun startOf(property: IcsProperty): IcsDateTime? =
        IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true))
}
