package de.lulurobb.nckalender.ical.alarm

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.value.IcsDuration
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.ZoneConversion
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.KeptTrigger
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** When a VALARM fires (RFC 5545 3.8.6.3). */
sealed interface AlarmTrigger {

    /**
     * An offset from the start (or, with [relatedToEnd], the end) of the event. Days and weeks of the offset
     * are calendar days, hours, minutes and seconds are exact time (6.9, m5): use [AlarmCodec.triggerInstant].
     */
    data class Relative(val offset: IcsDuration, val relatedToEnd: Boolean) : AlarmTrigger

    /** A fixed point in time (`TRIGGER;VALUE=DATE-TIME`). */
    data class Absolute(val at: Instant) : AlarmTrigger
}

/**
 * One VALARM as the app reads it (ER-01, ER-10, 6.9).
 *
 * @param component the VALARM node itself (identity; the editor removes exactly this node)
 * @param position index of the VALARM among the VALARMs of its parent component, starting at 0
 * @param key the alarm key (m7), see [AlarmCodec.keyOf]; equal to [ReminderSpec.Kept.key] for kept alarms
 * @param action the ACTION in upper case, empty if missing
 * @param trigger the parsed TRIGGER, null if missing or unreadable
 * @param repeatCount additional firings after the first (REPEAT); 0 if absent or invalid (no usable DURATION)
 * @param repeatInterval the DURATION between the firings, null if [repeatCount] is 0
 * @param spec the form view of this alarm (6.9)
 * @param acknowledgedAt the `ACKNOWLEDGED` time (RFC 9074): the alarm was dismissed elsewhere, so the reminder
 * planner skips every trigger time up to and including this instant; null if the alarm was not acknowledged
 *
 * Equality compares the content (position, key, action, trigger, repeat, spec, acknowledgement), not the node
 * [component], so two reads of the same alarm are equal.
 */
class AlarmInfo(
    val component: IcsComponent,
    val position: Int,
    val key: String,
    val action: String,
    val trigger: AlarmTrigger?,
    val repeatCount: Int,
    val repeatInterval: IcsDuration?,
    val spec: ReminderSpec,
    val acknowledgedAt: Instant? = null,
) {
    /** True if a firing at [trigger] was already dismissed elsewhere (`ACKNOWLEDGED`, RFC 9074). */
    fun isAcknowledged(trigger: Instant): Boolean = acknowledgedAt != null && !trigger.isAfter(acknowledgedAt)

    override fun equals(other: Any?): Boolean =
        other is AlarmInfo && position == other.position && key == other.key && action == other.action && trigger == other.trigger &&
            repeatCount == other.repeatCount && repeatInterval == other.repeatInterval && spec == other.spec && acknowledgedAt == other.acknowledgedAt

    override fun hashCode(): Int = 31 * key.hashCode() + position

    /** True for DISPLAY and AUDIO, the only kinds that fire a reminder on the phone (6.9, 14.1 Nr. 11). */
    val firesReminder: Boolean get() = action == "DISPLAY" || action == "AUDIO"

    /** The alarm key of the [index]-th firing: the plain key for the first one, `key.index` for repeats (m7). */
    fun keyForRepeat(index: Int): String = if (index <= 0) key else "$key.$index"

    override fun toString(): String = "AlarmInfo(position=$position, action=$action, spec=$spec)"
}

/**
 * Maps VALARM components to the form view and back (ER-01, ER-02, ER-10, ES-05, ES-06, docs/architektur.md 6.9).
 *
 * Reading never throws: an alarm that cannot be understood is kept as [ReminderSpec.Kept] (invisible if it
 * could not fire anyway). Writing produces DISPLAY alarms only (ER-10).
 *
 * Stateless, safe to share between threads.
 */
object AlarmCodec {

    /** Upper limit of REPEAT that is honoured; a larger value is clamped, so a hostile file cannot flood the planner. */
    const val MAX_REPEAT = 99

    /** Largest reminder offset (in minutes) that is shown as [ReminderSpec.BeforeStart]: ten years. */
    private const val MAX_BEFORE_MINUTES = 10L * 366 * 24 * 60

    /** Largest number of days before an all-day event that is shown as [ReminderSpec.AllDayAt]. */
    private const val MAX_DAYS_BEFORE = 3650L

    private const val SECONDS_PER_DAY = 86_400L

    // ---- reading ----

    /**
     * The alarms of one component (VEVENT or override), in document order.
     *
     * @param allDay whether the event the alarms belong to is an all-day event: all-day events map offsets to
     * [ReminderSpec.AllDayAt], others to [ReminderSpec.BeforeStart]
     * @param deviceZone zone for an absolute trigger written without `Z` (floating)
     * @param resolver resolves the TZID of an absolute trigger like every other TZID; without it a TZID that is no
     * IANA id falls back to the device zone
     * @param document the document with the VTIMEZONEs for [resolver]
     */
    fun read(
        owner: IcsComponent,
        allDay: Boolean,
        deviceZone: ZoneId,
        resolver: TimeZoneResolver? = null,
        document: IcsDocument? = null,
    ): List<AlarmInfo> {
        val alarms = owner.components("VALARM")
        val seen = HashMap<String, Int>()
        return alarms.mapIndexed { position, alarm ->
            val content = canonicalContent(alarm)
            val ordinal = seen.merge(content, 1, Int::plus)!! - 1
            readAlarm(alarm, position, ordinal, allDay, deviceZone, resolver, document)
        }
    }

    private fun readAlarm(
        alarm: IcsComponent,
        position: Int,
        ordinal: Int,
        allDay: Boolean,
        deviceZone: ZoneId,
        resolver: TimeZoneResolver?,
        document: IcsDocument?,
    ): AlarmInfo {
        val action = alarm.property("ACTION")?.value?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val trigger = readTrigger(alarm.property("TRIGGER"), deviceZone, resolver, document)
        val acknowledged = alarm.property("ACKNOWLEDGED")?.value?.let { IcsDateTime.parseOrNull(it) } as? IcsDateTime.Utc
        val interval = alarm.property("DURATION")?.value?.let { IcsDuration.parseOrNull(it) }?.takeIf { !it.isZero && !it.negative }
        val rawRepeat = alarm.property("REPEAT")?.value?.trim()?.toIntOrNull() ?: 0
        val repeat = if (interval != null && rawRepeat > 0) minOf(rawRepeat, MAX_REPEAT) else 0
        val key = keyOf(alarm, ordinal)
        val spec = specOf(action, trigger, repeat, allDay, key)
        return AlarmInfo(alarm, position, key, action, trigger, repeat, if (repeat > 0) interval else null, spec, acknowledged?.instant)
    }

    private fun readTrigger(property: IcsProperty?, deviceZone: ZoneId, resolver: TimeZoneResolver?, document: IcsDocument?): AlarmTrigger? {
        if (property == null) return null
        val valueType = property.paramValue("VALUE")?.trim()
        if (valueType.equals("DATE-TIME", ignoreCase = true)) {
            val parsed = IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")?.trim()) ?: return null
            val instant = when (parsed) {
                is IcsDateTime.Utc -> parsed.instant
                is IcsDateTime.Floating -> parsed.dateTime.atZone(deviceZone).toInstant()
                is IcsDateTime.Zoned -> {
                    if (resolver != null) {
                        ZoneConversion(resolver.resolve(parsed.tzid, document, parsed.dateTime.year, deviceZone)).instant(parsed.dateTime)
                    } else {
                        val zone = try {
                            ZoneId.of(parsed.tzid.trim().trim('"'))
                        } catch (_: DateTimeException) {
                            deviceZone
                        }
                        ZonedDateTime.ofLocal(parsed.dateTime, zone, null).toInstant()
                    }
                }
                is IcsDateTime.Date -> return null
            }
            return AlarmTrigger.Absolute(instant)
        }
        val duration = IcsDuration.parseOrNull(property.value) ?: return null
        val related = property.paramValue("RELATED")?.trim().equals("END", ignoreCase = true)
        return AlarmTrigger.Relative(duration, related)
    }

    private fun specOf(action: String, trigger: AlarmTrigger?, repeat: Int, allDay: Boolean, key: String): ReminderSpec {
        val fires = action == "DISPLAY" || action == "AUDIO"
        if (!fires || trigger == null) return ReminderSpec.Kept(key, visible = false)
        if (repeat > 0) return ReminderSpec.Kept(key, visible = true, keptTriggerOf(trigger))
        return when (trigger) {
            is AlarmTrigger.Absolute -> ReminderSpec.Absolute(trigger.at)
            is AlarmTrigger.Relative -> when {
                trigger.relatedToEnd -> null
                allDay -> allDayAt(trigger.offset)
                else -> beforeStart(trigger.offset)
            } ?: ReminderSpec.Kept(key, visible = true, keptTriggerOf(trigger))
        }
    }

    /** The description of [trigger] for a kept alarm; null if the offset does not fit into a long. */
    private fun keptTriggerOf(trigger: AlarmTrigger): KeptTrigger? = when (trigger) {
        is AlarmTrigger.Absolute -> KeptTrigger.Absolute(trigger.at)
        is AlarmTrigger.Relative -> try {
            val seconds = Math.addExact(Math.multiplyExact(trigger.offset.calendarDays, SECONDS_PER_DAY), trigger.offset.timeSeconds)
            KeptTrigger.Relative(if (trigger.offset.negative) -seconds else seconds, trigger.relatedToEnd)
        } catch (_: ArithmeticException) {
            null
        }
    }

    /** A timed event: zero or negative offset in whole minutes; null if the form cannot show it. */
    private fun beforeStart(offset: IcsDuration): ReminderSpec? {
        if (offset.isZero) return ReminderSpec.BeforeStart(0)
        if (!offset.negative || offset.timeSeconds % 60 != 0L) return null
        val minutes = offset.calendarDays * 1440 + offset.timeSeconds / 60
        return if (minutes in 1..MAX_BEFORE_MINUTES) ReminderSpec.BeforeStart(minutes.toInt()) else null
    }

    /**
     * An all-day event: the offset from 0:00 of the first day as local clock arithmetic (m5) gives a day before
     * the first day and a time of day; null if that is after the first day or has seconds.
     */
    private fun allDayAt(offset: IcsDuration): ReminderSpec? {
        val seconds = (offset.calendarDays * SECONDS_PER_DAY + offset.timeSeconds) * (if (offset.negative) -1 else 1)
        val daysBefore = -Math.floorDiv(seconds, SECONDS_PER_DAY)
        val secondOfDay = Math.floorMod(seconds, SECONDS_PER_DAY)
        if (daysBefore < 0 || daysBefore > MAX_DAYS_BEFORE || secondOfDay % 60 != 0L) return null
        return ReminderSpec.AllDayAt(daysBefore.toInt(), LocalTime.ofSecondOfDay(secondOfDay))
    }

    // ---- alarm key (m7) ----

    /** Properties that only record that an alarm was shown or dismissed; they must not change the key. */
    private fun isAcknowledgementMarker(name: String): Boolean =
        name == "ACKNOWLEDGED" || name == "X-MOZ-LASTACK" || name.startsWith("X-MOZ-SNOOZE-TIME") || name == "X-LAST-ACK"

    /** The content of a VALARM in a form that does not depend on folding, line order or parameter order. */
    private fun canonicalContent(alarm: IcsComponent): String =
        alarm.children.filterIsInstance<IcsProperty>().filter { !isAcknowledgementMarker(it.name) }.map { property ->
            buildString {
                append(property.name)
                for (param in property.params.sortedBy { it.name }) {
                    append(';').append(param.name).append('=').append(param.values.joinToString(","))
                }
                append(':').append(property.value)
            }
        }.sorted().joinToString("\n")

    /**
     * The alarm key of a VALARM (m7): a hash of its content and its [ordinal], the number of VALARMs of the same
     * component that come before it and have exactly the same content. Two identical VALARMs of one event get
     * different keys, and removing or reordering an unrelated alarm does not change the key of the others.
     *
     * Deviation from the wording "hash of the raw text plus position" (review AP-10a): the hashed content is the
     * unfolded properties with sorted parameters in sorted order, not the physical lines, so a server that re-folds
     * or reorders an unchanged alarm does not change its key; `ACKNOWLEDGED`, `X-MOZ-LASTACK` and similar markers
     * are left out, so dismissing an alarm in another client does not change it either. The key is the first 16 hex
     * characters of SHA-256 over `content + "\n#" + ordinal`; this form is pinned by a test, because a change would
     * re-key every stored alarm.
     */
    fun keyOf(alarm: IcsComponent, ordinal: Int): String {
        val text = canonicalContent(alarm) + "\n#" + ordinal
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    // ---- time arithmetic (m5) ----

    /**
     * The point in time of one firing of [alarm] for an occurrence with [time], or null if the alarm has no
     * usable trigger or the result leaves the supported range.
     *
     * Calendar days of the offset are counted in local time: for all-day events from the date in [deviceZone]
     * (so "the day before at 18:00" is right on the days of a DST change), for timed events in the zone of the
     * event (floating: [deviceZone]). Hours, minutes and seconds are exact time (6.9, m5).
     *
     * @param repeatIndex 0 for the first firing, n for the n-th repetition (REPEAT, at most [AlarmInfo.repeatCount])
     */
    fun triggerInstant(alarm: AlarmInfo, time: EventTime, deviceZone: ZoneId, repeatIndex: Int = 0): Instant? {
        val trigger = alarm.trigger ?: return null
        if (repeatIndex < 0 || repeatIndex > alarm.repeatCount) return null
        val interval = alarm.repeatInterval
        try {
            return when (trigger) {
                is AlarmTrigger.Absolute -> {
                    var instant = trigger.at
                    repeat(repeatIndex) { instant = interval!!.addTo(instant) }
                    instant
                }
                is AlarmTrigger.Relative -> when (time) {
                    is EventTime.AllDay -> {
                        val anchor = if (trigger.relatedToEnd) {
                            time.endInclusive.plusDays(1).atStartOfDay()
                        } else {
                            time.start.atStartOfDay()
                        }
                        var local = trigger.offset.addTo(anchor)
                        repeat(repeatIndex) { local = interval!!.addTo(local) }
                        ZonedDateTime.ofLocal(local, deviceZone, null).toInstant()
                    }
                    is EventTime.Timed -> {
                        val zone = zoneOf(time.zoneId, deviceZone)
                        val anchor = ZonedDateTime.ofInstant(if (trigger.relatedToEnd) time.end else time.start, zone)
                        var result = trigger.offset.addTo(anchor)
                        repeat(repeatIndex) { result = interval!!.addTo(result) }
                        result.toInstant()
                    }
                }
            }
        } catch (_: DateTimeException) {
            return null
        } catch (_: ArithmeticException) {
            return null
        }
    }

    private fun zoneOf(zoneId: String?, deviceZone: ZoneId): ZoneId =
        if (zoneId == null) {
            deviceZone
        } else {
            try {
                ZoneId.of(zoneId)
            } catch (_: DateTimeException) {
                deviceZone
            }
        }

    // ---- writing ----

    /**
     * A new VALARM for [spec] (ER-10: always `ACTION:DISPLAY` with `DESCRIPTION:Reminder`), or null for
     * [ReminderSpec.Kept], which cannot be created (it exists in the text already).
     *
     * @throws IllegalArgumentException for a negative number of minutes or days
     */
    fun build(spec: ReminderSpec): IcsComponent? {
        val trigger = when (spec) {
            is ReminderSpec.BeforeStart -> {
                require(spec.minutes >= 0) { "Negative reminder" }
                IcsProperty("TRIGGER", value = beforeStartDuration(spec.minutes).format())
            }
            is ReminderSpec.AllDayAt -> {
                require(spec.daysBefore >= 0) { "Negative days before" }
                val seconds = -spec.daysBefore.toLong() * SECONDS_PER_DAY + spec.time.toSecondOfDay()
                IcsProperty("TRIGGER", value = IcsDuration.ofSeconds(seconds).format())
            }
            is ReminderSpec.Absolute ->
                IcsProperty("TRIGGER", listOf(IcsParameter("VALUE", "DATE-TIME")), IcsDateTime.Utc(spec.at).format())
            is ReminderSpec.Kept -> return null
        }
        val alarm = IcsComponent("VALARM")
        alarm.addProperty(IcsProperty("ACTION", value = "DISPLAY"))
        alarm.addProperty(IcsProperty("DESCRIPTION", value = "Reminder"))
        alarm.addProperty(trigger)
        return alarm
    }

    /** `PT0S`, `-PT5M`, `-PT1H`, `-P1D` (6.9): whole days as days, whole hours as hours, else minutes. */
    private fun beforeStartDuration(minutes: Int): IcsDuration =
        when {
            minutes == 0 -> IcsDuration.ZERO
            minutes % 1440 == 0 -> IcsDuration(negative = true, days = (minutes / 1440).toLong())
            minutes % 60 == 0 -> IcsDuration(negative = true, hours = (minutes / 60).toLong())
            else -> IcsDuration(negative = true, minutes = minutes.toLong())
        }

    // ---- defaults from the settings (ER-02, ES-05, ES-06) ----

    /** The reminder a timed event gets by default (ES-05), null for "none". */
    fun defaultFor(setting: DefaultTimedReminder): ReminderSpec? =
        when (setting) {
            DefaultTimedReminder.NONE -> null
            DefaultTimedReminder.AT_START -> ReminderSpec.BeforeStart(0)
            DefaultTimedReminder.MINUTES_5 -> ReminderSpec.BeforeStart(5)
            DefaultTimedReminder.MINUTES_10 -> ReminderSpec.BeforeStart(10)
            DefaultTimedReminder.MINUTES_15 -> ReminderSpec.BeforeStart(15)
            DefaultTimedReminder.MINUTES_30 -> ReminderSpec.BeforeStart(30)
            DefaultTimedReminder.HOUR_1 -> ReminderSpec.BeforeStart(60)
            DefaultTimedReminder.DAY_1 -> ReminderSpec.BeforeStart(1440)
        }

    /** The reminder an all-day event gets by default (ES-06), null for "none". */
    fun defaultFor(setting: DefaultAllDayReminder): ReminderSpec? =
        when (setting) {
            DefaultAllDayReminder.NONE -> null
            DefaultAllDayReminder.SAME_DAY_9 -> ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))
            DefaultAllDayReminder.DAY_BEFORE_9 -> ReminderSpec.AllDayAt(1, LocalTime.of(9, 0))
            DefaultAllDayReminder.DAY_BEFORE_18 -> ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))
        }
}
