package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.Cal.keys
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Table tests for RRULE forms in the style of RFC 5545 3.8.5.3 (own formulation, own dates). All series are
 * floating, so the recurrence keys are the local start times. Expected values were derived with an
 * independent brute-force calendar calculation, not with lib-recur.
 */
class RecurrenceRuleTableTest {

    private class Row(val name: String, val start: String, val rule: String, val expected: List<String>)

    private fun times(vararg values: String): List<String> = values.toList()

    private val rows = listOf(
        Row(
            "daily count", "19970902T090000", "FREQ=DAILY;COUNT=10",
            times("19970902", "19970903", "19970904", "19970905", "19970906", "19970907", "19970908", "19970909", "19970910", "19970911").map { it + "T090000" },
        ),
        Row("daily every 3 days", "19970902T090000", "FREQ=DAILY;INTERVAL=3;COUNT=5", times("19970902", "19970905", "19970908", "19970911", "19970914").map { it + "T090000" }),
        Row(
            "weekly count", "19970902T090000", "FREQ=WEEKLY;COUNT=10",
            times("19970902", "19970909", "19970916", "19970923", "19970930", "19971007", "19971014", "19971021", "19971028", "19971104").map { it + "T090000" },
        ),
        Row(
            "weekly every 2 weeks on Tuesday and Thursday, week starts Sunday", "19970902T090000", "FREQ=WEEKLY;INTERVAL=2;WKST=SU;COUNT=8;BYDAY=TU,TH",
            times("19970902", "19970904", "19970916", "19970918", "19970930", "19971002", "19971014", "19971016").map { it + "T090000" },
        ),
        Row(
            "monthly on the first Friday", "19970905T090000", "FREQ=MONTHLY;COUNT=10;BYDAY=1FR",
            times("19970905", "19971003", "19971107", "19971205", "19980102", "19980206", "19980306", "19980403", "19980501", "19980605").map { it + "T090000" },
        ),
        Row(
            "every 2 months on first and last Sunday", "19970907T090000", "FREQ=MONTHLY;INTERVAL=2;COUNT=10;BYDAY=1SU,-1SU",
            times("19970907", "19970928", "19971102", "19971130", "19980104", "19980125", "19980301", "19980329", "19980503", "19980531").map { it + "T090000" },
        ),
        Row(
            "monthly on the third-to-last day", "19970928T090000", "FREQ=MONTHLY;BYMONTHDAY=-3;COUNT=6",
            times("19970928", "19971029", "19971128", "19971229", "19980129", "19980226").map { it + "T090000" },
        ),
        Row(
            "yearly in June and July", "19970610T090000", "FREQ=YEARLY;BYMONTH=6,7;COUNT=10",
            times("19970610", "19970710", "19980610", "19980710", "19990610", "19990710", "20000610", "20000710", "20010610", "20010710").map { it + "T090000" },
        ),
        Row(
            "last working day of the month (BYSETPOS)", "19970930T090000", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1;COUNT=7",
            times("19970930", "19971031", "19971128", "19971231", "19980130", "19980227", "19980331").map { it + "T090000" },
        ),
        Row(
            "last Friday of the month", "19970926T090000", "FREQ=MONTHLY;BYDAY=-1FR;COUNT=5",
            times("19970926", "19971031", "19971128", "19971226", "19980130").map { it + "T090000" },
        ),
        Row(
            "Friday the 13th", "19980213T090000", "FREQ=MONTHLY;BYDAY=FR;BYMONTHDAY=13;COUNT=5",
            times("19980213", "19980313", "19981113", "19990813", "20001013").map { it + "T090000" },
        ),
        Row(
            "Monday of week 20", "19970512T090000", "FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO;COUNT=3",
            times("19970512", "19980511", "19990517").map { it + "T090000" },
        ),
        Row(
            "20th Monday of the year", "19970519T090000", "FREQ=YEARLY;BYDAY=20MO;COUNT=3",
            times("19970519", "19980518", "19990517").map { it + "T090000" },
        ),
        Row(
            "leap day yearly skips years without 29 February", "20240229T090000", "FREQ=YEARLY;COUNT=4",
            times("20240229", "20280229", "20320229", "20360229").map { it + "T090000" },
        ),
        Row(
            "monthly on the 31st skips short months", "20260131T090000", "FREQ=MONTHLY;COUNT=5",
            times("20260131", "20260331", "20260531", "20260731", "20260831").map { it + "T090000" },
        ),
        Row(
            "start does not match and COUNT is 1: only the start", "20261209T090000", "FREQ=WEEKLY;BYDAY=MO;COUNT=1",
            times("20261209T090000"),
        ),
        Row(
            "hourly every 5 hours", "19970902T090000", "FREQ=HOURLY;INTERVAL=5;COUNT=4",
            times("19970902T090000", "19970902T140000", "19970902T190000", "19970903T000000"),
        ),
        Row(
            "daily until a date", "19970902T090000", "FREQ=DAILY;UNTIL=19970905",
            times("19970902", "19970903", "19970904", "19970905").map { it + "T090000" },
        ),
        Row(
            "daily until a floating time", "19970902T090000", "FREQ=DAILY;UNTIL=19970904T090000",
            times("19970902", "19970903", "19970904").map { it + "T090000" },
        ),
        Row(
            "daily until a UTC time (floating series use the device zone Europe/Berlin)", "19970902T090000", "FREQ=DAILY;UNTIL=19970904T070000Z",
            times("19970902", "19970903", "19970904").map { it + "T090000" },
        ),
        Row(
            "start does not match the rule: the start is the first of COUNT instances", "20261209T090000", "FREQ=WEEKLY;BYDAY=MO;COUNT=3",
            times("20261209T090000", "20261214T090000", "20261221T090000"),
        ),
    )

    @Test
    fun `rules expand to the expected local times`() {
        for (row in rows) {
            val expansion = Cal.expandEvent("DTSTART:${row.start}", "RRULE:${row.rule}")
            assertEquals(row.expected, expansion.keys(), row.name)
            assertTrue(!expansion.truncated && !expansion.invalidRule, row.name)
        }
    }

    @Test
    fun `a window gives the same instances as cutting the full list`() {
        for (row in rows) {
            val full = Cal.expandEvent("DTSTART:${row.start}", "RRULE:${row.rule}").occurrences
            if (full.size < 6) continue
            val from = full[2].time.let { (it as EventTime.Timed).start }
            val to = full[5].time.let { (it as EventTime.Timed).start }
            val windowed = Cal.expandEvent("DTSTART:${row.start}", "RRULE:${row.rule}", window = TimeWindow(from, to))
            assertEquals(full.subList(2, 5).map { it.recurrenceKey }, windowed.keys(), row.name)
        }
    }

    @Test
    fun `a window after the last instance of a counted series is empty`() {
        val window = TimeWindow(Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2001-01-01T00:00:00Z"))
        assertEquals(emptyList(), Cal.expandEvent("DTSTART:19970902T090000", "RRULE:FREQ=WEEKLY;COUNT=10", window = window).keys())
    }

    @Test
    fun `a window inside a counted series skips the first instances correctly`() {
        val window = TimeWindow(Instant.parse("1997-10-01T00:00:00Z"), Instant.parse("1998-01-01T00:00:00Z"))
        assertEquals(
            listOf("19971007T090000", "19971014T090000", "19971021T090000", "19971028T090000", "19971104T090000"),
            Cal.expandEvent("DTSTART:19970902T090000", "RRULE:FREQ=WEEKLY;COUNT=10", window = window).keys(),
        )
    }
}
