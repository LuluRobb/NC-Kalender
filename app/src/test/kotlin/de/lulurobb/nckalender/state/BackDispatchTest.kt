package de.lulurobb.nckalender.state

import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals

/** One test per rule of AN-18 (9.2) plus the order between the rules. */
class BackDispatchTest {

    private val day = LocalDate.of(2026, 12, 9)

    @Test
    fun `rule 1 an open dialog is closed first`() {
        val all = BackState(
            dialogOpen = true, sheetOpen = true, drawerOpen = true, selectionActive = true,
            screenOpen = true, dayViewDate = day, tab = MainTab.SETTINGS, settingsPage = SettingsPage.SYNC,
        )
        assertEquals(BackAction.CloseDialog, backAction(all))
    }

    @Test
    fun `rule 2 an open sheet is closed before the drawer`() {
        assertEquals(BackAction.CloseSheet, backAction(BackState(sheetOpen = true, drawerOpen = true, selectionActive = true, screenOpen = true)))
    }

    @Test
    fun `rule 3 the open drawer is closed before the selection`() {
        assertEquals(BackAction.CloseDrawer, backAction(BackState(drawerOpen = true, selectionActive = true, screenOpen = true)))
    }

    @Test
    fun `rule 4 a selection is ended before a screen is removed`() {
        assertEquals(BackAction.EndSelection, backAction(BackState(selectionActive = true, screenOpen = true, dayViewDate = day)))
    }

    @Test
    fun `rule 5 a screen above the main view is removed`() {
        assertEquals(BackAction.PopScreen, backAction(BackState(screenOpen = true, dayViewDate = day, tab = MainTab.SETTINGS)))
    }

    @Test
    fun `rule 5 a form without changes is removed, with changes it asks first`() {
        assertEquals(BackAction.PopScreen, backAction(BackState(screenOpen = true, formOnTop = true, formDirty = false)))
        assertEquals(BackAction.AskDiscardChanges, backAction(BackState(screenOpen = true, formOnTop = true, formDirty = true)))
    }

    @Test
    fun `TE-03 back from the map screen above a dirty form removes only the map screen`() {
        // The map screen is on top, so the form is not (formOnTop false): no discard question.
        assertEquals(BackAction.PopScreen, backAction(BackState(screenOpen = true, formOnTop = false, formDirty = true)))
    }

    @Test
    fun `a dirty flag without a form on top does not ask`() {
        assertEquals(BackAction.PopScreen, backAction(BackState(screenOpen = true, formOnTop = false, formDirty = true)))
    }

    @Test
    fun `rule 5 cancelling the login counts as leaving a screen`() {
        assertEquals(BackAction.CancelLogin, backAction(BackState(cancelsLogin = true)))
    }

    @Test
    fun `rule 6 the day view goes back to the month of that day`() {
        assertEquals(BackAction.LeaveDayView(day), backAction(BackState(dayViewDate = day)))
    }

    @Test
    fun `rule 7 a settings page goes back to the settings root`() {
        assertEquals(BackAction.SettingsToRoot, backAction(BackState(tab = MainTab.SETTINGS, settingsPage = SettingsPage.REMINDERS)))
    }

    @Test
    fun `rule 7 the permissions page goes back to the settings root, also when opened from the reminders hint`() {
        assertEquals(BackAction.SettingsToRoot, backAction(BackState(tab = MainTab.SETTINGS, settingsPage = SettingsPage.PERMISSIONS)))
    }

    @Test
    fun `rule 7 a settings page opened from the drawer head goes back to the calendar tab`() {
        val state = BackState(tab = MainTab.SETTINGS, settingsPage = SettingsPage.ACCOUNT, accountFromCalendar = true)
        assertEquals(BackAction.TabToCalendar, backAction(state))
        assertEquals(BackAction.SettingsToRoot, backAction(state.copy(accountFromCalendar = false)))
        // Overlays above it still win.
        assertEquals(BackAction.CloseDialog, backAction(state.copy(dialogOpen = true)))
        assertEquals(BackAction.PopScreen, backAction(state.copy(screenOpen = true)))
    }

    @Test
    fun `rule 8 the settings tab goes back to the calendar tab`() {
        assertEquals(BackAction.TabToCalendar, backAction(BackState(tab = MainTab.SETTINGS)))
        assertEquals(BackAction.TabToCalendar, backAction(BackState(tab = MainTab.SEARCH)))
    }

    @Test
    fun `rule 9 on the calendar tab there is no own handler`() {
        assertEquals(BackAction.None, backAction(BackState()))
        assertEquals(BackAction.None, backAction(BackState(tab = MainTab.CALENDAR, settingsPage = SettingsPage.SYNC)))
    }

    @Test
    fun `the day view only counts on the calendar tab`() {
        assertEquals(BackAction.TabToCalendar, backAction(BackState(tab = MainTab.SETTINGS, dayViewDate = day)))
    }

    @Test
    fun `the server entry of the add mode cancels the add before anything else but dialogs (KO-08)`() {
        assertEquals(BackAction.CancelAdd, backAction(BackState(cancelsAdd = true)))
        assertEquals(BackAction.CloseDialog, backAction(BackState(cancelsAdd = true, dialogOpen = true)))
        // The waiting step of the same flow cancels the login first (cancelsLogin), the add on the next back.
        assertEquals(BackAction.CancelLogin, backAction(BackState(cancelsLogin = true)))
    }

}
