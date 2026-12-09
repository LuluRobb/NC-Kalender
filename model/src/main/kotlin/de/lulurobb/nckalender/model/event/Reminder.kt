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
     * false = kept silently (EMAIL and others). [trigger] says when it fires, so the app can describe it;
     * null if unknown (or not needed for a silent alarm).
     */
    data class Kept(val key: String, val visible: Boolean, val trigger: KeptTrigger? = null) : ReminderSpec
}

/** When a [ReminderSpec.Kept] alarm fires, in a form the app can print. */
sealed interface KeptTrigger {
    /**
     * An offset from the start of the event, or from its end with [relatedToEnd]. [offsetSeconds] is signed:
     * negative = before, positive = after, days counted as 86400 seconds (for the text only).
     */
    data class Relative(val offsetSeconds: Long, val relatedToEnd: Boolean) : KeptTrigger

    /** A fixed point in time. */
    data class Absolute(val at: Instant) : KeptTrigger
}
