package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.viewlogic.ref
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swipe, scroll, tap and double tap of the week machine without a selection (9.7, GE-01, GE-04, GE-10, GE-15). */
class WeekGestureTouchTest {

    @Test
    fun `GE-10 a horizontal move beyond the slop is a swipe that the machine claims`() {
        val rig = WeekRig()
        rig.down(rig.x(2), rig.y(8), 0)
        assertEquals(TouchPhase.PRESSED, rig.phase)
        val small = rig.move(rig.x(2) - 5f, rig.y(8), 20)
        assertEquals(GestureResult.NONE, small)
        val result = rig.move(rig.x(2) - 100f, rig.y(8), 50)
        assertEquals(TouchPhase.SWIPING, rig.phase)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(-100f)), result.effects)
        assertTrue(result.consume)
    }

    @Test
    fun `GE-10 releasing a swipe over the threshold pages and settles the page`() {
        val rig = WeekRig()
        rig.down(rig.x(2), rig.y(8), 0)
        rig.move(rig.x(2) - 100f, rig.y(8), 50)
        val left = rig.up(rig.x(2) - 100f, rig.y(8), 100)
        assertEquals(listOf(GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)), left.effects)
        assertTrue(left.consume)
        assertEquals(TouchPhase.IDLE, rig.phase)

        rig.down(rig.x(2), rig.y(8), 1000)
        rig.move(rig.x(2) + 120f, rig.y(8), 1050)
        val right = rig.up(rig.x(2) + 120f, rig.y(8), 1100)
        assertEquals(listOf(GestureEffect.SwipeProgress(0f), GestureEffect.Page(-1)), right.effects)
    }

    @Test
    fun `GE-10 a short slow swipe settles back and a short fast flick pages`() {
        val rig = WeekRig()
        rig.down(rig.x(2), rig.y(8), 0)
        rig.move(rig.x(2) - 50f, rig.y(8), 300)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), rig.up(rig.x(2) - 50f, rig.y(8), 500).effects)

        rig.down(rig.x(2), rig.y(8), 1000)
        rig.move(rig.x(2) - 40f, rig.y(8), 1050)
        val flick = rig.up(rig.x(2) - 40f, rig.y(8), 1100)
        assertEquals(listOf(GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)), flick.effects)

        rig.down(rig.x(2), rig.y(8), 2000)
        rig.move(rig.x(2) - 40f, rig.y(8), 2300)
        val slow = rig.up(rig.x(2) - 40f, rig.y(8), 2400)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), slow.effects)
    }

    @Test
    fun `GE-10 a swipe may start on an event and no long press follows`() {
        val rig = WeekRig()
        rig.down(rig.x(1), rig.y(11), 0)
        rig.move(rig.x(1) + 60f, rig.y(11), 30)
        assertEquals(TouchPhase.SWIPING, rig.phase)
        assertEquals(GestureResult.NONE, rig.timeout(400))
        assertNull(rig.selection)
    }

    @Test
    fun `GE-10 a vertical move is a scroll that is not claimed and opens nothing`() {
        val rig = WeekRig()
        rig.down(rig.x(1), rig.y(11), 0)
        val move = rig.move(rig.x(1) + 2f, rig.y(11) + 60f, 40)
        assertEquals(TouchPhase.SCROLLING, rig.phase)
        assertEquals(GestureResult.NONE, move)
        assertEquals(GestureResult.NONE, rig.move(rig.x(1), rig.y(11) + 120f, 80))
        assertEquals(GestureResult.NONE, rig.up(rig.x(1), rig.y(11) + 120f, 120))
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertEquals(GestureResult.NONE, rig.timeout(400))
    }

    @Test
    fun `GE-04 a tap on an event opens its detail, also a read-only one`() {
        val rig = WeekRig()
        val writable = rig.tap(rig.x(1), rig.y(11))
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDetail(ref(1))), writable.effects)
        assertTrue(writable.consume)
        val locked = rig.tap(rig.x(2), rig.y(11), 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDetail(ref(2))), locked.effects)
    }

    @Test
    fun `GE-04 a tap on an all-day bar opens its detail`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip)
        val result = rig.tap(rig.x(1), 65f)
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDetail(ref(5))), result.effects)
    }

    @Test
    fun `GE-01 a tap on free time, the day header or the free strip does nothing`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(8)))
        assertEquals(GestureResult.NONE, rig.tap(rig.x(1), 20f, 1000))
        assertEquals(GestureResult.NONE, rig.tap(rig.x(4), 65f, 2000))
        assertEquals(GestureResult.NONE, rig.tap(20f, rig.y(8), 3000))
    }

    @Test
    fun `GE-15 two taps on free time within 300 ms and 24 px open the form at that spot`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(10, 29), 0)
        val second = rig.tap(rig.x(0) + 10f, rig.y(10, 29), 200)
        assertEquals(
            listOf<GestureEffect>(GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 7, 10, 15), LocalDateTime.of(2026, 12, 7, 11, 15), false)),
            second.effects,
        )
        assertTrue(second.consume)
        // the pair is used up: a third tap right after starts a new pair
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(10, 29), 300))
    }

    @Test
    fun `GE-15 the form takes the default duration and the tapped day`() {
        val rig = WeekRig(defaultDuration = 90)
        rig.tap(rig.x(3), rig.y(8, 40), 0)
        val second = rig.tap(rig.x(3), rig.y(8, 40), 100)
        assertEquals(
            listOf<GestureEffect>(GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 10, 8, 30), LocalDateTime.of(2026, 12, 10, 10, 0), false)),
            second.effects,
        )
    }

    @Test
    fun `GE-15 too slow or too far apart is no double tap`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(10), 0)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(10), 400))
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0) + 40f, rig.y(10), 500))
        // the last tap counts as a first tap again
        assertEquals(1, rig.tap(rig.x(0) + 40f, rig.y(10), 600).effects.size)
    }

    @Test
    fun `GE-15 no double tap on an event, a bar or the day header`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip)
        rig.tap(rig.x(1), rig.y(11), 0)
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDetail(ref(1))), rig.tap(rig.x(1), rig.y(11), 100).effects)
        rig.tap(rig.x(1), 65f, 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.OpenDetail(ref(5))), rig.tap(rig.x(1), 65f, 1100).effects)
        rig.tap(rig.x(1), 20f, 2000)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(1), 20f, 2100))
        rig.tap(rig.x(4), 65f, 3000)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(4), 65f, 3100))
    }

    @Test
    fun `GE-15 a tap on an event between two taps on free time breaks the pair`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(8), 0)
        rig.tap(rig.x(1), rig.y(11), 100)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(8), 150))
    }

    @Test
    fun `GE-15 a swipe or a scroll between the taps breaks the pair`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(8), 0)
        rig.down(rig.x(0), rig.y(8), 60)
        rig.move(rig.x(0), rig.y(8) + 40f, 80)
        rig.up(rig.x(0), rig.y(8) + 40f, 90)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(8), 120))
    }

    @Test
    fun `GE-15 taps on two different weeks are no pair`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(8), 0)
        rig.weekShift = 1
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(8), 100))
    }

    @Test
    fun `GE-02 a hold that the timer event has not announced yet still counts as long press`() {
        val rig = WeekRig()
        rig.down(rig.x(0), rig.y(10, 29), 0)
        val result = rig.move(rig.x(0) + 1f, rig.y(10, 29), 500)
        assertTrue(result.effects.first() == GestureEffect.Haptic(HapticKind.LONG_PRESS))
        assertTrue(rig.selection is ActiveSelection.Draft)
    }

    @Test
    fun `GE-10 cancel in the middle of a swipe settles without paging`() {
        val rig = WeekRig()
        rig.down(rig.x(2), rig.y(8), 0)
        rig.move(rig.x(2) - 150f, rig.y(8), 50)
        val result = rig.send(GestureInput.Cancel)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), result.effects)
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertFalse(rig.send(GestureInput.Up(de.lulurobb.nckalender.viewlogic.grid.Offset2(0f, 0f), 100)).consume)
    }
}
