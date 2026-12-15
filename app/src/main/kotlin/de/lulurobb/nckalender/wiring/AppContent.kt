package de.lulurobb.nckalender.wiring

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.calendar.CalendarRoute
import de.lulurobb.nckalender.ui.calendar.TopBarAccount
import de.lulurobb.nckalender.ui.calendars.CalendarSettingsRoute
import de.lulurobb.nckalender.ui.calendars.NewCalendarRoute
import de.lulurobb.nckalender.ui.calendars.AddSubscriptionRoute
import de.lulurobb.nckalender.ui.calendars.ShareSearchRoute
import de.lulurobb.nckalender.ui.calendars.SharesRoute
import de.lulurobb.nckalender.ui.components.LocalNavigationBarExtra
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.navigationBarHeight
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.importing.ImportRoute
import de.lulurobb.nckalender.ui.settings.AccountSwitchingHost
import de.lulurobb.nckalender.ui.settings.LicenseDetailRoute
import de.lulurobb.nckalender.ui.settings.LicensesRoute
import de.lulurobb.nckalender.ui.settings.SettingsTabRoute
import de.lulurobb.nckalender.ui.settings.accountInitials
import de.lulurobb.nckalender.ui.settings.rememberShowAccountSheet
import de.lulurobb.nckalender.ui.settings.shownName
import de.lulurobb.nckalender.ui.search.SearchRoute
import de.lulurobb.nckalender.ui.setup.SetupRoute

/**
 * The whole app below the theme (9.1, 9.2, AP-22a, AP-26): [AppRoot] with the drawer and the dispatch of every route to
 * its screen.
 *
 * - Setup steps: [SetupRoute]; back and "Später" go through the controller (a left re-login returns to the main view).
 * - Main view: the calendar tab ([CalendarRoute] with the sync hint and its clock, plus button, drawer, detail and form)
 *   or the settings tab ([SettingsTabRoute]), with the navigation bar (AN-16).
 * - Detail, form, recurrence and map screen: [EventRoute]; licences: [LicensesRoute], [LicenseDetailRoute].
 * - Calendar settings and "Neuer Kalender" (KA-04 to KA-08): [CalendarSettingsRoute], [NewCalendarRoute]; sharing (FR-01,
 *   FR-02): [SharesRoute], [ShareSearchRoute]; "Abonnement hinzufügen" (FR-05): [AddSubscriptionRoute].
 * - Import of a picked `.ics` file: [ImportRoute] of the import package (IM-01 to IM-05).
 * - [onImportFile] opens the system file picker from the drawer entry ".ics-Datei importieren" (IM-05).
 */
@Composable
fun AppContent(
    screens: AppScreens,
    onImportFile: () -> Unit,
) {
    val controller = screens.controller
    // The account head of the drawer and the profile picture button of the calendar open the same sheet (KO-07).
    val openAccounts = rememberShowAccountSheet(screens.settings, controller)
    AppRoot(
        controller = controller,
        drawerContent = { DrawerContent(screens.drawer, controller, onImportFile, onOpenAccounts = openAccounts) },
    ) { route ->
        when (route) {
            is AppRoute.Setup -> SetupRoute(
                step = route.step,
                model = screens.setup,
                permissionsModel = screens.permissions,
                onCancel = { controller.onBack() },
                onFinishPermissions = controller::finishPermissions,
            )
            is AppRoute.Main -> MainView(route, screens)
            is AppRoute.Detail, is AppRoute.Form, AppRoute.Recurrence, AppRoute.LocationPicker -> EventRoute(route, screens.events)
            is AppRoute.Import -> if (screens.imports.handles(route)) {
                ImportRoute(route, screens.imports, today = screens.events.today, zone = screens.events.zone)
            } else {
                Unit
            }
            AppRoute.Licenses -> LicensesRoute(screens.settings, controller)
            is AppRoute.LicenseDetail -> LicenseDetailRoute(route.id, screens.settings, controller)
            is AppRoute.CalendarSettings -> CalendarSettingsRoute(route.id, screens.calendarAdmin, controller)
            AppRoute.NewCalendar -> NewCalendarRoute(screens.calendarAdmin, controller)
            is AppRoute.Shares -> SharesRoute(route.id, screens.shares, screens.calendarAdmin, controller)
            is AppRoute.ShareSearch -> ShareSearchRoute(route.id, screens.shares, controller)
            AppRoute.AddSubscription -> AddSubscriptionRoute(screens.calendarAdmin, controller)
        }
    }
    // The overlay of a running account switch covers the whole app, whichever screen or sheet started it (KO-07); after the root so its back handler wins.
    AccountSwitchingHost(screens.settings.accounts)
}

@Composable
private fun MainView(route: AppRoute.Main, screens: AppScreens) {
    val controller = screens.controller
    // The bar is 72 dp at least and grows with a large font scale: the pages reserve the measured height, never less than the
    // formula (so the first frame is right). The bar does not depend on the pages, so this cannot loop.
    val minimumHeight = navigationBarHeight()
    var measuredPx by remember { mutableIntStateOf(0) }
    val measured = with(LocalDensity.current) { measuredPx.toDp() }
    val barHeight = maxOf(minimumHeight, measured)
    val barExtra = LocalNavigationBarExtra.current
    val extra = barHeight - minimumHeight
    DisposableEffect(barExtra, extra) {
        barExtra?.value = extra
        onDispose { barExtra?.value = 0.dp }
    }
    val items = listOf(
        NavItem(NcIcons.Calendar, stringResource(R.string.nav_calendar)),
        NavItem(NcIcons.Search, stringResource(R.string.nav_search)),
        NavItem(NcIcons.Settings, stringResource(R.string.nav_settings)),
    )
    Box(Modifier.fillMaxSize()) {
        if (route.tab == MainTab.SETTINGS) {
            SettingsTabRoute(route.settingsPage, screens.settings, controller, barHeight)
        } else if (route.tab == MainTab.SEARCH) {
            SearchRoute(
                model = screens.search,
                zone = screens.events.zone(),
                now = rememberNow(),
                bottomBarHeight = barHeight,
                onOpenDetail = screens.events::openDetail,
            )
        } else {
            val hint by screens.syncHint.collectAsState()
            val settingsState by screens.settings.settings.state.collectAsState()
            val showAccounts = rememberShowAccountSheet(screens.settings, controller)
            val topBarAccount = settingsState.account?.let { account ->
                TopBarAccount(
                    initials = accountInitials(account.displayName, account.loginName),
                    seed = settingsState.accountAvatarSeed ?: account.shownName(),
                    avatar = settingsState.accountAvatar,
                    name = account.shownName(),
                )
            }
            CalendarRoute(
                model = screens.calendar,
                syncHint = hint,
                onMenu = controller::openDrawer,
                onSyncHint = { screens.onSyncHint(hint) },
                onAdd = { times -> screens.events.openNewForm(times.start, times.end, times.allDay) },
                onOpenDetail = screens.events::openDetail,
                onOpenNewForm = { start, end, allDay -> screens.events.openNewForm(start, end, allDay) },
                bottomBarHeight = barHeight,
                onSelectionHandler = controller::registerSelection,
                account = topBarAccount,
                onAccount = showAccounts,
            )
        }
        NcNavigationBar(
            items = items,
            selectedIndex = route.tab.ordinal,
            onSelect = { controller.selectTab(MainTab.entries[it]) },
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { measuredPx = it.height },
        )
    }
}

/** The current time, refreshed every minute, so the fading of past hits and the day split follow the clock (also across midnight). */
@Composable
private fun rememberNow(): java.time.Instant {
    val now = androidx.compose.runtime.produceState(java.time.Instant.now()) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            value = java.time.Instant.now()
        }
    }
    return now.value
}
