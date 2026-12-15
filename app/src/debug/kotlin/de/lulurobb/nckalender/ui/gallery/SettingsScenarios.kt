package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.RejectedEvent
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.LocalSelectRowOpenAtStart
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.navigationBarHeight
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.settings.AboutInfo
import de.lulurobb.nckalender.ui.settings.AccountSwitchingHost
import de.lulurobb.nckalender.ui.settings.AssetLicenseSource
import de.lulurobb.nckalender.ui.settings.LicenseDetailRoute
import de.lulurobb.nckalender.ui.settings.LicensesRoute
import de.lulurobb.nckalender.ui.settings.SettingsModels
import de.lulurobb.nckalender.ui.settings.SettingsTabRoute
import de.lulurobb.nckalender.ui.settings.SystemSettings
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.ui.settings.LogoutState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The scenarios of the settings (AP-25a, AP-25b, 9.10): root, every sub page (also with a select menu open), the log out dialog, the sync details in
 * four situations, the permissions, every update state, about and the licenses. Fixed time (Wednesday 9 December 2026,
 * 10:20 in Europe/Berlin), invented data, the server is an example.org host. Each scenario runs the real `AppRoot`,
 * `AppController`, models and routes on a [FakeAppPlatform], so the navigation, the dialogs and back work. The ids are
 * `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object SettingsScenarios {

    val all: List<Scenario> = listOf(
        Scenario("settings-app", "Einstellungen", "Einstellungen: ganze Navigation (Wurzel, Unterseiten, Konto entfernen, Lizenzen)") {
            SettingsHarness(Start.Page(null), setup = { FakeSettingsData.mixed(this) })
        },
        Scenario("settings-root", "Einstellungen", "Wurzel mit Konto-Karte und Werten") {
            SettingsHarness(Start.Page(null), setup = { FakeSettingsData.upToDate(this) })
        },
        Scenario("settings-root-avatar", "Einstellungen", "Wurzel: Konto-Karte mit Profilbild") {
            val avatars = rememberSampleAvatars()
            SettingsHarness(
                Start.Page(null),
                setup = { FakeSettingsData.upToDate(this); accounts.value = FakeData.accountItems; accountAvatars.value = avatars },
            )
        },
        Scenario("settings-root-avatar-initials", "Einstellungen", "Wurzel: Konto-Karte ohne Profilbild (Initialen auf Palettenfarbe)") {
            SettingsHarness(Start.Page(null), setup = { FakeSettingsData.upToDate(this); accounts.value = FakeData.accountItems })
        },
        Scenario("settings-root-permission-missing", "Einstellungen", "Wurzel: Zeile Berechtigungen mit fehlender Berechtigung (rot)") {
            SettingsHarness(
                Start.Page(null),
                setup = {
                    FakeSettingsData.upToDate(this)
                    permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true)
                },
            )
        },
        Scenario("settings-root-update", "Einstellungen", "Wurzel: Update verfügbar in der Zeile Updates") {
            SettingsHarness(Start.Page(null), setup = { FakeSettingsData.upToDate(this); update.value = UpdateState.Available("0.2.0", 6_400_000) })
        },
        Scenario("settings-appearance", "Einstellungen", "Darstellung: Auswahlzeilen Design (Wert passend zur Anzeige) und Akzentfarbe, Sprache") {
            // The chosen value matches the theme the gallery renders (light or dark), so the screen is consistent.
            val mode = if (NcTheme.colors.isDark) ThemeMode.DARK else ThemeMode.LIGHT
            SettingsHarness(Start.Page(SettingsPage.APPEARANCE), setup = { settings.value = settings.value.copy(themeMode = mode) })
        },
        Scenario("settings-appearance-accent-menu", "Einstellungen", "Darstellung: Menü der Akzentfarbe geöffnet (Nextcloud, Hintergrundbild, Standard)") {
            val mode = if (NcTheme.colors.isDark) ThemeMode.DARK else ThemeMode.LIGHT
            SettingsHarness(
                Start.Page(SettingsPage.APPEARANCE),
                setup = { settings.value = settings.value.copy(themeMode = mode, accentSource = AccentSource.NEXTCLOUD) },
                openSelect = R.string.settings_label_accent,
            )
        },
        Scenario("settings-appearance-accent-wallpaper", "Einstellungen", "Darstellung: Akzentfarbe Hintergrundbild gewählt") {
            val mode = if (NcTheme.colors.isDark) ThemeMode.DARK else ThemeMode.LIGHT
            SettingsHarness(
                Start.Page(SettingsPage.APPEARANCE),
                setup = { settings.value = settings.value.copy(themeMode = mode, accentSource = AccentSource.WALLPAPER) },
            )
        },
        Scenario("settings-calendar", "Einstellungen", "Kalender: eine Gruppe mit Wochenbeginn, Kalenderwochen, Standarddauer") {
            SettingsHarness(
                Start.Page(SettingsPage.CALENDAR),
                setup = { settings.value = settings.value.copy(weekStart = WeekStart.SUNDAY, defaultDurationMinutes = 90) },
            )
        },
        Scenario("settings-calendar-duration-menu", "Einstellungen", "Kalender: Menü der Standarddauer geöffnet") {
            SettingsHarness(
                Start.Page(SettingsPage.CALENDAR),
                setup = { settings.value = settings.value.copy(weekStart = WeekStart.SUNDAY, defaultDurationMinutes = 90) },
                openSelect = R.string.settings_label_duration,
            )
        },
        Scenario("settings-reminders", "Einstellungen", "Erinnerungen: alle Berechtigungen erlaubt, kein Hinweis") {
            SettingsHarness(Start.Page(SettingsPage.REMINDERS), setup = { permissions.value = PermissionState(true, true) })
        },
        Scenario("settings-reminders-denied", "Einstellungen", "Erinnerungen: Hinweis \"Berechtigung fehlt\" mit Knopf Berechtigungen") {
            SettingsHarness(
                Start.Page(SettingsPage.REMINDERS),
                setup = {
                    permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = false)
                    settings.value = settings.value.copy(
                        defaultTimedReminder = DefaultTimedReminder.AT_START,
                        defaultAllDayReminder = DefaultAllDayReminder.SAME_DAY_9,
                    )
                },
            )
        },
        Scenario("settings-permissions", "Einstellungen", "Berechtigungen: beide erlaubt") {
            SettingsHarness(Start.Page(SettingsPage.PERMISSIONS), setup = { permissions.value = PermissionState(true, true) })
        },
        Scenario("settings-permissions-denied", "Einstellungen", "Berechtigungen: Benachrichtigungen fehlen (Erlauben)") {
            SettingsHarness(
                Start.Page(SettingsPage.PERMISSIONS),
                setup = { permissions.value = PermissionState(notificationsAllowed = false, exactAlarmsAllowed = true) },
            )
        },
        Scenario("settings-account", "Konten verwalten", "Konten verwalten: ein Konto (Häkchen am Avatar, Menü, Konto hinzufügen)") {
            SettingsHarness(Start.Page(SettingsPage.ACCOUNT), setup = { accounts.value = FakeData.accountItems.take(1) })
        },
        Scenario("settings-account-rejected", "Konten verwalten", "Konten verwalten: Anmeldung abgelehnt (Erneut anmelden)") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = {
                    account.value = account.value?.copy(state = AccountState.AUTH_INVALID)
                    accounts.value = FakeData.accountItems.take(1).map { it.copy(authInvalid = true) }
                },
            )
        },
        Scenario("settings-accounts-three", "Konten verwalten", "Konten verwalten: drei Konten, eines mit abgelaufener Anmeldung") {
            SettingsHarness(Start.Page(SettingsPage.ACCOUNT), setup = { accounts.value = FakeData.accountItems })
        },
        Scenario("settings-accounts-avatars", "Konten verwalten", "Konten verwalten: Profilbilder (Anna, Ben) und Initialen (Carla)") {
            val avatars = rememberSampleAvatars()
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = { accounts.value = FakeData.accountItems; accountAvatars.value = avatars },
            )
        },
        Scenario("settings-accounts-switching", "Konten verwalten", "Konten verwalten: Wechsel läuft (Overlay Wechsle zu ...)") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = {
                    accounts.value = FakeData.accountItems
                    accountCallDelayMillis = 3_600_000
                },
                autostart = { models, _ -> models.accounts.switchTo(2) },
            )
        },
        Scenario("settings-accounts-logout-other", "Konten verwalten", "Konto entfernen: weiteres Konto mit 3 nicht hochgeladenen Änderungen") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = {
                    accounts.value = FakeData.accountItems
                    pendingByAccount = mapOf(2 to 3)
                },
                autostart = { models, _ -> models.accounts.requestLogout(2) },
            )
        },
        Scenario("logout-dialog", "Konten verwalten", "Konto entfernen: Dialog ohne wartende Änderungen (aktives Konto)") {
            SettingsHarness(Start.Page(SettingsPage.ACCOUNT), autostart = { models, _ -> models.logout.request() })
        },
        Scenario("logout-dialog-avatar", "Konten verwalten", "Konto entfernen: Dialog eines weiteren Kontos mit Profilbild") {
            val avatars = rememberSampleAvatars()
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = { accounts.value = FakeData.accountItems; accountAvatars.value = avatars; pendingByAccount = mapOf(2 to 2) },
                autostart = { models, _ -> models.accounts.requestLogout(2) },
            )
        },
        Scenario("logout-dialog-one", "Konten verwalten", "Konto entfernen: Dialog mit 1 wartender Änderung") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = { pendingForLogout = 1 },
                autostart = { models, _ -> models.logout.request() },
            )
        },
        Scenario("logout-dialog-pending", "Konten verwalten", "Konto entfernen: Dialog mit 5 nicht hochgeladenen Änderungen") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                setup = { pendingForLogout = 5 },
                autostart = { models, _ -> models.logout.request() },
            )
        },
        Scenario("logout-failed", "Konten verwalten", "Konto entfernen fehlgeschlagen: Hinweis mit Erneut versuchen") {
            SettingsHarness(
                Start.Page(SettingsPage.ACCOUNT),
                wrap = { FailingLogoutPlatform(it) },
                autostart = { models, controller ->
                    models.logout.request()
                    models.logout.state.first { it is LogoutState.Confirming }
                    delay(300)
                    controller.closeDialog()
                    models.logout.confirm()
                },
            )
        },
        Scenario("sync-details", "Synchronisation", "Sync-Details: alles in Ordnung, Intervall als Auswahlzeile") {
            SettingsHarness(Start.Page(SettingsPage.SYNC), setup = { FakeSettingsData.upToDate(this) })
        },
        Scenario("sync-details-offline", "Synchronisation", "Sync-Details: offline, 3 wartende Änderungen") {
            SettingsHarness(Start.Page(SettingsPage.SYNC), setup = { FakeSettingsData.offline(this) })
        },
        Scenario("sync-details-error", "Synchronisation", "Sync-Details: Serverfehler, Upload fehlgeschlagen") {
            SettingsHarness(Start.Page(SettingsPage.SYNC), setup = { FakeSettingsData.error(this) })
        },
        Scenario("sync-details-notices", "Synchronisation", "Sync-Details: Hinweise und abgelehnte Termine mit Aktionen") {
            SettingsHarness(Start.Page(SettingsPage.SYNC), setup = { FakeSettingsData.noticesAndRejected(this) })
        },
        Scenario("update-not-configured", "Updates", "Updates: noch nicht eingerichtet (ruhig)") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.NotConfigured })
        },
        Scenario("update-idle", "Updates", "Updates: bereit, letzte Prüfung gestern") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Idle(NOW.minus(Duration.ofHours(20))) })
        },
        Scenario("update-checking", "Updates", "Updates: Suche läuft") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Checking })
        },
        Scenario("update-up-to-date", "Updates", "Updates: neueste Version") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.UpToDate(NOW.minus(Duration.ofMinutes(2))) })
        },
        Scenario("update-available", "Updates", "Updates: Version verfügbar") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Available("0.2.0", 6_400_000) })
        },
        Scenario("update-downloading", "Updates", "Updates: Download 42 %") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Downloading("0.2.0", 0.42f) })
        },
        Scenario("update-needs-permission", "Updates", "Updates: Erlaubnis \"Unbekannte Apps installieren\" nötig") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.NeedsInstallPermission("0.2.0") })
        },
        Scenario("update-installing", "Updates", "Updates: Installation läuft") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Installing("0.2.0") })
        },
        Scenario("update-failed", "Updates", "Updates: fehlgeschlagen (Signatur), Hinweis in Warnfarbe") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Failed(UpdateFailure.SIGNATURE_MISMATCH) })
        },
        Scenario("update-failed-offline", "Updates", "Updates: keine Verbindung (ruhig)") {
            SettingsHarness(Start.Page(SettingsPage.UPDATES), setup = { update.value = UpdateState.Failed(UpdateFailure.OFFLINE) })
        },
        Scenario("about", "Über die App", "Über die App: Version, Build, Lizenz, Hinweis") {
            SettingsHarness(Start.Page(SettingsPage.ABOUT))
        },
        Scenario("licenses-list", "Über die App", "Open-Source-Lizenzen: Liste") {
            SettingsHarness(Start.Licenses)
        },
        Scenario("licenses-detail", "Über die App", "Lizenztext: Public Suffix List (MPL-2.0)") {
            SettingsHarness(Start.License("okhttp-public-suffix-list"))
        },
        Scenario("licenses-detail-app", "Über die App", "Lizenztext: NC Kalender (GPLv3)") {
            SettingsHarness(Start.License("app"))
        },
    )
}

/** Where a settings scenario opens. */
private sealed interface Start {
    data class Page(val page: SettingsPage?) : Start
    data object Licenses : Start
    data class License(val id: String) : Start
}

private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

/** Wednesday 9 December 2026, 10:20 (Europe/Berlin). */
private val NOW: Instant = ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 10, 20), ZONE).toInstant()

/** The platform of the log out failure scenario: everything of the fake, but `logout()` fails (7.11). */
private class FailingLogoutPlatform(delegate: FakeAppPlatform) : AppPlatform by delegate {
    override suspend fun logout() {
        throw IllegalStateException("teardown incomplete")
    }
}

/**
 * The real app root with the settings routes on a fake platform. [setup] fills the fake, [wrap] replaces the platform
 * the app sees, [autostart] runs once after the first frame (to open a dialog for a screenshot).
 */
@Composable
private fun SettingsHarness(
    start: Start,
    setup: FakeAppPlatform.() -> Unit = {},
    wrap: ((FakeAppPlatform) -> AppPlatform)? = null,
    autostart: suspend (SettingsModels, AppController) -> Unit = { _, _ -> },
    openSelect: Int? = null,
) {
    val scope = rememberCoroutineScope()
    val assets = LocalContext.current.applicationContext.assets
    val appName = stringResource(R.string.app_name)
    val env = remember {
        val time = TimeSource(Clock.fixed(NOW, ZONE)) { ZONE }
        val fake = FakeAppPlatform(time).apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            accounts.value = FakeData.accountItems.take(1)
            versionName = "0.1.0"
            setup()
        }
        val platform: AppPlatform = wrap?.invoke(fake) ?: fake
        val controller = AppController(platform, scope, time)
        val models = SettingsModels(platform, scope, AssetLicenseSource(assets), appName, time, controller.messages)
        controller.selectTab(MainTab.SETTINGS)
        when (start) {
            is Start.Page -> start.page?.let(controller::openSettingsPage)
            Start.Licenses -> controller.openLicenses()
            is Start.License -> {
                controller.openLicenses()
                controller.openLicense(start.id)
            }
        }
        Triple(controller, models, time)
    }
    val (controller, models) = env
    LaunchedEffect(env) { autostart(models, controller) }
    val about = remember { AboutInfo("0.1.0", LocalDate.of(2026, 12, 9), "3f9c2a1") }
    val openAtStart = openSelect?.let { stringResource(it) }
    CompositionLocalProvider(LocalSelectRowOpenAtStart provides openAtStart) {
        AppRoot(controller) { route ->
            when (route) {
                is AppRoute.Main -> Box(Modifier.fillMaxSize()) {
                    if (route.tab == MainTab.SETTINGS) {
                        SettingsTabRoute(route.settingsPage, models, controller, navigationBarHeight(), systemSettings = SystemSettings.None, about = about)
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Dieses Szenario enthält nur die Einstellungen.", style = NcTheme.type.bodySmall, color = NcTheme.colors.label2)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        NcNavigationBar(
                            listOf(
                                NavItem(NcIcons.Calendar, stringResource(R.string.nav_calendar)),
                                NavItem(NcIcons.Search, stringResource(R.string.nav_search)),
                                NavItem(NcIcons.Settings, stringResource(R.string.nav_settings)),
                            ),
                            route.tab.ordinal,
                            { controller.selectTab(MainTab.entries[it]) },
                        )
                    }
                }
                AppRoute.Licenses -> LicensesRoute(models, controller)
                is AppRoute.LicenseDetail -> LicenseDetailRoute(route.id, models, controller)
                else -> Unit
            }
        }
        AccountSwitchingHost(models.accounts)
    }
}

/** Invented sync data for the scenarios. */
private object FakeSettingsData {

    fun upToDate(platform: FakeAppPlatform) = with(platform) {
        syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(lastSuccessAt = NOW.minus(Duration.ofMinutes(4)))
        lastSyncReport.value = report(SyncOutcome.SUCCESS, uploaded = 2, downloaded = 3, at = NOW.minus(Duration.ofMinutes(4)))
        update.value = UpdateState.Idle(NOW.minus(Duration.ofHours(3)))
    }

    fun offline(platform: FakeAppPlatform) = with(platform) {
        val yesterday = NOW.minus(Duration.ofHours(15))
        syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(
            offline = true,
            pendingCount = 3,
            oldestPendingAt = NOW.minus(Duration.ofMinutes(25)),
            lastSuccessAt = yesterday,
        )
        lastSyncReport.value = report(SyncOutcome.OFFLINE, uploaded = 0, downloaded = 0, at = NOW.minus(Duration.ofMinutes(25)))
    }

    fun error(platform: FakeAppPlatform) = with(platform) {
        syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(
            pendingCount = 2,
            oldestPendingAt = NOW.minus(Duration.ofMinutes(40)),
            lastSuccessAt = NOW.minus(Duration.ofHours(2)),
            problem = SyncProblem.SERVER_ERROR,
            lastUploadFailed = true,
        )
        lastSyncReport.value = SyncReport(
            id = 7,
            trigger = SyncTrigger.PERIODIC,
            finishedAt = NOW.minus(Duration.ofMinutes(10)),
            outcome = SyncOutcome.FAILED,
            problem = SyncProblem.SERVER_ERROR,
            uploaded = 0,
            downloaded = 0,
            newConflicts = 0,
            newRejected = 0,
        )
    }

    fun noticesAndRejected(platform: FakeAppPlatform) = with(platform) {
        syncOverview.value = FakeAppPlatform.IDLE_OVERVIEW.copy(
            pendingCount = 1,
            oldestPendingAt = NOW.minus(Duration.ofSeconds(20)),
            conflictCount = 1,
            rejectedCount = 2,
            lastSuccessAt = NOW.minus(Duration.ofMinutes(12)),
        )
        lastSyncReport.value = report(SyncOutcome.PARTIAL, uploaded = 4, downloaded = 1, at = NOW.minus(Duration.ofMinutes(12)))
        notices.value = listOf(
            Notice(1, NoticeKind.CALENDAR_GONE, "Verein", null, 2, NOW.minus(Duration.ofHours(5)), snackbarShown = true, acknowledged = false),
            Notice(2, NoticeKind.WRITE_REVOKED, "Projektteam", null, 1, NOW.minus(Duration.ofHours(3)), snackbarShown = true, acknowledged = false),
            Notice(3, NoticeKind.OBJECT_REJECTED, null, "Kundentermin", 1, NOW.minus(Duration.ofMinutes(30)), snackbarShown = true, acknowledged = false),
            Notice(4, NoticeKind.WRITE_REVOKED, "Familie", null, 3, NOW.minus(Duration.ofDays(2)), snackbarShown = true, acknowledged = true),
        )
        rejectedList.value = listOf(
            RejectedEvent(rejected(21, "Kundentermin", LocalDateTime.of(2026, 12, 14, 14, 0), calendar = 2), knownToServer = true),
            RejectedEvent(rejected(22, "Betriebsausflug", null, calendar = 1, day = LocalDate.of(2026, 12, 18)), knownToServer = false),
        )
    }

    /** Pending changes, a note and an update on offer: the scenario of the whole navigation. */
    fun mixed(platform: FakeAppPlatform) = with(platform) {
        upToDate(this)
        syncOverview.value = syncOverview.value.copy(pendingCount = 2, oldestPendingAt = NOW.minus(Duration.ofSeconds(30)))
        pendingForLogout = 2
        accounts.value = FakeData.accountItems
        pendingByAccount = mapOf(2 to 1)
        notices.value = listOf(Notice(1, NoticeKind.CALENDAR_GONE, "Verein", null, 2, NOW.minus(Duration.ofHours(5)), snackbarShown = true, acknowledged = false))
        rejectedList.value = listOf(RejectedEvent(rejected(21, "Kundentermin", LocalDateTime.of(2026, 12, 14, 14, 0), calendar = 2), knownToServer = true))
        update.value = UpdateState.Available("0.2.0", 6_400_000)
    }

    private fun report(outcome: SyncOutcome, uploaded: Int, downloaded: Int, at: Instant) = SyncReport(
        id = 1,
        trigger = SyncTrigger.PERIODIC,
        finishedAt = at,
        outcome = outcome,
        problem = null,
        uploaded = uploaded,
        downloaded = downloaded,
        newConflicts = 0,
        newRejected = 0,
    )

    private fun rejected(id: Long, title: String, start: LocalDateTime?, calendar: Long, day: LocalDate? = null): EventDetail {
        val time = if (start != null) {
            EventTime.Timed(start.atZone(ZONE).toInstant(), start.plusHours(1).atZone(ZONE).toInstant(), ZONE.id)
        } else {
            EventTime.AllDay(day!!, day)
        }
        return EventDetail(
            ref = OccurrenceRef(ObjectId(id), ""),
            calendarId = CalendarId(calendar),
            title = title,
            time = time,
            description = null,
            location = null,
            reminders = emptyList(),
            recurrence = RecurrenceInfo.None,
            canEdit = true,
            canDelete = true,
            isInvitation = false,
            hasConflict = false,
            uploadRejected = true,
        )
    }
}
