package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.search.SearchModel
import de.lulurobb.nckalender.ui.calendar.CalendarModel
import de.lulurobb.nckalender.ui.conflict.ConflictFlow
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.calendars.CalendarAdminModel
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.importing.ImportScreens
import de.lulurobb.nckalender.ui.settings.SettingsModels
import de.lulurobb.nckalender.ui.setup.PermissionsModel
import de.lulurobb.nckalender.ui.setup.SetupModel
import de.lulurobb.nckalender.widget.WidgetTarget
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * All state holders of the main activity next to its [controller] (9.1, AP-22a, AP-26), created once per activity view
 * model on its [scope], so open forms, a running log out, a conflict session and the login state survive rotation. Plain
 * Kotlin: the JVM tests build it with a `FakeAppPlatform`.
 *
 * - **Calendar mode (AN-05, AN-06).** The calendar model owns the shown period; the controller keeps a copy for the back
 *   rule "day view -> month of the day shown". Model changes (switcher, swipe, day view) are copied to the controller;
 *   a change made by the controller (back from the day view, reset at log out or first run) is handed to the model.
 * - **Undo** of the snackbar tells the calendar model ([CalendarModel.onChangeUndone]).
 * - **Conflicts (SY-08).** The sync hint "Konflikt" and "Lösen" in the detail view open the same [conflicts] dialog.
 * - **Notification tap (ER-04).** [openOccurrence] opens the detail as soon as the main view is there (a cold start shows
 *   nothing but the window until the database is open and [AppPlatform.accountLoaded] is true; the request waits for it
 *   and is dropped at a logout).
 * - **Lifecycle (9.2).** [onStarted], [onResumed] and [onStopped] are called by the activity; a stop for a configuration
 *   change does not count, and neither does the start and resume of the recreated activity after it, so a selection is not
 *   saved or dropped by a rotation and no sync or reminder run is triggered by it.
 */
class AppScreens(
    val controller: AppController,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
    settingsModels: (AppPlatform, CoroutineScope) -> SettingsModels,
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val platform: AppPlatform get() = controller.platform

    val calendar = CalendarModel(
        platform = controller.platform,
        scope = scope,
        time = time,
        messages = controller.messages,
        initialMode = controller.state.value.calendarMode,
        computeDispatcher = computeDispatcher,
    )

    /** The search tab (SU-01, SU-02); it lives here so that the text and the scroll position survive the detail view. */
    val search = SearchModel(controller.platform, scope)

    val conflicts = ConflictFlow(controller, scope, time)

    val events = EventScreens(controller, scope, time, onResolveConflict = { conflicts.open() })

    /** Exactly one per activity view model: its browser channel has one consumer (KO-02). */
    val setup = SetupModel(controller.platform, scope)

    val permissions = PermissionsModel(controller.platform, scope)

    val drawer = DrawerModel(controller.platform, scope)

    /** Calendar settings, "Neuer Kalender" and deleting calendars (KA-04 to KA-08). */
    val calendarAdmin = CalendarAdminModel(controller.platform, controller, scope)

    /** "Freigaben" and "Teilen mit" of own calendars (FR-01, FR-02). */
    val shares = de.lulurobb.nckalender.ui.calendars.ShareModel(controller.platform, controller, scope)

    val settings: SettingsModels = settingsModels(controller.platform, scope)

    /** The import screen of a picked `.ics` file (IM-01 to IM-05). */
    val imports = ImportScreens(controller, scope)

    /** The sync hint of the main view with its 60 s clock (SY-09, 14.1 Nr. 16). */
    val syncHint: StateFlow<SyncHint?> = syncHints(controller.platform.syncOverview, time)
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** The mode the model sent last; a controller change equal to it is the echo of that copy and not handed back. */
    private var lastFromModel: CalendarMode? = null

    private var pendingOpen: OccurrenceRef? = null

    /** A day or month view a widget tap asked for (WI-04), shown as soon as the main view is there. */
    private var pendingView: WidgetTarget? = null

    /** True between `ON_STOP` (not a configuration change) and the next `ON_START`. */
    private var stopped = false

    /** A stop for a configuration change happened: the next `ON_START` and `ON_RESUME` belong to the recreated activity and do not count. */
    private var skipStart = false
    private var skipResume = false

    /** An account was seen, so a null account afterwards is a logout. */
    private var hadAccount = false

    init {
        controller.onChangeUndone = calendar::onChangeUndone
        scope.launch {
            calendar.state.map { it.mode }.distinctUntilChanged().collect { mode ->
                lastFromModel = mode
                controller.setCalendarMode(mode)
            }
        }
        scope.launch {
            controller.state.map { it.calendarMode }.distinctUntilChanged().collect { mode ->
                if (mode != lastFromModel) calendar.setMode(mode)
            }
        }
        scope.launch {
            controller.state.collect { state ->
                if (state.account != null) {
                    hadAccount = true
                } else if (hadAccount) {
                    // Logout: a tap on a reminder of the old account must not open anything for the next one.
                    hadAccount = false
                    pendingOpen = null
                    pendingView = null
                }
                tryOpenPending()
            }
        }
    }

    // ---- main view callbacks ----

    /** Tap on the sync hint (SY-09): re-login for a rejected login (KO-04), the conflict dialog for a conflict (SY-08). */
    fun onSyncHint(hint: SyncHint?) {
        when (hint) {
            SyncHint.AuthRejected -> controller.startRelogin()
            SyncHint.Conflict -> conflicts.open()
            else -> Unit
        }
    }

    /** A tap on a reminder notification (ER-04): the detail of [ref], once the main view can show it. */
    fun openOccurrence(ref: OccurrenceRef) {
        pendingOpen = ref
        tryOpenPending()
    }

    /** A tap on a widget (WI-04): the detail of an event, the day view of a date or the month view. */
    fun openTarget(target: WidgetTarget) {
        when (target) {
            // A widget tap on an event waits for an open form (a notification tap does not, ER-04).
            is WidgetTarget.Occurrence, is WidgetTarget.Day, is WidgetTarget.Month -> {
                pendingView = target
                tryOpenPending()
            }
        }
    }

    /**
     * Shows the event detail, the day view or the month view of [pendingView]. For a day or month the screens above the
     * main view are closed first and the calendar tab is selected. While a form is open the request waits (see below), the form stays unchanged.
     */
    private fun tryOpenView() {
        val target = pendingView ?: return
        val state = controller.state.value
        if (state.account == null || state.route is AppRoute.Setup) return
        // An open form is never navigated over (its input would be lost): the app is in front already (the tap started it),
        // the request waits until the form is closed, then it opens.
        if (state.stack.any { it is InAppScreen.Form }) return
        pendingView = null
        if (target is WidgetTarget.Occurrence) {
            if (state.stack.lastOrNull() != InAppScreen.Detail(target.ref)) events.openDetail(target.ref)
            return
        }
        repeat(state.stack.size) { controller.popScreen() }
        controller.selectTab(MainTab.CALENDAR)
        when (target) {
            is WidgetTarget.Day -> calendar.openDay(target.date)
            is WidgetTarget.Month -> calendar.setMode(CalendarMode.Month(YearMonth.from(target.date), target.date))
            is WidgetTarget.Occurrence -> Unit
        }
    }

    private fun tryOpenPending() {
        tryOpenView()
        val ref = pendingOpen ?: return
        val state = controller.state.value
        if (state.account == null || state.route is AppRoute.Setup) return
        pendingOpen = null
        // The same detail on top already (a second tap on the notification): nothing to push.
        if (state.route == AppRoute.Detail(ref)) return
        events.openDetail(ref)
    }

    // ---- lifecycle ----

    /** `ON_START`. After a real stop a kept series change asks its question now (9.2, 14.1 Nr. 5). */
    fun onStarted() {
        if (skipStart) {
            skipStart = false
            return
        }
        platform.onAppStarted()
        if (stopped) {
            stopped = false
            calendar.onAppStarted()
        }
    }

    /** `ON_RESUME`: reminders, permissions and the clock (8.5, ER-07, AN-13). */
    fun onResumed() {
        if (skipResume) {
            skipResume = false
            return
        }
        platform.onAppResumed()
        platform.refreshPermissions()
        calendar.refreshClock()
    }

    /** `ON_STOP`; [changingConfigurations] true for a rotation, which is no background (9.2). */
    fun onStopped(changingConfigurations: Boolean) {
        if (changingConfigurations) {
            skipStart = true
            skipResume = true
            return
        }
        stopped = true
        platform.onAppStopped()
        calendar.onAppStopped()
    }
}
