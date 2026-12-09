package de.lulurobb.nckalender.core.intent

import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** IM-03, 10.1: the extras of "add to calendar" from other apps as the fields of the new event form. */
class InsertIntentMapperTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-01-15T10:00:00Z")

    private fun millis(utc: String): Long = Instant.parse(utc).toEpochMilli()

    private fun map(vararg extras: Pair<String, Any?>) = InsertIntentMapper.map(mapOf(*extras), berlin, now)

    @Test
    fun `title, description, location and times of a timed event are taken over in the device zone`() {
        val request = map(
            "title" to "Dentist",
            "description" to "Bring the card",
            "eventLocation" to "Main Street 1",
            "beginTime" to millis("2026-03-10T08:00:00Z"),
            "endTime" to millis("2026-03-10T09:30:00Z"),
        )

        assertEquals("Dentist", request.title)
        assertEquals("Bring the card", request.description)
        assertEquals("Main Street 1", request.location)
        // 08:00 UTC is 09:00 in Berlin (CET).
        assertEquals(LocalDateTime.parse("2026-03-10T09:00"), request.start)
        assertEquals(LocalDateTime.parse("2026-03-10T10:30"), request.end)
        assertFalse(request.allDay)
        assertEquals(RecurrenceChoice.None, request.recurrence)
    }

    @Test
    fun `a missing end is left out so the form uses the default duration`() {
        val request = map("beginTime" to millis("2026-03-10T08:00:00Z"))

        assertEquals(LocalDateTime.parse("2026-03-10T09:00"), request.start)
        assertNull(request.end)
    }

    @Test
    fun `an end that is not after the start is left out`() {
        val same = map("beginTime" to millis("2026-03-10T08:00:00Z"), "endTime" to millis("2026-03-10T08:00:00Z"))
        val before = map("beginTime" to millis("2026-03-10T08:00:00Z"), "endTime" to millis("2026-03-10T07:00:00Z"))

        assertNull(same.end)
        assertNull(before.end)
    }

    @Test
    fun `a missing start is left out so the form starts like the plus button`() {
        val request = map("title" to "Call")

        assertNull(request.start)
        assertNull(request.end)
        assertEquals("Call", request.title)
        // An end without a start has nothing to be the end of.
        assertNull(map("endTime" to millis("2026-03-10T09:00:00Z")).end)
    }

    @Test
    fun `an all-day event reads the times as UTC dates and the end as exclusive at midnight`() {
        val request = map(
            "allDay" to true,
            "beginTime" to millis("2026-12-24T00:00:00Z"),
            "endTime" to millis("2026-12-27T00:00:00Z"),
        )

        assertTrue(request.allDay)
        assertEquals(LocalDateTime.parse("2026-12-24T00:00"), request.start)
        assertEquals(LocalDateTime.parse("2026-12-26T00:00"), request.end)
    }

    @Test
    fun `an all-day event of one day has no end`() {
        val exclusive = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-25T00:00:00Z"))
        val same = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-24T00:00:00Z"))
        val none = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"))

        assertNull(exclusive.end)
        assertNull(same.end)
        assertNull(none.end)
        assertEquals(LocalDateTime.parse("2026-12-24T00:00"), none.start)
    }

    @Test
    fun `an all-day end at another time of the day names the last day itself`() {
        val request = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-26T23:59:59Z"))

        assertEquals(LocalDateTime.parse("2026-12-26T00:00"), request.end)
    }

    @Test
    fun `an all-day date does not move with the device zone`() {
        val west = InsertIntentMapper.map(
            mapOf("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z")),
            ZoneId.of("America/Los_Angeles"),
            now,
        )

        assertEquals(LocalDateTime.parse("2026-12-24T00:00"), west.start)
    }

    @Test
    fun `a recurrence the form can show is taken over`() {
        val request = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=8")

        assertEquals(
            RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), end = RecurrenceEnd.Count(8))),
            request.recurrence,
        )
    }

    @Test
    fun `a recurrence with the RRULE prefix and a monthly rule on the day of the start are read`() {
        val prefixed = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "RRULE:FREQ=DAILY;INTERVAL=2")
        val monthly = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "FREQ=MONTHLY;BYMONTHDAY=10")
        val nth = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "FREQ=MONTHLY;BYDAY=2TU")

        assertEquals(RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY, interval = 2)), prefixed.recurrence)
        assertEquals(RecurrenceChoice.Set(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByMonthDay)), monthly.recurrence)
        assertEquals(RecurrenceChoice.Set(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY))), nth.recurrence)
    }

    @Test
    fun `a recurrence the form cannot show is not taken over`() {
        val custom = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1")
        val otherDay = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "FREQ=MONTHLY;BYMONTHDAY=3")
        val garbage = map("beginTime" to millis("2026-03-10T08:00:00Z"), "rrule" to "not a rule")

        assertEquals(RecurrenceChoice.None, custom.recurrence)
        assertEquals(RecurrenceChoice.None, otherDay.recurrence)
        assertEquals(RecurrenceChoice.None, garbage.recurrence)
    }

    @Test
    fun `numbers and flags in other types are read and values of an unexpected type are ignored`() {
        val request = map(
            "title" to StringBuilder("Typed"),
            "beginTime" to millis("2026-03-10T08:00:00Z").toString(),
            "endTime" to (millis("2026-03-10T09:00:00Z") as Number),
            "allDay" to "false",
        )
        assertEquals("Typed", request.title)
        assertEquals(LocalDateTime.parse("2026-03-10T09:00"), request.start)
        assertEquals(LocalDateTime.parse("2026-03-10T10:00"), request.end)
        assertFalse(request.allDay)

        val strange = map("title" to 42, "description" to listOf("x"), "eventLocation" to null, "beginTime" to "soon", "endTime" to true, "allDay" to 1, "rrule" to 7)
        assertNull(strange.title)
        assertNull(strange.description)
        assertNull(strange.location)
        assertNull(strange.start)
        assertNull(strange.end)
        assertTrue(strange.allDay)
        assertEquals(RecurrenceChoice.None, strange.recurrence)
    }

    @Test
    fun `an empty intent gives an empty request and empty text is no text`() {
        val request = map("title" to "", "description" to "")

        assertNull(request.title)
        assertNull(request.description)
        assertNull(request.start)
        assertFalse(request.allDay)
        assertEquals(InsertEventRequest(null, null, null, null, null, false, RecurrenceChoice.None), map())
    }

    @Test
    fun `the request does not print event content`() {
        val text = map("title" to "Secret title", "eventLocation" to "Secret place").toString()

        assertFalse("Secret" in text)
    }
}
