package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
    fun `back from the account page opened from the account sheet returns directly to the calendar`() = withController { controller, _ ->
        var sheetClosed = 0
        controller.showSheet(AppSheet(onClose = { sheetClosed++ }) {})
        controller.openAccountSettings()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.ACCOUNT), controller.route)
        assertFalse(controller.state.value.drawerOpen)
        assertNull(controller.state.value.sheet)
        assertEquals(1, sheetClosed)
        assertTrue(controller.state.value.accountFromCalendar)

        assertTrue(controller.onBack())

        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.state.value.accountFromCalendar)
    }

    @Test
    fun `the account sheet closes with back and with its close effect and the calendar stays`() = withController { controller, _ ->
        var sheetClosed = 0
        controller.showSheet(AppSheet(onClose = { sheetClosed++ }) {})
        assertNotNull(controller.state.value.sheet)
        assertTrue(controller.state.value.backEnabled)

        assertTrue(controller.onBack())

        assertNull(controller.state.value.sheet)
        assertEquals(1, sheetClosed)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.onBack())
    }

    @Test
    fun `back from the account page after tapping the settings tab goes to the settings root`() = withController { controller, _ ->
        controller.openAccountSettings()
        controller.selectTab(MainTab.SETTINGS)
        assertFalse(controller.state.value.accountFromCalendar)
        controller.openSettingsPage(SettingsPage.ACCOUNT)

        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `opening another settings page or logging out clears the calendar flag`() = withController { controller, platform ->
        controller.openAccountSettings()
        controller.openSettingsPage(SettingsPage.SYNC)
        assertFalse(controller.state.value.accountFromCalendar)

        controller.openAccountSettings()
        assertTrue(controller.state.value.accountFromCalendar)
        platform.account.value = null
        assertFalse(controller.state.value.accountFromCalendar)
    }

    @Test
    fun `a logout while the account sheet is open drops the sheet`() = withController { controller, platform ->
        controller.showSheet(AppSheet {})
        platform.account.value = null
        assertNull(controller.state.value.sheet)
    }

    @Test
    fun `opening the account settings ends a selection`() = withController { controller, _ ->
        val handler = Recorder()
        controller.registerSelection(handler)
        controller.openAccountSettings()
        assertEquals(1, handler.ended)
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
    fun `SU-01 the search tab can be selected and back returns to the calendar`() = withController { controller, _ ->
        controller.selectTab(MainTab.SEARCH)
        assertEquals(AppRoute.Main(MainTab.SEARCH, null), controller.route)
        assertTrue(controller.onBack())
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
    fun `the permissions page opens from the settings tab and back goes to the root`() = withController { controller, _ ->
        controller.selectTab(MainTab.SETTINGS)
        controller.openSettingsPage(SettingsPage.REMINDERS)
        controller.openSettingsPage(SettingsPage.PERMISSIONS)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.PERMISSIONS), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.route)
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
    fun `TE-03 the map screen opens only above a form and back returns to the dirty form without asking`() = withController { controller, _ ->
        controller.openLocationPicker()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        controller.openDetail(TEST_REF)
        controller.openLocationPicker()
        assertEquals(AppRoute.Detail(TEST_REF), controller.route)
        controller.openForm(FormSessionId(4))
        controller.setFormDirty(true)
        controller.openLocationPicker()
        assertEquals(AppRoute.LocationPicker, controller.route)
        assertTrue(controller.state.value.formDirty)
        // A second push above the map screen is refused as well.
        controller.openLocationPicker()
        assertEquals(2, controller.state.value.stack.count { it is InAppScreen.Form || it is InAppScreen.LocationPicker })
        assertTrue(controller.onBack())
        assertNull(controller.state.value.dialog)
        assertEquals(AppRoute.Form(FormSessionId(4)), controller.route)
        assertTrue(controller.state.value.formDirty)
    }

    @Test
    fun `TE-03 a guarded pop removes the screen only while it is on top`() = withController { controller, _ ->
        controller.openForm(FormSessionId(4))
        controller.openLocationPicker()
        assertFalse(controller.popScreenIf(InAppScreen.Recurrence))
        assertEquals(AppRoute.LocationPicker, controller.route)
        assertTrue(controller.popScreenIf(InAppScreen.LocationPicker))
        assertEquals(AppRoute.Form(FormSessionId(4)), controller.route)
        // A second call finds the form on top and leaves it alone.
        assertFalse(controller.popScreenIf(InAppScreen.LocationPicker))
        assertEquals(AppRoute.Form(FormSessionId(4)), controller.route)
        controller.popScreen()
        assertFalse(controller.popScreenIf(InAppScreen.LocationPicker))
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `back closes dialog, sheet and drawer in that order before it leaves the screen`() = withController { controller, _ ->
        var dialogCancelled = 0
        var sheetClosed = 0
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
        assertFalse(controller.onBack())
    }

    @Test
    fun `back closes a dialog and a sheet before it removes the screen below`() = withController { controller, _ ->
        controller.openDetail(TEST_REF)
        controller.showSheet(AppSheet {})
        controller.showDialog(AppDialog {})
        assertTrue(controller.onBack())
        assertTrue(controller.onBack())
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
        assertEquals(1, selection.ended)
        // The registration is cleared before the handler runs, so a second guard finds nothing.
        assertFalse(controller.state.value.selectionActive)
        controller.registerSelection(selection)
        controller.openDetail(TEST_REF)
        assertEquals(2, selection.ended)
        controller.registerSelection(selection)
        controller.popScreen()
        controller.selectTab(MainTab.CALENDAR)
        controller.registerSelection(selection)
        controller.openDrawer()
        assertEquals(4, selection.ended)
        assertFalse(controller.endSelection())
    }

    @Test
    fun `a selection whose view is gone does not eat the back press`() = withController { controller, _ ->
        val stale = object : SelectionHandler {
            override val isActive: Boolean = false
            override fun endSelection() = Unit
        }
        controller.openDetail(TEST_REF)
        controller.registerSelection(stale)
        assertTrue(controller.onBack())
        assertFalse(controller.state.value.selectionActive)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `a selection ended by back is cleared even when the handler forgets to unregister`() = withController { controller, _ ->
        val selection = Recorder()
        controller.registerSelection(selection)
        assertTrue(controller.onBack())
        assertEquals(1, selection.ended)
        assertFalse(controller.state.value.selectionActive)
        assertFalse(controller.onBack())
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
    fun `back on a re-login server entry cancels the login and shows the main view`() = withController { controller, platform ->
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true)
        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelLoginCalls)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.onBack())
    }

    @Test
    fun `no screens open while the setup is shown`() = withController(loggedIn = false) { controller, _ ->
        controller.openDetail(TEST_REF)
        assertTrue(controller.state.value.stack.isEmpty())
    }

    @Test
    fun `logging out resets the navigation and closes overlays`() = withController { controller, platform ->
        controller.setCalendarMode(CalendarMode.Day(day))
        controller.selectTab(MainTab.SETTINGS)
        controller.openDetail(TEST_REF)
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
        assertEquals(CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)), state.calendarMode)
        assertFalse(state.reloginDismissed)
    }

    private suspend fun changeAndToken(platform: FakeAppPlatform): UndoToken {
        val fields = platform.newEventFields(null, null, allDay = false).copy(title = "Beispiel")
        return (platform.createEvent(fields) as ChangeResult.Saved).undo!!
    }

    @Test
    fun `the undo action undoes the change and posts the result`() = withController { controller, platform ->
        val token = changeAndToken(platform)
        controller.messages.post(UiMessage.EventChanged(token))
        val slot = controller.messages.slot.value!!
        controller.onMessageAction(slot)
        assertEquals(listOf(token), platform.undoneTokens)
        assertTrue(platform.occurrenceList.value.isEmpty())
        assertEquals(UiMessage.UndoDone, controller.messages.message.value)
    }

    @Test
    fun `the undo action runs only once for a double tap`() = withController { controller, platform ->
        val token = changeAndToken(platform)
        controller.messages.post(UiMessage.EventChanged(token))
        val slot = controller.messages.slot.value!!
        controller.onMessageAction(slot)
        controller.onMessageAction(slot)
        controller.onMessageAction(UiMessage.EventChanged(token))
        assertEquals(listOf(token), platform.undoneTokens)
    }

    @Test
    fun `a tap on a snackbar that was replaced does nothing`() = withController { controller, platform ->
        val token = changeAndToken(platform)
        controller.messages.post(UiMessage.EventChanged(token))
        val old = controller.messages.slot.value!!
        controller.messages.post(UiMessage.Synced)
        controller.onMessageAction(old)
        assertTrue(platform.undoneTokens.isEmpty())
        assertEquals(UiMessage.Synced, controller.messages.message.value)
    }

    @Test
    fun `an equal message posted again is a new slot with its own action`() = withController { controller, platform ->
        val token = changeAndToken(platform)
        controller.messages.post(UiMessage.EventChanged(token))
        val first = controller.messages.slot.value!!
        controller.messages.post(UiMessage.EventChanged(token))
        controller.onMessageAction(first)
        assertTrue(platform.undoneTokens.isEmpty())
        controller.onMessageAction(controller.messages.slot.value!!)
        assertEquals(listOf(token), platform.undoneTokens)
    }

    @Test
    fun `a refused undo posts the reason`() = withController { controller, platform ->
        controller.messages.post(UiMessage.EventDeleted(UndoToken(99)))
        controller.onMessageAction(controller.messages.slot.value!!)
        // The fake does not know token 99.
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.NOT_FOUND), controller.messages.message.value)
        assertEquals(listOf(UndoToken(99)), platform.undoneTokens)
    }

    @Test
    fun `an exception of the platform becomes a message and does not crash`() = runTest(UnconfinedTestDispatcher()) {
        val throwing = object : AppPlatform by FakeAppPlatform(testTime()) {
            override suspend fun undo(token: UndoToken): ChangeResult = error("boom")
        }
        val controller = AppController(throwing, backgroundScope, testTime())
        controller.messages.post(UiMessage.EventChanged(UndoToken(1)))
        controller.onMessageAction(controller.messages.slot.value!!)
        assertEquals(UiMessage.UndoFailed, controller.messages.message.value)
    }

    @Test
    fun `an action of a message without undo does nothing`() = withController { controller, platform ->
        controller.messages.post(UiMessage.Synced)
        controller.onMessageAction(controller.messages.slot.value!!)
        assertTrue(platform.undoneTokens.isEmpty())
    }

    // ---- Re-login ----

    private fun rejectedLogin(platform: FakeAppPlatform) {
        platform.account.value = TEST_ACCOUNT.copy(state = AccountState.AUTH_INVALID)
        platform.syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(authInvalid = true)
    }

    @Test
    fun `leaving a re-login by back returns to the main view and the hint stays`() = withController { controller, platform ->
        rejectedLogin(platform)
        assertEquals(SyncHint.AuthRejected, syncHint(platform.syncOverview.value, TEST_NOW))
        controller.startRelogin()
        assertEquals(1, platform.reloginCalls)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
        assertTrue(controller.state.value.backEnabled)

        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelLoginCalls)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.onBack())
        // The account stays rejected, so the sync hint is still the way back in.
        assertEquals(AccountState.AUTH_INVALID, controller.state.value.account?.state)
        assertEquals(SyncHint.AuthRejected, syncHint(platform.syncOverview.value, TEST_NOW))
    }

    @Test
    fun `leaving a re-login on the waiting step returns to the main view`() = withController { controller, platform ->
        rejectedLogin(platform)
        controller.startRelogin()
        platform.submitServer("https://nextcloud.example.org")
        assertEquals(AppRoute.Setup(SetupStep.WAITING), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.onBack())
    }

    @Test
    fun `starting the re-login again after leaving it shows the setup again`() = withController { controller, platform ->
        rejectedLogin(platform)
        controller.startRelogin()
        controller.onBack()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        controller.startRelogin()
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
        assertFalse(controller.state.value.reloginDismissed)
        assertEquals(2, platform.reloginCalls)
    }

    @Test
    fun `a successful re-login ends in the main view and clears the rejection`() = withController { controller, platform ->
        rejectedLogin(platform)
        controller.startRelogin()
        platform.submitServer("https://nextcloud.example.org")
        platform.completeLogin(TEST_ACCOUNT)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.state.value.firstRunPermissionsOpen)
        assertNull(syncHint(platform.syncOverview.value, TEST_NOW))
    }

    @Test
    fun `the first setup cancelled by back shows the server entry`() = withController(loggedIn = false) { controller, platform ->
        platform.submitServer("https://nextcloud.example.org")
        assertEquals(AppRoute.Setup(SetupStep.WAITING), controller.route)
        assertTrue(controller.onBack())
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
        assertFalse(controller.state.value.reloginDismissed)
    }

    // ---- Overlays and state ----

    @Test
    fun `a dialog shown over a dialog cancels the first one`() = withController { controller, _ ->
        var cancelled = 0
        val first = AppDialog(onCancel = { cancelled++ }) {}
        val second = AppDialog {}
        controller.showDialog(first)
        controller.showDialog(second)
        assertEquals(1, cancelled)
        assertTrue(controller.state.value.dialog === second)
        controller.showDialog(second)
        assertEquals(1, cancelled)
    }

    @Test
    fun `sheets do not show on the setup screens`() = withController(loggedIn = false) { controller, _ ->
        controller.showSheet(AppSheet {})
        assertNull(controller.state.value.sheet)
    }

    @Test
    fun `the drawer opens only on the calendar tab and closes when the route changes`() = withController { controller, platform ->
        controller.selectTab(MainTab.SETTINGS)
        controller.openDrawer()
        assertFalse(controller.state.value.drawerOpen)
        controller.selectTab(MainTab.CALENDAR)
        controller.openDrawer()
        assertTrue(controller.state.value.drawerOpen)
        platform.setup.value = SetupView.EnterServer("https://nextcloud.example.org", null, relogin = true)
        assertFalse(controller.state.value.drawerOpen)
    }

    @Test
    fun `an account and setup change arrive together without a flash of the server entry`() = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        val controller = AppController(platform, backgroundScope, testTime())
        val seen = mutableListOf<AppRoute>()
        val job = launch { controller.state.collect { seen += it.route } }
        platform.setup.value = SetupView.CheckingServer
        platform.account.value = TEST_ACCOUNT
        platform.setup.value = SetupView.Done
        job.cancel()
        // Done without an account would be the server entry; the first run goes through the permission page.
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), seen.last())
    }

    @Test
    fun `the restored tab and calendar mode are used`() = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime()).apply { account.value = TEST_ACCOUNT }
        val restored = RestoredNavigation(MainTab.SETTINGS, CalendarMode.Day(day))
        val controller = AppController(platform, backgroundScope, testTime(), restored = restored)
        assertEquals(MainTab.SETTINGS, controller.state.value.tab)
        assertEquals(CalendarMode.Day(day), controller.state.value.calendarMode)
        assertEquals(AppRoute.Main(MainTab.SETTINGS, null), controller.route)
    }

    // ---- Several accounts: add mode and the account notice (KO-08, KO-09) ----

    private val firstItem = AccountListItem(1, "https://nextcloud.example.org", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna")

    /** A controller for an account that is being added: no account yet, the platform names the one to return to. */
    private fun withAddMode(block: suspend TestScope.(AppController, FakeAppPlatform) -> Unit) = withController(loggedIn = false) { controller, platform ->
        platform.returnToAccount.value = firstItem
        platform.setup.value = SetupView.EnterServer("", null, relogin = false)
        block(controller, platform)
    }

    @Test
    fun `without an account and a return target the setup is not in add mode`() = withController(loggedIn = false) { controller, _ ->
        assertFalse(controller.state.value.addingAccount)
        assertFalse(controller.state.value.backEnabled)
    }

    @Test
    fun `an account being added shows the setup in add mode and back cancels the add (KO-08)`() = withAddMode { controller, platform ->
        assertTrue(controller.state.value.addingAccount)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)
        assertEquals(BackAction.CancelAdd, controller.state.value.back)
        assertTrue(controller.state.value.backEnabled)

        assertTrue(controller.onBack())

        assertEquals(1, platform.cancelAddRequests)
        // RESTARTING is no failure: no message, the process restarts.
        assertNull(controller.messages.message.value)
    }

    @Test
    fun `a controller that starts in add mode knows it at once`() = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime()).apply {
            returnToAccount.value = firstItem
            setup.value = SetupView.EnterServer("", null, relogin = false)
        }
        val controller = AppController(platform, backgroundScope, testTime())
        assertTrue(controller.state.value.addingAccount)
        assertEquals(BackAction.CancelAdd, controller.state.value.back)
    }

    @Test
    fun `back twice on the add flow cancels the login first and the add second`() = withAddMode { controller, platform ->
        platform.submitServer("https://nextcloud.example.org")
        assertEquals(AppRoute.Setup(SetupStep.WAITING), controller.route)
        assertEquals(BackAction.CancelLogin, controller.state.value.back)

        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelLoginCalls)
        assertEquals(0, platform.cancelAddRequests)
        assertEquals(AppRoute.Setup(SetupStep.SERVER_ENTRY), controller.route)

        assertTrue(controller.onBack())
        assertEquals(1, platform.cancelAddRequests)
    }

    @Test
    fun `a refused or failed cancel of the add says so and back can try again`() = withAddMode { controller, platform ->
        platform.cancelAddResult = AccountActionResult.BUSY
        controller.onBack()
        assertEquals(UiMessage.AccountBusy, controller.messages.message.value)
        platform.cancelAddResult = AccountActionResult.FAILED
        controller.onBack()
        assertEquals(UiMessage.AccountFailed, controller.messages.message.value)
        assertEquals(2, platform.cancelAddRequests)
        assertTrue(controller.state.value.addingAccount)
    }

    @Test
    fun `a second back while the cancel restarts does not start another one`() = withAddMode { controller, platform ->
        controller.onBack()
        controller.onBack()
        assertEquals(1, platform.cancelAddRequests)
    }

    @Test
    fun `an account that exists is never in add mode, also while the return target is still set`() = withController { controller, platform ->
        platform.returnToAccount.value = firstItem
        assertFalse(controller.state.value.addingAccount)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `an added account whose permissions are all allowed goes straight to the main view (KO-08)`() = withAddMode { controller, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)
        platform.submitServer("https://nextcloud.example.org")
        platform.completeLogin(TEST_ACCOUNT)
        platform.returnToAccount.value = null
        assertFalse(controller.state.value.firstRunPermissionsOpen)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
        assertFalse(controller.state.value.addingAccount)
    }

    @Test
    fun `an added account shows the permission step only when a permission is missing (KO-08)`() = withAddMode { controller, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = false)
        platform.submitServer("https://nextcloud.example.org")
        platform.completeLogin(TEST_ACCOUNT)
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), controller.route)
        controller.finishPermissions()
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `the return target cleared before the account arrives does not bring the permission step back`() = withAddMode { controller, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)
        platform.submitServer("https://nextcloud.example.org")
        platform.returnToAccount.value = null
        platform.completeLogin(TEST_ACCOUNT)
        assertEquals(AppRoute.Main(MainTab.CALENDAR, null), controller.route)
    }

    @Test
    fun `the first account always gets the permission step, also when everything is allowed`() = withController(loggedIn = false) { controller, platform ->
        platform.permissions.value = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)
        platform.submitServer("https://nextcloud.example.org")
        platform.completeLogin(TEST_ACCOUNT)
        assertEquals(AppRoute.Setup(SetupStep.PERMISSIONS), controller.route)
    }

    @Test
    fun `no notice dialog without a pending notice`() = withController { controller, _ ->
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `a remote wipe notice shows a dialog once while an account exists (KO-09)`() = withController { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        val dialog = controller.state.value.dialog
        assertNotNull(dialog)
        // Another settings change does not open it a second time.
        platform.updateSettings { it.copy(showWeekNumbers = !it.showWeekNumbers) }
        assertTrue(controller.state.value.dialog === dialog)
    }

    @Test
    fun `a revoke notice shows the dialog too`() = withController { controller, platform ->
        platform.settings.value = platform.settings.value.copy(revokeFailedNoticePending = true)
        assertNotNull(controller.state.value.dialog)
    }

    @Test
    fun `no notice dialog without an account, the setup screen shows the hint then`() = withController(loggedIn = false) { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `a pending notice shows the dialog when the account is up`() = withController(loggedIn = false) { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        platform.account.value = TEST_ACCOUNT
        assertNotNull(controller.state.value.dialog)
    }

    @Test
    fun `closing the notice with back keeps the flag and the dialog does not come back until a new notice`() = withController { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        controller.cancelDialog()
        assertNull(controller.state.value.dialog)
        assertTrue(platform.settings.value.wipeNoticePending)
        platform.updateSettings { it.copy(showWeekNumbers = !it.showWeekNumbers) }
        assertNull(controller.state.value.dialog)
        // The flag is cleared (the dialog was confirmed at another time) and a later notice shows again.
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = false)
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        assertNotNull(controller.state.value.dialog)
    }

    @Test
    fun `a confirmed notice does not come back while its flags are cleared`() = withController { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        // What "OK" does: closes the dialog without its cancel effect and clears the flags.
        controller.closeDialog()
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = false)
        assertNull(controller.state.value.dialog)
        platform.updateSettings { it.copy(showWeekNumbers = !it.showWeekNumbers) }
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `the notice dialog does not replace itself when the account changes`() = withController { controller, platform ->
        platform.settings.value = platform.settings.value.copy(wipeNoticePending = true)
        val dialog = controller.state.value.dialog
        platform.account.value = TEST_ACCOUNT.copy(displayName = "Anna")
        assertTrue(controller.state.value.dialog === dialog)
    }

}
