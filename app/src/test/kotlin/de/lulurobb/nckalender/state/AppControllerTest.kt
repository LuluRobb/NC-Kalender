package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppControllerTest {

    private val day = LocalDate.of(2026, 12, 9)

    private class Recorder : SelectionHandler {
        var ended = 0
        var stopped = 0
        var started = 0
        override fun endSelection() { ended++ }
        override fun onAppStopped() { stopped++ }
        override fun onAppStarted() { started++ }
    }

    /** A controller on an unconfined scope, so flow collection runs at once. */
    private fun withController(
        loggedIn: Boolean = true,
        block: suspend TestScope.(AppController, FakeAppPlatform) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        if (loggedIn) platform.account.value = TEST_ACCOUNT
        val controller = AppController(platform, backgroundScope, testTime())
        block(controller, platform)
    }

    private val AppController.route: AppRoute get() = state.value.route

    @Test
    fun `without an account the setup is shown`() = withController(loggedIn = false) { controller, _ ->
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
    }

    @Test
    fun `with an account the calendar tab is shown`() = withController { controller, _ ->
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.state.value.backEnabled)
    }

    @Test
    fun `the calendar starts in the persisted view of today`() = withController { controller, _ ->
        assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)), controller.state.value.calendarMode)
    }

    @Test
    fun `the route follows the platform setup state`() = withController(loggedIn = false) { controller, platform ->
        platform.setup.value = SetupView.CheckingServer
        assertEquals(AppRoute.Setup(SetupStep.WAITING), controller.route)
    }

    @Test
    fun `a finished first setup opens the permission page until it is finished`() = withController(loggedIn = false) { controller, platform ->
        platform.setup.value = SetupView.EnterServer("", null, relogin = false)
        platform.setup.value = SetupView.CheckingServer
        platform.account.value = TEST_ACCOUNT
        platform.setup.value = SetupView.Done
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), controller.route)
        controller.finishPermissions()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `a finished re-login does not open the permission page`() = withController { controller, platform ->
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
        platform.setup.value = SetupView.Discovering
        platform.setup.value = SetupView.Done
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `the search tab does nothing`() = withController { controller, _ ->
        controller.selectTab(MainTab.SEARCH)
        assertEquals(MainTab.CALENDAR, controller.state.value.tab)
    }

    @Test
    fun `back leaves a settings page, then the settings tab, then nothing is left`() = withController { controller, _ ->
        controller.selectTab(MainTab.SETTINGS)
        controller.openSettingsPage(SettingsPage.SYNC)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.SYNC), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.onBack())
    }

    @Test
    fun `a settings page cannot be opened on the calendar tab`() = withController { controller, _ ->
        controller.openSettingsPage(SettingsPage.SYNC)
        assertNull(controller.state.value.settingsPage)
    }

    @Test
    fun `screens are pushed and removed by back`() = withController { controller, _ ->
        controller.openDetail(TEST_REF)
        controller.openForm(FormSessionId(3))
        assertEquals(AppRoute.Form(FormSessionId(3)), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Detail(TEST_REF), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `back from a form with changes asks before it leaves`() = withController { controller, _ ->
        controller.openForm(FormSessionId(1))
        controller.setFormDirty(true)
        assertTrue(controller.onBack())
        assertNotNull(controller.state.value.dialog)
        assertEquals(AppRoute.Form(FormSessionId(1)), controller.route)
        // "Weiter bearbeiten": the dialog goes, the form stays.
        controller.cancelDialog()
        assertNull(controller.state.value.dialog)
        assertEquals(AppRoute.Form(FormSessionId(1)), controller.route)
        // "Verwerfen" removes the form and the dirty flag.
        controller.popScreen()
        assertFalse(controller.state.value.formDirty)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `back closes dialog, sheet and drawer in that order before it leaves the screen`() = withController { controller, _ ->
        var dialogCancelled = 0
        var sheetClosed = 0
        controller.openDetail(TEST_REF)
        controller.openDrawer()
        controller.showSheet(AppSheet(onClose = { sheetClosed++ }) {})
        controller.showDialog(AppDialog(onCancel = { dialogCancelled++ }) {})
        assertTrue(controller.state.value.backEnabled)

        assertTrue(controller.onBack())
        assertEquals(1, dialogCancelled)
        assertNull(controller.state.value.dialog)
        assertNotNull(controller.state.value.sheet)

        assertTrue(controller.onBack())
        assertEquals(1, sheetClosed)
        assertNull(controller.state.value.sheet)
        assertTrue(controller.state.value.drawerOpen)

        assertTrue(controller.onBack())
        assertFalse(controller.state.value.drawerOpen)
        assertEquals(AppRoute.Detail(TEST_REF), controller.route)

        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `closing a dialog without cancel does not run its cancel effect`() = withController { controller, _ ->
        var cancelled = 0
        controller.showDialog(AppDialog(onCancel = { cancelled++ }) {})
        controller.closeDialog()
        assertEquals(0, cancelled)
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `back from the day view returns to the month with the day selected`() = withController { controller, _ ->
        controller.setCalendarMode(CalendarMode.Day(day))
        assertTrue(controller.onBack())
        assertEquals(CalendarMode.Month(YearMonth.of(2026, 12), day), controller.state.value.calendarMode)
        assertFalse(controller.onBack())
    }

    @Test
    fun `a selection is ended by back before a screen is removed`() = withController { controller, _ ->
        val selection = Recorder()
        controller.openDetail(TEST_REF)
        controller.registerSelection(selection)
        assertTrue(controller.state.value.selectionActive)
        assertTrue(controller.onBack())
        assertEquals(1, selection.ended)
        // The handler unregisters itself when the selection is over; then back removes the screen.
        controller.registerSelection(null)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `tabs, drawer and screens end a selection first`() = withController { controller, _ ->
        val selection = Recorder()
        controller.registerSelection(selection)
        controller.selectTab(MainTab.SETTINGS)
        controller.openDetail(TEST_REF)
        assertEquals(2, selection.ended)
        assertTrue(controller.endSelection())
        controller.registerSelection(null)
        assertFalse(controller.endSelection())
    }

    @Test
    fun `stop and start are passed to the selection`() = withController { controller, _ ->
        val selection = Recorder()
        controller.registerSelection(selection)
        controller.onAppStopped()
        controller.onAppStarted()
        assertEquals(1, selection.stopped)
        assertEquals(1, selection.started)
    }

    @Test
    fun `back cancels a login that waits for the browser`() = withController(loggedIn = false) { controller, platform ->
        platform.setup.value = SetupView.CheckingServer
        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelLoginCalls)
    }

    @Test
    fun `back on the first server entry leaves the app`() = withController(loggedIn = false) { controller, platform ->
        assertFalse(controller.onBack())
        assertEquals(0, platform.cancelLoginCalls)
    }

    @Test
    fun `back on a re-login server entry cancels the login`() = withController { controller, platform ->
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true)
        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelLoginCalls)
    }

    @Test
    fun `no screens open while the setup is shown`() = withController(loggedIn = false) { controller, _ ->
        controller.openDetail(TEST_REF)
        assertTrue(controller.state.value.stack.isEmpty())
    }

    @Test
    fun `logging out resets the navigation and closes overlays`() = withController { controller, platform ->
        controller.selectTab(MainTab.SETTINGS)
        controller.openDetail(TEST_REF)
        controller.openDrawer()
        controller.showDialog(AppDialog {})
        controller.registerSelection(Recorder())
        platform.logout()
        val state = controller.state.value
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), state.route)
        assertTrue(state.stack.isEmpty())
        assertEquals(MainTab.CALENDAR, state.tab)
        assertFalse(state.drawerOpen)
        assertNull(state.dialog)
        assertFalse(state.selectionActive)
    }

    @Test
    fun `the undo action undoes the change and posts the result`() = withController { controller, platform ->
        val message = UiMessage.EventChanged(UndoToken(9))
        controller.messages.post(message)
        controller.onMessageAction(message)
        assertEquals(listOf(UndoToken(9)), platform.undoneTokens)
        assertEquals(UiMessage.UndoDone, controller.messages.message.value)
    }

    @Test
    fun `a refused undo posts the reason`() = withController { controller, platform ->
        platform.rejectChanges(de.lulurobb.nckalender.model.event.ChangeRejection.NOT_FOUND)
        controller.onMessageAction(UiMessage.EventDeleted(UndoToken(2)))
        assertEquals(UiMessage.ChangeRejected(de.lulurobb.nckalender.model.event.ChangeRejection.NOT_FOUND), controller.messages.message.value)
    }

    @Test
    fun `an action of a message without undo does nothing`() = withController { controller, platform ->
        controller.onMessageAction(UiMessage.Synced)
        assertTrue(platform.undoneTokens.isEmpty())
    }
}
