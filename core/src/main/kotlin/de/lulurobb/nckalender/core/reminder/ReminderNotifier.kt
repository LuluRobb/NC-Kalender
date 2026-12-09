package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.Instant

/**
 * A reminder that is due and has to be shown (8.4). Holds what the notification needs; the text is built
 * in `:platform`. [toString] hides the event content (SE-02).
 *
 * @property ref the occurrence the notification opens on tap (ER-04).
 * @property uid UID of the object, part of the stable notification id.
 * @property alarmKey key of the alarm (6.9), part of the stable notification id.
 * @property triggerAt the planned time of the reminder.
 * @property time start and end of the occurrence, for the notification text.
 */
class DueReminder(
    val ref: OccurrenceRef,
    val uid: String,
    val alarmKey: String,
    val triggerAt: Instant,
    val title: String,
    val location: String?,
    val time: EventTime,
) {
    override fun equals(other: Any?): Boolean =
        other is DueReminder && ref == other.ref && uid == other.uid && alarmKey == other.alarmKey &&
            triggerAt == other.triggerAt && title == other.title && location == other.location && time == other.time

    override fun hashCode(): Int = listOf(ref, uid, alarmKey, triggerAt, title, location, time).hashCode()

    override fun toString(): String = "DueReminder(object=${ref.objectId.value}, triggerAt=$triggerAt)"
}

/** Port that shows reminders as notifications (8.4). `:platform` implements it. */
interface ReminderNotifier {
    /** Shows the notification for [reminder]. Showing the same reminder again replaces its notification. */
    fun show(reminder: DueReminder)

    /**
     * Shows one summary notification for [count] further reminders that are not shown one by one (a delivery run shows at
     * most [ReminderService.MAX_INDIVIDUAL] reminders individually, for example after a long time with the phone off). The
     * text is "N weitere Erinnerungen"; it has no content of events and no tap target. The default does nothing, so existing
     * implementations keep working (they then show only the individual ones). Replacing an earlier summary is fine.
     */
    fun showSummary(count: Int) = Unit

    /** Removes all reminder notifications (logout, 8.9). */
    fun cancelAll()
}

/** Shows nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpReminderNotifier : ReminderNotifier {
    override fun show(reminder: DueReminder) = Unit

    override fun cancelAll() = Unit
}
