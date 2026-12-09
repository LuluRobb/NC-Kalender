package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.calendar.GestureEnv.Companion.block
import de.lulurobb.nckalender.viewlogic.period.Period
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The model with a standard test dispatcher and a platform whose queries are slow, fail or are cancelled, so that the
 * timing of preloading, switching and cancelling can be proven in virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarModelAsyncTest {

    private val monday = LocalDate.of(2026, 12, 7)

    /** A platform whose occurrence query takes [delayMs] and counts how many queries run. */
    private class SlowPlatform(private val fake: FakeAppPlatform, private val delayMs: Long) : AppPlatform by fake {
        var started = 0
        var running = 0

        override fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>> = flow {
            started++
            running++
            try {
                delay(delayMs)
                emitAll(fake.occurrences(from, to))
            } finally {
                running--
            }
        }
    }

    /** A platform whose query fails, after delivering [first] when it is given. */
    private class FailingPlatform(private val fake: FakeAppPlatform, private val first: List<Occurrence>?) : AppPlatform by fake {
        override fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>> = flow {
            if (first != null) emit(first)
            throw IllegalStateException("the query failed")
        }
    }

    private fun TestScope.model(platform: (FakeAppPlatform) -> AppPlatform, fake: FakeAppPlatform = FakeAppPlatform(time())): Pair<CalendarModel, AppPlatform> {
        val wrapped = platform(fake)
        return CalendarModel(wrapped, backgroundScope, time(), computeDispatcher = StandardTestDispatcher(testScheduler)) to wrapped
    }

    private fun time() = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }

    @Test
    fun `a slow query shows its page only when the data arrives`() = runTest {
        val (model, _) = model({ SlowPlatform(it, 500) })
        runCurrent()
        assertTrue(model.state.value.pages.isEmpty())
        advanceTimeBy(499)
        runCurrent()
        assertTrue(model.state.value.pages.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(3, model.state.value.pages.size)
    }

    @Test
    fun `a switch waits for the page of its target but not longer than a quarter of a second`() = runTest {
        val (model, _) = model({ SlowPlatform(it, 1000) })
        advanceTimeBy(1001)
        runCurrent()
        model.selectView(CalendarView.MONTH)
        runCurrent()
        assertEquals(CalendarMode.WorkWeek(monday), model.state.value.mode)
        advanceTimeBy(251)
        runCurrent()
        assertTrue(model.state.value.mode is CalendarMode.Month)
        // The month page is still on its way: the old page stays for the transition.
        assertNull(model.state.value.page)
        assertNotNull(model.state.value.pages[Period.WorkWeek(monday)])
        advanceTimeBy(1000)
        runCurrent()
        assertNotNull(model.state.value.page)
    }

    @Test
    fun `a switch to a target that is quick happens as soon as the data is there`() = runTest {
        val (model, _) = model({ SlowPlatform(it, 1000) })
        advanceTimeBy(1001)
        runCurrent()
        // The next week is a neighbour and already loaded: no waiting.
        model.page(1)
        runCurrent()
        assertEquals(CalendarMode.WorkWeek(monday.plusWeeks(1)), model.state.value.mode)
    }

    @Test
    fun `queries of periods that are no longer needed are cancelled`() = runTest {
        val (model, platform) = model({ SlowPlatform(it, 100) })
        val slow = platform as SlowPlatform
        advanceTimeBy(101)
        runCurrent()
        assertEquals(3, slow.running)
        repeat(4) {
            model.page(1)
            advanceTimeBy(101)
            runCurrent()
        }
        assertEquals(3, slow.running)
        assertTrue(slow.started > 3)
        // A query that is still waiting when the period leaves is cancelled at once.
        model.page(1)
        model.page(1)
        runCurrent()
        advanceTimeBy(30)
        runCurrent()
        model.page(1)
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(3, slow.running)
    }

    @Test
    fun `a failing query does not crash and shows an empty period`() = runTest {
        val (model, _) = model({ FailingPlatform(it, first = null) })
        runCurrent()
        assertEquals(3, model.state.value.pages.size)
        assertTrue(model.state.value.page!!.occurrences.isEmpty())
    }

    @Test
    fun `a query that fails after its first result keeps that result`() = runTest {
        val kept = listOf(block(1, 9))
        val (model, _) = model({ FailingPlatform(it, first = kept) })
        runCurrent()
        assertEquals(kept, model.state.value.page!!.occurrences)
    }
}
