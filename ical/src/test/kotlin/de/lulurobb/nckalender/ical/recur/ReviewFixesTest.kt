package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.Cal.keys
import de.lulurobb.nckalender.ical.IcuWindowsZoneMapper
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.EventTime
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Findings of the review of AP-07 (recurrence and time zones): hostile rules, gaps, caps, flags. */
class ReviewFixesTest {

    private val berlin = Cal.berlin
    private val limit = Duration.ofSeconds(20)

    private fun <T> bounded(block: () -> T): T = assertTimeoutPreemptively(limit, ThrowingSupplier { block() })

    private fun starts(result: Expansion): List<Instant> = result.occurrences.map { (it.time as EventTime.Timed).start }

    // ---- 1: hostile input ----

    @Test
    fun `hostile rules end quickly and are reported as invalid`() {
        val rules = listOf(
            "FREQ=DAILY;INTERVAL=2147483647",
            "FREQ=DAILY;INTERVAL=2147483647;BYDAY=MO",
            "FREQ=SECONDLY;INTERVAL=2147483647",
            "FREQ=DAILY;INTERVAL=10000",
        )
        for (rule in rules) {
            val result = bounded {
                Cal.expandEvent("DTSTART:20261209T100000Z", "RRULE:$rule")
            }
            assertTrue(result.invalidRule, rule)
            assertEquals(1, result.occurrences.size, "the start itself is still shown: $rule")
        }
    }

    @Test
    fun `a huge COUNT with a start that is not on the rule does not loop`() {
        // 2026-12-09 is a Wednesday, the rule only matches Mondays.
        val result = bounded {
            Cal.expandEvent("DTSTART:20261209T100000Z", "RRULE:FREQ=WEEKLY;BYDAY=MO;COUNT=2000000000")
        }
        assertTrue(result.occurrences.isNotEmpty())
    }

    @Test
    fun `a rule that never matches and lib-recur failures do not throw`() {
        val result = bounded {
            Cal.expandEvent("DTSTART:20261209T100000Z", "RRULE:FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30")
        }
        assertEquals(1, result.occurrences.size)
    }

    @Test
    fun `the largest accepted interval is fine`() {
        val result = bounded {
            Cal.expandEvent("DTSTART:20261209T100000Z", "RRULE:FREQ=DAILY;INTERVAL=9999;COUNT=3")
        }
        assertFalse(result.invalidRule)
        assertEquals(3, result.occurrences.size, "the largest accepted interval iterates")
    }

    @Test
    fun `the time budget ends an expansion and says so`() {
        var now = 0L
        val expander = LibRecurExpander(Cal.resolver, nanoClock = { now += 1_000_000_000L; now }, budgetNanos = 5_000_000_000L)
        val result = Cal.expand(Cal.calendar(Cal.vevent("DTSTART:20261201T100000Z", "RRULE:FREQ=DAILY")), expander = expander)
        assertTrue(result.timedOut)
        assertTrue(result.truncated)
        assertTrue(result.occurrences.size < 10)
    }

    @Test
    fun `the budget is also checked in the EXDATE and RDATE loops`() {
        var now = 0L
        val expander = LibRecurExpander(Cal.resolver, nanoClock = { now += 1_000_000_000L; now }, budgetNanos = 3_000_000_000L)
        val exdates = (1..30).map { "EXDATE:2027${"%02d".format(1 + it % 12)}${"%02d".format(1 + it % 28)}T100000Z" }.toTypedArray()
        val result = Cal.expand(Cal.calendar(Cal.vevent("DTSTART:20261201T100000Z", "RRULE:FREQ=WEEKLY;COUNT=5", *exdates)), expander = expander)
        assertTrue(result.timedOut)
    }

    @Test
    fun `a hostile observance cannot hang the zone resolution`() {
        val text = Cal.calendar(
            "BEGIN:VTIMEZONE", "TZID:Evil",
            "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0517", "RRULE:FREQ=DAILY;INTERVAL=2147483647", "END:STANDARD",
            "BEGIN:DAYLIGHT", "DTSTART:19700301T000000", "TZOFFSETFROM:+0517", "TZOFFSETTO:+0617", "RRULE:FREQ=SECONDLY;INTERVAL=2147483647;BYDAY=MO", "END:DAYLIGHT",
            "END:VTIMEZONE",
            Cal.vevent("DTSTART;TZID=Evil:20261209T100000", "DTEND;TZID=Evil:20261209T110000"),
        )
        val result = bounded { Cal.expand(text) }
        assertEquals(1, result.occurrences.size)
        assertFalse(result.zoneExact)
    }

    @Test
    fun `the resolver budget is checked with an injected clock`() {
        var now = 0L
        val resolver = TimeZoneResolver(IcuWindowsZoneMapper, nanoClock = { now += 1_000_000_000L; now }, budgetNanos = 1L)
        val document = de.lulurobb.nckalender.ical.text.IcsParser.parse(
            Cal.calendar(
                "BEGIN:VTIMEZONE", "TZID:Slow",
                "BEGIN:STANDARD", "DTSTART:19700101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0517", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "END:STANDARD",
                "END:VTIMEZONE",
            ),
        )
        val resolved = resolver.resolve("Slow", document, 2026, berlin)
        assertFalse(resolved.exact)
    }

    // ---- 3: sub-daily rules in absolute time ----

    @Test
    fun `an hourly series steps in absolute time over the change to summer time`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20260329T003000", "RRULE:FREQ=HOURLY;COUNT=6")
        val instants = starts(result)
        assertEquals(6, instants.size)
        assertEquals(6, instants.toSet().size, "no two occurrences at the same instant")
        for (i in 1 until instants.size) assertEquals(Duration.ofHours(1), Duration.between(instants[i - 1], instants[i]))
        assertEquals(Instant.parse("2026-03-28T23:30:00Z"), instants.first())
    }

    @Test
    fun `an hourly series over the change to winter time does not skip the hour that exists twice`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261025T003000", "RRULE:FREQ=HOURLY;COUNT=5")
        val instants = starts(result)
        assertEquals(result.keys().toSet().size, result.keys().size, "keys are unique")
        assertTrue(Instant.parse("2026-10-25T00:30:00Z") in instants)
        assertTrue(Instant.parse("2026-10-25T02:30:00Z") in instants, "the hour after the overlap is not skipped")
        assertTrue(instants.size >= 4)
    }

    // ---- 4 and 5: EXDATE and RECURRENCE-ID in a gap or as date ----

    private val dailyAtTwoThirty = arrayOf("DTSTART;TZID=Europe/Berlin:20260327T023000", "DTEND;TZID=Europe/Berlin:20260327T033000", "RRULE:FREQ=DAILY;COUNT=5")

    @Test
    fun `an EXDATE that names a time inside the DST gap removes that instance`() {
        val without = Cal.expandEvent(*dailyAtTwoThirty, "EXDATE;TZID=Europe/Berlin:20260329T023000")
        assertEquals(4, without.occurrences.size)
        assertFalse("20260329T023000" in without.keys())
        assertEquals(5, Cal.expandEvent(*dailyAtTwoThirty).occurrences.size)
    }

    @Test
    fun `a RECURRENCE-ID inside the DST gap replaces the instance instead of doubling it`() {
        val text = Cal.calendar(
            Cal.vevent(*dailyAtTwoThirty, "SUMMARY:Regular"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20260329T023000", "SUMMARY:Special", "DTSTART;TZID=Europe/Berlin:20260329T153000"),
        )
        val result = Cal.expand(text)
        assertEquals(5, result.occurrences.size)
        assertEquals(1, result.keys().count { it == "20260329T023000" })
        assertTrue(result.occurrences.single { it.recurrenceKey == "20260329T023000" }.isOverride)
    }

    @Test
    fun `a RECURRENCE-ID that is a date matches the instance of that day of a timed series`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261207T100000", "RRULE:FREQ=DAILY;COUNT=5", "SUMMARY:Regular"),
            Cal.vevent("RECURRENCE-ID;VALUE=DATE:20261209", "SUMMARY:Special", "DTSTART;TZID=Europe/Berlin:20261209T120000"),
        )
        val result = Cal.expand(text)
        assertEquals(5, result.occurrences.size)
        val special = result.occurrences.single { it.recurrenceKey == "20261209T100000" }
        assertTrue(special.isOverride)
        assertEquals("Special", special.source.property("SUMMARY")!!.value)
    }

    // ---- 6: the cap counts instances in the window ----

    @Test
    fun `a one-day window of a minutely series is complete and not truncated`() {
        val window = Cal.window("2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")
        val result = Cal.expandEvent("DTSTART:20261201T000000Z", "RRULE:FREQ=MINUTELY", window = window)
        assertFalse(result.truncated)
        assertEquals(1440, result.occurrences.size)
    }

    @Test
    fun `a short window of a secondly series far from the start returns its instances`() {
        val window = Cal.window("2026-12-09T10:00:00Z", "2026-12-09T10:00:10Z")
        // lib-recur needs about 2 s to fast-forward 36 years of seconds; a slow CI runner exceeds the default
        // 3 s budget of the expander. This test checks the instances, not the budget, so the budget is generous.
        val patient = LibRecurExpander(Cal.resolver, budgetNanos = 120_000_000_000L)
        val text = Cal.calendar(Cal.vevent("DTSTART:19900101T000000Z", "RRULE:FREQ=SECONDLY"))
        val result = Cal.expand(text, window, expander = patient)
        assertFalse(result.timedOut)
        assertEquals(10, result.occurrences.size)
    }

    @Test
    fun `a window far beyond the cap is complete`() {
        val window = Cal.window("2060-06-01T00:00:00Z", "2060-06-11T00:00:00Z")
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20000101T100000", "RRULE:FREQ=DAILY", window = window)
        assertFalse(result.truncated)
        assertEquals(10, result.occurrences.size)
    }

    @Test
    fun `more than the cap inside the window is truncated`() {
        val window = Cal.window("2026-12-09T00:00:00Z", "2026-12-10T00:00:00Z")
        val small = LibRecurExpander(Cal.resolver, maxOccurrences = 100)
        val result = Cal.expand(Cal.calendar(Cal.vevent("DTSTART:20261201T000000Z", "RRULE:FREQ=MINUTELY")), window, expander = small)
        assertTrue(result.truncated)
        assertTrue(result.occurrences.size in 100..200)
    }

    // ---- 7 and 8: range overrides, year 9999 ----

    @Test
    fun `a cancelled THISANDFUTURE override removes all following instances`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART:20261201T100000Z", "RRULE:FREQ=DAILY;COUNT=10"),
            Cal.vevent("RECURRENCE-ID;RANGE=THISANDFUTURE:20261205T100000Z", "DTSTART:20261205T100000Z", "STATUS:CANCELLED"),
        )
        assertEquals(4, Cal.expand(text).occurrences.size)
    }

    @Test
    fun `a rule does not wrap around after the year 9999`() {
        val window = Cal.window("9990-01-01T00:00:00Z", "+10000-01-01T00:00:00Z")
        val result = Cal.expandEvent("DTSTART:99980101T100000Z", "RRULE:FREQ=YEARLY", window = window)
        assertEquals(listOf("99980101T100000Z", "99990101T100000Z"), result.keys())
    }

    // ---- 10: flags ----

    @Test
    fun `the result tells about inexact zones, range shifts and ignored parts`() {
        val unknown = Cal.expandEvent("DTSTART;TZID=Nowhere/Zone:20261209T100000")
        assertFalse(unknown.zoneExact)
        assertEquals("Nowhere/Zone", unknown.tzid)
        assertFalse(unknown.occurrences.single().zoneExact)
        assertEquals("Nowhere/Zone", unknown.occurrences.single().tzid)
        val known = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261209T100000")
        assertTrue(known.zoneExact)

        val range = Cal.expand(
            Cal.calendar(
                Cal.vevent("DTSTART:20261201T100000Z", "RRULE:FREQ=DAILY;COUNT=5", "EXRULE:FREQ=DAILY;COUNT=2"),
                Cal.vevent("RECURRENCE-ID;RANGE=THISANDFUTURE:20261203T100000Z", "DTSTART:20261203T110000Z"),
                Cal.vevent("RECURRENCE-ID:garbage", "DTSTART:20261204T100000Z"),
            ),
        )
        assertTrue(range.ignoredExrule)
        assertEquals(1, range.unreadableOverrides)
        val shifted = range.occurrences.single { it.recurrenceKey == "20261204T100000Z" }
        assertTrue(shifted.isRangeShifted)
        assertFalse(shifted.isOverride)
        assertTrue(range.occurrences.single { it.recurrenceKey == "20261203T100000Z" }.isOverride)

        val noStart = Cal.expandEvent("SUMMARY:x")
        assertTrue(noStart.masterStartUnreadable)
    }

    // ---- 14: southern hemisphere ----

    @Test
    fun `a weekly series in Sydney keeps its wall clock across the start of summer time`() {
        // DST in Sydney starts on 2026-10-04 at 02:00 (AEST +10 becomes AEDT +11).
        val result = Cal.expandEvent("DTSTART;TZID=Australia/Sydney:20260927T100000", "RRULE:FREQ=WEEKLY;COUNT=3")
        assertEquals(
            listOf("2026-09-27T00:00:00Z", "2026-10-03T23:00:00Z", "2026-10-10T23:00:00Z").map { Instant.parse(it) },
            starts(result),
        )
    }

    // ---- 12: all-day UNTIL in UTC ----

    @Test
    fun `a UTC UNTIL of an all-day series counts by its date in UTC in every device zone`() {
        for (zone in listOf(berlin, ZoneId.of("Asia/Tokyo"), Cal.newYork)) {
            val result = Cal.expandEvent("DTSTART;VALUE=DATE:20261201", "RRULE:FREQ=DAILY;UNTIL=20261205T230000Z", deviceZone = zone)
            assertEquals(5, result.occurrences.size, zone.id)
        }
        assertNull(null)
    }
}
