package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.common.undoToken
import de.lulurobb.nckalender.ui.components.accountNoticeDialog
import de.lulurobb.nckalender.ui.components.discardChangesDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

/**
 * Everything the root of the UI needs to draw one frame (9.1, 9.2). The route is derived, never stored
 * ([route], [computeRoute]); the rest is the small amount of navigation state that lives only in the UI.
 */
data class AppUiState(
    val account: AccountView?,
    val setup: SetupView,
    /** Screens above the main view (detail, form, recurrence, map, import, licenses). */
    val stack: List<InAppScreen> = emptyList(),
    val tab: MainTab = MainTab.CALENDAR,
    val settingsPage: SettingsPage? = null,
    /** The permission page of the first run is open (ER-07). */
    val firstRunPermissionsOpen: Boolean = false,
    val calendarMode: CalendarMode,
    val drawerOpen: Boolean = false,
    val dialog: AppDialog? = null,
    val sheet: AppSheet? = null,
    /** An event or draft is selected in the calendar view (GE-02, GE-03). */
    val selectionActive: Boolean = false,
    /** The form on top of the stack has unsaved changes. */
    val formDirty: Boolean = false,
    /**
     * The user left a re-login (back on its server entry or waiting step). The account stays rejected and the sync hint
     * ("Anmeldung abgelehnt") stays the way back in; until the next re-login starts, [route] shows the main view.
     */
    val reloginDismissed: Boolean = false,
    /** The controller of a call from another app: its screens show over a running re-login (see [computeRoute]). */
    val screensOverRelogin: Boolean = false,
    /**
     * The settings page "Konten verwalten" was opened from the account sheet of the calendar (KO-07): back then returns straight to the calendar
     * instead of the settings root. Cleared by every other navigation inside the settings tab.
     */
    val accountFromCalendar: Boolean = false,
    /**
     * An account is being added (KO-08): there is no account yet and the platform names the one to return to. The setup screen is in its
     * add mode, back on its server entry cancels the add ([BackAction.CancelAdd]).
     */
    val addingAccount: Boolean = false,
) {
    /** The screen to show now. */
    val route: AppRoute
        get() = computeRoute(account, setup, firstRunPermissionsOpen, stack, tab, settingsPage, reloginDismissed, screensOverRelogin)

    /** What system back does now (AN-18). */
    val back: BackAction
        get() = backAction(backState())

    /** True while an own handler exists for back, so the single `BackHandler` is enabled (9.2). */
    val backEnabled: Boolean
        get() = back != BackAction.None

    private fun backState(): BackState {
        val current = route
        if (current is AppRoute.Setup) {
            val cancels = current.step == SetupStep.WAITING ||
                (current.step == SetupStep.SERVER_ENTRY && account != null)
            val cancelsAdd = current.step == SetupStep.SERVER_ENTRY && addingAccount && account == null
            return BackState(dialogOpen = dialog != null, sheetOpen = sheet != null, cancelsLogin = cancels, cancelsAdd = cancelsAdd)
        }
        return BackState(
            dialogOpen = dialog != null,
            sheetOpen = sheet != null,
            drawerOpen = drawerOpen,
            selectionActive = selectionActive,
            screenOpen = stack.isNotEmpty(),
            formDirty = formDirty,
            formOnTop = stack.lastOrNull() is InAppScreen.Form,
            dayViewDate = (calendarMode as? CalendarMode.Day)?.date,
            tab = tab,
            settingsPage = settingsPage,
            accountFromCalendar = accountFromCalendar,
        )
    }
}

/**
 * App-level state holder of the main activity (9.1): navigation state, overlays (dialog, sheet, drawer), the
 * snackbar slot ([messages]) and the back dispatch. The screens' models are added by the UI packages. The
 * route follows the platform ([AppPlatform.account], [AppPlatform.setup], read together so a half-updated pair
 * never shows) and the hand-kept navigation state through [computeRoute]. All calls come from the main thread;
 * every change of [state] is one atomic update.
 *
 * - Selection: the calendar view registers a [SelectionHandler] while something is selected; tabs, drawer,
 *   screens and back end it first (9.2). A handler that is no longer active, or whose view is gone, is dropped
 *   by the next back press instead of consuming it.
 * - First run: when a first-time setup finishes ([SetupView.Done] after a flow that was not a re-login), the
 *   permission page opens ([AppUiState.firstRunPermissionsOpen]) until [finishPermissions]. After an added account (KO-08) it opens
 *   only when a permission is missing.
 * - Add mode (KO-08): while the platform names a [AppPlatform.returnToAccount] and there is no account yet,
 *   [AppUiState.addingAccount] is true and back on the server entry cancels the add ([AppPlatform.cancelAddAccount], a short restart
 *   back into the previous account); a refused or failed cancel posts a message.
 * - Account notice (KO-09, DESIGN 8): while an account exists and the settings flag `wipeNoticePending` or `revokeFailedNoticePending`
 *   is set, a dialog with "OK" shows once; "OK" clears the flags, back only closes it (it comes again at the next start).
 * - Re-login: back on the server entry or the waiting step of a re-login calls `AppPlatform.cancelLogin()` and
 *   returns to the main view; the account stays invalid and the sync hint stays visible. [startRelogin] (the tap on
 *   the hint) starts it again.
 * - Log out: when the account disappears, all navigation state, the calendar mode and the overlays are reset.
 * - Overlays: one dialog and one sheet at most; showing a dialog over a dialog runs the cancel effect of the old one
 *   first. Sheets and the drawer never show over the setup screens, the drawer only on the calendar tab.
 *   The lambdas of [AppDialog] and [AppSheet] live as long as the overlay: they must not capture an Activity or a
 *   Context (the controller outlives the activity on rotation), only state holders and plain values.
 * - Process death: the tab and the calendar mode are restored (see [RestoredNavigation] and
 *   `AppViewModel`); the stack of sub screens (so no form and no map screen, TE-03), overlays and the first-run permission page are not (the
 *   permissions can be reached from the settings later).
 */
class AppController(
    val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
    val messages: AppMessages = AppMessages(),
    restored: RestoredNavigation? = null,
    screensOverRelogin: Boolean = false,
) {
    private val mutableState = MutableStateFlow(
        AppUiState(
            screensOverRelogin = screensOverRelogin,
            account = platform.account.value,
            setup = platform.setup.value,
            addingAccount = platform.account.value == null && platform.returnToAccount.value != null,
            tab = restored?.tab ?: MainTab.CALENDAR,
            calendarMode = restored?.calendarMode ?: initialMode(),
        ),
    )

    /** The state for the root composable. */
    val state: StateFlow<AppUiState> = mutableState.asStateFlow()

    private var selection: SelectionHandler? = null
    private var reloginFlow: Boolean = relogin(platform.setup.value) ?: false

    /** The running or just finished setup is an added account (KO-08): kept until its first setup finished, so the permission step can be skipped. */
    private var addFlow: Boolean = platform.account.value == null && platform.returnToAccount.value != null

    /** A cancel of the add is on its way; a second back press must not start another. */
    private var cancellingAdd = false

    /** The account notice dialog this controller showed last (see [onNoticeFlags]); it counts as open while it is still the dialog of [state]. */
    private var noticeDialog: AppDialog? = null

    /** The notice was confirmed or closed with back: it is not shown again until its flags were cleared and set anew. */
    private var noticeSuppressed = false

    init {
        scope.launch {
            combine(platform.account, platform.setup, platform.returnToAccount) { account, setup, returnTo -> Triple(account, setup, returnTo) }
                .collect { (account, setup, returnTo) -> onPlatform(account, setup, returnTo != null) }
        }
        scope.launch {
            combine(platform.account, platform.settings) { account, settings ->
                if (account == null) null else settings.wipeNoticePending to settings.revokeFailedNoticePending
            }.collect { pending -> onNoticeFlags(pending) }
        }
    }

    private fun initialMode(): CalendarMode {
        val settings = platform.settings.value
        return CalendarMode.initial(settings.lastView, time.today(), settings.weekStart)
    }

    private fun relogin(setup: SetupView): Boolean? = when (setup) {
        is SetupView.EnterServer -> setup.relogin
        is SetupView.WaitingForBrowser -> setup.relogin
        else -> null
    }

    /** One atomic change of the state; overlays that do not fit the resulting route are closed. */
    private fun mutate(change: AppUiState.() -> AppUiState) {
        mutableState.update { it.change().normalized() }
    }

    private fun AppUiState.normalized(): AppUiState {
        val current = route
        return when {
            current is AppRoute.Setup -> if (drawerOpen || sheet != null) copy(drawerOpen = false, sheet = null) else this
            drawerOpen && !(current is AppRoute.Main && current.tab == MainTab.CALENDAR) -> copy(drawerOpen = false)
            else -> this
        }
    }

    private fun onPlatform(account: AccountView?, setup: SetupView, hasReturnTarget: Boolean) {
        relogin(setup)?.let { reloginFlow = it }
        val loggedOut = account == null && mutableState.value.account != null
        if (loggedOut) {
            selection = null
            reloginFlow = false
        }
        val adding = account == null && hasReturnTarget
        if (adding) addFlow = true
        val keepDismissed = setup is SetupView.EnterServer && setup.relogin
        mutate {
            val firstRunFinished = account != null && setup == SetupView.Done && this.setup != SetupView.Done && !reloginFlow
            // An added account (KO-08) shows the permission step only when something is missing; the first account always shows it.
            val permissionStep = firstRunFinished && (!addFlow || permissionMissing())
            if (firstRunFinished) addFlow = false
            val updated = copy(
                account = account,
                setup = setup,
                addingAccount = adding,
                firstRunPermissionsOpen = firstRunPermissionsOpen || permissionStep,
                reloginDismissed = reloginDismissed && keepDismissed,
            )
            if (firstRunFinished) {
                // A first setup starts from a fresh main view: navigation restored from a process without an account
                // (or left from before a log out) does not apply to the new account.
                updated.copy(stack = emptyList(), tab = MainTab.CALENDAR, settingsPage = null, accountFromCalendar = false, calendarMode = initialMode())
            } else if (!loggedOut) {
                updated
            } else {
                updated.copy(
                    stack = emptyList(),
                    tab = MainTab.CALENDAR,
                    settingsPage = null,
                    accountFromCalendar = false,
                    firstRunPermissionsOpen = false,
                    drawerOpen = false,
                    dialog = null,
                    sheet = null,
                    selectionActive = false,
                    formDirty = false,
                    calendarMode = initialMode(),
                    reloginDismissed = false,
                )
            }
        }
    }

    private fun permissionMissing(): Boolean {
        val permissions = platform.permissions.value
        return !permissions.notificationsAllowed || !permissions.exactAlarmsAllowed
    }

    /**
     * The settings flags of the account notice (KO-09) changed ([pending] null without an account, else wipe and revoke flag). A dialog
     * opens when one is set and none is open or suppressed; no flag set lifts the suppression, so a notice that comes later shows again.
     */
    private fun onNoticeFlags(pending: Pair<Boolean, Boolean>?) {
        val (wiped, revokeFailed) = pending ?: (false to false)
        if (!wiped && !revokeFailed) {
            noticeSuppressed = false
            return
        }
        val open = noticeDialog?.let { it === mutableState.value.dialog } == true
        if (open || noticeSuppressed) return
        val dialog = accountNoticeDialog(
            wiped = wiped,
            revokeFailed = revokeFailed,
            onConfirm = {
                noticeSuppressed = true
                platform.updateSettings {
                    it.copy(
                        wipeNoticePending = it.wipeNoticePending && !wiped,
                        revokeFailedNoticePending = it.revokeFailedNoticePending && !revokeFailed,
                    )
                }
            },
            onCancel = { noticeSuppressed = true },
        )
        noticeDialog = dialog
        showDialog(dialog)
    }

    // ---- Navigation from the screens ----

    /** A tab of the navigation bar (AN-16). A tap always goes to the tab's root. */
    fun selectTab(tab: MainTab) {
        endSelection()
        mutate { copy(tab = tab, settingsPage = null, drawerOpen = false, accountFromCalendar = false) }
    }

    /** A sub page of the settings (ES-01). */
    fun openSettingsPage(page: SettingsPage) {
        if (mutableState.value.tab != MainTab.SETTINGS) return
        mutate { copy(settingsPage = page, accountFromCalendar = false) }
    }

    /**
     * "Konten verwalten" in the account sheet (KO-07, DESIGN 6.13a): ends a selection, closes the sheet (its close effect runs) and
     * the drawer and opens "Einstellungen > Konten verwalten" in one update. Back then returns directly to the calendar
     * ([AppUiState.accountFromCalendar]).
     */
    fun openAccountSettings() {
        endSelection()
        val sheet = mutableState.value.sheet
        mutate {
            copy(tab = MainTab.SETTINGS, settingsPage = SettingsPage.ACCOUNT, drawerOpen = false, sheet = null, accountFromCalendar = true)
        }
        sheet?.onClose()
    }

    fun openDetail(ref: OccurrenceRef) = push(InAppScreen.Detail(ref))

    fun openForm(session: FormSessionId) = push(InAppScreen.Form(session))

    fun openRecurrence() = push(InAppScreen.Recurrence)

    /** TE-03: the map screen "Ort wählen"; only from a form (the screen picks the location of the form on top of the stack). */
    fun openLocationPicker() {
        if (mutableState.value.stack.lastOrNull() !is InAppScreen.Form) return
        push(InAppScreen.LocationPicker)
    }

    fun openImport(source: ImportSource) = push(InAppScreen.Import(source))

    fun openLicenses() = push(InAppScreen.Licenses)

    fun openLicense(id: String) = push(InAppScreen.LicenseDetail(id))

    /** KA-08: the settings of one calendar (tap on its name in the drawer); the drawer closes. */
    fun openCalendarSettings(id: de.lulurobb.nckalender.model.CalendarId) = push(InAppScreen.CalendarSettings(id))

    /** KA-04: the "Neuer Kalender" dialog (drawer entry, KA-07); the drawer closes. */
    fun openNewCalendar() = push(InAppScreen.NewCalendar)

    /** FR-01, FR-02: "Freigaben" of an own calendar (from its settings). */
    fun openShares(id: de.lulurobb.nckalender.model.CalendarId) = push(InAppScreen.Shares(id))

    /** FR-01: "Teilen mit", the search for users and groups (from "Freigaben"). */
    fun openShareSearch(id: de.lulurobb.nckalender.model.CalendarId) = push(InAppScreen.ShareSearch(id))

    /** FR-05: the "Abonnement hinzufügen" dialog (drawer entry, KA-07); the drawer closes. */
    fun openAddSubscription() = push(InAppScreen.AddSubscription)

    private fun push(screen: InAppScreen) {
        val current = mutableState.value
        if (current.route is AppRoute.Setup && !(current.screensOverRelogin && current.account != null)) return
        endSelection()
        mutate { copy(stack = stack + screen, drawerOpen = false, formDirty = formDirty && screen !is InAppScreen.Form) }
    }

    /** Removes the top screen without asking (after saving, or after "Verwerfen"). */
    fun popScreen() {
        mutate {
            if (stack.isEmpty()) {
                this
            } else {
                copy(stack = stack.dropLast(1), formDirty = if (stack.last() is InAppScreen.Form) false else formDirty)
            }
        }
    }

    /**
     * Removes the top screen only when it is [screen]. A second tap on "Übernehmen" or on a back arrow while the screen is already
     * on its way out (exit animation) must not remove the screen below it: an unconditional pop would close the form too.
     */
    fun popScreenIf(screen: InAppScreen): Boolean {
        if (mutableState.value.stack.lastOrNull() != screen) return false
        popScreen()
        return true
    }

    /** The menu icon of the main view opens the drawer (KA-07); it ends a selection first. Only on the calendar tab. */
    fun openDrawer() {
        val route = mutableState.value.route
        if (!(route is AppRoute.Main && route.tab == MainTab.CALENDAR)) return
        endSelection()
        mutate { copy(drawerOpen = true) }
    }

    fun closeDrawer() = mutate { copy(drawerOpen = false) }

    /** The calendar view changes its mode (switcher, paging, "Heute", day view). */
    fun setCalendarMode(mode: CalendarMode) = mutate { copy(calendarMode = mode) }

    /** "Weiter zum Kalender" on the permission page of the first run. */
    fun finishPermissions() = mutate { copy(firstRunPermissionsOpen = false) }

    /** The form on top reports whether it has unsaved changes (back then asks "Änderungen verwerfen?"). */
    fun setFormDirty(dirty: Boolean) = mutate { copy(formDirty = dirty) }

    // ---- Login ----

    /**
     * Starts a re-login for the rejected account (tap on the sync hint "Anmeldung abgelehnt", KO-04). Clears the
     * "left the re-login" flag, so the setup screen shows again, and asks the platform to start the flow.
     */
    fun startRelogin() {
        mutate { copy(reloginDismissed = false) }
        platform.startRelogin()
    }

    // ---- Overlays ----

    /** Shows [dialog]. An open dialog is cancelled first (its cancel effect runs), so no effect is lost. */
    fun showDialog(dialog: AppDialog) {
        val old = mutableState.value.dialog
        if (old != null && old !== dialog) {
            mutate { copy(dialog = null) }
            old.onCancel()
        }
        mutate { copy(dialog = dialog) }
    }

    /** Closes the dialog without its cancel effect. */
    fun closeDialog() = mutate { copy(dialog = null) }

    /** Back or tap outside: closes the dialog and runs its cancel effect (AN-18 rule 1). */
    fun cancelDialog() {
        val dialog = mutableState.value.dialog ?: return
        mutate { copy(dialog = null) }
        dialog.onCancel()
    }

    /** Shows [sheet] (not on the setup screens). An open sheet is closed first (its close effect runs). */
    fun showSheet(sheet: AppSheet) {
        if (mutableState.value.route is AppRoute.Setup) return
        val old = mutableState.value.sheet
        if (old != null && old !== sheet) {
            mutate { copy(sheet = null) }
            old.onClose()
        }
        mutate { copy(sheet = sheet) }
    }

    /** Closes the sheet and runs its close effect (back, scrim, drag at the handle, AN-18 rule 2, DA-05). */
    fun closeSheet() {
        val sheet = mutableState.value.sheet ?: return
        mutate { copy(sheet = null) }
        sheet.onClose()
    }

    // ---- Selection ----

    /** The calendar view registers its selection while an event or draft is selected, null when it ends. */
    fun registerSelection(handler: SelectionHandler?) {
        selection = handler
        mutate { copy(selectionActive = handler != null) }
    }

    /**
     * Ends a selection through its handler (guard of tabs, drawer, plus button, view switch). True if there was one.
     * The registration is cleared before the handler runs, so it cannot stay behind; a handler that needs the
     * selection afterwards (the series question) registers again.
     */
    fun endSelection(): Boolean {
        val handler = selection ?: return false
        registerSelection(null)
        handler.endSelection()
        return true
    }

    /** `ON_STOP` of the activity (9.2). */
    fun onAppStopped() {
        selection?.onAppStopped()
    }

    /** `ON_START` of the activity (9.2). */
    fun onAppStarted() {
        selection?.onAppStarted()
    }

    // ---- Snackbar action ----

    /**
     * A tap on the action of the snackbar [slot] ("Rückgängig", GE-03, 14.1 Nr. 6). It acts only if the slot is
     * still the current one (claimed atomically), so a double tap or a tap while the snackbar leaves does
     * nothing. Then it undoes the change and posts the result ("Änderung zurückgenommen" or the reason why it is not
     * possible any more); an error of the platform becomes a message and never crashes.
     */
    fun onMessageAction(slot: MessageSlot) {
        if (!messages.consume(slot)) return
        val token = slot.message.undoToken ?: return
        scope.launch {
            val result = try {
                platform.undo(token).also { if (it is ChangeResult.Saved) onChangeUndone() }.toMessage(ChangeKind.UNDO)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                UiMessage.UndoFailed
            }
            messages.post(result)
        }
    }

    /**
     * Called after an undo of the snackbar was saved, before its message is posted: the wiring connects the calendar view
     * here (`CalendarModel.onChangeUndone`), so an optimistic time of the undone change is dropped (GE-03, 14.1 Nr. 6).
     */
    var onChangeUndone: () -> Unit = {}

    /** [onMessageAction] for callers that only have the message: acts when it is the current one. */
    fun onMessageAction(message: UiMessage) {
        val current = messages.slot.value ?: return
        if (current.message == message) onMessageAction(current)
    }

    // ---- Back ----

    /**
     * System back (AN-18). Performs the first matching rule of [backAction]. Returns false when there is no own
     * handler (rule 9): the activity then sends the app to the background.
     */
    fun onBack(): Boolean {
        // A selection whose view is gone must not eat the back press.
        selection?.let { if (!it.isActive) registerSelection(null) }
        val current = mutableState.value
        return when (val action = current.back) {
            BackAction.CloseDialog -> { cancelDialog(); true }
            BackAction.CloseSheet -> { closeSheet(); true }
            BackAction.CloseDrawer -> { closeDrawer(); true }
            BackAction.EndSelection -> { endSelection(); true }
            BackAction.CancelLogin -> { leaveLogin(); true }
            BackAction.CancelAdd -> { cancelAdd(); true }
            BackAction.AskDiscardChanges -> { showDialog(discardChangesDialog(onDiscard = ::popScreen)); true }
            BackAction.PopScreen -> { popScreen(); true }
            is BackAction.LeaveDayView -> {
                setCalendarMode(CalendarMode.Month(YearMonth.from(action.date), action.date))
                true
            }
            BackAction.SettingsToRoot -> { mutate { copy(settingsPage = null, accountFromCalendar = false) }; true }
            BackAction.TabToCalendar -> { mutate { copy(tab = MainTab.CALENDAR, settingsPage = null, accountFromCalendar = false) }; true }
            BackAction.None -> false
        }
    }

    /**
     * Cancels the add of an account (KO-08, back or "Zurück zu <Name>" on the server entry): the platform restarts the process into the previous
     * account, which needs no message. A refused ([AccountActionResult.BUSY]) or failed cancel posts a message and the add mode stays.
     */
    fun cancelAdd() {
        if (cancellingAdd || !mutableState.value.addingAccount) return
        cancellingAdd = true
        scope.launch {
            val result = try {
                withContext(NonCancellable) { platform.cancelAddAccount() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AccountActionResult.FAILED
            }
            // After RESTARTING the process ends; the flag stays set so a second press does nothing meanwhile.
            if (result != AccountActionResult.RESTARTING) cancellingAdd = false
            result.toMessage()?.let { messages.post(it) }
        }
    }

    /**
     * Leaves the login screens by back. A re-login (the account exists) returns to the main view: the flag is set
     * before the platform is asked, because the platform puts the flow back to the server entry of the re-login. The
     * first setup (no account) just cancels and shows the server entry.
     */
    private fun leaveLogin() {
        if (mutableState.value.account != null) mutate { copy(reloginDismissed = true) }
        platform.cancelLogin()
    }
}
