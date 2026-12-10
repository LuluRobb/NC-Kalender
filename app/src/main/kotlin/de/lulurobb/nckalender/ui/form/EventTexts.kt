package de.lulurobb.nckalender.ui.form

import android.content.res.Resources
import androidx.annotation.ArrayRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.KeptTrigger
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.ui.common.AppLocale
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Where the texts of the event screens come from. The composables use [ResourceTextSource]; the unit tests read the
 * same `strings_event.xml` from the repository, so the text logic below is tested with the real German texts and no
 * Android runtime (9.1: pure state holders, texts through resources).
 */
interface TextSource {
    fun string(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String

    fun array(@ArrayRes id: Int): List<String>
}

/** [TextSource] on Android resources. */
class ResourceTextSource(private val resources: Resources) : TextSource {
    override fun string(id: Int, vararg args: Any): String = resources.getString(id, *args)

    override fun plural(id: Int, count: Int, vararg args: Any): String = resources.getQuantityString(id, count, *args)

    override fun array(id: Int): List<String> = resources.getStringArray(id).toList()
}

/** The [TextSource] of the current configuration (the language or font scale can change while the screen is shown). */
@Composable
fun rememberTextSource(): TextSource {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { ResourceTextSource(context.resources) }
}

/**
 * Dates and times as the event screens print them (DESIGN 6.8, 6.9): "Mi., 9. Dez." (with the year when it is not the
 * current one), "Mittwoch, 9. Dezember 2026", "9. Dez. 2026" and clock times as "09:00".
 */
class DateTexts(private val source: TextSource) {
    private val weekdaysShort by lazy { source.array(R.array.event_weekdays_short) }
    private val weekdaysCircle by lazy { source.array(R.array.event_weekdays_circle) }
    private val weekdaysLong by lazy { source.array(R.array.event_weekdays_long) }
    private val monthsShort by lazy { source.array(R.array.event_months_short) }
    private val monthsLong by lazy { source.array(R.array.event_months_long) }

    fun weekdayShort(day: DayOfWeek): String = weekdaysShort[day.value - 1]

    /** Two letters for the weekday circles of the recurrence screen. */
    fun weekdayCircle(day: DayOfWeek): String = weekdaysCircle[day.value - 1]

    fun weekdayLong(day: DayOfWeek): String = weekdaysLong[day.value - 1]

    fun monthShort(month: Int): String = monthsShort[month - 1]

    fun monthLong(month: Int): String = monthsLong[month - 1]

    /** "Mi., 9. Dez." and, when [date] is not in the year of [today], "Mi., 9. Dez. 2027" (the form pills). */
    fun pillDate(date: LocalDate, today: LocalDate): String =
        if (date.year == today.year) shortDate(date) else shortDateWithYear(date)

    fun shortDate(date: LocalDate): String =
        source.string(R.string.event_date_short, weekdayShort(date.dayOfWeek), date.dayOfMonth, monthShort(date.monthValue))

    fun shortDateWithYear(date: LocalDate): String = source.string(
        R.string.event_date_short_year,
        weekdayShort(date.dayOfWeek),
        date.dayOfMonth,
        monthShort(date.monthValue),
        date.year,
    )

    /** "Mittwoch, 9. Dezember 2026" (the first line of the detail view). */
    fun longDate(date: LocalDate): String = source.string(
        R.string.event_date_long,
        weekdayLong(date.dayOfWeek),
        date.dayOfMonth,
        monthLong(date.monthValue),
        date.year,
    )

    /** "9. Dez. 2026" (the end date of a recurrence). */
    fun numericDate(date: LocalDate): String =
        source.string(R.string.event_date_numeric, date.dayOfMonth, monthShort(date.monthValue), date.year)

    fun clock(time: LocalTime): String = AppLocale.clock(time)
}

/**
 * The text of a reminder chip or row (ER-01, ER-10): "15 Minuten vorher", "1 Tag vorher", "Am Vortag um 18 Uhr",
 * "Benutzerdefinierte Erinnerung" for an alarm the form cannot edit. A fixed point in time is shown in the time
 * zone [zone] (the device zone).
 */
class ReminderTexts(private val source: TextSource, private val dates: DateTexts, private val zone: () -> ZoneId) {

    fun text(spec: ReminderSpec): String = when (spec) {
        is ReminderSpec.BeforeStart -> beforeStart(spec.minutes)
        is ReminderSpec.AllDayAt -> allDayAt(spec.daysBefore, spec.time)
        is ReminderSpec.Absolute -> absolute(spec.at)
        is ReminderSpec.Kept -> kept(spec.trigger)
    }

    private fun beforeStart(minutes: Int): String = when {
        minutes <= 0 -> source.string(R.string.rem_at_start)
        minutes % MINUTES_PER_WEEK == 0 -> source.plural(R.plurals.rem_weeks_before, minutes / MINUTES_PER_WEEK, minutes / MINUTES_PER_WEEK)
        minutes % MINUTES_PER_DAY == 0 -> source.plural(R.plurals.rem_days_before, minutes / MINUTES_PER_DAY, minutes / MINUTES_PER_DAY)
        minutes % MINUTES_PER_HOUR == 0 -> source.plural(R.plurals.rem_hours_before, minutes / MINUTES_PER_HOUR, minutes / MINUTES_PER_HOUR)
        else -> source.plural(R.plurals.rem_minutes_before, minutes, minutes)
    }

    private fun allDayAt(daysBefore: Int, time: LocalTime): String {
        val clock = clockWords(time)
        return when {
            daysBefore <= 0 -> source.string(R.string.rem_all_day_same, clock)
            daysBefore == 1 -> source.string(R.string.rem_all_day_previous, clock)
            daysBefore % DAYS_PER_WEEK == 0 ->
                source.plural(R.plurals.rem_all_day_weeks_before, daysBefore / DAYS_PER_WEEK, daysBefore / DAYS_PER_WEEK, clock)
            else -> source.plural(R.plurals.rem_all_day_days_before, daysBefore, daysBefore, clock)
        }
    }

    /** "9 Uhr" or "9:30 Uhr"; in English the clock text of the device ("9:00 AM" or "09:00"). */
    private fun clockWords(time: LocalTime): String =
        if (AppLocale.isEnglish) AppLocale.clock(time)
        else if (time.minute == 0) source.string(R.string.rem_clock_hour, time.hour) else source.string(R.string.rem_clock_minute, time.hour, time.minute)

    /** The description of an alarm the form cannot edit; "Benutzerdefinierte Erinnerung" if its trigger is not known. */
    private fun kept(trigger: KeptTrigger?): String = when (trigger) {
        null -> source.string(R.string.rem_custom)
        is KeptTrigger.Absolute -> absolute(trigger.at)
        is KeptTrigger.Relative -> keptRelative(trigger.offsetSeconds, trigger.relatedToEnd)
    }

    private fun keptRelative(offsetSeconds: Long, relatedToEnd: Boolean): String {
        if (offsetSeconds == 0L) return source.string(if (relatedToEnd) R.string.rem_kept_at_end else R.string.rem_at_start)
        val duration = duration(Math.abs(offsetSeconds))
        val id = when {
            offsetSeconds < 0 && relatedToEnd -> R.string.rem_kept_before_end
            offsetSeconds < 0 -> R.string.rem_kept_before
            relatedToEnd -> R.string.rem_kept_after_end
            else -> R.string.rem_kept_after_start
        }
        return source.string(id, duration)
    }

    /** "1 Tag 2 Stunden", "3 Stunden 30 Minuten": the non-zero units, largest first. */
    private fun duration(totalSeconds: Long): String {
        val days = totalSeconds / SECONDS_PER_DAY
        val hours = totalSeconds % SECONDS_PER_DAY / SECONDS_PER_HOUR
        val minutes = totalSeconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        return listOf(
            R.plurals.rem_unit_days to days, R.plurals.rem_unit_hours to hours,
            R.plurals.rem_unit_minutes to minutes, R.plurals.rem_unit_seconds to seconds,
        ).filter { it.second > 0 }.joinToString(" ") { (id, n) ->
            // A count beyond Int is far outside any real alarm; it is capped for the plural lookup.
            val count = minOf(n, Int.MAX_VALUE.toLong()).toInt()
            source.plural(id, count, count)
        }
    }

    private fun absolute(at: Instant): String {
        val local = at.atZone(zone())
        return source.string(R.string.rem_absolute, dates.numericDate(local.toLocalDate()), dates.clock(local.toLocalTime()))
    }

    private companion object {
        const val MINUTES_PER_HOUR = 60
        const val MINUTES_PER_DAY = 1440
        const val MINUTES_PER_WEEK = 10080
        const val DAYS_PER_WEEK = 7
        const val SECONDS_PER_MINUTE = 60L
        const val SECONDS_PER_HOUR = 3600L
        const val SECONDS_PER_DAY = 86_400L
    }
}

/** All the text helpers of the form, the recurrence screen and the reminder sheet in one place. */
class EventTexts(val dates: DateTexts, val reminders: ReminderTexts, val recurrence: RecurrenceTexts)

/** The [EventTexts] for the current configuration; [zone] is the device zone (fixed times in the gallery). */
@Composable
fun rememberEventTexts(zone: () -> ZoneId = { ZoneId.systemDefault() }): EventTexts {
    val source = rememberTextSource()
    return remember(source, zone) {
        val dates = DateTexts(source)
        EventTexts(dates, ReminderTexts(source, dates, zone), RecurrenceTexts(source, dates))
    }
}
