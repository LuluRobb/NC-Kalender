package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarModelTest {

    // 9 December 2026 is a Wednesday; the work week starts on Monday 7 December.
    private val monday = LocalDate.of(2026, 12, 7)
    private val workWeek = Period.WorkWeek(monday)

    private class ZoneBox(var value: ZoneId = ZoneOffset.UTC)

    private class Env(
        val platform: FakeAppPlatform,
        val model: CalendarModel,
        val clock: MutableClock,
        val zone: ZoneBox,
    )

    private fun withModel(
        mode: CalendarMode? = null,
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val clock = MutableClock(TEST_NOW)
        val zone = ZoneBox()
        val time = TimeSource(clock) { zone.value }
        val platform = FakeAppPlatform(time)
        val model = CalendarModel(platform, backgroundScope, time, mode, UnconfinedTestDispatcher(testScheduler))
        block(Env(platform, model, clock, zone))
    }

    private fun occurrence(
        id: Long,
        start: String,
        end: String,
        calendar: Long = 1,
        readOnly: Boolean = false,
    ) = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(calendar),
        title = "Event $id",
        location = null,
        time = EventTime.Timed(Instant.parse(start), Instant.parse(end), "UTC"),
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = readOnly,
        hasConflict = false,
    )

    private fun calendarInfo(id: Long, hidden: Boolean) = CalendarInfo(
        id = CalendarId(id),
        displayName = "Calendar $id",
        color = 0xFF2D6FD6.toInt(),
        serverColor = null,
        colorOverride = null,
        kind = CalendarKind.OWN,
        shareKind = ShareKind.NONE,
        ownerName = null,
        rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
        components = setOf(ComponentType.VEVENT),
        hidden = hidden,
        order = id.toInt(),
        isServerDefault = id == 1L,
    )

    @Test
    fun `the model starts in the persisted view of today`() = withModel { env ->
        val state = env.model.state.value
        assertEquals(CalendarMode.WorkWeek(monday), state.mode)
        assertEquals(workWeek, state.period)
        assertEquals(LocalDate.of(2026, 12, 9), state.today)
        assertEquals(TEST_NOW, state.now)
        assertEquals(50, state.title.weekNumber)
    }

    @Test
    fun `the visible period and both neighbours are loaded`() = withModel { env ->
        val expected = setOf(Period.WorkWeek(monday.minusWeeks(1)), workWeek, Period.WorkWeek(monday.plusWeeks(1)))
        assertEquals(expected, env.model.state.value.pages.keys)
        assertNotNull(env.model.state.value.page)
    }

    @Test
    fun `occurrences become blocks of the right day column`() = withModel { env ->
        env.platform.occurrenceList.value = listOf(
            occurrence(1, "2026-12-09T09:00:00Z", "2026-12-09T10:00:00Z"),
            occurrence(2, "2026-12-14T09:00:00Z", "2026-12-14T10:00:00Z"),
        )
        val page = assertNotNull(env.model.state.value.page)
        assertEquals(listOf(ObjectId(1)), page.occurrences.map { it.ref.objectId })
        val event = page.grid!!.events.single()
        assertEquals(2, event.column)
        // The next week has the other event in its first column.
        val next = assertNotNull(env.model.state.value.pages[Period.WorkWeek(monday.plusWeeks(1))])
        assertEquals(0, next.grid!!.events.single().column)
    }

    @Test
    fun `paging keeps the loaded neighbour and drops the far one`() = withModel { env ->
        env.model.page(1)
        val state = env.model.state.value
        assertEquals(CalendarMode.WorkWeek(monday.plusWeeks(1)), state.mode)
        assertEquals(
            setOf(Period.WorkWeek(monday), Period.WorkWeek(monday.plusWeeks(1)), Period.WorkWeek(monday.plusWeeks(2))),
            state.pages.keys,
        )
    }

    @Test
    fun `a changed platform list reaches the page`() = withModel { env ->
        assertTrue(env.model.state.value.page!!.occurrences.isEmpty())
        env.platform.occurrenceList.value = listOf(occurrence(1, "2026-12-08T09:00:00Z", "2026-12-08T10:00:00Z"))
        assertEquals(1, env.model.state.value.page!!.occurrences.size)
        env.platform.occurrenceList.value = emptyList()
        assertTrue(env.model.state.value.page!!.occurrences.isEmpty())
    }

    @Test
    fun `occurrences of hidden calendars are not shown`() = withModel { env ->
        env.platform.calendars.value = listOf(calendarInfo(1, hidden = false), calendarInfo(2, hidden = true))
        env.platform.occurrenceList.value = listOf(
            occurrence(1, "2026-12-09T09:00:00Z", "2026-12-09T10:00:00Z", calendar = 1),
            occurrence(2, "2026-12-09T11:00:00Z", "2026-12-09T12:00:00Z", calendar = 2),
        )
        assertEquals(listOf(ObjectId(1)), env.model.state.value.page!!.occurrences.map { it.ref.objectId })
        env.platform.setCalendarHidden(CalendarId(2), false)
        assertEquals(2, env.model.state.value.page!!.occurrences.size)
    }

    @Test
    fun `the switcher changes the view and remembers it`() = withModel { env ->
        env.model.selectView(CalendarView.WEEK)
        assertEquals(CalendarMode.Week(monday), env.model.state.value.mode)
        assertEquals(CalendarView.WEEK, env.platform.settings.value.lastView)
        assertEquals(CalendarView.WEEK, env.model.state.value.selectedView)
        env.model.selectView(CalendarView.MONTH)
        assertTrue(env.model.state.value.mode is CalendarMode.Month)
        assertEquals(CalendarView.MONTH, env.platform.settings.value.lastView)
    }

    @Test
    fun `the week type pages carry a layout and the month does not yet`() = withModel { env ->
        assertNotNull(env.model.state.value.page!!.grid)
        env.model.selectView(CalendarView.MONTH)
        assertNull(env.model.state.value.page!!.grid)
    }

    @Test
    fun `today goes to the current week or asks to scroll to the current time`() = withModel { env ->
        env.model.page(3)
        assertTrue(env.model.state.value.todayState.highlighted)
        assertEquals(TodayAction.GO_TO_TODAY, env.model.onTodayClicked())
        assertEquals(CalendarMode.WorkWeek(monday), env.model.state.value.mode)
        assertEquals(TodayAction.SCROLL_TO_NOW, env.model.onTodayClicked())
        assertEquals(CalendarMode.WorkWeek(monday), env.model.state.value.mode)
    }

    @Test
    fun `the day view and the way back`() = withModel { env ->
        env.model.openDay(LocalDate.of(2026, 12, 9))
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), env.model.state.value.mode)
        assertNull(env.model.state.value.selectedView)
        env.model.leaveDay()
        val mode = env.model.state.value.mode
        assertTrue(mode is CalendarMode.Month && mode.selected == LocalDate.of(2026, 12, 9))
    }

    @Test
    fun `the hour height is clamped and stored on request`() = withModel { env ->
        assertEquals(60f, env.model.state.value.hourHeightDp)
        env.model.setHourHeight(300f)
        assertEquals(160f, env.model.state.value.hourHeightDp)
        assertEquals(60, env.platform.settings.value.hourHeightDp)
        env.model.setHourHeight(10f, persist = true)
        assertEquals(14f, env.model.state.value.hourHeightDp)
        assertEquals(14, env.platform.settings.value.hourHeightDp)
    }

    @Test
    fun `a short hour height makes short events share lanes the way they are drawn`() = withModel { env ->
        // Two events of 10 minutes that follow each other: at 60 dp the 20 dp minimum block is 20 minutes long, so they overlap.
        env.platform.occurrenceList.value = listOf(
            occurrence(1, "2026-12-09T09:00:00Z", "2026-12-09T09:10:00Z"),
            occurrence(2, "2026-12-09T09:10:00Z", "2026-12-09T09:20:00Z"),
        )
        assertEquals(setOf(2), env.model.state.value.page!!.grid!!.events.map { it.placement.laneCount }.toSet())
        env.model.setHourHeight(160f)
        assertEquals(setOf(1), env.model.state.value.page!!.grid!!.events.map { it.placement.laneCount }.toSet())
    }

    @Test
    fun `a new week start rebuilds the week from its anchor`() = withModel(mode = CalendarMode.Week(monday)) { env ->
        env.platform.updateSettings { it.copy(weekStart = WeekStart.SUNDAY) }
        assertEquals(CalendarMode.Week(LocalDate.of(2026, 12, 6)), env.model.state.value.mode)
        assertEquals(WeekStart.SUNDAY, env.model.state.value.weekStart)
    }

    @Test
    fun `the clock ticks at every minute`() = withModel { env ->
        env.clock.now = TEST_NOW.plusSeconds(30 * 60)
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(TEST_NOW.plusSeconds(30 * 60), env.model.state.value.now)
    }

    @Test
    fun `a zone change reloads the periods in the new zone`() = withModel { env ->
        // Wednesday 23:30 UTC is already Thursday in Berlin (UTC+1 in December).
        env.platform.occurrenceList.value = listOf(occurrence(1, "2026-12-09T23:30:00Z", "2026-12-10T00:00:00Z"))
        assertEquals(2, env.model.state.value.page!!.grid!!.events.single().column)
        env.zone.value = ZoneId.of("Europe/Berlin")
        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(ZoneId.of("Europe/Berlin"), env.model.state.value.zone)
        assertEquals(3, env.model.state.value.page!!.grid!!.events.single().column)
    }

    @Test
    fun `a given initial mode wins over the persisted view`() = withModel(mode = CalendarMode.Week(monday)) { env ->
        assertEquals(CalendarMode.Week(monday), env.model.state.value.mode)
        assertEquals(7, env.model.state.value.page!!.grid!!.days.size)
    }
}
