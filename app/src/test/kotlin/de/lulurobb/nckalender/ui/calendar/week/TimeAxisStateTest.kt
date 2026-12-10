package de.lulurobb.nckalender.ui.calendar.week

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeAxisStateTest {

    @Test
    fun `without a stored offset the axis opens with the focus minute 40 percent from the top`() {
        val state = TimeAxisState(hourHeightDp = 60f, focusMinute = 10 * 60)
        // 10:00 at 60 px per hour is 600 px, the viewport is 1000 px: 600 - 400.
        assertEquals(200f, state.resolveScroll(60f, 1000f, 0f))
        assertFalse(state.hasExplicitScroll)
    }

    @Test
    fun `the initial position stays inside the content`() {
        val early = TimeAxisState(focusMinute = 0)
        assertEquals(0f, early.resolveScroll(60f, 1000f, 160f))
        val late = TimeAxisState(focusMinute = 24 * 60)
        assertEquals(24 * 60f + 160f - 1000f, late.resolveScroll(60f, 1000f, 160f))
    }

    @Test
    fun `a stored offset is used and clamped by the reader`() {
        val state = TimeAxisState()
        state.scrollTo(300f)
        assertTrue(state.hasExplicitScroll)
        assertEquals(300f, state.resolveScroll(60f, 1000f, 160f))
        state.scrollTo(99999f)
        assertEquals(24 * 60f + 160f - 1000f, state.resolveScroll(60f, 1000f, 160f))
        state.scrollTo(-5f)
        assertEquals(0f, state.resolveScroll(60f, 1000f, 160f))
    }

    @Test
    fun `focusing forgets the stored offset`() {
        val state = TimeAxisState(focusMinute = 480)
        state.scrollTo(700f)
        state.focusOn(12 * 60)
        assertFalse(state.hasExplicitScroll)
        assertEquals(12 * 60, state.focusMinute)
    }

    @Test
    fun `the hour height is clamped to the design limits`() {
        val state = TimeAxisState(hourHeightDp = 500f)
        assertEquals(160f, state.hourHeightDp)
        state.setHourHeight(3f)
        assertEquals(14f, state.hourHeightDp)
    }

    @Test
    fun `a page that fits on the screen cannot scroll`() {
        val state = TimeAxisState()
        state.scrollTo(100f)
        // 24 hours of 14 px are 336 px, with 160 px padding 496 px: a viewport of 600 px shows everything.
        assertEquals(0f, state.resolveScroll(14f, 600f, 160f))
    }
}
