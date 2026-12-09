package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.center
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.up
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.R
import androidx.compose.foundation.layout.fillMaxSize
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
import de.lulurobb.nckalender.ui.common.AppLocale
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Instrumented tests of the gesture adapters on a real touch pipeline (A12): the pointer routing that the JVM tests of the
 * machines and controllers cannot see. Written for a device or an emulator (`connectedDebugAndroidTest`); they have not been run
 * here, there is no emulator in the build session. The route runs on the real model with the fake platform and a fixed clock
 * (Wednesday 9 December 2026, 10:20, Europe/Berlin); one event stands at 10:00 to 11:00 on that day.
 *
 * - long press, then drag: a changed time is saved when the selection ends;
 * - pinch, then cancel: the hour height that was reached is stored (A6);
 * - end of a selection while the auto-scroll runs: the time axis stands still afterwards (A3);
 * - a touch that stops a fling is no tap on the grid (A1).
 */
class CalendarGesturesInstrumentedTest {

    @get:Rule
    val rule = createComposeRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val now: Instant = LocalDate.of(2026, 12, 9).atTime(10, 20).atZone(zone).toInstant()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var platform: FakeAppPlatform
    private lateinit var model: CalendarModel
    private val opened = mutableListOf<OccurrenceRef>()

    private val event = Occurrence(
        ref = OccurrenceRef(ObjectId(1), ""),
        calendarId = CalendarId(1),
        title = "Besprechung",
        location = null,
        time = EventTime.Timed(
            LocalDate.of(2026, 12, 9).atTime(10, 0).atZone(zone).toInstant(),
            LocalDate.of(2026, 12, 9).atTime(11, 0).atZone(zone).toInstant(),
            zone.id,
        ),
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    @Before
    fun setUp() {
        val time = TimeSource(Clock.fixed(now, zone)) { zone }
        platform = FakeAppPlatform(time)
        platform.calendars.value = listOf(
            CalendarInfo(
                id = CalendarId(1), displayName = "Persönlich", color = event.color, serverColor = null, colorOverride = null,
                kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
                rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
                components = setOf(ComponentType.VEVENT), hidden = false, order = 0, isServerDefault = true,
            ),
        )
        platform.occurrenceList.value = listOf(event)
        // On the main thread like in the app: the model starts its loaders in the constructor, and its collectors run on the
        // main thread; built on the test thread, both touched the loader map at once (ConcurrentModificationException).
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model = CalendarModel(platform, scope, time, initialMode = CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)))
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
                        onOpenDetail = { opened += it },
                        onOpenNewForm = { _, _, _ -> },
                        bottomBarHeight = 72.dp,
                    )
                }
            }
        }
    }

    @After
    fun tearDown() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * The event block by its description, built like the app builds it: the template from the resources of the app's language
     * and the times from [AppLocale] (24 h in German, the system setting in English), so the test runs in either language and
     * on a 12 h device.
     */
    private fun block() = rule.onNodeWithContentDescription(
        context.getString(
            R.string.calendar_cd_event_timed,
            "Besprechung",
            AppLocale.clock(LocalTime.of(10, 0)),
            AppLocale.clock(LocalTime.of(11, 0)),
        ),
        substring = true,
    )

    private fun timeAxis() = rule.onNodeWithContentDescription(context.getString(R.string.calendar_cd_time_axis))

    private fun scrollOffset(): Float = timeAxis().fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun longPressThenDragMovesTheEventAndSavesWhenTheSelectionEnds() {
        val oneHour = with(rule.density) { 60.dp.toPx() }
        block().performTouchInput {
            down(center)
            advanceEventTime(600)
            moveBy(Offset(0f, oneHour))
            up()
        }
        rule.runOnIdle { model.endSelection() }
        rule.waitForIdle()
        assertEquals(1, platform.movedEvents.size)
        val moved = platform.movedEvents.single().third as EventTime.Timed
        assertEquals(event.time.let { (it as EventTime.Timed).start.plusSeconds(3600) }, moved.start)
    }

    @Test
    fun aPinchThatIsCancelledStillStoresTheHourHeight() {
        val before = platform.settings.value.hourHeightDp
        timeAxis().performTouchInput {
            val a = center + Offset(0f, -50f)
            val b = center + Offset(0f, 50f)
            down(0, a)
            down(1, b)
            moveTo(0, a + Offset(0f, -120f))
            moveTo(1, b + Offset(0f, 120f))
            cancel()
        }
        rule.waitForIdle()
        assertTrue("the hour height was not stored", platform.settings.value.hourHeightDp != before)
    }

    @Test
    fun endingASelectionWhileTheAutoScrollRunsStopsTheScroll() {
        block().performTouchInput {
            down(center)
            advanceEventTime(600)
            // To the bottom edge of the time axis: auto-scroll starts.
            moveTo(Offset(center.x, visibleSize.height.toFloat() * 3f))
        }
        rule.mainClock.advanceTimeBy(400)
        rule.runOnIdle { model.endSelection() }
        rule.waitForIdle()
        val first = scrollOffset()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals("the time axis kept scrolling after the selection ended", first, scrollOffset(), 0.5f)
    }

    @Test
    fun aTouchThatStopsAFlingIsNoTapOnTheGrid() {
        timeAxis().performTouchInput { swipeUp(durationMillis = 80) }
        // The fling is running: a tap on the event only stops it.
        block().performTouchInput {
            down(center)
            up()
        }
        rule.waitForIdle()
        assertTrue("the tap that stopped the fling opened the detail view", opened.isEmpty())
    }

    @Test
    fun aTapOnAnEventOpensItsDetail() {
        block().performTouchInput {
            down(center)
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf(event.ref), opened)
    }
}
