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

        e.platform.setCalendarColor(CalendarId(1), CalendarPalette.COLORS[4])
        assertTrue(e.model.settings(CalendarId(1)).first()!!.hasColorOverride)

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

    @Test
    fun `KA-03 the device colour works without the server, KA-08 pushing it drops the override`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = false)
        assertTrue(e.model.current(CalendarId(1))!!.hasColorOverride)
        assertTrue(e.platform.calendarActions.isEmpty())

        e.model.pushColorToServer(CalendarId(1))

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertNull(after.colorOverride)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, after.serverColor!! and 0xFFFFFF)

        e.model.pushColorToServer(CalendarId(3))
        assertEquals(1, e.platform.calendarActions.size, "shared calendars are never recoloured on the server")
    }

    @Test
    fun `KA-03 with the switch on a pick goes to the server and leaves no device colour`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertNull(after.colorOverride)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, after.serverColor!! and 0xFFFFFF)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, after.color and 0xFFFFFF)
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertTrue(e.prompts.isEmpty())
    }

    @Test
    fun `KA-03 with the switch off a pick only sets the device colour`() = withModel { e ->
        val serverBefore = e.platform.calendars.value.first { it.id == CalendarId(1) }.serverColor

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = false)

        assertTrue(e.platform.calendarActions.isEmpty())
        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertEquals(CalendarPalette.COLORS[5], after.colorOverride)
        assertEquals(serverBefore, after.serverColor)
    }

    @Test
    fun `KA-06 offline a server pick stays on the device and the no connection prompt shows`() = withModel { e ->
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertEquals(CalendarPalette.COLORS[5], after.colorOverride)
        assertEquals(CalendarPalette.COLORS[5], e.model.current(CalendarId(1))!!.color)
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.OFFLINE)), e.prompts)
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `while a colour is sent the pick shows at once and a later tap wins`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])
        assertNull(e.platform.calendars.value.first { it.id == CalendarId(1) }.colorOverride, "no device write before the call")
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[7], alsoOnServer = true)
        assertEquals(CalendarPalette.COLORS[7], e.model.pendingColors.value[CalendarId(1)])
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1", "serverColor:1"), e.platform.calendarActions)
        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertEquals(CalendarPalette.COLORS[7] and 0xFFFFFF, after.serverColor!! and 0xFFFFFF)
        assertNull(after.colorOverride)
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a failure with a newer tap waiting keeps the newest colour on the device`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.FAILED

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6], alsoOnServer = true)
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertEquals(CalendarPalette.COLORS[6], e.platform.calendars.value.first { it.id == CalendarId(1) }.colorOverride)
        assertEquals(1, e.prompts.size)
    }

    @Test
    fun `the pending colour stays until the calendars show it, after a server write`() = withModel { e ->
        e.platform.deferColorWrites = true

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertFalse(e.model.busy.value)
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)], "call done, state not yet")
        e.platform.applyDeferredColorWrites()
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `the pending colour stays until the calendars show it, after the offline fallback`() = withModel { e ->
        e.platform.deferColorWrites = true
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])
        assertEquals(1, e.prompts.size)
        e.platform.applyDeferredColorWrites()
        assertTrue(e.model.pendingColors.value.isEmpty())
        assertEquals(CalendarPalette.COLORS[5], e.model.current(CalendarId(1))!!.color)
    }

    @Test
    fun `the pending colour is dropped after a timeout when the calendars never show it`() = withModel { e ->
        e.platform.deferColorWrites = true
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = false)
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)])

        testScheduler.advanceTimeBy(6_000)

        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `switching the server option off while a call runs keeps the device colour after the call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6], alsoOnServer = false)
        assertEquals(CalendarPalette.COLORS[6], e.model.pendingColors.value[CalendarId(1)])
        assertNull(e.platform.calendars.value.first { it.id == CalendarId(1) }.colorOverride, "waits for the call")
        gate.complete(Unit)

        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertEquals(CalendarPalette.COLORS[6], after.colorOverride)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, after.serverColor!! and 0xFFFFFF)
        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a device pick replaces a waiting server pick`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[7], alsoOnServer = false)
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions, "the waiting server pick is gone")
        assertEquals(CalendarPalette.COLORS[7], e.platform.calendars.value.first { it.id == CalendarId(1) }.colorOverride)
    }

    @Test
    fun `reset while a call runs and the call fails removes the device colour`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[4], alsoOnServer = false)
        assertTrue(e.model.current(CalendarId(1))!!.hasColorOverride)
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.FAILED

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.resetLocalColor(CalendarId(1))
        gate.complete(Unit)

        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertNull(after.colorOverride)
        assertEquals(CalendarPalette.COLORS[0], after.color)
        assertEquals(1, e.prompts.size)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `reset while a call runs and the call succeeds ends without a device colour`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[4], alsoOnServer = false)
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.resetLocalColor(CalendarId(1))
        gate.complete(Unit)

        val after = e.platform.calendars.value.first { it.id == CalendarId(1) }
        assertNull(after.colorOverride)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, after.color and 0xFFFFFF)
    }

    @Test
    fun `turning the server option on sends the pending colour, not the stale state`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = false)
        e.model.pushColorToServer(CalendarId(1))
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertEquals(CalendarPalette.COLORS[5] and 0xFFFFFF, e.platform.calendars.value.first { it.id == CalendarId(1) }.serverColor!! and 0xFFFFFF)
    }

    @Test
    fun `picking the colour that is already shown does nothing`() = withModel { e ->
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[0], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[0], alsoOnServer = false)

        assertTrue(e.platform.calendarActions.isEmpty(), "no call, so no offline dialog either")
        assertTrue(e.prompts.isEmpty())
        assertNull(e.model.current(CalendarId(1))!!.let { if (it.hasColorOverride) it else null })
    }

    @Test
    fun `picking the shown colour with the server option on still moves a device colour to the server`() = withModel { e ->
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = false)

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf("serverColor:1"), e.platform.calendarActions)
        assertFalse(e.model.current(CalendarId(1))!!.hasColorOverride)
    }

    @Test
    fun `a pick on another calendar while a call runs does not replace the waiting change, call succeeds`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[4], alsoOnServer = false)
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        assertEquals(CalendarPalette.COLORS[4], e.model.pendingColors.value[CalendarId(1)])
        assertEquals(CalendarPalette.COLORS[6], e.model.pendingColors.value[CalendarId(2)])
        gate.complete(Unit)

        val one = e.platform.calendars.value.first { it.id == CalendarId(1) }
        val two = e.platform.calendars.value.first { it.id == CalendarId(2) }
        assertEquals(CalendarPalette.COLORS[4], one.colorOverride, "the change of calendar 1 survived the pick on calendar 2")
        assertEquals(CalendarPalette.COLORS[6], two.colorOverride)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a pick on another calendar while a call runs does not leak into the fallback, call fails`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        gate.complete(Unit)

        assertEquals(CalendarPalette.COLORS[5], e.platform.calendars.value.first { it.id == CalendarId(1) }.colorOverride)
        assertEquals(CalendarPalette.COLORS[6], e.platform.calendars.value.first { it.id == CalendarId(2) }.colorOverride)
        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.OFFLINE)), e.prompts)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `a waiting server pick of another calendar is sent after the running call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = true)
        gate.complete(Unit)

        assertEquals(listOf("serverColor:1", "serverColor:2"), e.platform.calendarActions)
        assertEquals(CalendarPalette.COLORS[6] and 0xFFFFFF, e.platform.calendars.value.first { it.id == CalendarId(2) }.serverColor!! and 0xFFFFFF)
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `after the fallback the same colour can be picked again with the server option on`() = withModel { e ->
        e.platform.deferColorWrites = true
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        assertEquals(CalendarPalette.COLORS[5], e.model.pendingColors.value[CalendarId(1)], "write still on its way")

        e.platform.calendarActionResult = CalendarActionResult.DONE
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf("serverColor:1", "serverColor:1"), e.platform.calendarActions)
    }

    @Test
    fun `a waiting change of a calendar that is gone is dropped`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(2) }
        gate.complete(Unit)

        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a cancelled scope in the middle of a call leaves no pending colour and no busy flag`() = withModel { e ->
        val job = kotlinx.coroutines.Job(backgroundScope.coroutineContext[kotlinx.coroutines.Job])
        val model = CalendarAdminModel(e.platform, e.controller, kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + job))
        e.platform.calendarActionGate = CompletableDeferred()

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        assertTrue(model.busy.value)
        job.cancel()

        assertFalse(model.busy.value)
        assertTrue(model.pendingColors.value.isEmpty())
        e.platform.calendarActionGate = null
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[7], alsoOnServer = false)
        assertEquals(CalendarPalette.COLORS[7], e.platform.calendars.value.first { it.id == CalendarId(2) }.colorOverride, "the stale waiting change did not stay")
    }

    /** A platform whose device colour write fails for one calendar, to see that one bad change strands nothing. */
    private class ThrowingColorPlatform(val inner: FakeAppPlatform, val badId: CalendarId) : AppPlatform by inner {
        val colorWrites = mutableListOf<CalendarId>()

        override fun setCalendarColor(id: CalendarId, color: Int?) {
            colorWrites += id
            if (id == badId) throw IllegalStateException("write failed")
            inner.setCalendarColor(id, color)
        }
    }

    @Test
    fun `a throwing write of one waiting change does not strand the others or leave pending colours`() = withModel { e ->
        val platform = ThrowingColorPlatform(e.platform, CalendarId(2))
        val model = CalendarAdminModel(platform, e.controller, backgroundScope)
        model.showPrompt = { e.prompts += it }
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        model.pickColor(CalendarId(3), CalendarPalette.COLORS[7], alsoOnServer = false)
        gate.complete(Unit)

        assertEquals(CalendarPalette.COLORS[7], e.platform.calendars.value.first { it.id == CalendarId(3) }.colorOverride)
        assertTrue(model.pendingColors.value.isEmpty())
        assertFalse(model.busy.value)
    }

    @Test
    fun `a throwing fallback write still shows the prompt and clears the pending colour`() = withModel { e ->
        val platform = ThrowingColorPlatform(e.platform, CalendarId(1))
        val model = CalendarAdminModel(platform, e.controller, backgroundScope)
        model.showPrompt = { e.prompts += it }
        e.platform.calendarActionResult = CalendarActionResult.OFFLINE

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)

        assertEquals(listOf<CalendarPrompt>(CalendarPrompt.Failed(CalendarActionResult.OFFLINE)), e.prompts)
        assertTrue(model.pendingColors.value.isEmpty())
        assertFalse(model.busy.value)
    }

    @Test
    fun `a failed call for a calendar that is gone writes no fallback but still tells why`() = withModel { e ->
        val platform = ThrowingColorPlatform(e.platform, CalendarId(99))
        val model = CalendarAdminModel(platform, e.controller, backgroundScope)
        model.showPrompt = { e.prompts += it }
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate
        e.platform.calendarActionResult = CalendarActionResult.NOT_FOUND

        model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(1) }
        gate.complete(Unit)

        assertEquals(1, e.prompts.size)
        assertTrue(model.pendingColors.value.isEmpty())
        assertTrue(platform.colorWrites.isEmpty(), "no device colour for a calendar that is gone")
    }

    @Test
    fun `a waiting change for a calendar that is gone leaves no pending colour after a successful call`() = withModel { e ->
        val gate = CompletableDeferred<Unit>()
        e.platform.calendarActionGate = gate

        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[5], alsoOnServer = true)
        e.model.pickColor(CalendarId(1), CalendarPalette.COLORS[6], alsoOnServer = false)
        e.platform.calendars.value = e.platform.calendars.value.filterNot { it.id == CalendarId(1) }
        gate.complete(Unit)

        assertTrue(e.model.pendingColors.value.isEmpty())
        assertFalse(e.model.busy.value)
    }

    @Test
    fun `a throwing prompt after a call still drains the waiting colour changes`() = withModel { e ->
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
        model.pickColor(CalendarId(2), CalendarPalette.COLORS[6], alsoOnServer = false)
        assertEquals(CalendarPalette.COLORS[6], model.pendingColors.value[CalendarId(2)])
        gate.complete(Unit)

        assertEquals(CalendarPalette.COLORS[6], e.platform.calendars.value.first { it.id == CalendarId(2) }.colorOverride)
        assertTrue(model.pendingColors.value.isEmpty())
        assertFalse(model.busy.value)
    }

    @Test
    fun `reset of a calendar without a server colour shows no pending colour`() = withModel { e ->
        e.platform.calendars.value = e.platform.calendars.value + testCalendar(9, "Lokal", serverColor = null, override = CalendarPalette.COLORS[3])

        e.model.resetLocalColor(CalendarId(9))

        assertNull(e.platform.calendars.value.first { it.id == CalendarId(9) }.colorOverride)
        assertTrue(e.model.pendingColors.value.isEmpty())
    }

    @Test
    fun `shared, system and subscription calendars never call the server for a colour`() = withModel { e ->
        e.platform.calendars.value = e.platform.calendars.value + listOf(
            testCalendar(4, "Geburtstage", readOnly = true),
            testCalendar(5, "Ferien", CalendarKind.SUBSCRIPTION, readOnly = true),
        )
        for (id in listOf(3L, 4L, 5L)) {
            e.model.pickColor(CalendarId(id), CalendarPalette.COLORS[5], alsoOnServer = true)
            e.model.pushColorToServer(CalendarId(id))
            assertEquals(CalendarPalette.COLORS[5], e.platform.calendars.value.first { it.id == CalendarId(id) }.colorOverride)
        }
        assertTrue(e.platform.calendarActions.isEmpty())
        assertTrue(e.prompts.isEmpty())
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
