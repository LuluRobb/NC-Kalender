package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.importing.ImportProblem

/** The tabs of the navigation bar (AN-16). Search works since stage 2 (SU-01). */
enum class MainTab { CALENDAR, SEARCH, SETTINGS }

/** The pages below the settings root (ES-01, DESIGN 6.13). null = the root. */
enum class SettingsPage { ACCOUNT, APPEARANCE, CALENDAR, REMINDERS, PERMISSIONS, SYNC, UPDATES, ABOUT }

/** The steps of the setup and re-login flow (KO-02 to KO-05, ER-07). */
enum class SetupStep { SERVER_ENTRY, WAITING, PERMISSIONS }

/** Identifies one open form (new or edit) so that its state holder survives rotation. */
@JvmInline
value class FormSessionId(val value: Long)

/**
 * What an import screen shows: the text of the file and its name (IM-01, IM-05). The text is read before the
 * screen opens, so the route holds everything the preview needs. [problem] is set when the file could not be read
 * ([ImportProblem.UNREADABLE] or [ImportProblem.TOO_LARGE]); the screen then shows it and [text] is empty.
 */
data class ImportSource(val text: String, val fileName: String?, val problem: ImportProblem? = null)

/**
 * Which screen the app shows (9.2). Derived from the platform state by [computeRoute], never stored. [depth]
 * only orders screens for the direction of the transition (push: deeper, pop: shallower), it is not a stack
 * position.
 */
sealed interface AppRoute {
    val depth: Int

    /** Setup or re-login: server entry, waiting for the browser, or the permission page of the first run. */
    data class Setup(val step: SetupStep) : AppRoute {
        override val depth: Int get() = 0
    }

    /** The main view: one tab, on the settings tab optionally a sub page. */
    data class Main(val tab: MainTab, val settingsPage: SettingsPage?) : AppRoute {
        override val depth: Int get() = 0
    }

    data class Detail(val ref: OccurrenceRef) : AppRoute {
        override val depth: Int get() = 1
    }

    data class Form(val session: FormSessionId) : AppRoute {
        override val depth: Int get() = 2
    }

    data object Recurrence : AppRoute {
        override val depth: Int get() = 3
    }

    /** TE-03: the map screen "Ort wählen", opened from the location field of the form below it. */
    data object LocationPicker : AppRoute {
        override val depth: Int get() = 3
    }

    data class Import(val source: ImportSource) : AppRoute {
        override val depth: Int get() = 1
    }

    data object Licenses : AppRoute {
        override val depth: Int get() = 1
    }

    data class LicenseDetail(val id: String) : AppRoute {
        override val depth: Int get() = 2
    }

    /** KA-08: the settings of one calendar, opened from its name in the drawer. */
    data class CalendarSettings(val id: CalendarId) : AppRoute {
        override val depth: Int get() = 1
    }

    /** KA-04: the full-screen dialog "Neuer Kalender" (drawer entry, KA-07). */
    data object NewCalendar : AppRoute {
        override val depth: Int get() = 2
    }

    /** FR-01, FR-02: "Freigaben" of an own calendar (from its settings, DESIGN 6.16). */
    data class Shares(val id: CalendarId) : AppRoute {
        override val depth: Int get() = 2
    }

    /** FR-01: "Teilen mit", the sharee search (from "Freigaben"). */
    data class ShareSearch(val id: CalendarId) : AppRoute {
        override val depth: Int get() = 3
    }

    /** FR-05: the full-screen dialog "Abonnement hinzufügen" (drawer entry, KA-07, DESIGN 6.15). */
    data object AddSubscription : AppRoute {
        override val depth: Int get() = 2
    }
}

/** A screen the user opened above the main view; the only navigation state kept by hand besides tab and page. */
sealed interface InAppScreen {
    data class Detail(val ref: OccurrenceRef) : InAppScreen
    data class Form(val session: FormSessionId) : InAppScreen
    data object Recurrence : InAppScreen
    data object LocationPicker : InAppScreen
    data class Import(val source: ImportSource) : InAppScreen
    data object Licenses : InAppScreen
    data class LicenseDetail(val id: String) : InAppScreen
    data class CalendarSettings(val id: CalendarId) : InAppScreen
    data object NewCalendar : InAppScreen
    data class Shares(val id: CalendarId) : InAppScreen
    data class ShareSearch(val id: CalendarId) : InAppScreen
    data object AddSubscription : InAppScreen

    /** The route of this screen. */
    fun toRoute(): AppRoute = when (this) {
        is Detail -> AppRoute.Detail(ref)
        is Form -> AppRoute.Form(session)
        Recurrence -> AppRoute.Recurrence
        LocationPicker -> AppRoute.LocationPicker
        is Import -> AppRoute.Import(source)
        Licenses -> AppRoute.Licenses
        is LicenseDetail -> AppRoute.LicenseDetail(id)
        is CalendarSettings -> AppRoute.CalendarSettings(id)
        NewCalendar -> AppRoute.NewCalendar
        is Shares -> AppRoute.Shares(id)
        is ShareSearch -> AppRoute.ShareSearch(id)
        AddSubscription -> AppRoute.AddSubscription
    }
}

/**
 * The route for the given state, first match wins (9.2, AN-16, AN-18):
 * 1. a setup or re-login flow is active: the setup screen of its step. A flow is active when the platform shows
 *    anything but [SetupView.Done], except a plain [SetupView.EnterServer] while an account exists (that is
 *    the idle state of a platform that reports its flow even when logged in); without an account it is always
 *    the server entry. A re-login that the user left ([reloginDismissed]) is not active while the platform
 *    shows its server entry again; the main view is shown instead
 * 2. the permission step of the first run is open: [SetupStep.PERMISSIONS]
 * 3. the top of [stack]
 * 4. the main view with [tab] and [settingsPage]
 *
 * [settingsPage] only counts on the settings tab.
 *
 * [screensOverRelogin] (a call from another app, 10.1): with an account and a screen on the [stack], rule 1 does not apply, so the
 * screen shows even while a re-login runs; the local changes are kept and uploaded after the login.
 */
fun computeRoute(
    account: AccountView?,
    setup: SetupView,
    firstRunPermissionsOpen: Boolean,
    stack: List<InAppScreen>,
    tab: MainTab,
    settingsPage: SettingsPage?,
    reloginDismissed: Boolean = false,
    screensOverRelogin: Boolean = false,
): AppRoute {
    val overRelogin = screensOverRelogin && account != null && stack.isNotEmpty()
    if (overRelogin) return stack.last().toRoute()
    when (setup) {
        is SetupView.EnterServer -> {
            val active = account == null || (setup.relogin && !reloginDismissed)
            if (active) return AppRoute.Setup(SetupStep.SERVER_ENTRY)
        }
        SetupView.CheckingServer, is SetupView.WaitingForBrowser, SetupView.Discovering ->
            return AppRoute.Setup(SetupStep.WAITING)
        SetupView.Done -> if (account == null) return AppRoute.Setup(SetupStep.SERVER_ENTRY)
    }
    if (firstRunPermissionsOpen) return AppRoute.Setup(SetupStep.PERMISSIONS)
    stack.lastOrNull()?.let { return it.toRoute() }
    return AppRoute.Main(tab, if (tab == MainTab.SETTINGS) settingsPage else null)
}
