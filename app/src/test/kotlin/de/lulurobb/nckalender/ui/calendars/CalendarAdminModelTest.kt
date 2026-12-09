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
        e.model.setLocalColor(CalendarId(1), CalendarPalette.COLORS[5])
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
