package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcuWindowsZoneMapper
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParser
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Resolution order of 6.3: IANA name, Windows name, VTIMEZONE, device zone (TE-12). */
class TimeZoneResolverTest {

    private val resolver = TimeZoneResolver(IcuWindowsZoneMapper)
    private val berlin = ZoneId.of("Europe/Berlin")
    private val newYork = ZoneId.of("America/New_York")

    private val january = Instant.parse("2026-01-15T12:00:00Z")
    private val july = Instant.parse("2026-07-15T12:00:00Z")

    private fun offsets(zone: ZoneId): Pair<ZoneOffset, ZoneOffset> = zone.rules.getOffset(january) to zone.rules.getOffset(july)

    private fun document(vararg lines: String): IcsDocument =
        IcsParser.parse((listOf("BEGIN:VCALENDAR") + lines + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n"))

    private fun euRules(tzid: String, std: String = "+0100", dst: String = "+0200", dstDay: String = "-1SU") = arrayOf(
        "BEGIN:VTIMEZONE", "TZID:$tzid",
        "BEGIN:STANDARD", "DTSTART:16010101T030000", "TZOFFSETFROM:$dst", "TZOFFSETTO:$std", "RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=-1SU;BYMONTH=10", "END:STANDARD",
        "BEGIN:DAYLIGHT", "DTSTART:16010101T020000", "TZOFFSETFROM:$std", "TZOFFSETTO:$dst", "RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=$dstDay;BYMONTH=3", "END:DAYLIGHT",
        "END:VTIMEZONE",
    )

    // ---- step 1: IANA ----

    @Test
    fun `an IANA name is resolved exactly`() {
        assertEquals(ResolvedZone(berlin, true), resolver.resolve("Europe/Berlin", null, 2026, newYork))
    }

    @Test
    fun `spaces, quotes and case are tolerated`() {
        assertEquals(berlin, resolver.resolve(" \"Europe/Berlin\" ", null, 2026, newYork).zoneId)
        assertEquals(berlin, resolver.resolve("europe/berlin", null, 2026, newYork).zoneId)
    }

    @Test
    fun `known path prefixes of other programs are removed`() {
        assertEquals(berlin, resolver.resolve("/mozilla.org/20050126_1/Europe/Berlin", null, 2026, newYork).zoneId)
        assertEquals(berlin, resolver.resolve("/softwarestudio.org/Tzfile/Europe/Berlin", null, 2026, newYork).zoneId)
        assertEquals(ZoneId.of("America/Argentina/Buenos_Aires"), resolver.resolve("/citadel.org/20190914_1/America/Argentina/Buenos_Aires", null, 2026, berlin).zoneId)
    }

    @Test
    fun `UTC and offsets are zones`() {
        assertTrue(resolver.resolve("UTC", null, 2026, berlin).exact)
        assertEquals(ZoneOffset.UTC.normalized(), resolver.resolve("UTC", null, 2026, berlin).zoneId.normalized())
    }

    // ---- step 2: Windows names ----

    @Test
    fun `Windows zone names resolve to a zone with the same rules as the IANA zone`() {
        val expected = mapOf(
            "W. Europe Standard Time" to "Europe/Berlin",
            "Romance Standard Time" to "Europe/Paris",
            "Central Europe Standard Time" to "Europe/Budapest",
            "Central European Standard Time" to "Europe/Warsaw",
            "GMT Standard Time" to "Europe/London",
            "GTB Standard Time" to "Europe/Bucharest",
            "E. Europe Standard Time" to "Europe/Chisinau",
            "Turkey Standard Time" to "Europe/Istanbul",
            "Russian Standard Time" to "Europe/Moscow",
            "Eastern Standard Time" to "America/New_York",
            "Central Standard Time" to "America/Chicago",
            "Mountain Standard Time" to "America/Denver",
            "Pacific Standard Time" to "America/Los_Angeles",
            "India Standard Time" to "Asia/Kolkata",
            "China Standard Time" to "Asia/Shanghai",
            "Tokyo Standard Time" to "Asia/Tokyo",
            "AUS Eastern Standard Time" to "Australia/Sydney",
            "New Zealand Standard Time" to "Pacific/Auckland",
            "Arabian Standard Time" to "Asia/Dubai",
        )
        for ((windows, iana) in expected) {
            val resolved = resolver.resolve(windows, null, 2026, ZoneId.of("Asia/Tokyo"))
            assertTrue(resolved.exact, windows)
            assertEquals(offsets(ZoneId.of(iana)), offsets(resolved.zoneId), windows)
        }
    }

    @Test
    fun `W Europe Standard Time is Berlin`() {
        assertEquals("Europe/Berlin", resolver.resolve("W. Europe Standard Time", null, 2026, newYork).zoneId.id)
    }

    @Test
    fun `a mapper that knows nothing leaves Windows names to the VTIMEZONE`() {
        val bare = TimeZoneResolver(WindowsZoneMapper.NONE)
        assertNull(bare.resolveName("W. Europe Standard Time"))
        val doc = document(*euRules("W. Europe Standard Time"))
        val resolved = bare.resolve("W. Europe Standard Time", doc, 2026, newYork)
        assertTrue(resolved.exact)
        assertEquals(offsets(berlin), offsets(resolved.zoneId))
    }

    @Test
    fun `an unknown name has no name resolution`() {
        assertNull(resolver.resolveName("Customized Time Zone"))
        assertNull(resolver.resolveName(""))
        assertNull(resolver.resolveName("Nowhere/Land"))
    }

    // ---- step 3: VTIMEZONE ----

    @Test
    fun `a custom TZID with European rules matches a platform zone exactly`() {
        val doc = document(*euRules("Customized Time Zone"))
        val resolved = resolver.resolve("Customized Time Zone", doc, 2026, newYork)
        assertTrue(resolved.exact)
        assertEquals(offsets(berlin), offsets(resolved.zoneId))
        // The transitions of 2026 are identical to Berlin.
        val from = Instant.parse("2026-01-01T00:00:00Z")
        val to = Instant.parse("2027-01-01T00:00:00Z")
        assertEquals(
            VTimeZoneReader.transitions(berlin.rules, from, to),
            VTimeZoneReader.transitions(resolved.zoneId.rules, from, to),
        )
    }

    @Test
    fun `the device zone is preferred among equal matches`() {
        val doc = document(*euRules("Customized Time Zone"))
        assertEquals(ZoneId.of("Europe/Paris"), resolver.resolve("Customized Time Zone", doc, 2026, ZoneId.of("Europe/Paris")).zoneId)
        assertEquals(berlin, resolver.resolve("Customized Time Zone", doc, 2026, berlin).zoneId)
    }

    @Test
    fun `US rules match a platform zone`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Custom US",
            "BEGIN:DAYLIGHT", "DTSTART:20070311T020000", "TZOFFSETFROM:-0500", "TZOFFSETTO:-0400", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=2SU", "END:DAYLIGHT",
            "BEGIN:STANDARD", "DTSTART:20071104T020000", "TZOFFSETFROM:-0400", "TZOFFSETTO:-0500", "RRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=1SU", "END:STANDARD",
            "END:VTIMEZONE",
        )
        val resolved = resolver.resolve("Custom US", doc, 2026, berlin)
        assertTrue(resolved.exact)
        assertEquals(offsets(newYork), offsets(resolved.zoneId))
    }

    @Test
    fun `a zone without DST matches by offset`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Custom India", "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0530", "TZOFFSETTO:+0530", "END:STANDARD", "END:VTIMEZONE",
        )
        val resolved = resolver.resolve("Custom India", doc, 2026, berlin)
        assertTrue(resolved.exact)
        assertEquals(ZoneOffset.ofHoursMinutes(5, 30), resolved.zoneId.rules.getOffset(july))
        assertTrue(resolved.zoneId.rules.nextTransition(january) == null || resolved.zoneId.rules.nextTransition(january)!!.instant.isAfter(Instant.parse("2027-01-01T00:00:00Z")))
    }

    @Test
    fun `rules that match no platform zone give the fixed standard offset and not exact`() {
        // Daylight time starts on the second Sunday of March, as no European zone does.
        val doc = document(*euRules("Odd Zone", dstDay = "2SU"))
        val resolved = resolver.resolve("Odd Zone", doc, 2026, newYork)
        assertFalse(resolved.exact)
        assertEquals(ZoneOffset.ofHours(1), resolved.zoneId)
    }

    @Test
    fun `an unusual offset without a platform zone is a fixed offset and not exact`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Odd Offset", "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0617", "END:STANDARD", "END:VTIMEZONE",
        )
        assertEquals(ResolvedZone(ZoneOffset.ofHoursMinutes(6, 17), false), resolver.resolve("Odd Offset", doc, 2026, berlin))
    }

    @Test
    fun `a quoted TZID with a colon finds its VTIMEZONE`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Custom Zone: Test", "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0617", "END:STANDARD", "END:VTIMEZONE",
        )
        assertEquals(ZoneOffset.ofHoursMinutes(6, 17), resolver.resolve("\"Custom Zone: Test\"", doc, 2026, berlin).zoneId)
    }

    @Test
    fun `a VTIMEZONE without readable observances is ignored`() {
        val doc = document("BEGIN:VTIMEZONE", "TZID:Empty", "END:VTIMEZONE")
        assertEquals(ResolvedZone(berlin, false), resolver.resolve("Empty", doc, 2026, berlin))
    }

    // ---- step 4: device zone ----

    @Test
    fun `an unknown TZID without VTIMEZONE gives the device zone and not exact`() {
        assertEquals(ResolvedZone(newYork, false), resolver.resolve("Nowhere/Land", null, 2026, newYork))
        assertEquals(ResolvedZone(berlin, false), resolver.resolve("Nowhere/Land", document("X-A:1"), 2026, berlin))
    }

    @Test
    fun `a VTIMEZONE of another TZID is not used`() {
        val doc = document(*euRules("Other Name"))
        assertEquals(ResolvedZone(newYork, false), resolver.resolve("Customized Time Zone", doc, 2026, newYork))
    }

    @Test
    fun `the year decides which transitions are compared`() {
        // Rules that only exist from 2030 on: a 2026 event sees no change, a 2031 event sees them.
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Late DST",
            "BEGIN:STANDARD", "DTSTART:20301027T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "END:STANDARD",
            "BEGIN:DAYLIGHT", "DTSTART:20310330T020000", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "END:DAYLIGHT",
            "END:VTIMEZONE",
        )
        val in2031 = resolver.resolve("Late DST", doc, 2031, newYork)
        assertTrue(in2031.exact)
        assertEquals(offsets(berlin), offsets(in2031.zoneId))
        assertNotNull(doc)
    }

    @Test
    fun `Cal resolver is the same setup as production code`() {
        assertEquals(berlin, Cal.resolver.resolve("W. Europe Standard Time", null, 2026, newYork).zoneId)
    }
}
