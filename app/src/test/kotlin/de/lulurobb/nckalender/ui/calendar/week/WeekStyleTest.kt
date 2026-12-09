package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.Rect2
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import org.junit.jupiter.api.Test
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeekStyleTest {

    // The container queries of the dummy compare the content box: block size minus the padding (2 top and bottom; 5 start and 4 end,
    // or 2 and 1 in a lane under 44 dp). A block of 100 x 60 dp therefore has a content box of 91 x 56.

    @Test
    fun `a normal block has two title lines and a time line`() {
        val look = EventBlockLook.of(widthDp = 100f, heightDp = 60f, laneWidthDp = 103f)
        assertEquals(2, look.titleLines)
        assertEquals(12f, look.titleSizeSp)
        assertTrue(look.showTime)
        assertFalse(look.tight)
        assertEquals(5f, look.padStartDp)
    }

    @Test
    fun `one title line up to a content height of 34 dp`() {
        assertEquals(1, EventBlockLook.of(100f, 38f, 103f).titleLines)
        assertEquals(2, EventBlockLook.of(100f, 39f, 103f).titleLines)
        assertFalse(EventBlockLook.of(100f, 30f, 103f).showTime)
    }

    @Test
    fun `the time line needs a content height above 50 dp`() {
        assertFalse(EventBlockLook.of(100f, 54f, 103f).showTime)
        assertTrue(EventBlockLook.of(100f, 55f, 103f).showTime)
    }

    @Test
    fun `four title lines from a content height of 90 dp`() {
        assertEquals(2, EventBlockLook.of(100f, 93f, 103f).titleLines)
        assertEquals(4, EventBlockLook.of(100f, 94f, 103f).titleLines)
    }

    @Test
    fun `narrow means a content width of 63 dp or less and has the small title`() {
        val narrow = EventBlockLook.of(widthDp = 72f, heightDp = 120f, laneWidthDp = 75f)
        assertEquals(11f, narrow.titleSizeSp)
        assertTrue(narrow.tight)
        val wide = EventBlockLook.of(widthDp = 73f, heightDp = 120f, laneWidthDp = 76f)
        assertEquals(12f, wide.titleSizeSp)
        assertFalse(wide.tight)
        assertTrue(wide.showTime)
    }

    @Test
    fun `the time line goes at a content width of 44 dp or less (DESIGN 5-3), not at 63`() {
        // Content width = block width minus 5 + 4 dp of padding.
        assertFalse(EventBlockLook.of(widthDp = 53f, heightDp = 120f, laneWidthDp = 56f).showTime)
        assertTrue(EventBlockLook.of(widthDp = 54f, heightDp = 120f, laneWidthDp = 57f).showTime)
        // Narrow in the title sense, but with a time line.
        assertTrue(EventBlockLook.of(widthDp = 60f, heightDp = 120f, laneWidthDp = 63f).showTime)
    }

    /**
     * The sizes of the gallery scenario `week-hour-large` on a 411 dp wide phone (E1): the work week has five columns of
     * (411 - 50) / 5 = 72.2 dp, the block 3 dp less ([BlockBox.eventBox]); "Teamrunde" 09:00 to 09:45 at 120 dp per hour is 90 dp
     * high. It is a single lane, so it has a time line; in the week (seven columns of 51.6 dp, blocks of 48.6) it has not.
     */
    @Test
    fun `a tall single lane block of the work week on a phone has the time line`() {
        val column = (411f - 50f) / 5f
        val look = EventBlockLook.of(widthDp = column - 3f, heightDp = 90f - 1f, laneWidthDp = column)
        assertTrue(look.showTime)
        assertEquals(2, look.titleLines)
        assertEquals(11f, look.titleSizeSp)
        val week = (411f - 50f) / 7f
        assertFalse(EventBlockLook.of(widthDp = week - 3f, heightDp = 89f, laneWidthDp = week).showTime)
    }

    @Test
    fun `a content width of 20 dp or less keeps one line without wrapping however tall the block is`() {
        // In a lane under 44 dp the padding is 2 + 1 dp: 23 dp wide is a content width of 20.
        val look = EventBlockLook.of(widthDp = 23f, heightDp = 200f, laneWidthDp = 26f)
        assertEquals(1, look.titleLines)
        assertFalse(look.showTime)
        // One dp wider and the normal rules apply again (narrow, but four lines for the height).
        assertEquals(4, EventBlockLook.of(widthDp = 24f, heightDp = 200f, laneWidthDp = 27f).titleLines)
    }

    @Test
    fun `a very narrow lane has the small padding which widens the content box`() {
        val look = EventBlockLook.of(widthDp = 30f, heightDp = 60f, laneWidthDp = 33f)
        assertEquals(2f, look.padStartDp)
        assertEquals(1f, look.padEndDp)
        // Content width 27 (not 21): more than 20, so the title may wrap.
        assertEquals(2, look.titleLines)
    }

    @Test
    fun `the hour label next to the now label is hidden and the others stay`() {
        val all = HourLabels.shown(nowMinute = null, hourHeight = 60f, minDistance = 14f)
        assertEquals((1..23).toList(), all)
        // 10:05 at 60 dp per hour: the 10:00 label is 5 dp away and hides, 11:00 is 55 dp away.
        val shown = HourLabels.shown(nowMinute = 10 * 60 + 5, hourHeight = 60f, minDistance = 14f)
        assertFalse(10 in shown)
        assertTrue(11 in shown)
        assertTrue(9 in shown)
        // A small hour height hides more: at 14 dp per hour neighbours 14 dp apart are not hidden, the closest one is.
        assertFalse(10 in HourLabels.shown(10 * 60 + 5, 14f, 14f))
        assertTrue(9 in HourLabels.shown(10 * 60 + 30, 14f, 14f))
    }

    @Test
    fun `block colours are the calendar colour and its ink, faded towards the page when past`() {
        val color = 0xFF2D6FD6.toInt()
        val surface = 0xFF121212.toInt()
        val normal = BlockColors.of(color, past = false, surface = surface, fade = 0.35)
        assertEquals(androidx.compose.ui.graphics.Color(color), normal.fill)
        assertEquals(androidx.compose.ui.graphics.Color(de.lulurobb.nckalender.viewlogic.color.ColorMath.inkFor(color)), normal.text)
        val past = BlockColors.of(color, past = true, surface = surface, fade = 0.35)
        assertEquals(androidx.compose.ui.graphics.Color(de.lulurobb.nckalender.viewlogic.color.ColorMath.fadePast(color, surface, 0.35)), past.fill)
        assertTrue(past.fill != normal.fill)
        assertTrue(past.text != normal.text)
        // The lines keep the unfaded ink: 30 % for the inner line, 18 % for the hatching.
        assertEquals(0.30f, past.line.alpha, 0.01f)
        assertEquals(0.18f, past.hatch.alpha, 0.01f)
    }

    private val months = listOf("Januar", "Februar", "M\u00e4rz", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember")

    private fun texts() = EventTexts(
        timed = "%1\$s, %2\$s bis %3\$s Uhr",
        allDay = "%1\$s, ganzt\u00e4gig",
        location = "%1\$s, %2\$s",
        readOnly = "%1\$s, nur lesbar",
        conflict = "%1\$s, Konflikt",
        past = "%1\$s, vergangen",
        calendar = "%1\$s, Kalender %2\$s",
        days = "%1\$s, vom %2\$s bis %3\$s",
        date = "%1\$d. %2\$s",
        months = months,
    )

    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun `the description of a timed event has times, place, calendar and every flag once`() {
        val time = EventTime.Timed(Instant.parse("2026-12-09T08:00:00Z"), Instant.parse("2026-12-09T09:30:00Z"), "UTC")
        val text = texts().describe("Teamrunde", time, "Raum 2", "Arbeit", readOnly = true, conflict = true, past = true, zone = berlin)
        assertEquals("Teamrunde, 09:00 bis 10:30 Uhr, Raum 2, Kalender Arbeit, nur lesbar, Konflikt, vergangen", text)
    }

    @Test
    fun `the description leaves out what is missing`() {
        val time = EventTime.Timed(Instant.parse("2026-12-09T08:00:00Z"), Instant.parse("2026-12-09T09:30:00Z"), "UTC")
        assertEquals("Teamrunde, 09:00 bis 10:30 Uhr", texts().describe("Teamrunde", time, null, null, false, false, false, berlin))
        assertEquals("Teamrunde, 09:00 bis 10:30 Uhr", texts().describe("Teamrunde", time, " ", "", false, false, false, berlin))
    }

    @Test
    fun `a multi-day bar names its dates`() {
        val allDay = EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11))
        assertEquals(
            "Urlaub, ganzt\u00e4gig, vom 9. Dezember bis 11. Dezember",
            texts().describe("Urlaub", allDay, null, null, false, false, false, berlin),
        )
        // A timed event over midnight is a bar as well.
        val night = EventTime.Timed(Instant.parse("2026-12-11T21:00:00Z"), Instant.parse("2026-12-12T01:00:00Z"), "UTC")
        assertEquals(
            "Nachtwanderung, 22:00 bis 02:00 Uhr, vom 11. Dezember bis 12. Dezember",
            texts().describe("Nachtwanderung", night, null, null, false, false, false, berlin),
        )
    }

    @Test
    fun `the event box leaves 1 dp left and 2 dp right inside the lane and 1 dp less in height`() {
        val box = BlockBox.eventBox(Rect2(100f, 200f, 200f, 320f), densityPx = 2f, minHeightPx = 40f)
        assertEquals(102f, box.left)
        assertEquals(196f, box.right)
        assertEquals(200f, box.top)
        assertEquals(318f, box.bottom)
    }

    @Test
    fun `the event box keeps the minimum height`() {
        val box = BlockBox.eventBox(Rect2(0f, 0f, 100f, 40f), densityPx = 2f, minHeightPx = 40f)
        assertEquals(40f, box.height)
    }

    @Test
    fun `a block in the time axis starts on its hour line, not one header lower`() {
        // The hit test counts from the top of the page, the layer of the blocks from the top of the time axis: 10:00 must lie
        // on the 10:00 line of the background (yOfMinute - gridTop), or a tap on a block hits the time below it.
        val g = GridGeometry(
            WeekGridLayout(listOf(LocalDate.of(2026, 12, 9)), emptyList(), emptyList(), 0),
            GridMetrics.fromDensity(2f), width = 400f, viewportHeight = 1000f, hourHeight = 120f, scrollY = 0f,
        )
        val box = BlockBox.eventBoxInAxis(g.blockRect(0, 600, 660), g.gridTop, densityPx = 2f, minHeightPx = 40f)
        assertEquals(g.yOfMinute(600f) - g.gridTop, box.top)
        assertEquals(1200f, box.top)
        assertEquals(118f, box.height)
    }

    @Test
    fun `the bar box leaves 1 dp at both sides`() {
        val box = BlockBox.barBox(Rect2(50f, 10f, 150f, 46f), densityPx = 3f)
        assertEquals(53f, box.left)
        assertEquals(147f, box.right)
        assertEquals(10f, box.top)
        assertEquals(46f, box.bottom)
    }

    @Test
    fun `the hatching has a line every 7 units along the diagonal`() {
        val sums = BlockBox.hatchSums(width = 40f, height = 20f)
        assertTrue(sums.isNotEmpty())
        val step = 7f * kotlin.math.sqrt(2f)
        for (i in 1 until sums.size) assertEquals(step, sums[i] - sums[i - 1], 0.001f)
        assertTrue(sums.all { it <= 60f })
        assertTrue(sums.last() + step > 60f)
    }

    @Test
    fun `the time text uses the zone and a plain hyphen`() {
        val zone = ZoneId.of("Europe/Berlin")
        val start = Instant.parse("2026-12-09T08:05:00Z")
        val end = Instant.parse("2026-12-09T09:30:00Z")
        assertEquals("09:05", WeekTimeText.clock(start, zone))
        assertEquals("09:05 - 10:30", WeekTimeText.range(start, end, zone))
    }
}
