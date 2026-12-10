package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.model.ObjectId

/**
 * Internal hook (8.9): sync and event service tell it that reminders may have changed, without knowing how
 * they are planned. The real implementation (AP-16) rebuilds the reminder rows of the objects and calls
 * `deliverDueAndSchedule(now)`.
 *
 * **Contract (AP-16 review):** callers call it only **after** their transaction has committed, never from inside one:
 * the implementation delivers notifications and sets the system alarm, which cannot be rolled back, and it may wait for a
 * lock that another thread holds while it writes to the database. The rows themselves are written inside the write
 * transaction by the planner, which the wiring always chains as the `ObjectWriteListener` of the `LocalStore`
 * (`chainListeners(materializer, planner)`); these calls only deliver what is due and move the alarm (and repair what a
 * missing listener or a crash left undone). Implementations must not block on the network.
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
