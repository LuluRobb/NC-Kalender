package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PinchZoomTest {

    @Test
    fun `AN-08 the hour height follows the finger distance within the limits`() {
        assertEquals(120f, PinchZoom.hourHeight(60f, 100f, 200f, 600f, 14f, 160f), 0.001f)
        assertEquals(30f, PinchZoom.hourHeight(60f, 100f, 50f, 600f, 14f, 160f), 0.001f)
        assertEquals(160f, PinchZoom.hourHeight(60f, 100f, 900f, 600f, 14f, 160f), 0.001f)
        // the viewport raises the lower limit: 1200 px for 24 hours means at least 50
        assertEquals(50f, PinchZoom.hourHeight(60f, 100f, 10f, 1200f, 14f, 160f), 0.001f)
        // fingers at the same place at start: no change
        assertEquals(60f, PinchZoom.hourHeight(60f, 0f, 80f, 600f, 14f, 160f), 0.001f)
    }

    @Test
    fun `AN-08 the time under the focus point stays under it`() {
        // hour 9.9 under a focus 294 px below the top; after doubling it must still be there
        val scroll = PinchZoom.scrollFor(60f, 120f, 300f, 294f, 294f, 600f, 160f)
        assertEquals(894f, scroll, 0.01f)
        // moving the focus while spreading moves the content with it
        assertEquals(694f, PinchZoom.scrollFor(60f, 120f, 300f, 294f, 494f, 600f, 160f), 0.01f)
    }

    @Test
    fun `AN-08 the scroll offset stays inside the content`() {
        assertEquals(0f, PinchZoom.scrollFor(60f, 25f, 0f, 100f, 400f, 600f, 160f), 0.001f)
        assertEquals(TimeAxisMax.of(160f), PinchZoom.scrollFor(60f, 160f, 3000f, 300f, 0f, 600f, 160f), 0.001f)
    }

    /** Max scroll at hour height [h], viewport 600, padding 160. */
    private object TimeAxisMax {
        fun of(h: Float): Float = 24f * h + 160f - 600f
    }

    @Test
    fun `distance of two points`() {
        assertEquals(5f, PinchZoom.distance(Offset2(0f, 0f), Offset2(3f, 4f)), 0.0001f)
    }
}

class AutoScrollTest {

    private val config = GestureConfig.fromDensity(1f)
    private val metrics = GridMetrics.fromDensity(1f)
    private val days: List<LocalDate> = (0..4).map { LocalDate.of(2026, 12, 7).plusDays(it.toLong()) }

    private fun geometry(scrollY: Float, hourHeight: Float = 60f): GridGeometry =
        GridGeometry(WeekGridLayout.build(days, emptyList(), BERLIN, 20), metrics, 550f, 600f, hourHeight, scrollY)

    @Test
    fun `GE-13 no scrolling in the middle`() {
        assertEquals(0f, AutoScroll.speed(300f, geometry(300f), config))
    }

    @Test
    fun `GE-13 the speed grows linearly to one hour per second at the edges`() {
        val g = geometry(300f)
        assertEquals(60f, AutoScroll.speed(g.gridTop + g.viewportHeight, g, config), 0.001f)
        assertEquals(30f, AutoScroll.speed(g.gridTop + g.viewportHeight - 28f, g, config), 0.001f)
        assertEquals(-60f, AutoScroll.speed(g.gridTop, g, config), 0.001f)
        assertEquals(-30f, AutoScroll.speed(g.gridTop + 28f, g, config), 0.001f)
        assertEquals(0f, AutoScroll.speed(g.gridTop + 56f, g, config), 0.001f)
    }

    @Test
    fun `GE-13 the speed scales with the hour height`() {
        val g = geometry(300f, hourHeight = 120f)
        assertEquals(120f, AutoScroll.speed(g.gridTop + g.viewportHeight, g, config), 0.001f)
    }

    @Test
    fun `GE-13 no scrolling past the top or the end of the axis`() {
        val top = geometry(0f)
        assertEquals(0f, AutoScroll.speed(top.gridTop + 5f, top, config))
        val end = geometry(top.maxScrollY)
        assertEquals(0f, AutoScroll.speed(end.gridTop + end.viewportHeight - 5f, end, config))
        // but the other direction still works there
        assertEquals(true, AutoScroll.speed(end.gridTop + 5f, end, config) < 0f)
    }

    @Test
    fun `GE-13 the part of the viewport under the navigation bar does not count`() {
        val covered = config.copy(autoScrollBottomInsetPx = 72f)
        val g = geometry(300f)
        // 40 above the real bottom is inside the covered part: full speed range moves up by 72
        assertEquals(true, AutoScroll.speed(g.gridTop + g.viewportHeight - 100f, g, covered) > 0f)
        assertEquals(0f, AutoScroll.speed(g.gridTop + g.viewportHeight - 100f, g, config))
    }
}
