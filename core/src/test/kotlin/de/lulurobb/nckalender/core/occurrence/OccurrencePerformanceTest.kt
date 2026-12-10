package de.lulurobb.nckalender.core.occurrence

import java.time.Duration
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Figures for the plan's size estimate (5.3: about 3,000 objects, 100 series). The limits are generous so that the test does not
 * fail on a slow machine; the measured values go to the test output for the report (no file, so the test does not depend on
 * the working directory).
 */
class OccurrencePerformanceTest {

    private fun ms(start: Long): Long = Duration.ofNanos(System.nanoTime() - start).toMillis()

    @Test
    fun `5-3 materializing 2000 objects, a month query and a window extension stay fast`() = withOcc { occ ->
        val firstDay = LocalDate.of(2026, 1, 1)
        val writeStart = System.nanoTime()
        // 1,800 single events spread over 2026 and 2027, every tenth one all-day.
        repeat(1800) { i ->
            val day = firstDay.plusDays((i % 700).toLong())
            val d = day.toString().replace("-", "")
            if (i % 10 == 0) {
                occ.server(eventText("s$i", "DTSTART;VALUE=DATE:$d", "SUMMARY:Single $i"))
            } else {
                occ.server(eventText("s$i", "DTSTART:${d}T0${i % 9}0000Z", "DTEND:${d}T1${i % 9}0000Z", "SUMMARY:Single $i", "LOCATION:Room $i"))
            }
        }
        // 200 series: weekly, daily with an end, and endless daily ones.
        val seriesCount = 200
        repeat(seriesCount) { i ->
            val rule = when (i % 3) {
                0 -> "FREQ=WEEKLY;BYDAY=MO,WE"
                1 -> "FREQ=DAILY;COUNT=400"
                else -> "FREQ=DAILY"
            }
            occ.server(eventText("r$i", "DTSTART:20250105T0${i % 9}0000Z", "DTEND:20250105T1${i % 9}0000Z", "SUMMARY:Series $i", "RRULE:$rule"))
        }
        val writeMs = ms(writeStart)
        val rows = occ.rowCount()

        val queryStart = System.nanoTime()
        val month = occ.store.occurrences(utc("2026-06-01T00:00:00Z"), utc("2026-07-01T00:00:00Z"))
        val queryMs = ms(queryStart)

        val extendStart = System.nanoTime()
        occ.materializer.ensureCovered(utc("2034-01-01T00:00:00Z"), utc("2034-02-01T00:00:00Z"))
        val extendMs = ms(extendStart)

        val zoneStart = System.nanoTime()
        occ.clock.setZone(NEW_YORK)
        val rebuilt = occ.materializer.onTimeZoneChanged().size
        val zoneMs = ms(zoneStart)

        println(
            "materializer-perf objects=2000 rows=$rows write_ms=$writeMs month_rows=${month.size} month_query_ms=$queryMs " +
                "extend_to_2034_ms=$extendMs zone_change_rebuilt=$rebuilt zone_change_ms=$zoneMs",
        )
        // Every endless daily series (one in three) has a row on each of the 30 days of June 2026.
        val endlessDaily = (0 until seriesCount).count { it % 3 == 2 }
        assertTrue(month.size >= endlessDaily * 30, "month rows: ${month.size}")
        assertTrue(writeMs < 120_000, "write took $writeMs ms")
        assertTrue(queryMs < 5_000, "query took $queryMs ms")
        assertTrue(extendMs < 120_000, "extension took $extendMs ms")
    }
}
