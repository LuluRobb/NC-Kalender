package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.core.reminder.DueReminder
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class NotificationContractTest {

    @Test
    fun `8-4 the notification id of a reminder is stable and the same for the same fire key`() {
        val id = NotificationIds.of("uid-1@example.org", "20261209T140000", "alarm-0")

        assertEquals(id, NotificationIds.of("uid-1@example.org", "20261209T140000", "alarm-0"))
        // String.hashCode is specified, so the value is the same in every process and every run.
        assertEquals("uid-1@example.org\u000020261209T140000\u0000alarm-0".hashCode(), id)
    }

    @Test
    fun `B4 the tag is the full fire key, so different reminders never share a notification identity`() {
        assertEquals("uid-1\u0000rk\u0000a", NotificationIds.tag("uid-1", "rk", "a"))
        assertNotEquals(NotificationIds.tag("ab", "c", "d"), NotificationIds.tag("a", "bc", "d"))
        assertNotEquals(NotificationIds.tag("a", "", "b"), NotificationIds.tag("a", "b", ""))
    }

    @Test
    fun `different reminders get different ids`() {
        val base = NotificationIds.of("uid-1", "", "a")

        assertNotEquals(base, NotificationIds.of("uid-2", "", "a"))
        assertNotEquals(base, NotificationIds.of("uid-1", "20261209", "a"))
        assertNotEquals(base, NotificationIds.of("uid-1", "", "b"))
    }

    @Test
    fun `fields cannot be shifted into each other`() {
        assertNotEquals(NotificationIds.of("ab", "c", "d"), NotificationIds.of("a", "bc", "d"))
        assertNotEquals(NotificationIds.of("a", "bc", "d"), NotificationIds.of("a", "b", "cd"))
    }

    @Test
    fun `ER-04 the open request survives the extras round trip`() {
        val request = OpenOccurrenceRequest(objectId = 4711L, uid = "uid-1@example.org", recurrenceKey = "20261209T140000")
        val extras = request.toExtras()

        assertEquals(request, OpenOccurrenceRequest.fromExtras(extras::get))
        assertEquals(
            setOf(
                "de.lulurobb.nckalender.extra.OBJECT_ID",
                "de.lulurobb.nckalender.extra.UID",
                "de.lulurobb.nckalender.extra.RECURRENCE_KEY",
            ),
            extras.keys,
        )
    }

    @Test
    fun `a single event has an empty recurrence key that survives`() {
        val request = OpenOccurrenceRequest(1L, "u", "")

        assertEquals(request, OpenOccurrenceRequest.fromExtras(request.toExtras()::get))
    }

    @Test
    fun `missing or mistyped extras give no request`() {
        val good = OpenOccurrenceRequest(1L, "u", "k").toExtras()
        for (broken in listOf(
            good - NotificationContract.EXTRA_OBJECT_ID,
            good - NotificationContract.EXTRA_UID,
            good - NotificationContract.EXTRA_RECURRENCE_KEY,
            good + (NotificationContract.EXTRA_OBJECT_ID to "1"),
            good + (NotificationContract.EXTRA_OBJECT_ID to 1),
            good + (NotificationContract.EXTRA_UID to 5L),
        )) {
            assertNull(OpenOccurrenceRequest.fromExtras(broken::get), broken.toString())
        }
        assertNull(OpenOccurrenceRequest.fromExtras { null })
    }

    @Test
    fun `the request of a due reminder carries object id, uid and recurrence key`() {
        val reminder = DueReminder(
            ref = OccurrenceRef(ObjectId(77L), "20261209T140000"),
            uid = "uid-9@example.org",
            alarmKey = "alarm-1",
            triggerAt = Instant.parse("2026-12-09T13:45:00Z"),
            title = "Besprechung",
            location = null,
            time = EventTime.Timed(Instant.parse("2026-12-09T14:00:00Z"), Instant.parse("2026-12-09T15:00:00Z"), "Europe/Berlin"),
        )

        assertEquals(OpenOccurrenceRequest(77L, "uid-9@example.org", "20261209T140000"), OpenOccurrenceRequest.of(reminder))
    }

    @Test
    fun `the contract constants are the documented names`() {
        assertEquals("de.lulurobb.nckalender.OPEN_OCCURRENCE", NotificationContract.ACTION_OPEN_OCCURRENCE)
        assertEquals("reminders", NotificationContract.CHANNEL_REMINDERS)
    }
}
