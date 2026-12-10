package de.lulurobb.nckalender.viewlogic.grid

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeAxisTest {

    @Test
    fun `AN-08 hour height is clamped between 14 and 160 dp`() {
        assertEquals(14f, TimeAxis.clampHourHeight(3f))
        assertEquals(14f, TimeAxis.clampHourHeight(14f))
        assertEquals(60f, TimeAxis.clampHourHeight(60f))
        assertEquals(160f, TimeAxis.clampHourHeight(500f))
    }

    @Test
    fun `max scroll is content plus bottom padding minus viewport and never negative`() {
        assertEquals(840f, TimeAxis.maxScroll(60f, 600f))
        assertEquals(920f, TimeAxis.maxScroll(60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
        assertEquals(0f, TimeAxis.maxScroll(14f, 2000f))
    }

    @Test
    fun `AN-07 the current time opens 40 percent from the top`() {
        // 12:00 at hour height 60 is at 720, viewport 600: 720 - 240
        assertEquals(480f, TimeAxis.initialScroll(12 * 60, 60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
    }

    @Test
    fun `AN-07 early in the morning the axis stays at the top`() {
        assertEquals(0f, TimeAxis.initialScroll(0, 60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
        assertEquals(0f, TimeAxis.initialScroll(3 * 60, 60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
    }

    @Test
    fun `AN-07 late in the evening the 40 percent position is reachable thanks to the bottom padding`() {
        // 23:30 at 60: 1410 - 240 = 1170, the padding makes the maximum 920 but 1170 is more, so it stops at the end
        assertEquals(920f, TimeAxis.initialScroll(23 * 60 + 30, 60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
        // without the padding the now line would be pinned to the bottom edge
        assertEquals(840f, TimeAxis.initialScroll(23 * 60 + 30, 60f, 600f))
        // 19:00: 1140 - 240 = 900 is reachable with the padding (maximum 920), without it the maximum 840 stops it earlier
        assertEquals(900f, TimeAxis.initialScroll(19 * 60, 60f, 600f, TimeAxis.BOTTOM_PADDING_DP))
        assertEquals(840f, TimeAxis.initialScroll(19 * 60, 60f, 600f))
    }

    @Test
    fun `AN-13 the hour label near the now label is hidden`() {
        // now 10:05 at hour height 60: 10:00 is 5 away, 11:00 is 55 away
        assertTrue(TimeAxis.hourLabelHidden(10, 10 * 60 + 5, 60f))
        assertFalse(TimeAxis.hourLabelHidden(11, 10 * 60 + 5, 60f))
        // at the smallest hour height neighbouring labels are all closer than 14
        assertTrue(TimeAxis.hourLabelHidden(11, 10 * 60 + 5, 14f))
    }

    @Test
    fun `AN-13 the distance unit is the one of the hour height`() {
        // density 2: hour height 120 px, distance 28 px
        assertTrue(TimeAxis.hourLabelHidden(10, 10 * 60 + 10, 120f, minDistance = 28f))
        assertFalse(TimeAxis.hourLabelHidden(10, 10 * 60 + 20, 120f, minDistance = 28f))
    }
}
