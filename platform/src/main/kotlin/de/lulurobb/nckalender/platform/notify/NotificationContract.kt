package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.core.reminder.DueReminder

/**
 * The contract between the reminder notification and the app (ER-04, 8.4). Tapping a notification starts the app's
 * launcher activity (explicit component, `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_SINGLE_TOP`) with
 *
 * - action [ACTION_OPEN_OCCURRENCE],
 * - extra [EXTRA_OBJECT_ID] (`Long`): the local object id,
 * - extra [EXTRA_UID] (`String`): the UID of the object,
 * - extra [EXTRA_RECURRENCE_KEY] (`String`, empty for single events): the occurrence within a series.
 *
 * The activity reads them with [OpenOccurrenceRequest.fromExtras] in `onCreate` and `onNewIntent` (the launch mode is
 * single top, so a running activity gets `onNewIntent`) and
 * opens the detail of exactly that occurrence. If the object (id or UID) is gone it shows "Termin nicht mehr vorhanden".
 * The values are no secrets, but they are not logged either.
 */
object NotificationContract {
    const val ACTION_OPEN_OCCURRENCE = "de.lulurobb.nckalender.OPEN_OCCURRENCE"
    const val EXTRA_OBJECT_ID = "de.lulurobb.nckalender.extra.OBJECT_ID"
    const val EXTRA_UID = "de.lulurobb.nckalender.extra.UID"
    const val EXTRA_RECURRENCE_KEY = "de.lulurobb.nckalender.extra.RECURRENCE_KEY"

    /** Id of the reminder notification channel. */
    const val CHANNEL_REMINDERS = "reminders"

    /** Id of the channel of the change notifications in shared calendars (ER-08), default importance. */
    const val CHANNEL_CHANGES = "changes"

    /**
     * Tap on the notification of a deleted event (ER-08): the day view of the date in [EXTRA_EPOCH_DAY] (a `Long`). Same action
     * and extra as the widget contract (`WidgetContract` in `:app`), which reads it; `:platform` cannot see `:app`.
     */
    const val ACTION_OPEN_DAY = "de.lulurobb.nckalender.OPEN_DAY"
    const val EXTRA_EPOCH_DAY = "de.lulurobb.nckalender.extra.EPOCH_DAY"
}

/** What a tap on a reminder notification asks the app to open (see [NotificationContract]). */
data class OpenOccurrenceRequest(val objectId: Long, val uid: String, val recurrenceKey: String) {

    /** The extras of the intent, by their names in [NotificationContract]. */
    fun toExtras(): Map<String, Any> = mapOf(
        NotificationContract.EXTRA_OBJECT_ID to objectId,
        NotificationContract.EXTRA_UID to uid,
        NotificationContract.EXTRA_RECURRENCE_KEY to recurrenceKey,
    )

    companion object {
        /** Reads the extras with [get] (for example `intent.extras::get`); null if one is missing or has the wrong type. */
        fun fromExtras(get: (String) -> Any?): OpenOccurrenceRequest? {
            val objectId = get(NotificationContract.EXTRA_OBJECT_ID) as? Long ?: return null
            val uid = get(NotificationContract.EXTRA_UID) as? String ?: return null
            val recurrenceKey = get(NotificationContract.EXTRA_RECURRENCE_KEY) as? String ?: return null
            return OpenOccurrenceRequest(objectId, uid, recurrenceKey)
        }

        /** The request for [reminder]. */
        fun of(reminder: DueReminder): OpenOccurrenceRequest =
            OpenOccurrenceRequest(reminder.ref.objectId.value, reminder.uid, reminder.ref.recurrenceKey)
    }
}

/** Notification identity (8.4). */
object NotificationIds {
    /**
     * The tag of the notification of one reminder: the full fire key. Together with [of] it identifies the notification,
     * so two different reminders can never replace each other, even if their hashes collide.
     */
    fun tag(uid: String, recurrenceKey: String, alarmKey: String): String = "$uid\u0000$recurrenceKey\u0000$alarmKey"

    /**
     * The id of the notification of one reminder: a stable hash of UID, recurrence key and alarm key. The same reminder
     * always gets the same id, so showing it again replaces the notification. `String.hashCode` is specified, so the id
     * is the same in every process.
     */
    fun of(uid: String, recurrenceKey: String, alarmKey: String): Int = tag(uid, recurrenceKey, alarmKey).hashCode()
}
