package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.alarm.AlarmInfo
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.RecurringEvent
import de.lulurobb.nckalender.ical.recur.RuleIteration
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.value.IcsDuration
import de.lulurobb.nckalender.ical.zone.Budget
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.VTimeZoneBuilder
import de.lulurobb.nckalender.ical.zone.VTimeZoneReader
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The work of one edit on one parsed object (docs/architektur.md 6.3, 6.6, 6.7). The document is parsed anew for
 * every edit and discarded on failure, so a half-done change never reaches the caller. Everything that is not
 * changed keeps its original lines (the writer writes untouched nodes byte for byte, TE-13).
 */
internal class EditEngine(
    private val resolver: TimeZoneResolver,
    private val reader: EventReader,
    private val newUid: () -> String,
    val document: IcsDocument,
    val parsed: ParsedEvent,
    private val deviceZone: ZoneId,
    private val now: Instant,
    nanoClock: () -> Long = System::nanoTime,
) {
    val zone: ZoneId get() = deviceZone

    /** Time budget of one edit (hostile rules in the stored object must not stall the caller). */
    private val budget = Budget(nanoClock, 3_000_000_000L)

    /** True if the last [applyFieldsAndAlarms] changed the LOCATION: that raises SEQUENCE too (16). */
    var locationChanged: Boolean = false
        private set

    fun stampText(): String = stamp

    /** TN-01: the user as `ORGANIZER` for the first attendee of an event; set by the editor before an edit. */
    var organizer: Attendee? = null

    /** TN-01: the user's addresses (an own organizer is removed with the last attendee); set by the editor before an edit. */
    var userAddresses: Collection<String> = emptyList()

    val masterFrame: TimeFrame = TimeFrame.of(parsed.masterStart, document, resolver, deviceZone)
    private val stamp: String = IcsDateTime.Utc(now.truncatedTo(ChronoUnit.SECONDS)).format()

    /** Thrown inside the engine for a refusal; caught by the public entry points and turned into [EditResult.Rejected]. */
    class Refused(val reason: ChangeRejection) : RuntimeException(null, null, false, false)

    // ---- results ----

    fun text(): String = IcsWriter.write(document)

    // ---- fields ----

    /** Text fields and alarms of [target] against what the user saw ([old]); true if anything changed. */
    fun applyFieldsAndAlarms(target: IcsComponent, old: EventContent, fields: EventFields): Boolean {
        var changed = false
        locationChanged = false
        changed = applyText(target, "SUMMARY", old.title, fields.title) or changed
        locationChanged = applyText(target, "LOCATION", old.location, fields.location)
        changed = locationChanged or changed
        changed = applyText(target, "DESCRIPTION", old.description, fields.description) or changed
        changed = applyAlarms(target, old.alarms, fields.reminders, old.time is EventTime.AllDay) or changed
        changed = applyColor(target, old.color, fields.color) or changed
        changed = applyVisibility(target, old.visibility, fields.visibility) or changed
        fields.attendees?.let { changed = AttendeeLines.apply(target, old.attendees, it, organizer, userAddresses, inheritFrom = parsed.master) or changed }
        return changed
    }

    /**
     * TN-01: a change of the attendees of a whole series ([old] to [new] on the master) goes to every override: one with lines of its own
     * gets the delta (an occurrence that left an attendee out keeps it out), one without gets copies of the master's new lines. DTSTAMP and LAST-MODIFIED of a changed override become now.
     */
    fun applyAttendeesToOverrides(old: List<Attendee>, new: List<Attendee>?): Boolean {
        if (new == null) return false
        val (removed, added) = AttendeeLines.delta(old, new)
        if (removed.isEmpty() && added.isEmpty()) return false
        var changed = false
        for (override in parsed.overrides.values.distinct()) {
            // An override that inherited the master's lines gets the master's new lines (the delta is applied to the master already).
            val touched = if (AttendeeLines.hasNoLines(override)) {
                AttendeeLines.inheritLines(override, parsed.master)
            } else {
                AttendeeLines.applyDelta(override, removed, added, organizer, userAddresses)
            }
            if (touched) {
                touch(override, bumpSequence = false)
                changed = true
            }
        }
        return changed
    }

    /** TE-05: `COLOR` set or removed; an unchanged value (also one this app does not offer) is never rewritten (TE-13). */
    private fun applyColor(target: IcsComponent, old: String?, new: String?): Boolean {
        val after = new?.trim()?.takeIf { it.isNotEmpty() }
        if (old == after) return false
        if (after == null) target.removeProperties("COLOR") else target.setProperty(IcsProperty("COLOR", value = after))
        return true
    }

    /** TE-06: `CLASS` written for BUSY and PRIVATE, removed for PUBLIC (the default). An unknown stored value counts as public and stays. */
    private fun applyVisibility(target: IcsComponent, old: EventVisibility, new: EventVisibility): Boolean {
        if (old == new) return false
        if (new == EventVisibility.PUBLIC) target.removeProperties("CLASS") else target.setProperty(IcsProperty("CLASS", value = new.icsValue))
        return true
    }

    private fun applyText(target: IcsComponent, name: String, old: String?, new: String?): Boolean {
        val before = old.orEmpty()
        val after = (new ?: "").replace("\r\n", "\n").replace("\r", "\n")
        if (before == after) return false
        if (after.isEmpty()) target.removeProperties(name) else target.setText(name, after)
        if (name == "DESCRIPTION") {
            // The HTML version of other programs would show the old text (6.6 step 2).
            target.removeProperties("X-ALT-DESC")
            target.property("DESCRIPTION")?.let { if (it.param("ALTREP") != null) target.setProperty(it.withoutParam("ALTREP")) }
        }
        return true
    }

    private fun applyAlarms(target: IcsComponent, oldInfos: List<AlarmInfo>, newSpecs: List<ReminderSpec>, oldAllDay: Boolean): Boolean {
        val gone = oldInfos.toMutableList()
        val added = ArrayList<ReminderSpec>()
        for (spec in newSpecs) {
            val index = gone.indexOfFirst { it.spec == spec }
            if (index >= 0) gone.removeAt(index) else if (spec !is ReminderSpec.Kept) added.add(spec)
        }
        if (gone.isEmpty() && added.isEmpty()) return false
        val inTarget = AlarmCodec.read(target, oldAllDay, deviceZone, resolver, document).toMutableList()
        var changed = false
        for (info in gone) {
            val node = target.children.firstOrNull { it === info.component }
                ?: (inTarget.firstOrNull { it.key == info.key } ?: inTarget.firstOrNull { it.spec == info.spec })?.component
            if (node != null) {
                target.children.remove(node)
                inTarget.removeAll { it.component === node }
                changed = true
            }
        }
        for (spec in added) {
            AlarmCodec.build(spec)?.let {
                target.children.add(it)
                changed = true
            }
        }
        return changed
    }

    /** DTSTAMP and LAST-MODIFIED to now; SEQUENCE plus one if [bumpSequence] (a missing SEQUENCE becomes 1), 6.6 step 4. */
    fun touch(component: IcsComponent, bumpSequence: Boolean) {
        component.setProperty(IcsProperty("DTSTAMP", value = stamp))
        component.setProperty(IcsProperty("LAST-MODIFIED", value = stamp))
        if (bumpSequence) {
            val current = component.property("SEQUENCE")?.value?.trim()?.toIntOrNull() ?: 0
            component.setProperty(IcsProperty("SEQUENCE", value = (current + 1).toString()))
        }
    }

    // ---- times ----

    /** The new start and end in a target frame, and how far the start moved. */
    class TimePlan(
        val target: TimeFrame,
        val start: LocalDateTime,
        val end: LocalDateTime,
        /** Wall clock move of the start in [target] (zero if the frame changed: then [instantShift] counts). */
        val delta: Duration,
        val instantShift: Duration,
        /** Days the start moved, as dates of [target]. */
        val dayShift: Long,
        /** Days the start moved from its old date in its old frame to its new date in [target] (what the rule's weekdays follow). */
        val ruleDayShift: Long,
        val frameChanged: Boolean,
        val formChanged: Boolean,
        val from: TimeFrame,
        val timeOfDay: LocalTime,
    )

    enum class Mode { SHIFT, DIRECT }

    /**
     * Plans the new DTSTART and end of a component that lives in [existing] (its own DTSTART is [existingStart]):
     * the occurrence moves from [oldTime] to [newTime]. SHIFT moves the component's own start by the same amount (a
     * master, an existing override, a copy for a new series); DIRECT sets the start to the new time (a new override).
     * The zone always comes from the stored event (6.3): zoned and exact stays, floating stays floating, UTC stays UTC;
     * an inexact zone with a changed time, or a change from all-day, uses the device zone. A change between all-day
     * and timed counts dates in the device zone, the zone the user sees.
     */
    fun plan(existing: TimeFrame, existingStart: IcsDateTime?, oldTime: EventTime, newTime: EventTime, mode: Mode, timeChanged: Boolean): TimePlan {
        val target = when {
            newTime is EventTime.AllDay -> TimeFrame.date(document, resolver, deviceZone)
            existing.isAllDay -> TimeFrame.device(document, resolver, deviceZone)
            existing.exact || !timeChanged -> existing
            else -> TimeFrame.device(document, resolver, deviceZone)
        }
        val oldStart = startIn(target, oldTime)
        val newStart = startIn(target, newTime)
        val base = existingStart?.let { existing.localOf(it) }
        val formChanged = existing.isAllDay != target.isAllDay
        val frameChanged = !existing.sameFrameAs(target)
        val dayShift = ChronoUnit.DAYS.between(oldStart.toLocalDate(), newStart.toLocalDate())
        val baseInTarget: LocalDateTime = when {
            base == null -> oldStart
            formChanged && !existing.isAllDay -> LocalDateTime.ofInstant(existing.instantOfLocal(base), deviceZone)
            !frameChanged || formChanged -> base
            else -> target.localOfInstant(existing.instantOfLocal(base))
        }
        val start: LocalDateTime = when {
            mode == Mode.DIRECT -> newStart
            formChanged -> LocalDateTime.of(baseInTarget.toLocalDate().plusDays(dayShift), if (target.isAllDay) LocalTime.MIDNIGHT else newStart.toLocalTime())
            else -> baseInTarget.plus(Duration.between(oldStart, newStart))
        }
        val end: LocalDateTime = when (newTime) {
            is EventTime.AllDay -> start.toLocalDate().plusDays(ChronoUnit.DAYS.between(newTime.start, newTime.endInclusive) + 1).atStartOfDay()
            is EventTime.Timed -> target.localOfInstant(target.instantOfLocal(start).plus(Duration.between(newTime.start, newTime.end)))
        }
        val delta = Duration.between(baseInTarget, start)
        val instantShift = if (target.isAllDay || formChanged) Duration.ZERO else Duration.between(target.instantOfLocal(baseInTarget), target.instantOfLocal(start))
        val ruleDayShift = if (base == null) dayShift else ChronoUnit.DAYS.between(base.toLocalDate(), start.toLocalDate())
        return TimePlan(
            target, start, end, delta, instantShift, ChronoUnit.DAYS.between(baseInTarget.toLocalDate(), start.toLocalDate()), ruleDayShift,
            frameChanged, formChanged, existing, start.toLocalTime(),
        )
    }

    private fun startIn(frame: TimeFrame, time: EventTime): LocalDateTime =
        when (time) {
            is EventTime.AllDay -> time.start.atStartOfDay()
            is EventTime.Timed -> frame.localOfInstant(time.start)
        }

    /**
     * Writes DTSTART and DTEND (or DURATION) of [component] as planned. A value in the same form keeps its other
     * parameters; an unchanged value keeps its original line. A VTIMEZONE for a new device zone TZID is added.
     */
    fun writeTimes(component: IcsComponent, plan: TimePlan, addVTimezone: Boolean = true) {
        val target = plan.target
        setTime(component, "DTSTART", target.valueOf(plan.start))
        val endValue = target.valueOf(plan.end)
        val dtend = component.property("DTEND")
        val duration = component.property("DURATION")
        val newDuration: IcsDuration = if (target.isAllDay) {
            IcsDuration(days = ChronoUnit.DAYS.between(plan.start.toLocalDate(), plan.end.toLocalDate()))
        } else {
            IcsDuration.ofSeconds(Duration.between(target.instantOfLocal(plan.start), target.instantOfLocal(plan.end)).seconds)
        }
        when {
            dtend != null -> setTime(component, "DTEND", endValue)
            duration != null -> {
                val existing = IcsDuration.parseOrNull(duration.value)
                if (existing == null || existing.toNominalDuration() != newDuration.toNominalDuration()) {
                    component.setProperty(IcsProperty("DURATION", value = newDuration.format()))
                }
            }
            else -> if (!newDuration.isZero && !(target.isAllDay && newDuration.calendarDays == 1L)) component.addProperty(endValue.toProperty("DTEND"))
        }
        if (addVTimezone && plan.frameChanged && target.kind == TimeFrame.Kind.ZONED) ensureVTimezone(target, plan.start.year)
    }

    private fun setTime(component: IcsComponent, name: String, value: IcsDateTime) {
        val existing = component.property(name)
        val old = existing?.let { IcsDateTime.parseOrNull(it.value, it.paramValue("TZID")?.trim(), it.paramValue("VALUE").equals("DATE", ignoreCase = true)) }
        if (existing != null && old != null && sameForm(old, value)) {
            component.setProperty(existing.withValue(value.format()))
        } else {
            component.setProperty(value.toProperty(name))
        }
    }

    private fun sameForm(a: IcsDateTime, b: IcsDateTime): Boolean =
        when (a) {
            is IcsDateTime.Date -> b is IcsDateTime.Date
            is IcsDateTime.Floating -> b is IcsDateTime.Floating
            is IcsDateTime.Utc -> b is IcsDateTime.Utc
            is IcsDateTime.Zoned -> b is IcsDateTime.Zoned && a.tzid.trim() == b.tzid.trim()
        }

    /**
     * A VTIMEZONE for the device zone, unless the document has one for this TZID already (6.3); written before the
     * first VEVENT like `NewEventBuilder` does. [year] is the year of the new start.
     */
    fun ensureVTimezone(frame: TimeFrame, year: Int) {
        val tzid = frame.tzid ?: return
        if (VTimeZoneReader.find(document, tzid) != null) return
        if (tzid != deviceZone.id) return
        val root = document.root
        val index = root.children.indexOfFirst { it is IcsComponent && it.name == "VEVENT" }
        root.children.add(if (index < 0) root.children.size else index, VTimeZoneBuilder.build(deviceZone, year))
    }

    // ---- the series values that move with the start (6.7, scope ALL) ----

    /**
     * Moves EXDATE, RDATE, the UNTIL of the rules and the overrides of the master by the move of the start in
     * [plan]. Overrides that move get a SEQUENCE bump (their times changed).
     */
    fun shiftSeries(master: IcsComponent, plan: TimePlan, shiftUntilToo: Boolean) {
        for (name in listOf("EXDATE", "RDATE")) {
            for (property in master.properties(name)) {
                if (budget.expired()) throw Refused(ChangeRejection.SCOPE_NOT_ALLOWED)
                val mapped = mapListProperty(property, plan, keepUnparseable = true) { true } ?: continue
                if (mapped.params != property.params || mapped.value != property.value) replaceNode(master, property, mapped)
            }
        }
        if (shiftUntilToo) shiftUntil(master, plan)
        for (override in parsed.overrides.values) {
            if (override === master) continue
            if (moveOverride(override, plan)) touch(override, bumpSequence = true)
        }
    }

    /**
     * Moves RECURRENCE-ID, DTSTART and DTEND (or DURATION) of an override like the series. On a change between
     * all-day and timed the values are written in the new form and the end comes from the own length of the override
     * (all-day: at least one day), not from the start (M3). True if anything changed.
     */
    fun moveOverride(override: IcsComponent, plan: TimePlan): Boolean {
        var changed = false
        override.property("RECURRENCE-ID")?.let { rid -> parseTime(rid)?.let { changed = replaceTime(override, rid, mapValue(it, plan)) or changed } }
        val startProperty = override.property("DTSTART") ?: return changed
        val startValue = parseTime(startProperty) ?: return changed
        val newStart = mapValue(startValue, plan)
        val endProperty = override.property("DTEND")
        val durationProperty = override.property("DURATION")
        val endValue = endProperty?.let { parseTime(it) }
        changed = replaceTime(override, startProperty, newStart) or changed
        if (endProperty != null && endValue != null) {
            val newEnd = if (!plan.formChanged) mapValue(endValue, plan) else endAfterFormChange(startValue, endValue, newStart, plan)
            changed = replaceTime(override, endProperty, newEnd) or changed
        } else if (durationProperty != null && plan.formChanged) {
            val duration = if (plan.target.isAllDay) {
                val own = IcsDuration.parseOrNull(durationProperty.value)
                IcsDuration(days = maxOf(1L, own?.let { it.calendarDays + it.timeSeconds / 86_400 } ?: 1L))
            } else {
                IcsDuration.ofSeconds(Duration.between(plan.start, plan.end).seconds)
            }
            if (duration.format() != durationProperty.value.trim()) {
                replaceNode(override, durationProperty, IcsProperty("DURATION", value = duration.format()))
                changed = true
            }
        }
        return changed
    }

    private fun endAfterFormChange(oldStart: IcsDateTime, oldEnd: IcsDateTime, newStart: IcsDateTime, plan: TimePlan): IcsDateTime {
        val to = plan.target
        if (to.isAllDay) {
            val startDate = deviceDate(plan.from, oldStart)
            val days = maxOf(1L, ChronoUnit.DAYS.between(startDate, deviceDate(plan.from, oldEnd)))
            return IcsDateTime.Date((newStart as? IcsDateTime.Date)?.date?.plusDays(days) ?: startDate.plusDays(days))
        }
        // All-day to timed: the new length is that of the series.
        return to.valueOf(to.localOf(newStart).plus(Duration.between(plan.start, plan.end)))
    }

    /** The date of a value as the user sees it (device zone), for a change between all-day and timed. */
    private fun deviceDate(frame: TimeFrame, value: IcsDateTime): LocalDate =
        if (frame.isAllDay) frame.localOf(value).toLocalDate() else LocalDateTime.ofInstant(frame.instantOf(value), deviceZone).toLocalDate()

    private fun parseTime(property: IcsProperty): IcsDateTime? =
        IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true))

    /** Replaces the time [property] by [value]: the same form keeps the other parameters, another form brings its own. True if changed. */
    private fun replaceTime(component: IcsComponent, property: IcsProperty, value: IcsDateTime): Boolean {
        val old = parseTime(property)
        val replacement = if (old != null && sameForm(old, value)) {
            property.withValue(value.format())
        } else {
            val fresh = value.toProperty(property.name)
            // RANGE and other parameters of a RECURRENCE-ID stay.
            property.replaced(fresh.params + property.params.filter { it.name != "VALUE" && it.name != "TZID" }, fresh.value)
        }
        if (replacement === property || (replacement.params == property.params && replacement.value == property.value)) return false
        replaceNode(component, property, replacement)
        return true
    }

    /**
     * The list property (EXDATE, RDATE, also RDATE with periods) with every item for which [keep] holds moved by
     * [plan]; other parameters stay. Null if no item is left. An item that cannot be read stays as it is if
     * [keepUnparseable], else it is dropped.
     */
    fun mapListProperty(property: IcsProperty, plan: TimePlan, keepUnparseable: Boolean, keep: (IcsDateTime) -> Boolean): IcsProperty? {
        val tzid = property.paramValue("TZID")?.trim()
        val isPeriod = property.paramValue("VALUE").equals("PERIOD", ignoreCase = true)
        val isDate = property.paramValue("VALUE").equals("DATE", ignoreCase = true)
        val items = ArrayList<String>()
        var first: IcsDateTime? = null
        for (raw in property.value.split(',')) {
            val item = raw.trim()
            if (item.isEmpty()) continue
            val startText = if (isPeriod) item.substringBefore('/') else item
            val value = IcsDateTime.parseOrNull(startText, tzid, isDate && !isPeriod)
            if (value == null) {
                if (keepUnparseable) items.add(item)
                continue
            }
            if (!keep(value)) continue
            val moved = mapValue(value, plan)
            if (first == null) first = moved
            if (isPeriod) {
                val rest = item.substringAfter('/', "")
                val restMoved = if (rest.startsWith("P", ignoreCase = true) || rest.startsWith("+P", ignoreCase = true) || rest.startsWith("-P", ignoreCase = true)) {
                    rest
                } else {
                    IcsDateTime.parseOrNull(rest, tzid)?.let { mapValue(it, plan).format() } ?: rest
                }
                items.add(moved.format() + "/" + restMoved)
            } else {
                items.add(moved.format())
            }
        }
        if (items.isEmpty()) return null
        val params = property.params.filter { it.name != "TZID" && (isPeriod || it.name != "VALUE") }.toMutableList()
        when (val template = first) {
            is IcsDateTime.Zoned -> params.add(IcsParameter("TZID", template.tzid))
            is IcsDateTime.Date -> if (!isPeriod) params.add(IcsParameter("VALUE", "DATE"))
            else -> Unit
        }
        return property.replaced(params, items.joinToString(","))
    }

    /** A date-time value of the series after the start moved as planned. */
    fun mapValue(value: IcsDateTime, plan: TimePlan): IcsDateTime {
        val from = plan.from
        val to = plan.target
        // A date on a timed series names a day: it moves by days only.
        if (value is IcsDateTime.Date && !from.isAllDay) {
            return if (plan.formChanged && !to.isAllDay) to.valueOf(value.date.plusDays(plan.dayShift).atTime(plan.timeOfDay)) else IcsDateTime.Date(value.date.plusDays(plan.dayShift))
        }
        if (plan.formChanged) {
            val date = deviceDate(from, value).plusDays(plan.dayShift)
            return if (to.isAllDay) IcsDateTime.Date(date) else to.valueOf(date.atTime(plan.timeOfDay))
        }
        if (from.isAllDay) return IcsDateTime.Date(from.localOf(value).toLocalDate().plusDays(plan.dayShift))
        if (!plan.frameChanged) return to.valueLike(from.localOf(value).plus(plan.delta), value)
        val moved = from.instantOf(value).plus(plan.instantShift)
        val local = to.localOfInstant(moved)
        return if (value is IcsDateTime.Zoned && value.tzid.trim() == from.tzid) to.valueOf(local) else to.valueLike(local, value)
    }

    /** Moves the UNTIL of every RRULE of [component] with the start (M4): UTC by the instant shift, floating by the wall clock shift, DATE by days. */
    fun shiftUntil(component: IcsComponent, plan: TimePlan) {
        for (rule in component.properties("RRULE")) {
            val parts = ruleParts(rule.value)
            val index = parts.indexOfFirst { it.first == "UNTIL" }
            if (index < 0) continue
            val until = IcsDateTime.parseOrNull(parts[index].second) ?: continue
            val moved = mapUntil(until, plan)
            if (moved == until) continue
            parts[index] = "UNTIL" to moved.format()
            replaceNode(component, rule, rule.replaced(rule.params, joinParts(parts)))
        }
    }

    private fun mapUntil(until: IcsDateTime, plan: TimePlan): IcsDateTime {
        val to = plan.target
        if (plan.formChanged) {
            val date = (if (until is IcsDateTime.Date) until.date else deviceDate(plan.from, until)).plusDays(plan.dayShift)
            return when {
                to.isAllDay -> IcsDateTime.Date(date)
                to.kind == TimeFrame.Kind.FLOATING -> IcsDateTime.Floating(date.atTime(23, 59, 59))
                else -> IcsDateTime.Utc(to.instantOfLocal(date.atTime(23, 59, 59)))
            }
        }
        return when (until) {
            is IcsDateTime.Date -> IcsDateTime.Date(until.date.plusDays(plan.dayShift))
            is IcsDateTime.Floating -> IcsDateTime.Floating(until.dateTime.plus(plan.delta))
            is IcsDateTime.Zoned -> IcsDateTime.Zoned(until.dateTime.plus(plan.delta), until.tzid)
            is IcsDateTime.Utc -> IcsDateTime.Utc(until.instant.plus(plan.instantShift))
        }
    }

    /**
     * A day shift of a series whose rule the form cannot show is only allowed if the user sets the recurrence anew
     * (WH-07, 14.1 Nr. 13): otherwise the days of the rule cannot follow the start.
     */
    fun requireDayShiftAllowed(plan: TimePlan, info: RecurrenceInfo, choice: RecurrenceChoice) {
        if (plan.ruleDayShift != 0L && info is RecurrenceInfo.Custom && choice == RecurrenceChoice.Unchanged) throw Refused(ChangeRejection.SCOPE_NOT_ALLOWED)
    }

    /**
     * After a day shift of a start, the parts of a representable rule that name days follow it: weekdays move by the
     * shift, the day of the month and the month are those of the new start, an n-th weekday is derived from the shifted
     * occurrence [occurrenceDate] that was edited (not from the master). The rest of the rule text stays.
     * Refused (`SCOPE_NOT_ALLOWED`): a weekly rule with an interval above 1 whose weekdays would cross the week start
     * (the pattern of weeks would change), and an n-th weekday that becomes the fifth.
     */
    fun followDayShift(rule: IcsComponent, info: RecurrenceInfo, plan: TimePlan, newStartValue: IcsDateTime, occurrenceDate: LocalDate) {
        val spec = (info as? RecurrenceInfo.Representable)?.spec ?: return
        val shift = plan.ruleDayShift
        if (shift == 0L) return
        val property = rule.property("RRULE") ?: return
        val start = reader.seriesStart(newStartValue, document, deviceZone)
        val newDate = start.ruleLocal.toLocalDate()
        val parts = ruleParts(property.value)
        var touched = false
        fun set(name: String, value: String) {
            val index = parts.indexOfFirst { it.first == name }
            if (index >= 0) {
                parts[index] = name to value
                touched = true
            }
        }
        when (spec.frequency) {
            Frequency.WEEKLY -> if (spec.weekdays.isNotEmpty()) {
                if (spec.interval > 1) {
                    val oldStartDay = newDate.dayOfWeek.minus(shift)
                    val crosses = (spec.weekdays + oldStartDay).any { it.ordinal + shift !in 0..6 }
                    if (crosses) throw Refused(ChangeRejection.SCOPE_NOT_ALLOWED)
                }
                set("BYDAY", spec.weekdays.map { it.plus(shift) }.sorted().joinToString(",") { it.name.substring(0, 2) })
            }
            Frequency.MONTHLY -> when (val mode = spec.monthlyMode) {
                MonthlyMode.ByMonthDay -> set("BYMONTHDAY", newDate.dayOfMonth.toString())
                is MonthlyMode.ByNthWeekday -> {
                    val last = occurrenceDate.plusDays(7).month != occurrenceDate.month
                    val nth = if (mode.nth == -1 && last) -1 else (occurrenceDate.dayOfMonth - 1) / 7 + 1
                    if (nth == 5) throw Refused(ChangeRejection.SCOPE_NOT_ALLOWED)
                    set("BYDAY", "$nth${occurrenceDate.dayOfWeek.name.substring(0, 2)}")
                }
            }
            Frequency.YEARLY -> {
                set("BYMONTH", newDate.monthValue.toString())
                set("BYMONTHDAY", newDate.dayOfMonth.toString())
            }
            Frequency.DAILY -> Unit
        }
        if (touched) replaceNode(rule, property, property.replaced(property.params, joinParts(parts)))
    }

    fun ruleParts(rule: String): MutableList<Pair<String, String>> =
        rule.split(';').filter { it.isNotBlank() }.map { it.substringBefore('=').trim().uppercase(Locale.ROOT) to it.substringAfter('=', "").trim() }.toMutableList()

    fun joinParts(parts: List<Pair<String, String>>): String = parts.joinToString(";") { "${it.first}=${it.second}" }

    // ---- recurrence choice ----

    /** The recurrence choice of the form on [master]; returns true if the recurrence changed. [newStart] is the master's DTSTART after the time change. */
    fun applyRecurrence(master: IcsComponent, choice: RecurrenceChoice, info: RecurrenceInfo, newStart: IcsDateTime?, dropOverrides: Boolean = true): Boolean {
        when (choice) {
            RecurrenceChoice.Unchanged -> return false
            RecurrenceChoice.None -> {
                if (!RecurrenceCodec.isRecurring(master) && master.properties("EXDATE").isEmpty()) return false
                master.removeProperties("RRULE")
                master.removeProperties("RDATE")
                master.removeProperties("EXDATE")
                if (dropOverrides) {
                    // Every other VEVENT of this UID with a RECURRENCE-ID goes: it names an occurrence that no longer exists.
                    val uid = parsed.uid
                    document.root.children.removeAll { child ->
                        child is IcsComponent && child.name == "VEVENT" && child !== master && child.property("RECURRENCE-ID") != null &&
                            child.property("UID")?.text()?.trim().orEmpty() == uid
                    }
                }
                return true
            }
            is RecurrenceChoice.Set -> {
                if (info is RecurrenceInfo.Representable && info.spec == choice.spec) return false
                val start = newStart ?: throw Refused(ChangeRejection.NOT_FOUND)
                val written = RecurrenceCodec.write(choice.spec, reader.seriesStart(start, document, deviceZone))
                val text = when (written) {
                    is RecurrenceCodec.WriteResult.Rule -> written.text
                    is RecurrenceCodec.WriteResult.Refused ->
                        throw Refused(if (written.problem == RecurrenceCodec.WriteProblem.UNTIL_BEFORE_START) ChangeRejection.END_BEFORE_START else ChangeRejection.SCOPE_NOT_ALLOWED)
                }
                val rules = master.properties("RRULE")
                if (rules.isEmpty()) {
                    master.addProperty(IcsProperty("RRULE", value = text))
                } else {
                    master.setProperty(IcsProperty("RRULE", value = text))
                    rules.drop(1).forEach { master.children.remove(it) }
                }
                master.removeProperties("RDATE")
                return true
            }
        }
    }

    // ---- splitting and truncating (6.7) ----

    /** True if no occurrence comes before [spec]: acting from it on acts on the whole object (M11). */
    fun isFirstOccurrence(spec: OccurrenceSpec): Boolean {
        val chosen = startInstant(spec.time)
        val masterStart = parsed.masterStart?.let { masterFrame.instantOf(it) } ?: return true
        val from = masterStart.minus(Duration.ofDays(400))
        if (!chosen.isAfter(from)) return true
        val before = reader.occurrences(parsed, TimeWindow(from, chosen), deviceZone)
        return before.occurrences.none { it.recurrenceKey != spec.recurrenceKey }
    }

    private fun startInstant(time: EventTime): Instant =
        when (time) {
            is EventTime.Timed -> time.start
            is EventTime.AllDay -> time.start.atStartOfDay(deviceZone).toInstant()
        }

    /** The wall clock of the regular instance with this key, in the master's frame. */
    fun keyLocal(key: String): LocalDateTime {
        val value = IcsDateTime.parseOrNull(key) ?: throw Refused(ChangeRejection.NOT_FOUND)
        return masterFrame.localOf(value)
    }

    /** `UNTIL` text for a series that ends before the instance at [chosen] (table of 6.7). */
    fun untilBefore(chosen: LocalDateTime): String =
        when (masterFrame.kind) {
            TimeFrame.Kind.DATE -> IcsDateTime.Date(chosen.toLocalDate().minusDays(1)).format()
            TimeFrame.Kind.FLOATING -> IcsDateTime.Floating(chosen.minusSeconds(1)).format()
            else -> IcsDateTime.Utc(masterFrame.instantOfLocal(chosen).minusSeconds(1)).format()
        }

    /** The rule with COUNT removed and UNTIL set (old series, 6.7 step 1). */
    fun truncatedRule(rule: String, chosen: LocalDateTime): String {
        val parts = ruleParts(rule).filter { it.first != "COUNT" && it.first != "UNTIL" }.toMutableList()
        parts.add("UNTIL" to untilBefore(chosen))
        return joinParts(parts)
    }

    /** The rule for the new series: COUNT reduced by the instances before [chosen] (at least 1), UNTIL kept. */
    fun rebasedRule(rule: String, chosen: LocalDateTime, startLocal: LocalDateTime): String {
        val parts = ruleParts(rule)
        val index = parts.indexOfFirst { it.first == "COUNT" }
        if (index < 0) return rule
        val count = parts[index].second.toIntOrNull() ?: return rule
        val before = instancesBefore(rule, chosen, startLocal)
        parts[index] = "COUNT" to maxOf(1, count - before).toString()
        return joinParts(parts)
    }

    /** Number of instances of the rule before [chosen], the start counted even if it does not match the rule (RFC 5545). */
    private fun instancesBefore(rule: String, chosen: LocalDateTime, startLocal: LocalDateTime): Int {
        val parsedRule = RuleIteration.parse(rule) ?: return 0
        val iterator = RuleIteration.iterate(parsedRule, startLocal, masterFrame.isAllDay, null)
        var count = 0
        var first = true
        var steps = 0
        while (iterator.hasNext() && steps++ < RuleIteration.MAX_STEPS && !budget.expired()) {
            val local = iterator.next()
            if (first) {
                first = false
                if (local != startLocal) count++
            }
            if (!local.isBefore(chosen)) break
            count++
        }
        return count
    }

    /** Removes the RDATE and EXDATE values and the overrides from [chosen] on from the old series. */
    fun pruneFrom(master: IcsComponent, chosen: LocalDateTime) {
        for (name in listOf("EXDATE", "RDATE")) {
            for (property in master.properties(name)) {
                val tzid = property.paramValue("TZID")?.trim()
                val isDate = property.paramValue("VALUE").equals("DATE", ignoreCase = true)
                val isPeriod = property.paramValue("VALUE").equals("PERIOD", ignoreCase = true)
                val items = property.value.split(',').filter { it.isNotBlank() }
                val kept = items.filter { item ->
                    val startText = if (isPeriod) item.substringBefore('/') else item
                    val value = IcsDateTime.parseOrNull(startText, tzid, isDate) ?: return@filter true
                    val local = if (value is IcsDateTime.Date && !masterFrame.isAllDay) {
                        value.date.atTime(chosen.toLocalTime())
                    } else {
                        masterFrame.localOf(value)
                    }
                    local.isBefore(chosen)
                }
                if (kept.size == items.size) continue
                if (kept.isEmpty()) master.children.remove(property) else master.children[master.children.indexOf(property)] = property.replaced(property.params, kept.joinToString(","))
            }
        }
        for ((key, override) in parsed.overrides) {
            if (!keyLocal(key).isBefore(chosen)) document.root.children.remove(override)
        }
    }

    /**
     * The exceptions of the old series after [chosen], for the new series (M1; the chosen occurrence itself is the start of the new series): the EXDATE and RDATE values are put
     * on [fresh], moved by [plan]; the overrides are copied with the new [uid] and moved by [plan] (their RECURRENCE-ID in the
     * form of the new series). Returns the copies of the overrides. Nothing is dropped: data loss is worse than a
     * difference to the web calendar.
     */
    fun carryExceptions(master: IcsComponent, fresh: IcsComponent, chosen: LocalDateTime, plan: TimePlan, uid: String): List<IcsComponent> {
        for (name in listOf("EXDATE", "RDATE")) {
            fresh.removeProperties(name)
            for (property in master.properties(name)) {
                mapListProperty(property, plan, keepUnparseable = false) { after(it, chosen) }?.let { fresh.addProperty(it) }
            }
        }
        val copies = ArrayList<IcsComponent>()
        for ((key, override) in parsed.overrides) {
            if (budget.expired()) throw Refused(ChangeRejection.SCOPE_NOT_ALLOWED)
            if (!keyLocal(key).isAfter(chosen)) continue
            val copy = override.deepCopy()
            moveOverride(copy, plan)
            copy.setProperty(IcsProperty("UID", value = uid))
            copies.add(copy)
        }
        return copies
    }

    /** True if the value lies after the chosen occurrence: the chosen one itself is the start of the new series. */
    private fun after(value: IcsDateTime, chosen: LocalDateTime): Boolean {
        val local = if (value is IcsDateTime.Date && !masterFrame.isAllDay) value.date.atTime(chosen.toLocalTime()) else masterFrame.localOf(value)
        return local.isAfter(chosen)
    }

    // ---- links between the halves of a split ----

    fun addSibling(component: IcsComponent, otherUid: String) {
        val exists = component.properties("RELATED-TO").any {
            it.value.trim() == otherUid && it.paramValue("RELTYPE").equals("SIBLING", ignoreCase = true)
        }
        if (!exists) component.addProperty(IcsProperty("RELATED-TO", listOf(IcsParameter("RELTYPE", "SIBLING")), otherUid))
    }

    /**
     * Attendees of a new series get RSVP=TRUE, as calendar-js does (6.7 step 4), except the line of the organizer
     * itself and rooms and resources.
     */
    fun requestReplies(component: IcsComponent) {
        val organizers = component.properties("ORGANIZER").flatMap { listOfNotNull(it.value, it.paramValue("EMAIL")) }.map { Invitations.normalize(it) }.toSet()
        for (attendee in component.properties("ATTENDEE")) {
            val cutype = attendee.paramValue("CUTYPE")?.trim()?.uppercase(Locale.ROOT)
            if (cutype == "ROOM" || cutype == "RESOURCE") continue
            if (listOfNotNull(attendee.value, attendee.paramValue("EMAIL")).any { Invitations.normalize(it) in organizers }) continue
            val updated = attendee.withParam(IcsParameter("RSVP", "TRUE"))
            if (updated !== attendee) replaceNode(component, attendee, updated)
        }
    }

    /** The VALARMs of [component] with an absolute trigger: they belong to one instant and are not copied to another occurrence. */
    fun absoluteAlarms(component: IcsComponent): List<IcsComponent> =
        component.components("VALARM").filter { it.property("TRIGGER")?.paramValue("VALUE").equals("DATE-TIME", ignoreCase = true) }

    /** The TZID values the properties of [component] refer to. */
    fun referencedTzids(component: IcsComponent): Set<String> {
        val result = HashSet<String>()
        for (child in component.children) {
            when (child) {
                is IcsProperty -> child.paramValue("TZID")?.let { result.add(it.trim().trim('"').trim()) }
                is IcsComponent -> result.addAll(referencedTzids(child))
                else -> Unit
            }
        }
        return result
    }

    fun newUid(): String = newUid.invoke()

    /**
     * The document of a new object for [events] (the series and its carried overrides): the properties of the old
     * calendar (without METHOD, which CalDAV objects must not have), the VTIMEZONEs the events refer to, a generated one for
     * a new device zone TZID, then the events.
     */
    fun newObjectDocument(events: List<IcsComponent>): IcsDocument {
        val root = IcsComponent("VCALENDAR")
        for (child in document.root.children) if (child is IcsProperty && child.name != "METHOD") root.children.add(child)
        val tzids = events.flatMapTo(LinkedHashSet()) { referencedTzids(it) }
        for (vtimezone in document.root.components("VTIMEZONE")) {
            val id = vtimezone.property("TZID")?.value?.trim()?.trim('"')?.trim()
            if (id != null && id in tzids) root.children.add(vtimezone.deepCopy())
        }
        val result = IcsDocument(root)
        if (deviceZone.id in tzids && VTimeZoneReader.find(result, deviceZone.id) == null) {
            val year = events.first().property("DTSTART")?.let { (parseTime(it) as? IcsDateTime.Zoned)?.dateTime?.year } ?: now.atZone(ZoneOffset.UTC).year
            root.children.add(VTimeZoneBuilder.build(deviceZone, year))
        }
        root.children.addAll(events)
        return result
    }

    /** Replaces [old] by [new] at the same place among the children of [component]. */
    fun replaceNode(component: IcsComponent, old: IcsProperty, new: IcsProperty) {
        component.children[component.children.indexOf(old)] = new
    }

    fun currentSeriesStart(master: IcsComponent): SeriesStart? {
        val value = master.property("DTSTART")?.let { IcsDateTime.parseOrNull(it.value, it.paramValue("TZID")?.trim(), it.paramValue("VALUE").equals("DATE", ignoreCase = true)) } ?: return null
        return reader.seriesStart(value, document, deviceZone)
    }

    companion object {
        fun sameTime(a: EventTime, b: EventTime): Boolean =
            when (a) {
                is EventTime.Timed -> b is EventTime.Timed && a.start == b.start && a.end == b.end
                is EventTime.AllDay -> b is EventTime.AllDay && a.start == b.start && a.endInclusive == b.endInclusive
            }

        /**
         * True if [new] has an invalid end: before the start, or equal to the start while the event had a length
         * ([old]). A stored zero-length event keeps its end equal to the start without a rejection.
         */
        fun invalidEnd(new: EventTime, old: EventTime): Boolean =
            when (new) {
                is EventTime.Timed -> new.end.isBefore(new.start) || (new.end == new.start && (old !is EventTime.Timed || old.end.isAfter(old.start)))
                is EventTime.AllDay -> new.endInclusive.isBefore(new.start)
            }

        /** True if the form values differ from what the user saw ([old]); line break forms and empty text are equal. */
        fun fieldsDiffer(old: EventContent, fields: EventFields): Boolean {
            fun norm(text: String?) = (text ?: "").replace("\r\n", "\n").replace("\r", "\n")
            return !sameTime(old.time, fields.time) || old.title != fields.title || norm(old.location) != norm(fields.location) ||
                norm(old.description) != norm(fields.description) || old.reminders != fields.reminders ||
                old.color != fields.color?.trim()?.takeIf { it.isNotEmpty() } || old.visibility != fields.visibility ||
                fields.attendees.let { it != null && it.map { a -> a.key }.toSet() != old.attendees.map { a -> a.key }.toSet() }
        }

        fun weekdayCode(day: DayOfWeek): String = day.name.substring(0, 2)
    }
}
