package de.lulurobb.nckalender.ical.value

import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class IcsDateTimeTest {

    @Test
    fun `a date is read and written`() {
        val value = IcsDateTime.parse("20261209", isDate = true)
        assertEquals(IcsDateTime.Date(LocalDate.of(2026, 12, 9)), value)
        assertEquals("20261209", value.format())
    }

    @Test
    fun `eight digits are a date even without VALUE=DATE`() {
        assertEquals(IcsDateTime.Date(LocalDate.of(2026, 3, 29)), IcsDateTime.parse("20260329"))
    }

    @Test
    fun `a floating time has neither zone nor Z`() {
        val value = IcsDateTime.parse("20261209T140000")
        assertEquals(IcsDateTime.Floating(LocalDateTime.of(2026, 12, 9, 14, 0)), value)
        assertEquals("20261209T140000", value.format())
    }

    @Test
    fun `a time with Z is UTC`() {
        val value = IcsDateTime.parse("20261025T010000Z")
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-10-25T01:00:00Z")), value)
        assertEquals("20261025T010000Z", value.format())
    }

    @Test
    fun `a time with TZID is zoned and keeps the zone text`() {
        val value = IcsDateTime.parse("20260329T023000", tzid = "Europe/Berlin")
        assertEquals(IcsDateTime.Zoned(LocalDateTime.of(2026, 3, 29, 2, 30), "Europe/Berlin"), value)
        assertEquals("20260329T023000", value.format())
    }

    @Test
    fun `Z wins over a TZID`() {
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-09T13:00:00Z")), IcsDateTime.parse("20261209T130000Z", tzid = "Europe/Berlin"))
    }

    @Test
    fun `a leap second is clamped and lower case letters are accepted`() {
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59, 59), (IcsDateTime.parse("20261231T235960") as IcsDateTime.Floating).dateTime)
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-09T13:00:00Z")), IcsDateTime.parse("20261209t130000z"))
    }

    @Test
    fun `invalid values are rejected`() {
        for (bad in listOf("", "2026", "20261309", "20260230", "20261209T2500", "20261209T250000", "2026-12-09", "20261209T14000", "abcdefgh", "20261209X140000")) {
            assertFailsWith<IcsValueException>(bad) { IcsDateTime.parse(bad) }
            assertNull(IcsDateTime.parseOrNull(bad))
        }
    }

    @Test
    fun `a list of values is read`() {
        val list = IcsDateTime.parseList("20261026T093000,20261028T093000", tzid = "Europe/Berlin")
        assertEquals(2, list.size)
        assertEquals(IcsDateTime.Zoned(LocalDateTime.of(2026, 10, 28, 9, 30), "Europe/Berlin"), list[1])
    }

    @Test
    fun `a property is read with its VALUE and TZID parameters`() {
        val root = IcsParser.parse(
            "BEGIN:VCALENDAR\r\nDTSTART;VALUE=DATE:20261209\r\nDTEND;TZID=Europe/Berlin:20261209T150000\r\nX-A:20261209T150000Z\r\nEND:VCALENDAR\r\n",
        ).root
        assertEquals(IcsDateTime.Date(LocalDate.of(2026, 12, 9)), IcsDateTime.fromProperty(root.property("DTSTART")!!))
        assertEquals(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 9, 15, 0), "Europe/Berlin"), IcsDateTime.fromProperty(root.property("DTEND")!!))
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-09T15:00:00Z")), IcsDateTime.fromProperty(root.property("X-A")!!))
    }

    @Test
    fun `toProperty writes the matching parameters`() {
        assertEquals(
            listOf(IcsParameter("VALUE", "DATE")),
            IcsDateTime.Date(LocalDate.of(2026, 12, 9)).toProperty("DTSTART").params,
        )
        val zoned = IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 9, 14, 0), "Europe/Berlin").toProperty("DTSTART")
        assertEquals(listOf(IcsParameter("TZID", "Europe/Berlin")), zoned.params)
        assertEquals("20261209T140000", zoned.value)
        assertEquals(emptyList(), IcsDateTime.Utc(Instant.parse("2026-12-09T13:00:00Z")).toProperty("DTSTART").params)
        assertEquals(emptyList(), IcsDateTime.Floating(LocalDateTime.of(2026, 12, 9, 14, 0)).toProperty("DTSTART").params)
    }

    @Test
    fun `a list property is built for equal forms only`() {
        val a = IcsDateTime.Zoned(LocalDateTime.of(2026, 10, 26, 9, 30), "Europe/Berlin")
        val b = IcsDateTime.Zoned(LocalDateTime.of(2026, 10, 28, 9, 30), "Europe/Berlin")
        val property = IcsDateTime.listToProperty("EXDATE", listOf(a, b))
        assertEquals("20261026T093000,20261028T093000", property.value)
        assertEquals(listOf(a, b), IcsDateTime.listFromProperty(property))
        assertFailsWith<IllegalArgumentException> {
            IcsDateTime.listToProperty("EXDATE", listOf(a, IcsDateTime.Date(LocalDate.of(2026, 10, 28))))
        }
    }

    @Test
    fun `years before 1000 are written with four digits`() {
        assertEquals("09990101", IcsDateTime.Date(LocalDate.of(999, 1, 1)).format())
    }

    @Test
    fun `fromProperty reads what format wrote`() {
        val value = IcsDateTime.parse("20261025T010000Z")
        assertEquals(value, IcsDateTime.fromProperty(IcsProperty("DTSTART", value = value.format())))
    }
}
