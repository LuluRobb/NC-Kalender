package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.Cal.keys
import de.lulurobb.nckalender.ical.Cal.starts
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Overrides by RECURRENCE-ID: moved, cancelled, without regular instance, THISANDFUTURE (WH-05, WH-06, 6.5). */
class RecurrenceOverrideTest {

    private val master = arrayOf(
        "SUMMARY:Course",
        "DTSTART;TZID=Europe/Berlin:20261012T180000",
        "DTEND;TZID=Europe/Berlin:20261012T193000",
        "RRULE:FREQ=WEEKLY;COUNT=4", // 12 Oct, 19 Oct, 26 Oct, 2 Nov
    )

    private fun summary(spec: OccurrenceSpec): String? = spec.source.property("SUMMARY")?.value

    private fun timed(spec: OccurrenceSpec): EventTime.Timed = spec.time as EventTime.Timed

    @Test
    fun `without overrides the master supplies all instances`() {
        val result = Cal.expandEvent(*master)
        assertEquals(listOf("20261012T180000", "20261019T180000", "20261026T180000", "20261102T180000"), result.keys())
        assertTrue(result.occurrences.none { it.isOverride })
    }

    @Test
    fun `a moved override replaces the instance and keeps the key of the original`() {
        val text = Cal.calendar(
            Cal.vevent(*master),
            Cal.vevent(
                "RECURRENCE-ID;TZID=Europe/Berlin:20261026T180000", "SUMMARY:Course moved",
                "DTSTART;TZID=Europe/Berlin:20261027T190000", "DTEND;TZID=Europe/Berlin:20261027T203000",
            ),
        )
        val result = Cal.expand(text)
        assertEquals(listOf("20261012T180000", "20261019T180000", "20261026T180000", "20261102T180000"), result.keys())
        val moved = result.occurrences[2]
        assertTrue(moved.isOverride)
        assertEquals("Course moved", summary(moved))
        assertEquals("2026-10-27T18:00:00Z", timed(moved).start.toString())
        assertEquals("2026-10-27T19:30:00Z", timed(moved).end.toString())
        assertEquals(listOf("Course", "Course", "Course moved", "Course"), result.occurrences.map { summary(it) })
        assertFalse(result.occurrences.any { it.time == EventTime.Timed(java.time.Instant.parse("2026-10-26T17:00:00Z"), java.time.Instant.parse("2026-10-26T18:30:00Z"), "Europe/Berlin") })
    }

    @Test
    fun `an override matches when its RECURRENCE-ID is written in another form`() {
        val text = Cal.calendar(
            Cal.vevent(*master),
            Cal.vevent("RECURRENCE-ID:20261026T170000Z", "SUMMARY:UTC id", "DTSTART;TZID=Europe/Berlin:20261026T200000", "DURATION:PT1H"),
        )
        val result = Cal.expand(text)
        assertEquals(4, result.occurrences.size)
        assertEquals("20261026T180000", result.occurrences[2].recurrenceKey)
        assertEquals("UTC id", summary(result.occurrences[2]))
        assertEquals(Duration.ofHours(1), Duration.between(timed(result.occurrences[2]).start, timed(result.occurrences[2]).end))
    }

    @Test
    fun `a cancelled override hides the instance`() {
        val text = Cal.calendar(
            Cal.vevent(*master),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000", "STATUS:CANCELLED", "DTSTART;TZID=Europe/Berlin:20261102T180000"),
        )
        assertEquals(listOf("20261012T180000", "20261019T180000", "20261026T180000"), Cal.expand(text).keys())
    }

    @Test
    fun `an override without a regular instance is still shown`() {
        val text = Cal.calendar(
            Cal.vevent(*master),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261014T180000", "SUMMARY:Extra", "DTSTART;TZID=Europe/Berlin:20261014T180000", "DTEND;TZID=Europe/Berlin:20261014T190000"),
        )
        val result = Cal.expand(text)
        assertEquals(5, result.occurrences.size)
        assertEquals("20261014T180000", result.occurrences[1].recurrenceKey)
        assertEquals("Extra", summary(result.occurrences[1]))
    }

    @Test
    fun `an override that moves out of the window is not shown and one that moves in is`() {
        val text = Cal.calendar(
            Cal.vevent(*master),
            Cal.vevent(
                "RECURRENCE-ID;TZID=Europe/Berlin:20261026T180000", "SUMMARY:Course moved",
                "DTSTART;TZID=Europe/Berlin:20261027T190000", "DTEND;TZID=Europe/Berlin:20261027T203000",
            ),
        )
        // 28 Oct to 10 Nov: only 2 Nov. The original 26 Oct is replaced, the moved one is before the window.
        assertEquals(listOf("20261102T180000"), Cal.expand(text, Cal.window("2026-10-27T23:00:00Z", "2026-11-10T00:00:00Z")).keys())
        // 27 Oct only: the original 26 Oct instance lies outside, the moved override inside.
        val onlyMoved = Cal.expand(text, Cal.window("2026-10-26T23:00:00Z", "2026-10-27T23:00:00Z"))
        assertEquals(listOf("20261026T180000"), onlyMoved.keys())
        assertTrue(onlyMoved.occurrences.single().isOverride)
    }

    @Test
    fun `an override on an excluded date is still shown`() {
        val text = Cal.calendar(
            Cal.vevent(*master, "EXDATE;TZID=Europe/Berlin:20261019T180000"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261019T180000", "SUMMARY:Kept", "DTSTART;TZID=Europe/Berlin:20261019T180000"),
        )
        assertTrue(Cal.expand(text).keys().contains("20261019T180000"))
    }

    @Test
    fun `an all-day series with an override uses date keys`() {
        val text = Cal.calendar(
            Cal.vevent("SUMMARY:Holiday", "DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261202", "RRULE:FREQ=DAILY;COUNT=3"),
            Cal.vevent("RECURRENCE-ID;VALUE=DATE:20261202", "SUMMARY:Holiday long", "DTSTART;VALUE=DATE:20261202", "DTEND;VALUE=DATE:20261204"),
        )
        val result = Cal.expand(text)
        assertEquals(listOf("20261201", "20261202", "20261203"), result.keys())
        assertEquals(EventTime.AllDay(java.time.LocalDate.of(2026, 12, 2), java.time.LocalDate.of(2026, 12, 3)), result.occurrences[1].time)
    }

    // ---- RANGE=THISANDFUTURE ----

    private val dailyUtc = arrayOf(
        "SUMMARY:Standup", "DTSTART:20261030T080000Z", "DTEND:20261030T081500Z", "RRULE:FREQ=DAILY;COUNT=10", // 30 Oct to 8 Nov
    )

    @Test
    fun `THISANDFUTURE moves all following instances`() {
        val text = Cal.calendar(
            Cal.vevent(*dailyUtc),
            Cal.vevent(
                "RECURRENCE-ID;RANGE=THISANDFUTURE:20261102T080000Z", "SUMMARY:New time",
                "DTSTART:20261102T083000Z", "DTEND:20261102T084500Z",
            ),
        )
        val result = Cal.expand(text)
        assertEquals(10, result.occurrences.size)
        assertEquals(
            listOf(
                "2026-10-30T08:00:00Z", "2026-10-31T08:00:00Z", "2026-11-01T08:00:00Z",
                "2026-11-02T08:30:00Z", "2026-11-03T08:30:00Z", "2026-11-04T08:30:00Z", "2026-11-05T08:30:00Z",
                "2026-11-06T08:30:00Z", "2026-11-07T08:30:00Z", "2026-11-08T08:30:00Z",
            ),
            result.starts(),
        )
        // The keys stay those of the original instances.
        assertEquals("20261103T080000Z", result.occurrences[4].recurrenceKey)
        assertEquals(listOf("Standup", "Standup", "Standup"), result.occurrences.take(3).map { summary(it) })
        assertEquals("New time", summary(result.occurrences[4]))
        assertEquals(Duration.ofMinutes(15), Duration.between(timed(result.occurrences[4]).start, timed(result.occurrences[4]).end))
    }

    @Test
    fun `an exact override after a THISANDFUTURE override wins for its instance`() {
        val text = Cal.calendar(
            Cal.vevent(*dailyUtc),
            Cal.vevent("RECURRENCE-ID;RANGE=THISANDFUTURE:20261102T080000Z", "SUMMARY:New time", "DTSTART:20261102T083000Z", "DTEND:20261102T084500Z"),
            Cal.vevent("RECURRENCE-ID:20261105T080000Z", "SUMMARY:Single", "DTSTART:20261105T100000Z", "DTEND:20261105T101500Z"),
        )
        val result = Cal.expand(text)
        assertEquals(10, result.occurrences.size)
        val single = result.occurrences.first { summary(it) == "Single" }
        assertEquals("2026-11-05T10:00:00Z", timed(single).start.toString())
        assertEquals("2026-11-06T08:30:00Z", result.starts()[7])
    }

    @Test
    fun `THISANDFUTURE shifted instances are found through a window`() {
        val text = Cal.calendar(
            Cal.vevent(*dailyUtc),
            Cal.vevent("RECURRENCE-ID;RANGE=THISANDFUTURE:20261102T080000Z", "SUMMARY:New time", "DTSTART:20261103T083000Z", "DTEND:20261103T084500Z"),
        )
        // The override moves by one day plus 30 minutes: 5 Nov 08:30 is the shifted 4 Nov instance.
        val result = Cal.expand(text, Cal.window("2026-11-05T08:00:00Z", "2026-11-05T09:00:00Z"))
        assertEquals(listOf("20261104T080000Z"), result.keys())
        assertEquals(listOf("2026-11-05T08:30:00Z"), result.starts())
    }
}
