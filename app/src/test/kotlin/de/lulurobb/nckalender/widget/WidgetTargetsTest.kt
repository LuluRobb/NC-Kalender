package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.platform.notify.NotificationContract
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The tap contract of the widgets (WI-04): what goes into the intent comes out again, anything else opens nothing. */
class WidgetTargetsTest {

    private fun roundTrip(target: WidgetTarget): WidgetTarget? = widgetTargetOf(target.action, target.extras::get)

    @Test
    fun `an event target survives the intent and uses the notification contract`() {
        val target = WidgetTarget.Occurrence(OccurrenceRef(ObjectId(42), "20261209T100000Z"))
        assertEquals(NotificationContract.ACTION_OPEN_OCCURRENCE, target.action)
        assertEquals(target, roundTrip(target))
    }

    @Test
    fun `a day target survives the intent`() {
        val target = WidgetTarget.Day(LocalDate.of(2026, 12, 24))
        assertEquals(WidgetContract.ACTION_OPEN_DAY, target.action)
        assertEquals(target, roundTrip(target))
    }

    @Test
    fun `a month target survives the intent`() {
        val target = WidgetTarget.Month(LocalDate.of(2027, 1, 1))
        assertEquals(WidgetContract.ACTION_OPEN_MONTH, target.action)
        assertEquals(target, roundTrip(target))
    }

    @Test
    fun `other actions, missing and malformed extras open nothing`() {
        val day = WidgetTarget.Day(LocalDate.of(2026, 12, 24))
        assertNull(widgetTargetOf("android.intent.action.MAIN", day.extras::get))
        assertNull(widgetTargetOf(null, day.extras::get))
        assertNull(widgetTargetOf(WidgetContract.ACTION_OPEN_DAY) { null })
        assertNull(widgetTargetOf(WidgetContract.ACTION_OPEN_DAY) { "20000" })
        assertNull(widgetTargetOf(WidgetContract.ACTION_OPEN_DAY) { 20_000 })
        assertNull(widgetTargetOf(WidgetContract.ACTION_OPEN_MONTH) { Long.MAX_VALUE })
        assertNull(widgetTargetOf(WidgetContract.ACTION_OPEN_MONTH) { -1_000_000L })
        assertNull(widgetTargetOf(NotificationContract.ACTION_OPEN_OCCURRENCE) { null })
    }
}
