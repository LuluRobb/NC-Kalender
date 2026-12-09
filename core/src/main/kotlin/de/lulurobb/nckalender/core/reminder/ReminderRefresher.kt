package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.model.ObjectId

/**
 * Internal hook (8.9): sync and event service tell it that reminders may have changed, without knowing how
 * they are planned. The real implementation (AP-16) rebuilds the reminder rows of the objects and calls
 * `deliverDueAndSchedule(now)`.
 *
 * The calls are cheap and may come from inside a database transaction: implementations must not block on
 * the network and must not start a nested long transaction of their own.
 */
interface ReminderRefresher {
    /** The raw text or the state (tombstone) of these objects changed. */
    fun objectsChanged(ids: Collection<ObjectId>)

    /**
     * Something changed that all reminders depend on: a calendar was shown or hidden (ER-06), the zone or
     * the expansion window changed (5.3, ER-05). The implementation re-plans as far as needed.
     */
    fun allChanged()
}

/** Does nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpReminderRefresher : ReminderRefresher {
    override fun objectsChanged(ids: Collection<ObjectId>) = Unit

    override fun allChanged() = Unit
}
