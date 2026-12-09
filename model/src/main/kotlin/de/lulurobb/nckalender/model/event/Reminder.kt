package de.lulurobb.nckalender.model.event

import java.time.Instant
import java.time.LocalTime

/**
 * A reminder as the event form edits it (ER-01, ER-10). It maps to a VALARM of the event;
 * nothing is stored locally (ER-11).
 */
sealed interface ReminderSpec {
    /** Minutes before the start of a timed event; 0 = at start (ES-05). */
    data class BeforeStart(val minutes: Int) : ReminderSpec

    /** All-day event: [daysBefore] days before the first day at [time] local time (ES-06). */
    data class AllDayAt(val daysBefore: Int, val time: LocalTime) : ReminderSpec

    /** A fixed point in time. */
    data class Absolute(val at: Instant) : ReminderSpec

    /**
     * A VALARM the form cannot edit, kept unchanged. [key] = alarm key in the source.
     * [visible] = DISPLAY or AUDIO alarm shown as a removable chip ("Benutzerdefinierte Erinnerung");
     * false = kept silently (EMAIL and others).
     */
    data class Kept(val key: String, val visible: Boolean) : ReminderSpec
}
