package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.notify.OpenOccurrenceRequest
import de.lulurobb.nckalender.wiring.openOccurrenceRef
import java.time.LocalDate

/**
 * Where a tap on a widget leads (WI-04). The widgets start `MainActivity` with an explicit component and one of these
 * actions; the activity reads them again with [widgetTargetOf]. Pure (action and extras as plain values), so the contract
 * is tested on the JVM; `WidgetIntents` puts them into a real `Intent`.
 *
 * - [Occurrence]: the detail of an event. Same action and extras as the reminder notification (ER-04, `NotificationContract`);
 *   the UID extra is empty because the app finds the event by object id and recurrence key.
 * - [Day]: the day view of a date, `ACTION_OPEN_DAY` with the epoch day in `EXTRA_EPOCH_DAY` (a `Long`).
 * - [Month]: the month view with that date selected, `ACTION_OPEN_MONTH` with the epoch day.
 */
sealed interface WidgetTarget {
    data class Occurrence(val ref: OccurrenceRef) : WidgetTarget
    data class Day(val date: LocalDate) : WidgetTarget
    data class Month(val date: LocalDate) : WidgetTarget

    /** The intent action of this target. */
    val action: String
        get() = when (this) {
            is Occurrence -> NotificationContract.ACTION_OPEN_OCCURRENCE
            is Day -> WidgetContract.ACTION_OPEN_DAY
            is Month -> WidgetContract.ACTION_OPEN_MONTH
        }

    /** The extras of the intent, by name. */
    val extras: Map<String, Any>
        get() = when (this) {
            is Occurrence -> OpenOccurrenceRequest(ref.objectId.value, "", ref.recurrenceKey).toExtras()
            is Day -> mapOf(WidgetContract.EXTRA_EPOCH_DAY to date.toEpochDay())
            is Month -> mapOf(WidgetContract.EXTRA_EPOCH_DAY to date.toEpochDay())
        }
}

/** Names of the widget intents (WI-04). */
object WidgetContract {
    const val ACTION_OPEN_DAY = "de.lulurobb.nckalender.OPEN_DAY"
    const val ACTION_OPEN_MONTH = "de.lulurobb.nckalender.OPEN_MONTH"
    const val EXTRA_EPOCH_DAY = "de.lulurobb.nckalender.extra.EPOCH_DAY"

    /** Earliest and latest epoch day taken from an intent (years 1900 to 2200): the extra comes from outside and is checked. */
    private val RANGE = LocalDate.of(1900, 1, 1).toEpochDay()..LocalDate.of(2200, 12, 31).toEpochDay()

    /** The date of [EXTRA_EPOCH_DAY], null if missing, of another type or out of range. */
    fun dateOf(get: (String) -> Any?): LocalDate? {
        val epochDay = get(EXTRA_EPOCH_DAY) as? Long ?: return null
        return if (epochDay in RANGE) LocalDate.ofEpochDay(epochDay) else null
    }
}

/** The target an intent asks for, or null for any other intent or an unreadable extra. [get] reads one extra by name. */
fun widgetTargetOf(action: String?, get: (String) -> Any?): WidgetTarget? = when (action) {
    NotificationContract.ACTION_OPEN_OCCURRENCE -> openOccurrenceRef(action, get)?.let { WidgetTarget.Occurrence(it) }
    WidgetContract.ACTION_OPEN_DAY -> WidgetContract.dateOf(get)?.let { WidgetTarget.Day(it) }
    WidgetContract.ACTION_OPEN_MONTH -> WidgetContract.dateOf(get)?.let { WidgetTarget.Month(it) }
    else -> null
}
