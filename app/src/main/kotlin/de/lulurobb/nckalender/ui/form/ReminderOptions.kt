package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import java.time.LocalTime

/**
 * What the form offers as reminders (ER-01, ER-02, ES-05, ES-06). Pure functions, so the rules are tested without a
 * screen.
 */
object ReminderOptions {

    private val MORNING = LocalTime.of(9, 0)
    private val EVENING = LocalTime.of(18, 0)

    /** The offered minutes before the start of a timed event: the ES-05 values plus 2 hours and 1 week (dummy `remPresets`). */
    private val TIMED_MINUTES = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 10080)

    /** The offered all-day reminders: days before and the hour: the ES-06 values plus 2 days and 1 week (dummy `remPresets`). */
    private val ALL_DAY = listOf(0 to MORNING, 1 to MORNING, 1 to EVENING, 2 to MORNING, 7 to MORNING)

    /** The reminders the "+ Erinnerung" sheet offers for a timed or all-day event, in this order. */
    fun presets(allDay: Boolean): List<ReminderSpec> =
        if (allDay) ALL_DAY.map { (days, time) -> ReminderSpec.AllDayAt(days, time) } else TIMED_MINUTES.map { ReminderSpec.BeforeStart(it) }

    /** The presets that are not in [present] yet. Reminders of the other kind (timed or all-day) are never offered. */
    fun available(allDay: Boolean, present: List<ReminderSpec>): List<ReminderSpec> = presets(allDay).filter { it !in present }

    /** The default reminder of a new event from the settings (ER-02): ES-05 for timed events, ES-06 for all-day events. */
    fun defaults(settings: AppSettings, allDay: Boolean): List<ReminderSpec> = if (allDay) {
        when (settings.defaultAllDayReminder) {
            DefaultAllDayReminder.NONE -> emptyList()
            DefaultAllDayReminder.SAME_DAY_9 -> listOf(ReminderSpec.AllDayAt(0, MORNING))
            DefaultAllDayReminder.DAY_BEFORE_9 -> listOf(ReminderSpec.AllDayAt(1, MORNING))
            DefaultAllDayReminder.DAY_BEFORE_18 -> listOf(ReminderSpec.AllDayAt(1, EVENING))
        }
    } else {
        when (settings.defaultTimedReminder) {
            DefaultTimedReminder.NONE -> emptyList()
            DefaultTimedReminder.AT_START -> listOf(ReminderSpec.BeforeStart(0))
            DefaultTimedReminder.MINUTES_5 -> listOf(ReminderSpec.BeforeStart(5))
            DefaultTimedReminder.MINUTES_10 -> listOf(ReminderSpec.BeforeStart(10))
            DefaultTimedReminder.MINUTES_15 -> listOf(ReminderSpec.BeforeStart(15))
            DefaultTimedReminder.MINUTES_30 -> listOf(ReminderSpec.BeforeStart(30))
            DefaultTimedReminder.HOUR_1 -> listOf(ReminderSpec.BeforeStart(60))
            DefaultTimedReminder.DAY_1 -> listOf(ReminderSpec.BeforeStart(1440))
        }
    }

    /**
     * Whether [spec] belongs to a timed or an all-day event. A fixed point in time and an alarm the form cannot edit fit
     * both: they are kept when the event changes kind.
     */
    fun fits(spec: ReminderSpec, allDay: Boolean): Boolean = when (spec) {
        is ReminderSpec.BeforeStart -> !allDay
        is ReminderSpec.AllDayAt -> allDay
        is ReminderSpec.Absolute, is ReminderSpec.Kept -> true
    }

    /**
     * [spec] as the nearest reminder of the right kind (like the service when it creates an event): minutes before the start become
     * whole days before at 09:00, days before become that many days of minutes. Other reminders stay as they are.
     */
    fun fit(spec: ReminderSpec, allDay: Boolean): ReminderSpec = when {
        spec is ReminderSpec.BeforeStart && allDay -> ReminderSpec.AllDayAt(spec.minutes / MINUTES_PER_DAY, MORNING)
        spec is ReminderSpec.AllDayAt && !allDay -> ReminderSpec.BeforeStart(spec.daysBefore * MINUTES_PER_DAY)
        else -> spec
    }

    private const val MINUTES_PER_DAY = 1440

    /** Whether the form shows [spec] as a chip: alarms kept silently (`Kept` with `visible` false) stay out of sight (14.1 Nr. 11). */
    fun isShown(spec: ReminderSpec): Boolean = spec !is ReminderSpec.Kept || spec.visible
}
