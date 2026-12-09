package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.IcuWindowsZoneMapper
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VTimeZoneBuilderTest {

    private fun lines(component: IcsComponent): List<String> = IcsWriter.writeComponent(component).trimEnd().split("\r\n")

    @Test
    fun `Berlin gets two observances with yearly rules`() {
        val text = lines(VTimeZoneBuilder.build(ZoneId.of("Europe/Berlin"), 2026))
        assertEquals(
            listOf(
                "BEGIN:VTIMEZONE", "TZID:Europe/Berlin",
                "BEGIN:DAYLIGHT", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "DTSTART:19700329T020000", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "END:DAYLIGHT",
                "BEGIN:STANDARD", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "DTSTART:19701025T030000", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "END:STANDARD",
                "END:VTIMEZONE",
            ),
            text,
        )
    }

    @Test
    fun `a zone without DST gets only STANDARD`() {
        val text = lines(VTimeZoneBuilder.build(ZoneId.of("Asia/Kolkata"), 2026))
        assertEquals(
            listOf("BEGIN:VTIMEZONE", "TZID:Asia/Kolkata", "BEGIN:STANDARD", "TZOFFSETFROM:+0530", "TZOFFSETTO:+0530", "DTSTART:19700101T000000", "END:STANDARD", "END:VTIMEZONE"),
            text,
        )
    }

    @Test
    fun `a southern zone starts DST in the autumn of the year pattern`() {
        val text = lines(VTimeZoneBuilder.build(ZoneId.of("Australia/Sydney"), 2026))
        assertTrue(text.contains("RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=1SU"), text.toString())
        assertTrue(text.contains("RRULE:FREQ=YEARLY;BYMONTH=4;BYDAY=1SU"), text.toString())
    }

    @Test
    fun `the built text survives a write and parse`() {
        val component = VTimeZoneBuilder.build(ZoneId.of("America/New_York"), 2026)
        val document = IcsDocument(IcsComponent("VCALENDAR", mutableListOf(component)))
        val text = IcsWriter.write(document)
        assertEquals(text, IcsWriter.write(IcsParser.parse(text)))
    }

    @Test
    fun `a built VTIMEZONE reproduces the platform zone for the years around it`() {
        val resolver = TimeZoneResolver(IcuWindowsZoneMapper)
        val ids = listOf(
            "Europe/Berlin", "Europe/London", "Europe/Dublin", "Europe/Lisbon", "America/New_York", "America/Sao_Paulo",
            "America/St_Johns", "Australia/Sydney", "Australia/Lord_Howe", "Pacific/Auckland", "Pacific/Chatham", "Asia/Kolkata",
            "Asia/Tehran", "Asia/Kathmandu", "Africa/Casablanca", "Africa/Cairo", "Atlantic/Azores", "Asia/Tokyo", "UTC",
        )
        for (id in ids) {
            val zone = ZoneId.of(id)
            val built = VTimeZoneBuilder.build(zone, 2026)
            // Use another name so that the IANA step cannot answer.
            val renamed = IcsComponent("VTIMEZONE", built.children.toMutableList())
            renamed.setProperty(IcsProperty("TZID", value = "Built Zone"))
            val document = IcsDocument(IcsComponent("VCALENDAR", mutableListOf(renamed)))
            val resolved = resolver.resolve("Built Zone", document, 2026, ZoneId.of("Asia/Tokyo"))
            assertTrue(resolved.exact, "$id not matched")
            val from = Instant.parse("2026-01-01T00:00:00Z")
            val to = Instant.parse("2027-01-01T00:00:00Z")
            assertEquals(
                VTimeZoneReader.transitions(zone.rules, from, to),
                VTimeZoneReader.transitions(resolved.zoneId.rules, from, to),
                id,
            )
            assertEquals(
                zone.rules.getOffset(Instant.parse("2026-06-15T12:00:00Z")),
                resolved.zoneId.rules.getOffset(Instant.parse("2026-06-15T12:00:00Z")),
                id,
            )
        }
    }

    @Test
    fun `a regular zone is checked for the neighbouring years too`() {
        for (id in listOf("Europe/Berlin", "America/New_York", "Australia/Sydney")) {
            val zone = ZoneId.of(id)
            val document = IcsDocument(IcsComponent("VCALENDAR", mutableListOf(VTimeZoneBuilder.build(zone, 2026))))
            val observances = VTimeZoneReader.observances(document.root.component("VTIMEZONE")!!)
            for (year in 2020..2040) {
                val from = Instant.parse("$year-01-01T00:00:00Z")
                val to = Instant.parse("${year + 1}-01-01T00:00:00Z")
                assertEquals(VTimeZoneReader.transitions(zone.rules, from, to), VTimeZoneReader.transitions(observances, from, to), "$id $year")
            }
        }
    }

    @Test
    fun `a built VTIMEZONE gives the known UTC times for a few zones`() {
        // Expected values written down by hand from the zone rules, independent of the reader and the builder.
        val expected = mapOf(
            "Europe/Berlin" to ("2026-01-15T11:00:00Z" to "2026-07-15T10:00:00Z"),
            "America/New_York" to ("2026-01-15T17:00:00Z" to "2026-07-15T16:00:00Z"),
            "Australia/Sydney" to ("2026-01-15T01:00:00Z" to "2026-07-15T02:00:00Z"),
        )
        for ((id, times) in expected) {
            val built = VTimeZoneBuilder.build(ZoneId.of(id), 2026)
            val renamed = IcsComponent("VTIMEZONE", built.children.toMutableList())
            renamed.setProperty(IcsProperty("TZID", value = "Built"))
            val text = de.lulurobb.nckalender.ical.Cal.calendar(
                IcsWriter.writeComponent(renamed).trimEnd(),
                de.lulurobb.nckalender.ical.Cal.vevent("DTSTART;TZID=Built:20260115T120000"),
            )
            val summer = text.replace("20260115T120000", "20260715T120000")
            for ((source, instant) in listOf(text to times.first, summer to times.second)) {
                val start = (de.lulurobb.nckalender.ical.Cal.expand(source, deviceZone = ZoneId.of("Asia/Tokyo")).occurrences.single().time as de.lulurobb.nckalender.model.EventTime.Timed).start
                assertEquals(Instant.parse(instant), start, id)
            }
        }
    }
}
