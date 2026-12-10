package de.lulurobb.nckalender.store

/**
 * Key of a delivered reminder in `fired_reminder.fire_key` (ER-03, 5.2): `uid|recurrence_key|alarm_key|trigger_utc`.
 *
 * The queries `nextTrigger` and `selectDue` build the same text in SQL to skip reminders that were delivered already,
 * so everything that writes `fired_reminder` must use this function.
 */
fun fireKey(uid: String, recurrenceKey: String, alarmKey: String, triggerUtc: Long): String =
    "$uid|$recurrenceKey|$alarmKey|$triggerUtc"
