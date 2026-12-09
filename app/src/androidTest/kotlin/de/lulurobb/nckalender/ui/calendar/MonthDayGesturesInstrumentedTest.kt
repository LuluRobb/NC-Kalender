package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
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
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * Instrumented tests of the month and the day pointer pipeline (m14), written for a device or emulator and not run in the
 * build session. The route runs on the real model with the fake platform and a fixed clock (Wednesday 9 December 2026, 10:20,
 * Europe/Berlin). Cells are found by their descriptions, built from the string resources, so no German text is in the tests.
 *
 * - tap selects a day, a second tap on a day with events opens the day view;
 * - a long press and drag over days in two weeks opens one all-day form;
 * - a horizontal swipe pages and does not start a range;
 * - in the day view a vertical swipe scrolls the list and a horizontal one changes the day.
 */
class MonthDayGesturesInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val now = LocalDate.of(2026, 12, 9).atTime(10, 20).atZone(zone).toInstant()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var platform: FakeAppPlatform
    private lateinit var model: CalendarModel
    private val forms = mutableListOf<Triple<LocalDateTime, LocalDateTime, Boolean>>()

    private fun event(id: Long, day: Int, hour: Int) = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(1),
        title = "Termin $id",
        location = null,
        time = EventTime.Timed(
            LocalDate.of(2026, 12, day).atTime(hour, 0).atZone(zone).toInstant(),
            LocalDate.of(2026, 12, day).atTime(hour, 30).atZone(zone).toInstant(),
            zone.id,
        ),
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    private fun launch(mode: CalendarMode, events: List<Occurrence>) {
        val time = TimeSource(Clock.fixed(now, zone)) { zone }
        platform = FakeAppPlatform(time)
        platform.calendars.value = listOf(
            CalendarInfo(
                id = CalendarId(1), displayName = "Persönlich", color = 0xFF2D6FD6.toInt(), serverColor = null, colorOverride = null,
                kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
                rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
                components = setOf(ComponentType.VEVENT), hidden = false, order = 0, isServerDefault = true,
            ),
        )
        platform.occurrenceList.value = events
        // On the main thread like in the app: the model starts its loaders in the constructor, and its collectors run on the
        // main thread; built on the test thread, both touched the loader map at once (ConcurrentModificationException).
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model = CalendarModel(platform, scope, time, initialMode = mode)
        }
        rule.setContent {
            NcTheme(dark = false) {
                Box(Modifier.fillMaxSize()) {
                    CalendarRoute(
                        model = model,
                        syncHint = null,
                        onMenu = {},
                        onSyncHint = {},
                        onAdd = {},
                        onOpenDetail = {},
                        onOpenNewForm = { start, end, allDay -> forms += Triple(start, end, allDay) },
                        bottomBarHeight = 72.dp,
                    )
                }
            }
        }
    }

    @After
    fun tearDown() {
        scope.coroutineContext[Job]?.cancel()
    }

    /** The node of a day cell: its description starts with "weekday, day. month" from the resources. */
    private fun cell(day: LocalDate): SemanticsNodeInteraction {
        val weekdays = context.resources.getStringArray(R.array.calendar_weekdays_long)
        val months = context.resources.getStringArray(R.array.calendar_months_long)
        val text = context.getString(R.string.calendar_cd_day_header, weekdays[day.dayOfWeek.value - 1], day.dayOfMonth, months[day.monthValue - 1])
        return rule.onNodeWithContentDescription(text, substring = true)
    }

    private fun center(node: SemanticsNodeInteraction): Offset = node.fetchSemanticsNode().boundsInRoot.center

    @Test
    fun aTapSelectsADayAndASecondTapOnADayWithEventsOpensTheDayView() {
        launch(CalendarMode.Month(YearMonth.of(2026, 12), null), listOf(event(1, 10, 9)))
        cell(LocalDate.of(2026, 12, 10)).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(CalendarMode.Month(YearMonth.of(2026, 12), LocalDate.of(2026, 12, 10)), model.state.value.mode)
        cell(LocalDate.of(2026, 12, 10)).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 10)), model.state.value.mode)
    }

    @Test
    fun aSecondTapOnAnEmptyDayOpensTheFormForThatDay() {
        launch(CalendarMode.Month(YearMonth.of(2026, 12), null), emptyList())
        repeat(2) { cell(LocalDate.of(2026, 12, 17)).performTouchInput { click() } }
        rule.waitForIdle()
        assertEquals(1, forms.size)
        assertEquals(LocalDate.of(2026, 12, 17), forms.single().first.toLocalDate())
        assertEquals(false, forms.single().third)
    }

    @Test
    fun aLongPressAndDragAcrossTwoWeeksOpensOneAllDayForm() {
        launch(CalendarMode.Month(YearMonth.of(2026, 12), null), emptyList())
        val from = center(cell(LocalDate.of(2026, 12, 11)))
        val to = center(cell(LocalDate.of(2026, 12, 15)))
        rule.onRoot().performTouchInput {
            down(from)
            advanceEventTime(600)
            moveTo(to)
            up()
        }
        rule.waitForIdle()
        assertEquals(1, forms.size)
        assertEquals(LocalDate.of(2026, 12, 11), forms.single().first.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 15), forms.single().second.toLocalDate())
        assertTrue(forms.single().third)
    }

    @Test
    fun aHorizontalSwipeBeforeTheLongPressPagesAndStartsNoRange() {
        launch(CalendarMode.Month(YearMonth.of(2026, 12), null), emptyList())
        rule.onRoot().performTouchInput { swipeLeft(durationMillis = 120) }
        rule.waitForIdle()
        assertEquals(YearMonth.of(2027, 1), (model.state.value.mode as CalendarMode.Month).month)
        assertTrue(forms.isEmpty())
        assertEquals(null, model.dayRange.value)
    }

    @Test
    fun inTheDayViewAVerticalSwipeScrollsTheListAndAHorizontalOneChangesTheDay() {
        val events = (6..21).map { event(it.toLong(), 9, it) }
        launch(CalendarMode.Day(LocalDate.of(2026, 12, 9)), events)
        rule.onRoot().performTouchInput { swipeUp(durationMillis = 200) }
        rule.waitForIdle()
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 9)), model.state.value.mode)
        rule.onRoot().performTouchInput { swipeLeft(durationMillis = 120) }
        rule.waitForIdle()
        assertEquals(CalendarMode.Day(LocalDate.of(2026, 12, 10)), model.state.value.mode)
    }
}
