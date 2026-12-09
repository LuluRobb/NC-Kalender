package de.lulurobb.nckalender.viewlogic.period

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.allDay
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.timed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventSpanTest {

    @Test
    fun `AN-12 an all-day event is a bar even for one day`() {
        val span = EventSpan.of(allDay(date(2026, 12, 9)), BERLIN)
        assertEquals(date(2026, 12, 9), span.firstDay)
        assertEquals(date(2026, 12, 9), span.lastDay)
        assertTrue(span.isBar)
        assertEquals(1, span.dayCount)
    }

    @Test
    fun `an all-day event whose end is not after the start counts as one day`() {
        // DTEND equal to DTSTART: the mapping gives endInclusive equal to start, and a stray earlier end is clamped
        val same = EventSpan.of(allDay(date(2026, 12, 9), date(2026, 12, 9)), BERLIN)
        assertEquals(1, same.dayCount)
        val before = EventSpan.of(allDay(date(2026, 12, 9), date(2026, 12, 8)), BERLIN)
        assertEquals(date(2026, 12, 9), before.lastDay)
        assertEquals(1, before.dayCount)
    }

    @Test
    fun `a multi-day all-day event covers all its days`() {
        val span = EventSpan.of(allDay(date(2026, 12, 8), date(2026, 12, 10)), BERLIN)
        assertEquals(3, span.dayCount)
        assertTrue(span.touches(date(2026, 12, 9)))
        assertFalse(span.touches(date(2026, 12, 11)))
    }

    @Test
    fun `6-8 an event within one day is no bar`() {
        val span = EventSpan.of(timed(instant(2026, 12, 9, 9), instant(2026, 12, 9, 10)), BERLIN)
        assertFalse(span.isBar)
        assertEquals(span.firstDay, span.lastDay)
    }

    @Test
    fun `6-8 an event ending exactly at midnight belongs to the day before`() {
        val time = timed(instant(2026, 12, 9, 22), instant(2026, 12, 10, 0))
        val span = EventSpan.of(time, BERLIN)
        assertEquals(date(2026, 12, 9), span.lastDay)
        assertFalse(span.isBar)
        assertEquals(MinuteSpan(22 * 60, 1440), EventSpan.minutesOn(time, date(2026, 12, 9), BERLIN))
    }

    @Test
    fun `6-8 an event over midnight is a bar`() {
        val span = EventSpan.of(timed(instant(2026, 12, 9, 22), instant(2026, 12, 10, 2)), BERLIN)
        assertTrue(span.isBar)
        assertEquals(date(2026, 12, 10), span.lastDay)
    }

    @Test
    fun `an event of zero length is one day`() {
        val span = EventSpan.of(timed(instant(2026, 12, 9, 0), instant(2026, 12, 9, 0)), BERLIN)
        assertEquals(date(2026, 12, 9), span.lastDay)
        assertFalse(span.isBar)
    }

    @Test
    fun `the zone decides the day`() {
        // 23:30 UTC on 9 December is 00:30 on 10 December in Berlin
        val time = EventTime.Timed(
            java.time.Instant.parse("2026-12-09T23:30:00Z"),
            java.time.Instant.parse("2026-12-10T00:30:00Z"),
            null,
        )
        assertEquals(date(2026, 12, 10), EventSpan.of(time, BERLIN).firstDay)
        assertEquals(date(2026, 12, 9), EventSpan.of(time, java.time.ZoneOffset.UTC).firstDay)
    }

    @Test
    fun `minutes on a day clip at both ends and give a point event 15 minutes`() {
        val over = timed(instant(2026, 12, 9, 22), instant(2026, 12, 10, 2))
        assertEquals(MinuteSpan(22 * 60, 1440), EventSpan.minutesOn(over, date(2026, 12, 9), BERLIN))
        assertEquals(MinuteSpan(0, 120), EventSpan.minutesOn(over, date(2026, 12, 10), BERLIN))
        val point = timed(instant(2026, 12, 9, 10, 30), instant(2026, 12, 9, 10, 30))
        assertEquals(MinuteSpan(630, 645), EventSpan.minutesOn(point, date(2026, 12, 9), BERLIN))
        val lateEnd = timed(instant(2026, 12, 9, 23, 55), instant(2026, 12, 9, 23, 55))
        assertEquals(MinuteSpan(1435, 1440), EventSpan.minutesOn(lateEnd, date(2026, 12, 9), BERLIN))
    }

    @Test
    fun `AN-15 past means ended, an all-day event ends after its last day`() {
        val now = instant(2026, 12, 9, 12)
        assertTrue(EventSpan.isPast(timed(instant(2026, 12, 9, 10), instant(2026, 12, 9, 12)), now, BERLIN))
        assertFalse(EventSpan.isPast(timed(instant(2026, 12, 9, 10), instant(2026, 12, 9, 12, 1)), now, BERLIN))
        assertFalse(EventSpan.isPast(allDay(date(2026, 12, 9)), now, BERLIN))
        assertTrue(EventSpan.isPast(allDay(date(2026, 12, 8)), now, BERLIN))
    }


    @Test
    fun `6-8 a zero-length event at midnight is a short block at the start of the day`() {
        val time = timed(instant(2026, 12, 9, 0), instant(2026, 12, 9, 0))
        assertEquals(MinuteSpan(0, 15), EventSpan.minutesOn(time, date(2026, 12, 9), BERLIN))
        assertEquals(date(2026, 12, 9), EventSpan.of(time, BERLIN).lastDay)
        // a real event from midnight to midnight still fills the day
        assertEquals(MinuteSpan(0, 1440), EventSpan.minutesOn(timed(instant(2026, 12, 9, 0), instant(2026, 12, 10, 0)), date(2026, 12, 9), BERLIN))
    }

    @Test
    fun `6-8 minutes are wall clock minutes on the day the clocks go forward`() {
        // 29 March 2026: 02:00 becomes 03:00. 01:30 CET to 03:30 CEST lasts one hour
        val time = timed(instant(2026, 3, 29, 1, 30), instant(2026, 3, 29, 3, 30))
        assertEquals(java.time.Duration.ofHours(1), java.time.Duration.between(time.start, time.end))
        assertEquals(MinuteSpan(90, 210), EventSpan.minutesOn(time, date(2026, 3, 29), BERLIN))
        val span = EventSpan.of(time, BERLIN)
        assertEquals(date(2026, 3, 29), span.firstDay)
        assertEquals(date(2026, 3, 29), span.lastDay)
        assertFalse(span.isBar)
    }

    @Test
    fun `6-8 minutes are wall clock minutes on the day the clocks go back`() {
        // 25 October 2026: 03:00 CEST becomes 02:00 CET. 02:30 CEST to 02:30 CET lasts one hour on the wall clock 02:30 to 02:30
        val start = java.time.LocalDateTime.of(2026, 10, 25, 2, 30).atZone(BERLIN).withEarlierOffsetAtOverlap().toInstant()
        val end = java.time.LocalDateTime.of(2026, 10, 25, 2, 30).atZone(BERLIN).withLaterOffsetAtOverlap().toInstant()
        assertEquals(java.time.Duration.ofHours(1), java.time.Duration.between(start, end))
        val time = timed(start, end)
        // zero wall clock length: the 15 minute minimum applies
        assertEquals(MinuteSpan(150, 165), EventSpan.minutesOn(time, date(2026, 10, 25), BERLIN))
        val span = EventSpan.of(time, BERLIN)
        assertEquals(date(2026, 10, 25), span.lastDay)
        assertFalse(span.isBar)
    }

    @Test
    fun `6-8 an event over the change of clocks keeps its days`() {
        val time = timed(instant(2026, 3, 28, 22), instant(2026, 3, 29, 4))
        val span = EventSpan.of(time, BERLIN)
        assertEquals(date(2026, 3, 28), span.firstDay)
        assertEquals(date(2026, 3, 29), span.lastDay)
        assertEquals(MinuteSpan(0, 240), EventSpan.minutesOn(time, date(2026, 3, 29), BERLIN))
    }
}
