package de.lulurobb.nckalender.ui.calendar.week

import de.lulurobb.nckalender.viewlogic.grid.Rect2
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeekStyleTest {

    @Test
    fun `a normal block has two title lines and a time line`() {
        val look = EventBlockLook.of(widthDp = 67f, heightDp = 60f, laneWidthDp = 70f)
        assertEquals(2, look.titleLines)
        assertEquals(12f, look.titleSizeSp)
        assertTrue(look.showTime)
        assertFalse(look.tight)
        assertEquals(5f, look.padStartDp)
    }

    @Test
    fun `a short block has one line and no time`() {
        val look = EventBlockLook.of(widthDp = 67f, heightDp = 30f, laneWidthDp = 70f)
        assertEquals(1, look.titleLines)
        assertFalse(look.showTime)
    }

    @Test
    fun `a block of 50 dp shows no time but one of 51 dp does`() {
        assertFalse(EventBlockLook.of(100f, 50f, 103f).showTime)
        assertTrue(EventBlockLook.of(100f, 51f, 103f).showTime)
    }

    @Test
    fun `a tall block gets four title lines from 90 dp`() {
        assertEquals(2, EventBlockLook.of(100f, 89f, 103f).titleLines)
        assertEquals(4, EventBlockLook.of(100f, 90f, 103f).titleLines)
    }

    @Test
    fun `a narrow block has a smaller tight title and no time`() {
        val look = EventBlockLook.of(widthDp = 50f, heightDp = 120f, laneWidthDp = 53f)
        assertEquals(11f, look.titleSizeSp)
        assertTrue(look.tight)
        assertFalse(look.showTime)
        assertEquals(5f, look.padStartDp)
    }

    @Test
    fun `a very narrow lane has the small padding`() {
        val look = EventBlockLook.of(widthDp = 30f, heightDp = 60f, laneWidthDp = 33f)
        assertEquals(2f, look.padStartDp)
        assertEquals(1f, look.padEndDp)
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
