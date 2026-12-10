package de.lulurobb.nckalender.ui.calendars

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.drawer.testCalendar
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The state holder of calendar management (KA-04 to KA-08) against the fake platform. */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarAdminModelTest {

    private class Env(val platform: FakeAppPlatform, val controller: AppController, val model: CalendarAdminModel) {
        val prompts = mutableListOf<CalendarPrompt>()
    }

    private fun withModel(block: suspend TestScope.(Env) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.account.value = TEST_ACCOUNT
        platform.calendars.value = listOf(
            testCalendar(1, "Persönlich", color = CalendarPalette.COLORS[0]),
            testCalendar(2, "Arbeit", color = CalendarPalette.COLORS[1]),
            testCalendar(3, "Familie", CalendarKind.SHARED, readOnly = true, color = CalendarPalette.COLORS[2]),
        )
        val controller = AppController(platform, backgroundScope, testTime())
        val model = CalendarAdminModel(platform, controller, backgroundScope)
        val env = Env(platform, controller, model)
        model.showPrompt = { env.prompts += it }
        block(env)
    }

    private fun Env.top(): InAppScreen? = controller.state.value.stack.lastOrNull()

    // ---- navigation (KA-07, KA-08) ----

    @Test
    fun `KA-08 the name in the drawer opens the settings route and closes the drawer, the entry opens New calendar`() = withModel { e ->
        e.controller.openDrawer()
        e.controller.openCalendarSettings(CalendarId(2))
        assertEquals(AppRoute.CalendarSettings(CalendarId(2)), e.controller.state.value.route)
        assertFalse(e.controller.state.value.drawerOpen)

        e.controller.popScreen()
        e.controller.openNewCalendar()
        assertEquals(AppRoute.NewCalendar, e.controller.state.value.route)
        assertTrue(e.controller.onBack())
        assertTrue(e.controller.state.value.route is AppRoute.Main)
    }

    @Test
    fun `KA-08 settings state tells own from shared and follows the calendar until it is gone`() = withModel { e ->
        val own = e.model.current(CalendarId(1))!!
        assertTrue(own.own)
        assertFalse(own.readOnly)
        val shared = e.model.current(CalendarId(3))!!
        assertFalse(shared.own)
        assertTrue(shared.readOnly)

        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(1) }
        assertNull(e.model.settings(CalendarId(1)).first())
    }

    // ---- create (KA-04) ----

    @Test
    fun `KA-04 create sends the trimmed name and colour, closes the dialog and says so`() = withModel { e ->
        e.controller.openNewCalendar()

        e.model.create("  Garten ", CalendarPalette.COLORS[3])

        assertEquals(listOf("create:Garten"), e.platform.calendarActions)
        assertTrue(e.platform.calendars.value.any { it.displayName == "Garten" && it.kind == CalendarKind.OWN })
        assertNull(e.top())
        assertEquals(UiMessage.CalendarCreated, e.controller.messages.message.value)
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `KA-04 a blank name sends nothing`() = withModel { e ->
        e.model.create("   ", 0)
        assertTrue(e.platform.calendarActions.isEmpty())
    }

    @Test
    fun `KA-06 offline the dialog stays open, a message says why and nothing changes`() = withModel { e ->
        e.controller.openNewCalendar()
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        e.model.create("Garten", 0)

        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.OFFLINE)), e.prompts)
        assertEquals(InAppScreen.NewCalendar, e.top())
        assertEquals(3, e.platform.calendars.value.size)
    }

    @Test
    fun `a platform exception counts as failed`() = withModel { e ->
        val throwing = object : AppPlatform by e.platform {
            override suspend fun createCalendar(name: String, color: Int): CalendarActionResult = error("boom")
        }
        val model = CalendarAdminModel(throwing, e.controller, backgroundScope)
        val prompts = mutableListOf<CalendarPrompt>()
        model.showPrompt = { prompts += it }

        model.create("Garten", 0)

        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.FAILED)), prompts)
        assertFalse(model.busy.value)
    }

    @Test
    fun `one server action at a time, busy while it runs`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.create("Eins", 0)
        assertTrue(e.model.busy.value)
        e.model.create("Zwei", 0)
        e.model.rename(CalendarId(1), "Neu")
        gate.complete(Unit)

        assertEquals(listOf("create:Eins"), e.platform.calendarActions)
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `the suggested colour is the first palette colour nobody uses`() = withModel { e ->
        assertEquals(CalendarPalette.COLORS[3], e.model.suggestedColor())
    }

    // ---- rename, colour (KA-04, KA-08) ----

    @Test
    fun `KA-04 rename sends only a changed, non blank name of an own calendar`() = withModel { e ->
        e.model.rename(CalendarId(1), " Persönlich ")
        e.model.rename(CalendarId(1), "")
        e.model.rename(CalendarId(3), "Meins")
        assertTrue(e.platform.calendarActions.isEmpty())

        e.model.rename(CalendarId(1), "Privat")

        assertEquals(listOf("rename:1:Privat"), e.platform.calendarActions)
        assertEquals("Privat", e.model.current(CalendarId(1))!!.name)
    }

    @Test
    fun `KA-06 a refused rename keeps the name and tells why`() = withModel { e ->
        e.platform.calendarActionResult = CalendarActionResult.NO_PERMISSION
        e.model.rename(CalendarId(1), "Privat")
        assertEquals("Persönlich", e.model.current(CalendarId(1))!!.name)
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.NO_PERMISSION)), e.prompts)
    }

    private fun Env.calendar(id: Long) = platform.calendars.value.first { it.id == CalendarId(id) }

    private fun rgb(color: Int) = color and 0xFFFFFF

    @Test
    fun `KA-03 a pick goes to the server and the colour follows`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        val after = e.calendar(1)
        assertEquals(rgb(CalendarPalette.COLORS[5]), rgb(after.serverColor!!))
        assertEquals(rgb(CalendarPalette.COLORS[5]), rgb(after.color))
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertTrue(e.prompts.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `KA-03 a custom colour outside the palette takes the same way`() = withModel { e ->
        e.model.pickColor(CalendarId(2), 0xFF12AB34.toInt())

        assertEquals(listOf("serverColor:2"), e.platform.calendarActions)
        assertEquals(0x12AB34, rgb(e.calendar(2).color))
    }

    @Test
    fun `KA-06 every failure gives one prompt, no pending colour and an unchanged colour`() = withModel { e ->
        val before = e.calendar(1)
        for (result in listOf(
            CalendarActionResult.OFFLINE, CalendarActionResult.NO_PERMISSION, CalendarActionResult.FAILED,
            CalendarActionResult.BUSY, CalendarActionResult.NOT_FOUND,
        )) {
            e.prompts.clear()
            e.platform.calendarActionResult = result

            e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])

            assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(result)), e.prompts, "$result")
            assertTrue(e.model.pendingColors.value.isEmpty(), "$result")
            assertEquals(before, e.calendar(1), "$result")
            assertFalse(e.model.busy.value, "$result")
        }
    }

    @Test
    fun `KA-06 an exception of the platform counts as failed with one prompt and no pending colour`() = withModel { e ->
        val throwing = object : AppPlatform by e.platform {
            override suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult = error("boom")
        }
        val model = CalendarAdminModel(throwing, e.controller, backgroundScope)
        model.showPrompt = { e.prompts += it }
        val before = e.calendar(1)

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])

        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.FAILED)), e.prompts)
        assertTrue(model.pendingColors.value.isEmpty())
        assertEquals(before, e.calendar(1))
        assertFalse(model.busy.value)
    }

    @Test
    fun `while a colour is sent the pick shows at once and the latest tap wins`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[7])
        assertEquals(CalendarPalette.COLORS[7], e.model.pendingColors.value[CalendarId(1)])
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1", "serverColor:1"), e.platform.calendarActions, "the middle tap is never sent")
        assertEquals(rgb(CalendarPalette.COLORS[7]), rgb(e.calendar(1).serverColor!!))
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `picks A, B, A while a call runs give exactly one more call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[4])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1", "serverColor:1"), e.platform.calendarActions)
        assertEquals(rgb(CalendarPalette.COLORS[5]), rgb(e.calendar(1).color))
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a failure drops the waiting picks of the same and of other calendars`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.FAILED
        val one = e.calendar(1)
        val two = e.calendar(2)

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6])
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[7])
        assertEquals(2, e.model.pendingColors.value.size)
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions, "nothing waiting is sent after a failure")
        assertEquals(1, e.prompts.size)
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertEquals(one, e.calendar(1))
        assertEquals(two, e.calendar(2))
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a pick waits behind a rename and is sent afterwards`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.rename(CalendarId(1), "Privat")
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        assertEquals(listOf("rename:1:Privat"), e.platform.calendarActions, "the rename runs, the pick waits")
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])
        gate.complete(Unit)

        assertEquals(listOf("rename:1:Privat", "serverColor:1"), e.platform.calendarActions)
        assertEquals("Privat", e.calendar(1).displayName)
        assertEquals(rgb(CalendarPalette.COLORS[5]), rgb(e.calendar(1).color))
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a waiting pick of another calendar is sent after the running call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6])
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1", "serverColor:2"), e.platform.calendarActions)
        assertEquals(rgb(CalendarPalette.COLORS[6]), rgb(e.calendar(2).serverColor!!))
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `the pending colour stays until the calendars show it`() = withModel { e ->
        e.platform.deferColorWrites = true

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertFalse(e.model.busy.value)
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)], "call done, state not yet")
        e.platform.applyDeferredColorWrites()
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `the pending colour is dropped after a timeout when the calendars never show it`() = withModel { e ->
        e.platform.deferColorWrites = true
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])

        testScheduler.advanceTimeBy(6_000)

        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `picking the colour that is shown or already on its way does nothing`() = withModel { e ->
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[0])
        assertTrue(e.platform.calendarActions.isEmpty(), "no call, so no offline dialog either")
        assertTrue(e.prompts.isEmpty())

        e.platform.calendarActionResult = CalendarActionResult.DONE
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        gate.complete(Unit)
        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
    }

    @Test
    fun `a calendar without a server colour still sends the palette colour it shows`() = withModel { e ->
        e.platform.calendars.value = e.platform.calendars.value + testCalendar(9, "Neu", serverColor = null, color = CalendarPalette.COLORS[3])

        e.model.pickColor(CalendarId(9), CalendarPalette.COLORS[3])

        assertEquals(listOf("serverColor:9"), e.platform.calendarActions)
        assertEquals(rgb(CalendarPalette.COLORS[3]), rgb(e.calendar(9).serverColor!!))
        e.model.pickColor(CalendarId(9), CalendarPalette.COLORS[3])
        assertEquals(1, e.platform.calendarActions.size, "now the server has it")
    }

    @Test
    fun `a cancellation right after the call leaves no busy flag and no pending colour`() = withModel { e ->
        val job = kotlinx.coroutines.Job(backgroundScope.coroutineContext[kotlinx.coroutines.Job])
        val cancelling = object : AppPlatform by e.platform {
            override suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult {
                val result = e.platform.setCalendarServerColor(id, color)
                job.cancel()
                return result
            }
        }
        val model = CalendarAdminModel(cancelling, e.controller, kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + job))
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        model.pickColor(CalendarId(1), CalendarPalette.COLORS[6])
        gate.complete(Unit)

        assertFalse(model.busy.value)
        assertTrue(model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a cancellation right after a single call leaves no pending colour`() = withModel { e ->
        val job = kotlinx.coroutines.Job(backgroundScope.coroutineContext[kotlinx.coroutines.Job])
        val cancelling = object : AppPlatform by e.platform {
            override suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult {
                val result = e.platform.setCalendarServerColor(id, color)
                job.cancel()
                return result
            }
        }
        val model = CalendarAdminModel(cancelling, e.controller, kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + job))

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])

        assertFalse(model.busy.value)
        assertTrue(model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a pick on a calendar without colour change does nothing`() = withModel { e ->
        e.platform.calendars.value = e.platform.calendars.value + testCalendar(4, "Geburtstage", readOnly = true)
        for (id in listOf(4L, 99L)) {
            val before = e.platform.calendars.value
            e.model.pickColor(CalendarId(id), CalendarPalette.COLORS[5])
            assertEquals(before, e.platform.calendars.value)
            assertNull(e.model.pendingColors.value[CalendarId(id)])
        }
        assertTrue(e.platform.calendarActions.isEmpty())
        assertTrue(e.prompts.isEmpty())
    }

    @Test
    fun `the settings state tells whether the colour can be changed`() = withModel { e ->
        assertTrue(e.model.current(CalendarId(1))!!.canChangeColor)
        assertTrue(e.model.current(CalendarId(3))!!.canChangeColor, "shared")
        e.platform.calendars.value = e.platform.calendars.value + listOf(
            testCalendar(4, "Geburtstage", readOnly = true),
            testCalendar(5, "Ferien", CalendarKind.SUBSCRIPTION, readOnly = true),
        )
        assertFalse(e.model.current(CalendarId(4))!!.canChangeColor, "system")
        assertTrue(e.model.current(CalendarId(5))!!.canChangeColor, "subscription")
    }

    @Test
    fun `a pick on a shared calendar or a subscription goes to the server like any other`() = withModel { e ->
        e.platform.calendars.value = e.platform.calendars.value + testCalendar(5, "Ferien", CalendarKind.SUBSCRIPTION, readOnly = true)

        e.model.pickColor(CalendarId(3), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(5), CalendarPalette.COLORS[6])

        assertEquals(listOf("serverColor:3", "serverColor:5"), e.platform.calendarActions)
        assertEquals(rgb(CalendarPalette.COLORS[5]), rgb(e.calendar(3).color))
        assertEquals(rgb(CalendarPalette.COLORS[6]), rgb(e.calendar(5).color))
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a waiting pick of a calendar that is gone is dropped`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6])
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(2) }
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a newer waiting pick for a calendar that is gone leaves no pending colour after a successful call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6])
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(1) }
        gate.complete(Unit)

        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a failed call for a calendar that is gone still tells why and leaves no pending colour`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.NOT_FOUND

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(1) }
        gate.complete(Unit)

        assertEquals(1, e.prompts.size)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a cancelled scope in the middle of a call leaves no pending colour and no busy flag`() = withModel { e ->
        val job = kotlinx.coroutines.Job(backgroundScope.coroutineContext[kotlinx.coroutines.Job])
        val model = CalendarAdminModel(e.platform, e.controller, kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + job))
        e.platform.calendarActionGate = CompletableDeferred()

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5])
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[6])
        assertTrue(model.busy.value)
        job.cancel()

        assertFalse(model.busy.value)
        assertTrue(model.pendingColors.value.isEmpty())
        e.platform.calendarActionGate = null
        val other = CalendarAdminModel(e.platform, e.controller, backgroundScope)
        other.pickColor(CalendarId(2), CalendarPalette.COLORS[7])
        assertEquals(rgb(CalendarPalette.COLORS[7]), rgb(e.calendar(2).color))
        assertEquals(listOf("serverColor:1", "serverColor:2"), e.platform.calendarActions, "the stale waiting pick did not stay")
    }

    @Test
    fun `a throwing prompt after a call still drains the waiting colour picks`() = withModel { e ->
        // A supervisor job and a handler: the failing prompt must not take the test scope down with it.
        val scope = kotlinx.coroutines.CoroutineScope(
            backgroundScope.coroutineContext + kotlinx.coroutines.SupervisorJob(backgroundScope.coroutineContext[kotlinx.coroutines.Job]) +
                kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> },
        )
        val model = CalendarAdminModel(e.platform, e.controller, scope)
        model.showPrompt = { throw IllegalStateException("prompt failed") }
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        model.create("Garten", 0)
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[6])
        assertEquals(CalendarPalette.COLORS[6], model.pendingColors.value[CalendarId(2)])
        gate.complete(Unit)

        assertEquals(listOf("create:Garten", "serverColor:2"), e.platform.calendarActions, "the waiting pick was still sent")
        assertTrue(model.pendingColors.value.isEmpty())
        assertFalse(model.busy.value)
    }

    @Test
    fun `KA-02 visibility goes to the platform`() = withModel { e ->
        e.model.setVisible(CalendarId(2), false)
        assertTrue(e.model.current(CalendarId(2))!!.hidden)
    }

    // ---- delete (KA-05) ----

    @Test
    fun `KA-05 delete asks first with name and lost changes, then deletes and closes the settings`() = withModel { e ->
        e.platform.pendingChangesByCalendar = mapOf(CalendarId(2) to 2)
        e.controller.openCalendarSettings(CalendarId(2))

        e.model.requestDelete(CalendarId(2))

        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.ConfirmDelete(CalendarId(2), CalendarDeleteInfo("Arbeit", 2))), e.prompts)
        assertTrue(e.platform.calendarActions.isEmpty(), "nothing before the confirmation")

        e.model.confirmDelete(CalendarId(2))

        assertEquals(listOf("delete:2"), e.platform.calendarActions)
        assertTrue(e.platform.calendars.value.none { it.id == CalendarId(2) })
        assertNull(e.top())
        assertEquals(UiMessage.CalendarDeleted, e.controller.messages.message.value)
    }

    @Test
    fun `KA-05 shared calendars are never asked about, a failed delete keeps the screen`() = withModel { e ->
        e.model.requestDelete(CalendarId(3))
        assertTrue(e.prompts.isEmpty())

        e.controller.openCalendarSettings(CalendarId(1))
        e.platform.calendarActionResult = CalendarActionResult.FAILED
        e.model.confirmDelete(CalendarId(1))

        assertEquals(InAppScreen.CalendarSettings(CalendarId(1)), e.top())
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.FAILED)), e.prompts)
    }

    @Test
    fun `closeIfTop only closes the named screen`() = withModel { e ->
        e.controller.openCalendarSettings(CalendarId(1))
        e.model.closeIfTop(InAppScreen.CalendarSettings(CalendarId(2)))
        assertEquals(InAppScreen.CalendarSettings(CalendarId(1)), e.top())
        e.model.closeIfTop(InAppScreen.CalendarSettings(CalendarId(1)))
        assertNull(e.top())
    }
}
