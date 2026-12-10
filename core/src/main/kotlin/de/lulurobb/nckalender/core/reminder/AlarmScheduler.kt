package de.lulurobb.nckalender.core.reminder

import java.time.Instant

/**
 * Port to the alarm of the system (8.3). There is only ever one alarm: the next trigger (ER-03).
 * `:platform` implements it with AlarmManager.
 */
interface AlarmScheduler {
    /** Sets the one alarm to [at]; null cancels it. A call replaces the earlier alarm. */
    fun scheduleNext(at: Instant?)

    /** True if the system allows exact alarms (8.3, 8.6). */
    fun exactAllowed(): Boolean
}

/** Schedules nothing and reports exact alarms as allowed. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpAlarmScheduler : AlarmScheduler {
    override fun scheduleNext(at: Instant?) = Unit

    override fun exactAllowed(): Boolean = true
}
