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
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.VTimeZoneBuilder
import de.lulurobb.nckalender.ical.zone.VTimeZoneReader
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.EventFields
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
) {
    val zone: ZoneId get() = deviceZone

    fun stampText(): String = stamp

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
        changed = applyText(target, "SUMMARY", old.title, fields.title) or changed
        changed = applyText(target, "LOCATION", old.location, fields.location) or changed
        changed = applyText(target, "DESCRIPTION", old.description, fields.description) or changed
        changed = applyAlarms(target, old.alarms, fields.reminders, old.time is EventTime.AllDay) or changed
        return changed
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
        val dayShift: Long,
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
     * an inexact zone with a changed time, or a change from all-day, uses the device zone.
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
            !frameChanged -> base
            formChanged -> base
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
        return TimePlan(target, start, end, delta, instantShift, ChronoUnit.DAYS.between(baseInTarget.toLocalDate(), start.toLocalDate()), frameChanged, formChanged, existing, start.toLocalTime())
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
        if (addVTimezone && plan.frameChanged && target.kind == TimeFrame.Kind.ZONED) ensureVTimezone(target)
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

    /** A VTIMEZONE for the device zone, unless the document has one for this TZID already (6.3). */
    fun ensureVTimezone(frame: TimeFrame, year: Int = LocalDate.now(ZoneOffset.UTC).year) {
        val tzid = frame.tzid ?: return
        if (VTimeZoneReader.find(document, tzid) != null) return
        if (tzid != deviceZone.id) return
        document.root.children.add(VTimeZoneBuilder.build(deviceZone, referenceYear ?: year))
    }

    /** Year for a generated VTIMEZONE: the year of the new start. */
    var referenceYear: Int? = null

    // ---- the series values that move with the start (6.7, scope ALL) ----

    /** Moves EXDATE, RDATE and the overrides of the master by the move of the start in [plan]. */
    fun shiftSeries(master: IcsComponent, plan: TimePlan) {
        for (name in listOf("EXDATE", "RDATE")) {
            for (property in master.properties(name)) {
                if (name == "RDATE" && property.paramValue("VALUE").equals("PERIOD", ignoreCase = true)) continue
                val values = try {
                    IcsDateTime.listFromProperty(property)
                } catch (_: de.lulurobb.nckalender.ical.value.IcsValueException) {
                    continue
                }
                val mapped = values.map { mapValue(it, plan) }
                if (mapped == values) continue
                val index = master.children.indexOf(property)
                master.children[index] = if (mapped.all { sameForm(it, mapped.first()) } && (mapped.first() !is IcsDateTime.Zoned || mapped.map { (it as IcsDateTime.Zoned).tzid }.toSet().size == 1)) {
                    IcsDateTime.listToProperty(name, mapped).let { rebuilt ->
                        // Other parameters (for example VALUE=PERIOD is excluded above) are kept when the form stays.
                        property.replaced(rebuilt.params, rebuilt.value)
                    }
                } else {
                    property.replaced(property.params, mapped.joinToString(",") { it.format() })
                }
            }
        }
        for (override in parsed.overrides.values) {
            if (override === master) continue
            var changed = false
            val rid = override.property("RECURRENCE-ID")
            if (rid != null) changed = moveProperty(override, rid, plan) or changed
            for (name in listOf("DTSTART", "DTEND")) {
                val property = override.property(name) ?: continue
                changed = moveProperty(override, property, plan) or changed
            }
            if (changed) touch(override, bumpSequence = false)
        }
    }

    private fun moveProperty(component: IcsComponent, property: IcsProperty, plan: TimePlan): Boolean {
        val value = IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")?.trim(), property.paramValue("VALUE").equals("DATE", ignoreCase = true)) ?: return false
        val moved = mapValue(value, plan)
        if (moved == value) return false
        val index = component.children.indexOf(property)
        component.children[index] = if (sameForm(value, moved)) property.withValue(moved.format()) else moved.toProperty(property.name).let { fresh ->
            // RANGE and other parameters of a RECURRENCE-ID stay.
            property.replaced(fresh.params + property.params.filter { it.name != "VALUE" && it.name != "TZID" }, fresh.value)
        }
        return true
    }

    /** A date-time value of the series after the start moved as planned. */
    fun mapValue(value: IcsDateTime, plan: TimePlan): IcsDateTime {
        val from = plan.from
        val to = plan.target
        if (value is IcsDateTime.Date && !from.isAllDay) return IcsDateTime.Date(value.date.plusDays(plan.dayShift))
        if (from.isAllDay || to.isAllDay) {
            val date = from.localOf(value).toLocalDate().plusDays(plan.dayShift)
            return if (to.isAllDay) IcsDateTime.Date(date) else to.valueLike(date.atTime(plan.timeOfDay), value)
        }
        if (!plan.frameChanged) return to.valueLike(from.localOf(value).plus(plan.delta), value)
        val moved = from.instantOf(value).plus(plan.instantShift)
        val local = to.localOfInstant(moved)
        return if (value is IcsDateTime.Zoned && value.tzid.trim() == from.tzid) to.valueOf(local) else to.valueLike(local, value)
    }

    /**
     * After a day shift of a master, the parts of a representable rule that name days follow the new start: weekdays
     * move by the shift, a day of the month and a month are those of the new start, an n-th weekday is recomputed.
     * The rest of the rule text (COUNT, UNTIL, INTERVAL) stays as it is.
     */
    fun followDayShift(master: IcsComponent, info: RecurrenceInfo, plan: TimePlan, newStartValue: IcsDateTime) {
        val spec = (info as? RecurrenceInfo.Representable)?.spec ?: return
        if (plan.dayShift == 0L) return
        val rule = master.property("RRULE") ?: return
        val start = reader.seriesStart(newStartValue, document, deviceZone)
        val newDate = start.ruleLocal.toLocalDate()
        val parts = ruleParts(rule.value)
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
                set("BYDAY", spec.weekdays.map { it.plus(plan.dayShift) }.sorted().joinToString(",") { it.name.substring(0, 2) })
            }
            Frequency.MONTHLY -> when (val mode = spec.monthlyMode) {
                MonthlyMode.ByMonthDay -> set("BYMONTHDAY", newDate.dayOfMonth.toString())
                is MonthlyMode.ByNthWeekday -> {
                    val last = newDate.plusDays(7).month != newDate.month
                    val nth = if (mode.nth == -1 && last) -1 else (newDate.dayOfMonth - 1) / 7 + 1
                    set("BYDAY", "$nth${newDate.dayOfWeek.name.substring(0, 2)}")
                }
            }
            Frequency.YEARLY -> {
                set("BYMONTH", newDate.monthValue.toString())
                set("BYMONTHDAY", newDate.dayOfMonth.toString())
            }
            Frequency.DAILY -> Unit
        }
        if (touched) master.setProperty(rule.replaced(rule.params, joinParts(parts)))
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
                if (dropOverrides) for (override in parsed.overrides.values) if (override !== master) document.root.children.remove(override)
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
        while (iterator.hasNext() && steps++ < RuleIteration.MAX_STEPS) {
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

    // ---- links between the halves of a split ----

    fun addSibling(component: IcsComponent, otherUid: String) {
        val exists = component.properties("RELATED-TO").any {
            it.value.trim() == otherUid && it.paramValue("RELTYPE").equals("SIBLING", ignoreCase = true)
        }
        if (!exists) component.addProperty(IcsProperty("RELATED-TO", listOf(IcsParameter("RELTYPE", "SIBLING")), otherUid))
    }

    /** Attendees of a new series get RSVP=TRUE, as calendar-js does (6.7 step 4). */
    fun requestReplies(component: IcsComponent) {
        val attendees = component.properties("ATTENDEE")
        for (attendee in attendees) {
            val updated = attendee.withParam(IcsParameter("RSVP", "TRUE"))
            if (updated !== attendee) component.children[component.children.indexOf(attendee)] = updated
        }
    }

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
     * The document of a new object for [vevent]: the properties of the old calendar (without METHOD, which CalDAV
     * objects must not have), the VTIMEZONEs the event refers to, a generated one for a new device zone TZID, the event.
     */
    fun newObjectDocument(vevent: IcsComponent): IcsDocument {
        val root = IcsComponent("VCALENDAR")
        for (child in document.root.children) if (child is IcsProperty && child.name != "METHOD") root.children.add(child)
        val tzids = referencedTzids(vevent)
        for (vtimezone in document.root.components("VTIMEZONE")) {
            val id = vtimezone.property("TZID")?.value?.trim()?.trim('"')?.trim()
            if (id != null && id in tzids) root.children.add(vtimezone.deepCopy())
        }
        val result = IcsDocument(root)
        if (deviceZone.id in tzids && VTimeZoneReader.find(result, deviceZone.id) == null) {
            root.children.add(VTimeZoneBuilder.build(deviceZone, referenceYear ?: vevent.property("DTSTART")?.let { IcsDateTime.parseOrNull(it.value)?.let { v -> (v as? IcsDateTime.Zoned)?.dateTime?.year } } ?: LocalDate.now(ZoneOffset.UTC).year))
        }
        root.children.add(vevent)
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

        /** An end that is not after the start (timed), or an all-day end before the start. */
        fun endNotAfterStart(time: EventTime): Boolean =
            when (time) {
                is EventTime.Timed -> !time.end.isAfter(time.start)
                is EventTime.AllDay -> time.endInclusive.isBefore(time.start)
            }

        fun weekdayCode(day: DayOfWeek): String = day.name.substring(0, 2)
    }
}
