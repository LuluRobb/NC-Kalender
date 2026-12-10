package de.lulurobb.nckalender.ui.components

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The close rule of sheets and drawer (DA-05). */
class DragRulesTest {

    @Test
    fun `a sheet dragged past a third of its height closes`() {
        assertTrue(shouldCloseByDrag(distancePx = 101f, velocity = 0f, sizePx = 300))
    }

    @Test
    fun `a short slow drag springs back`() {
        assertFalse(shouldCloseByDrag(distancePx = 90f, velocity = 200f, sizePx = 300))
        assertFalse(shouldCloseByDrag(distancePx = 100f, velocity = 0f, sizePx = 300))
    }

    @Test
    fun `a fast fling closes even after a short drag`() {
        assertTrue(shouldCloseByDrag(distancePx = 10f, velocity = 2_000f, sizePx = 300))
    }

    @Test
    fun `a fling against the closing direction does not close`() {
        assertFalse(shouldCloseByDrag(distancePx = 10f, velocity = -2_000f, sizePx = 300))
    }
}
