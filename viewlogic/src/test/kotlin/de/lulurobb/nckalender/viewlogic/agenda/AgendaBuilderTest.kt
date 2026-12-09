package de.lulurobb.nckalender.viewlogic.agenda

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.TODAY
import de.lulurobb.nckalender.viewlogic.allDay
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.occurrence
import de.lulurobb.nckalender.viewlogic.onDay
import de.lulurobb.nckalender.viewlogic.timed
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgendaBuilderTest {

    private fun build(day: LocalDate, list: List<Occurrence>, now: Instant = instant(2026, 12, 9, 12)) =
        AgendaBuilder.build(day, list, now, BERLIN)

    private fun rows(model: AgendaModel): List<AgendaRow> = model.items.filterIsInstance<AgendaItem.Row>().map { it.row }

    private fun ids(model: AgendaModel): List<String> = model.items.map {
        when (it) {
            is AgendaItem.Row -> it.row.title
            AgendaItem.Separator -> "--"
            is AgendaItem.NowMarker -> "NOW"
        }
    }

    private val travel = occurrence(1, allDay(date(2026, 12, 8), date(2026, 12, 10)), title = "Travel")
    private val holiday = occurrence(2, allDay(date(2026, 12, 9)), title = "Holiday")
    private val night = occurrence(3, timed(instant(2026, 12, 8, 22), instant(2026, 12, 10, 6)), title = "Night shift")
    private val standup = onDay(4, TODAY, 9 to 0, 9 to 30, "Standup")
    private val planning = onDay(5, TODAY, 9 to 0, 10 to 0, "Planning")
    private val lunch = onDay(6, TODAY, 14 to 0, 15 to 0, "Lunch")

    @Test
    fun `AN-19 all-day and multi-day first, longer first, then start, then title`() {
        val model = build(TODAY, listOf(lunch, holiday, night, travel), now = instant(2026, 12, 8, 6))
        // Travel and Night shift both cover three days, Travel starts earlier; Holiday is one day
        assertEquals(listOf("Travel", "Night shift", "Holiday", "--", "Lunch"), ids(model))
    }

    @Test
    fun `AN-19 the separator needs both kinds`() {
        assertFalse(ids(build(TODAY, listOf(holiday), now = instant(2026, 12, 8))).contains("--"))
        assertFalse(ids(build(TODAY, listOf(lunch), now = instant(2026, 12, 8))).contains("--"))
        assertTrue(ids(build(TODAY, listOf(holiday, lunch), now = instant(2026, 12, 8))).contains("--"))
    }

    @Test
    fun `AN-19 events with times sort by start, end, title`() {
        val later = onDay(7, TODAY, 9 to 0, 9 to 45, "Alpha")
        val model = build(TODAY, listOf(lunch, planning, later, standup), now = instant(2026, 12, 8))
        assertEquals(listOf("Standup", "Alpha", "Planning", "Lunch"), ids(model))
    }

    @Test
    fun `AN-19 same start and end sort by title`() {
        val a = onDay(8, TODAY, 11 to 0, 12 to 0, "Zebra")
        val b = onDay(9, TODAY, 11 to 0, 12 to 0, "Äpfel")
        val c = onDay(10, TODAY, 11 to 0, 12 to 0, "Mango")
        assertEquals(listOf("Äpfel", "Mango", "Zebra"), ids(build(TODAY, listOf(a, b, c), now = instant(2026, 12, 8))))
    }

    @Test
    fun `AN-19 time column of one-day, all-day and multi-day events`() {
        val model = build(TODAY, listOf(holiday, travel, night, standup), now = instant(2026, 12, 8))
        val byTitle = rows(model).associateBy { it.title }
        assertEquals(AgendaTime.AllDay, byTitle.getValue("Holiday").time)
        assertEquals(AgendaTime.AllDay, byTitle.getValue("Travel").time)
        // middle day of a multi-day event with times
        assertEquals(AgendaTime.AllDay, byTitle.getValue("Night shift").time)
        assertEquals(AgendaTime.Range(LocalTime.of(9, 0), LocalTime.of(9, 30)), byTitle.getValue("Standup").time)
    }

    @Test
    fun `AN-19 first day shows the start over Beginn and the last day the end over Ende`() {
        val first = rows(build(date(2026, 12, 8), listOf(night), now = instant(2026, 12, 1))).single()
        assertEquals(AgendaTime.StartOnly(LocalTime.of(22, 0)), first.time)
        val last = rows(build(date(2026, 12, 10), listOf(night), now = instant(2026, 12, 1))).single()
        assertEquals(AgendaTime.EndOnly(LocalTime.of(6, 0)), last.time)
    }

    @Test
    fun `AN-19 sub line holds the period of a multi-day event and the location`() {
        val withPlace = occurrence(11, allDay(date(2026, 12, 8), date(2026, 12, 10)), title = "Trip", location = "Hamburg")
        val row = rows(build(TODAY, listOf(withPlace))).single()
        assertEquals(AgendaSpanText.Days(date(2026, 12, 8), date(2026, 12, 10)), row.spanText)
        assertEquals("Hamburg", row.location)

        val nightRow = rows(build(TODAY, listOf(night))).single()
        val span = nightRow.spanText as AgendaSpanText.DateTimes
        assertEquals(date(2026, 12, 8).atTime(22, 0), span.start)
        assertEquals(date(2026, 12, 10).atTime(6, 0), span.end)
    }

    @Test
    fun `AN-19 a one-day event has only the location in its sub line`() {
        val place = occurrence(
            12,
            timed(instant(2026, 12, 9, 10), instant(2026, 12, 9, 11)),
            title = "Dentist",
            location = "Main Street",
        )
        val row = rows(build(TODAY, listOf(place, holiday))).first { it.title == "Dentist" }
        assertNull(row.spanText)
        assertEquals("Main Street", row.location)
        assertNull(rows(build(TODAY, listOf(holiday))).single().spanText)
        assertNull(rows(build(TODAY, listOf(occurrence(13, allDay(TODAY), location = "  ")))).single().location)
    }

    @Test
    fun `all-day event whose end equals its start is a plain one-day row`() {
        val row = rows(build(TODAY, listOf(occurrence(14, allDay(TODAY, TODAY), title = "Birthday")))).single()
        assertEquals(AgendaTime.AllDay, row.time)
        assertNull(row.spanText)
    }

    @Test
    fun `AN-13 the now marker stands before the first event that starts after now`() {
        val model = build(TODAY, listOf(standup, planning, lunch), now = instant(2026, 12, 9, 12, 7))
        assertEquals(listOf("Standup", "Planning", "NOW", "Lunch"), ids(model))
        assertEquals(LocalTime.of(12, 7), (model.items[model.nowIndex] as AgendaItem.NowMarker).time)
        assertEquals(2, model.nowIndex)
    }

    @Test
    fun `AN-13 the now marker stands before everything when no event has started`() {
        assertEquals(listOf("NOW", "Standup", "Planning", "Lunch"), ids(build(TODAY, listOf(standup, planning, lunch), now = instant(2026, 12, 9, 7))))
    }

    @Test
    fun `AN-13 the now marker stands after the last event when none follows`() {
        assertEquals(listOf("Standup", "Planning", "Lunch", "NOW"), ids(build(TODAY, listOf(standup, planning, lunch), now = instant(2026, 12, 9, 20))))
    }

    @Test
    fun `AN-13 an event starting exactly now is not after now`() {
        val model = build(TODAY, listOf(standup, lunch), now = instant(2026, 12, 9, 14))
        assertEquals(listOf("Standup", "Lunch", "NOW"), ids(model))
    }

    @Test
    fun `AN-13 the now marker sits after the separator in the timed part`() {
        val model = build(TODAY, listOf(holiday, standup, lunch), now = instant(2026, 12, 9, 12))
        assertEquals(listOf("Holiday", "--", "Standup", "NOW", "Lunch"), ids(model))
    }

    @Test
    fun `AN-13 no now marker on other days and none without events with times`() {
        assertEquals(-1, build(date(2026, 12, 10), listOf(onDay(15, date(2026, 12, 10), 9 to 0, 10 to 0)), now = instant(2026, 12, 9, 12)).nowIndex)
        assertEquals(-1, build(TODAY, listOf(holiday, travel), now = instant(2026, 12, 9, 12)).nowIndex)
        assertEquals(-1, build(TODAY, emptyList()).nowIndex)
    }

    @Test
    fun `AN-15 past and conflict flags`() {
        val conflict = occurrence(16, timed(instant(2026, 12, 9, 16), instant(2026, 12, 9, 17)), title = "Clash", hasConflict = true)
        val model = build(TODAY, listOf(standup, lunch, conflict, holiday), now = instant(2026, 12, 9, 14, 30))
        val byTitle = rows(model).associateBy { it.title }
        assertTrue(byTitle.getValue("Standup").isPast)
        assertFalse(byTitle.getValue("Lunch").isPast)
        assertFalse(byTitle.getValue("Holiday").isPast)
        assertTrue(byTitle.getValue("Clash").hasConflict)
        assertFalse(byTitle.getValue("Lunch").hasConflict)
    }

    @Test
    fun `AN-15 an event that ends exactly now is past`() {
        val row = rows(build(TODAY, listOf(standup), now = instant(2026, 12, 9, 9, 30))).single()
        assertTrue(row.isPast)
    }

    @Test
    fun `a multi-day event is past only after its last day`() {
        val row = rows(build(TODAY, listOf(travel), now = instant(2026, 12, 9, 12))).single()
        assertFalse(row.isPast)
        assertTrue(rows(build(TODAY, listOf(travel), now = instant(2026, 12, 11, 0))).single().isPast)
    }

    @Test
    fun `AN-10 overlapping events are consecutive rows`() {
        val a = onDay(17, TODAY, 10 to 0, 12 to 0, "One")
        val b = onDay(18, TODAY, 11 to 0, 13 to 0, "Two")
        assertEquals(listOf("One", "Two"), ids(build(TODAY, listOf(b, a), now = instant(2026, 12, 8))))
    }

    @Test
    fun `AN-19 events of other days are ignored and an empty day is empty`() {
        val other = onDay(19, date(2026, 12, 10), 9 to 0, 10 to 0)
        assertTrue(build(TODAY, listOf(other)).isEmpty)
        assertTrue(build(TODAY, emptyList()).isEmpty)
        assertFalse(build(TODAY, listOf(standup)).isEmpty)
    }

    @Test
    fun `the row carries colour, calendar, read only and reference`() {
        val ro = occurrence(20, timed(instant(2026, 12, 9, 10), instant(2026, 12, 9, 11)), color = 0xFFD6336C.toInt(), readOnly = true)
        val row = rows(build(TODAY, listOf(ro))).single()
        assertEquals(0xFFD6336C.toInt(), row.color)
        assertTrue(row.readOnly)
        assertEquals(ro.ref, row.ref)
        assertEquals(ro.calendarId, row.calendarId)
    }


    @Test
    fun `m6 the last day of an event that ends at midnight reports the end of the day`() {
        // Friday 22:00 to Monday 00:00: the last day is Sunday
        val weekend = occurrence(30, timed(instant(2026, 12, 11, 22), instant(2026, 12, 14, 0)), title = "Retreat")
        val sunday = rows(build(date(2026, 12, 13), listOf(weekend), now = instant(2026, 12, 1))).single()
        assertEquals(AgendaTime.EndOnly(LocalTime.MIDNIGHT, endsAtMidnight = true), sunday.time)
        val friday = rows(build(date(2026, 12, 11), listOf(weekend), now = instant(2026, 12, 1))).single()
        assertEquals(AgendaTime.StartOnly(LocalTime.of(22, 0)), friday.time)
        // an ordinary end is not flagged
        val ordinary = rows(build(date(2026, 12, 10), listOf(night), now = instant(2026, 12, 1))).single()
        assertEquals(AgendaTime.EndOnly(LocalTime.of(6, 0), endsAtMidnight = false), ordinary.time)
    }

    @Test
    fun `m6 a one-day event ending at midnight reports the end of the day too`() {
        val late = occurrence(31, timed(instant(2026, 12, 9, 22), instant(2026, 12, 10, 0)), title = "Late")
        val row = rows(build(TODAY, listOf(late))).single()
        assertEquals(AgendaTime.Range(LocalTime.of(22, 0), LocalTime.MIDNIGHT, endsAtMidnight = true), row.time)
    }
}
