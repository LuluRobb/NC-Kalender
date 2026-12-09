package de.lulurobb.nckalender.core.intent

import de.lulurobb.nckalender.core.event.NewEventDefaults
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What "add to calendar" from another app asks for (IM-03, 10.1), as the new event form takes it. Everything is optional:
 * [start] and [end] null mean "as the plus button does" and "start plus the default duration" (ES-04), which
 * `EventService.fieldsForInsert` fills in. For an all-day event [start] and [end] are midnight of the first and of the
 * last day (inclusive), in the zone-free reading of a date.
 *
 * [toString] shows no event content (SE-02).
 */
data class InsertEventRequest(
    val title: String?,
    val description: String?,
    val location: String?,
    val start: LocalDateTime?,
    val end: LocalDateTime?,
    val allDay: Boolean,
    val recurrence: RecurrenceChoice,
) {
    override fun toString(): String = "InsertEventRequest(allDay=$allDay, hasStart=${start != null}, hasEnd=${end != null})"
}

/**
 * Maps the extras of the Android `ACTION_INSERT` / `ACTION_EDIT` intent for an event (IM-03, 10.1) to the fields of the new
 * event form. Pure Kotlin: the platform code copies the extras of the intent into a map and passes it in; nothing here
 * touches Android.
 *
 * | extra (key) | meaning |
 * |---|---|
 * | `title`, `description`, `eventLocation` | text, taken as it is (anything but text is ignored) |
 * | `beginTime`, `endTime` | milliseconds since the epoch, as a number or a number text |
 * | `allDay` | `true` (boolean, `"true"` or 1): the times are read as UTC dates, as the calendar storage of Android keeps them |
 * | `rrule` | an RRULE value; only taken if the form can show and write it (WH-07), otherwise the event does not repeat |
 *
 * Rules:
 * - a timed event: the times are shown in [deviceZone]; an `endTime` that is missing or not after the `beginTime` is left out,
 *   the form then uses the default duration (ES-04); a missing `beginTime` is left out, the form starts at the next full
 *   hour like the plus button (GE-08)
 * - an all-day event: `beginTime` gives the first day (the UTC date); an `endTime` at exactly midnight UTC is the exclusive end of
 *   the calendar storage (the last day is the day before), any other time of day names the last day itself; an end on or before the
 *   first day means one day
 * - the default reminder is not part of the mapping: the form gets it from `EventService` (ER-02, 8.7)
 *
 * Stateless, safe to share between threads.
 */
object InsertIntentMapper {
    const val EXTRA_TITLE = "title"
    const val EXTRA_DESCRIPTION = "description"
    const val EXTRA_LOCATION = "eventLocation"
    const val EXTRA_BEGIN_TIME = "beginTime"
    const val EXTRA_END_TIME = "endTime"
    const val EXTRA_ALL_DAY = "allDay"
    const val EXTRA_RRULE = "rrule"

    /**
     * @param extras the extras of the intent by key; unknown keys and values of an unexpected type are ignored
     * @param deviceZone the zone the user sees times in
     * @param now the current time, used for the default start when the rule needs a start (`BYMONTHDAY` of a monthly rule)
     */
    fun map(extras: Map<String, Any?>, deviceZone: ZoneId, now: Instant): InsertEventRequest {
        val title = text(extras[EXTRA_TITLE])
        val description = text(extras[EXTRA_DESCRIPTION])
        val location = text(extras[EXTRA_LOCATION])
        val begin = millis(extras[EXTRA_BEGIN_TIME])
        val finish = millis(extras[EXTRA_END_TIME])
        val allDay = flag(extras[EXTRA_ALL_DAY])
        val rrule = text(extras[EXTRA_RRULE])

        val start: LocalDateTime?
        val end: LocalDateTime?
        if (allDay) {
            val first = begin?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
            start = first?.atStartOfDay()
            end = if (first != null && finish != null) {
                val endInstant = Instant.ofEpochMilli(finish).atZone(ZoneOffset.UTC)
                val midnight = endInstant.toLocalTime().toNanoOfDay() == 0L
                val last = if (midnight) endInstant.toLocalDate().minusDays(1) else endInstant.toLocalDate()
                last.takeIf { it.isAfter(first) }?.atStartOfDay()
            } else {
                null
            }
        } else {
            start = begin?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), deviceZone) }
            end = if (begin != null && finish != null && finish > begin) LocalDateTime.ofInstant(Instant.ofEpochMilli(finish), deviceZone) else null
        }

        val reference = start ?: if (allDay) LocalDateTime.ofInstant(now, deviceZone).toLocalDate().atStartOfDay() else NewEventDefaults.nextFullHour(now, deviceZone)
        return InsertEventRequest(title, description, location, start, end, allDay, recurrence(rrule, reference, allDay, deviceZone))
    }

    private fun recurrence(rrule: String?, start: LocalDateTime, allDay: Boolean, zone: ZoneId): RecurrenceChoice {
        val rule = rrule?.trim()?.removePrefix("RRULE:")?.removePrefix("rrule:")?.trim().orEmpty()
        if (rule.isEmpty()) return RecurrenceChoice.None
        val value: IcsDateTime = if (allDay) IcsDateTime.Date(start.toLocalDate()) else IcsDateTime.Zoned(start, zone.id)
        val seriesStart = SeriesStart.of(value, if (allDay) null else zone, zone)
        val spec = RecurrenceCodec.parse(rule, seriesStart) ?: return RecurrenceChoice.None
        if (RecurrenceCodec.write(spec, seriesStart) is RecurrenceCodec.WriteResult.Refused) return RecurrenceChoice.None
        return RecurrenceChoice.Set(spec)
    }

    private fun text(value: Any?): String? =
        when (value) {
            is CharSequence -> value.toString().takeIf { it.isNotEmpty() }
            else -> null
        }

    private fun millis(value: Any?): Long? =
        when (value) {
            is Long -> value
            is Int -> value.toLong()
            is Number -> value.toLong()
            is CharSequence -> value.toString().trim().toLongOrNull()
            else -> null
        }

    private fun flag(value: Any?): Boolean =
        when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is CharSequence -> value.toString().trim().let { it.equals("true", ignoreCase = true) || it == "1" }
            else -> false
        }
}
