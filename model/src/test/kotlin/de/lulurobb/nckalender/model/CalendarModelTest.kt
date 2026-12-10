package de.lulurobb.nckalender.model

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class CalendarModelTest {

    private fun calendar(components: Set<ComponentType>) = CalendarInfo(
        id = CalendarId(1),
        displayName = "Privat",
        color = 0xFF2D6FD6.toInt(),
        serverColor = null,
        kind = CalendarKind.SHARED,
        shareKind = ShareKind.UNKNOWN,
        ownerName = null,
        rights = CalendarRights(canCreate = false, canModify = false, canDelete = false),
        components = components,
        hidden = false,
        order = 0,
        isServerDefault = false,
    )

    @Test
    fun `calendar rights are read only exactly when no privilege is held`() {
        for (create in listOf(false, true)) {
            for (modify in listOf(false, true)) {
                for (delete in listOf(false, true)) {
                    val rights = CalendarRights(canCreate = create, canModify = modify, canDelete = delete)
                    assertEquals(!create && !modify && !delete, rights.readOnly, "create=$create modify=$modify delete=$delete")
                }
            }
        }
    }

    @Test
    fun `the colour is changeable on own, shared and subscribed calendars but not on system calendars`() {
        val write = CalendarRights(canCreate = true, canModify = true, canDelete = true)
        val none = CalendarRights(canCreate = false, canModify = false, canDelete = false)
        assertEquals(true, colorChangeable(CalendarKind.OWN, write))
        assertEquals(false, colorChangeable(CalendarKind.OWN, none), "a system calendar")
        assertEquals(true, colorChangeable(CalendarKind.SHARED, write))
        assertEquals(true, colorChangeable(CalendarKind.SHARED, none), "a read only share")
        assertEquals(true, colorChangeable(CalendarKind.SUBSCRIPTION, none))
        assertEquals(true, calendar(setOf(ComponentType.VEVENT)).copy(kind = CalendarKind.OWN, rights = write).colorChangeable)
    }

    @Test
    fun `calendars with the same components in another order are equal`() {
        val a = calendar(linkedSetOf(ComponentType.VEVENT, ComponentType.VTODO))
        val b = calendar(linkedSetOf(ComponentType.VTODO, ComponentType.VEVENT))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, calendar(setOf(ComponentType.VEVENT)))
    }

    @Test
    fun `share kind of a calendar is part of its identity`() {
        val unknown = calendar(setOf(ComponentType.VEVENT))
        assertNotEquals(unknown, unknown.copy(shareKind = ShareKind.GROUP))
    }

    @Test
    fun `ids of different kinds are different types with equal values`() {
        assertEquals(CalendarId(5).value, ObjectId(5).value)
        assertNotEquals<Any>(CalendarId(5), ObjectId(5))
    }

    @Test
    fun `occurrence ref compares by object and recurrence key`() {
        val single = OccurrenceRef(ObjectId(1), "")
        assertEquals(single, OccurrenceRef(ObjectId(1), ""))
        assertEquals(single.hashCode(), OccurrenceRef(ObjectId(1), "").hashCode())
        assertNotEquals(single, OccurrenceRef(ObjectId(1), "20261209T100000Z"))
        assertNotEquals(single, OccurrenceRef(ObjectId(2), ""))
    }

    @Test
    fun `all-day time keeps start and last day`() {
        val time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 26))
        assertEquals(LocalDate.of(2026, 12, 24), time.start)
        assertEquals(LocalDate.of(2026, 12, 26), time.endInclusive)
    }

    @Test
    fun `timed events with and without zone are different`() {
        val start = Instant.parse("2026-12-09T09:00:00Z")
        val end = Instant.parse("2026-12-09T10:00:00Z")
        val floating = EventTime.Timed(start, end, null)
        assertNull(floating.zoneId)
        assertNotEquals<EventTime>(floating, EventTime.Timed(start, end, "Europe/Berlin"))
        assertEquals<EventTime>(floating, EventTime.Timed(start, end, null))
    }

    @Test
    fun `all-day and timed events are never equal`() {
        val day = LocalDate.of(2026, 12, 9)
        val instant = Instant.parse("2026-12-09T00:00:00Z")
        assertNotEquals<EventTime>(EventTime.AllDay(day, day), EventTime.Timed(instant, instant, null))
    }
}
