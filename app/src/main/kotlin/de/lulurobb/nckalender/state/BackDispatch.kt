package de.lulurobb.nckalender.state

import java.time.LocalDate

/**
 * Everything the back rule looks at (AN-18, 9.2). The controller builds it from its state; [backAction] is a pure
 * function of it.
 */
data class BackState(
    val dialogOpen: Boolean = false,
    val sheetOpen: Boolean = false,
    val drawerOpen: Boolean = false,
    /** An event or draft is selected in the work week or week view (GE-02, GE-03). */
    val selectionActive: Boolean = false,
    /** The setup or re-login screen is shown and back cancels the login (waiting step, re-login). */
    val cancelsLogin: Boolean = false,
    /** The server entry of the add mode is shown (KO-08): back cancels the add and goes back to the previous account. */
    val cancelsAdd: Boolean = false,
    /** A screen is open above the main view. */
    val screenOpen: Boolean = false,
    /** The open form has unsaved changes. */
    val formDirty: Boolean = false,
    /** The open screen is a form (only then [formDirty] counts). */
    val formOnTop: Boolean = false,
    /** The day view is shown in the calendar tab; its date. */
    val dayViewDate: LocalDate? = null,
    val tab: MainTab = MainTab.CALENDAR,
    val settingsPage: SettingsPage? = null,
    /** The settings page was opened from the account sheet of the calendar (KO-07): back leaves the settings tab at once. */
    val accountFromCalendar: Boolean = false,
)

/** What system back does now. [None] means: no own handler, Android sends the app to the background (rule 9). */
sealed interface BackAction {
    data object CloseDialog : BackAction
    data object CloseSheet : BackAction
    data object CloseDrawer : BackAction
    data object EndSelection : BackAction
    data object CancelLogin : BackAction

    /** The add mode of the setup (KO-08): cancels the add, a short restart leads back into the previous account. */
    data object CancelAdd : BackAction

    /** A form with changes is on top: ask "Änderungen verwerfen?" instead of leaving. */
    data object AskDiscardChanges : BackAction
    data object PopScreen : BackAction

    /** The day view is shown: back to the month of that day with the day selected (AN-05). */
    data class LeaveDayView(val date: LocalDate) : BackAction
    data object SettingsToRoot : BackAction
    data object TabToCalendar : BackAction
    data object None : BackAction
}

/**
 * The back rule of AN-18 (9.2), first matching rule wins:
 * 1. a dialog is open: close it (with its cancel effect)
 * 2. a sheet is open: close it
 * 3. the drawer is open: close it
 * 4. a selection or draft exists: end it
 * 5. a screen is open above the main view: remove it (a form with changes asks first); the login steps count
 *    as such a screen (on the server entry of the add mode back cancels the add, KO-08). A screen above a form (recurrence, map, TE-03) is simply removed: the question belongs to
 *    the form and is asked only when the form itself is on top
 * 6. the day view is shown: back to the month of that day, the day selected
 * 7. a settings sub page is shown: back to the settings root; when it was opened from the account sheet of the calendar, back
 *    goes straight to the calendar tab
 * 8. the settings (or search) tab is shown: back to the calendar tab
 * 9. otherwise [BackAction.None]: no handler, the app goes to the background
 */
fun backAction(state: BackState): BackAction = when {
    state.dialogOpen -> BackAction.CloseDialog
    state.sheetOpen -> BackAction.CloseSheet
    state.drawerOpen -> BackAction.CloseDrawer
    state.selectionActive -> BackAction.EndSelection
    state.cancelsLogin -> BackAction.CancelLogin
    state.cancelsAdd -> BackAction.CancelAdd
    state.screenOpen && state.formOnTop && state.formDirty -> BackAction.AskDiscardChanges
    state.screenOpen -> BackAction.PopScreen
    state.dayViewDate != null && state.tab == MainTab.CALENDAR -> BackAction.LeaveDayView(state.dayViewDate)
    state.tab == MainTab.SETTINGS && state.settingsPage != null && state.accountFromCalendar -> BackAction.TabToCalendar
    state.tab == MainTab.SETTINGS && state.settingsPage != null -> BackAction.SettingsToRoot
    state.tab != MainTab.CALENDAR -> BackAction.TabToCalendar
    else -> BackAction.None
}
