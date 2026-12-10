package de.lulurobb.nckalender.core.intent

import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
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
    fun `title, description, location and times of a timed event are taken over as instants`() {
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
        assertEquals(Instant.parse("2026-03-10T08:00:00Z"), request.start)
        assertEquals(Instant.parse("2026-03-10T09:30:00Z"), request.end)
        assertNull(request.firstDay)
        assertFalse(request.allDay)
        assertEquals(RecurrenceChoice.None, request.recurrence)
    }

    @Test
    fun `a time in the hour that happens twice keeps its instant`() {
        // 2026-10-25: summer time ends at 03:00 CEST, so 02:30 Berlin is 00:30Z (CEST) and 01:30Z (CET). Both must survive.
        val first = map("beginTime" to millis("2026-10-25T00:30:00Z"))
        val second = map("beginTime" to millis("2026-10-25T01:30:00Z"))

        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), first.start)
        assertEquals(Instant.parse("2026-10-25T01:30:00Z"), second.start)
    }

    @Test
    fun `a missing end is left out so the form uses the default duration`() {
        val request = map("beginTime" to millis("2026-03-10T08:00:00Z"))

        assertEquals(Instant.parse("2026-03-10T08:00:00Z"), request.start)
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
        assertEquals(LocalDate.of(2026, 12, 24), request.firstDay)
        assertEquals(LocalDate.of(2026, 12, 26), request.lastDay)
        assertNull(request.start)
    }

    @Test
    fun `an all-day event of one day has no last day`() {
        val exclusive = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-25T00:00:00Z"))
        val same = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-24T00:00:00Z"))
        val none = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"))

        assertNull(exclusive.lastDay)
        assertNull(same.lastDay)
        assertNull(none.lastDay)
        assertEquals(LocalDate.of(2026, 12, 24), none.firstDay)
    }

    @Test
    fun `an all-day end at another time of the day names the last day itself`() {
        val request = map("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z"), "endTime" to millis("2026-12-26T23:59:59Z"))

        assertEquals(LocalDate.of(2026, 12, 26), request.lastDay)
    }

    @Test
    fun `an all-day date does not move with the device zone`() {
        val west = InsertIntentMapper.map(
            mapOf("allDay" to true, "beginTime" to millis("2026-12-24T00:00:00Z")),
            ZoneId.of("America/Los_Angeles"),
            now,
        )

        assertEquals(LocalDate.of(2026, 12, 24), west.firstDay)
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
        assertEquals(Instant.parse("2026-03-10T08:00:00Z"), request.start)
        assertEquals(Instant.parse("2026-03-10T09:00:00Z"), request.end)
        assertFalse(request.allDay)

        val strange = map("title" to 42, "description" to listOf("x"), "eventLocation" to null, "beginTime" to "soon", "endTime" to true, "allDay" to 1, "rrule" to 7)
        assertNull(strange.title)
        assertNull(strange.description)
        assertNull(strange.location)
        assertNull(strange.firstDay)
        assertNull(strange.lastDay)
        assertTrue(strange.allDay)
        assertEquals(RecurrenceChoice.None, strange.recurrence)
    }

    @Test
    fun `times before 1970 or after 2100 and numbers that are not finite are dropped`() {
        val begin = millis("2026-03-10T08:00:00Z")
        val before = map("beginTime" to -1L)
        val after = map("beginTime" to millis("2100-01-01T00:00:01Z"))
        val huge = map("beginTime" to Long.MAX_VALUE, "endTime" to Long.MIN_VALUE)
        val nan = map("beginTime" to Double.NaN, "endTime" to Double.POSITIVE_INFINITY)
        val floatInfinity = map("beginTime" to Float.NEGATIVE_INFINITY)
        val textual = map("beginTime" to "99999999999999999999999")
        val endOutOfRange = map("beginTime" to begin, "endTime" to millis("2101-01-01T00:00:00Z"))
        val fractional = map("beginTime" to begin.toDouble())

        assertNull(before.start)
        assertNull(after.start)
        assertNull(huge.start)
        assertNull(huge.end)
        assertNull(nan.start)
        assertNull(nan.end)
        assertNull(floatInfinity.start)
        assertNull(textual.start)
        assertEquals(Instant.ofEpochMilli(begin), endOutOfRange.start)
        assertNull(endOutOfRange.end)
        assertEquals(Instant.ofEpochMilli(begin), fractional.start)
        // The edges of the range are in.
        assertEquals(Instant.EPOCH, map("beginTime" to 0L).start)
        assertEquals(Instant.parse("2100-01-01T00:00:00Z"), map("beginTime" to millis("2100-01-01T00:00:00Z")).start)
    }

    @Test
    fun `an all-day request with a time out of range has no day`() {
        val request = map("allDay" to true, "beginTime" to Long.MAX_VALUE)

        assertTrue(request.allDay)
        assertNull(request.firstDay)
    }

    @Test
    fun `an empty intent gives an empty request and empty text is no text`() {
        val request = map("title" to "", "description" to "")

        assertNull(request.title)
        assertNull(request.description)
        assertNull(request.start)
        assertFalse(request.allDay)
        assertEquals(InsertEventRequest(null, null, null, false, null, null, null, null, RecurrenceChoice.None), map())
    }

    @Test
    fun `the request does not print event content`() {
        val text = map("title" to "Secret title", "eventLocation" to "Secret place").toString()

        assertFalse("Secret" in text)
    }
}
