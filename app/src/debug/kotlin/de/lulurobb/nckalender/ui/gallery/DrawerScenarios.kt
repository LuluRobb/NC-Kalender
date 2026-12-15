package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.CalendarScreen
import de.lulurobb.nckalender.ui.calendar.CalendarTitleText
import de.lulurobb.nckalender.ui.calendar.TopBarAccount
import de.lulurobb.nckalender.ui.settings.AccountSwitchingHost
import de.lulurobb.nckalender.ui.settings.AssetLicenseSource
import de.lulurobb.nckalender.ui.settings.SettingsModels
import de.lulurobb.nckalender.ui.settings.accountInitials
import de.lulurobb.nckalender.ui.settings.rememberShowAccountSheet
import de.lulurobb.nckalender.ui.settings.shownName
import de.lulurobb.nckalender.ui.settings.showAccountSheet
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.conflict.ConflictFlow
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Gallery scenarios of AP-22b: the drawer with the calendar list (KA-07), the colour sheet (KA-03), the conflict dialog
 * (SY-08) and a notice as a snackbar (SY-07). All run through the real `AppRoot`, `AppController` and a
 * [FakeAppPlatform], so tapping works: the switch hides a calendar, a colour changes the dot, a conflict choice
 * moves on to the next conflict.
 */
internal object DrawerScenarios {

    val all: List<Scenario> = listOf(
        Scenario("drawer-calendars", "Seitenleiste", "Seitenleiste: eigene und geteilte Kalender, nur lesen, ein ausgeblendeter") {
            HostScenario(start = { _, _ -> openDrawer() })
        },
        Scenario("drawer-avatar", "Seitenleiste", "Seitenleiste: Kontokopf mit Profilbild") {
            val avatars = rememberSampleAvatars()
            HostScenario(
                prepare = { accounts.value = FakeData.accountItems; accountAvatars.value = avatars },
                start = { _, _ -> openDrawer() },
            )
        },
        Scenario("drawer-avatar-initials", "Seitenleiste", "Seitenleiste: Kontokopf ohne Profilbild (Initialen auf Palettenfarbe)") {
            HostScenario(prepare = { accounts.value = FakeData.accountItems }, start = { _, _ -> openDrawer() })
        },
        Scenario("topbar-avatar", "Konten", "Kalender: obere Leiste mit Profilbild-Knopf") {
            val avatars = rememberSampleAvatars()
            HostScenario(prepare = { accounts.value = FakeData.accountItems; accountAvatars.value = avatars })
        },
        Scenario("topbar-avatar-initials", "Konten", "Kalender: obere Leiste, Knopf mit Initialen") {
            HostScenario(prepare = { accounts.value = FakeData.accountItems })
        },
        Scenario("account-sheet-one", "Konten", "Kontenauswahl: ein Konto") {
            HostScenario(prepare = { accounts.value = FakeData.accountItems.take(1) }, sheet = true)
        },
        Scenario("account-sheet-three", "Konten", "Kontenauswahl: drei Konten mit Profilbild und Initialen") {
            val avatars = rememberSampleAvatars()
            HostScenario(prepare = { accounts.value = FakeData.accountItems; accountAvatars.value = avatars }, sheet = true)
        },
        Scenario("account-sheet-expired", "Konten", "Kontenauswahl: Anmeldung beim aktiven und beim weiteren Konto abgelaufen") {
            val avatars = rememberSampleAvatars()
            HostScenario(
                prepare = {
                    account.value = account.value?.copy(state = de.lulurobb.nckalender.model.account.AccountState.AUTH_INVALID)
                    accounts.value = FakeData.accountItems.map { if (it.key != 2) it.copy(authInvalid = true) else it }
                    accountAvatars.value = avatars
                },
                sheet = true,
            )
        },
        Scenario("account-sheet-long", "Konten", "Kontenauswahl: sehr lange Namen") {
            HostScenario(
                prepare = {
                    account.value = longAccount
                    accounts.value = listOf(
                        FakeData.accountItems[0].copy(
                            displayName = longAccount.displayName,
                            loginName = longAccount.loginName,
                            serverUrl = longAccount.server,
                        ),
                        FakeData.accountItems[1].copy(displayName = "Beatrix von und zu Hohenlohe-Schillingsfürst-Beispielstadt"),
                        FakeData.accountItems[2],
                    )
                },
                sheet = true,
            )
        },
        Scenario("account-sheet-switching", "Konten", "Kontenauswahl: Wechsel läuft (Overlay Wechsle zu ...)") {
            HostScenario(
                prepare = { accounts.value = FakeData.accountItems; accountCallDelayMillis = 3_600_000 },
                sheet = true,
                switchTo = 2,
            )
        },
        Scenario("drawer-long-names", "Seitenleiste", "Seitenleiste mit sehr langen Namen (auch ein Abonnement)") {
            HostScenario(prepare = { account.value = longAccount; calendars.value = longCalendars }, start = { _, _ -> openDrawer() })
        },
        Scenario("conflict-modified", "Konflikt", "Konflikt: auf dem Server geändert (beide Versionen)") {
            HostScenario(prepare = { conflictList.value = listOf(modifiedDemo(11)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-deleted", "Konflikt", "Konflikt: auf dem Server gelöscht") {
            HostScenario(prepare = { conflictList.value = listOf(deletedDemo(12)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-local-delete", "Konflikt", "Konflikt: selbst gelöscht, auf dem Server geändert") {
            HostScenario(prepare = { conflictList.value = listOf(localDeleteDemo(13)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-sequence", "Konflikt", "Zwei Konflikte nacheinander (Wahl zeigt den nächsten, danach schließt der Dialog)") {
            HostScenario(
                prepare = { conflictList.value = listOf(modifiedDemo(11), deletedDemo(12)) },
                start = { _, flow -> flow.open() },
            )
        },
        Scenario("notice-snackbar", "Konflikt", "Notiz als Snackbar (einmal, dann in den Sync-Details)") {
            HostScenario(prepare = { notices.value = listOf(demoNotice) }, start = { _, _ -> })
        },
    )

    private val longAccount = AccountView(
        server = "https://nextcloud-mit-sehr-langem-namen.familie-beispiel-mustermann.example.org/",
        loginName = "maximilian",
        displayName = "Dr. Maximilian Alexander Beispielmann-Mustermann",
        state = de.lulurobb.nckalender.model.account.AccountState.ACTIVE,
    )

    private val longCalendars: List<CalendarInfo> = listOf(
        "Persönlicher Kalender von Maximilian mit allen privaten Terminen" to CalendarKind.OWN,
        "Arbeit" to CalendarKind.OWN,
        "Gemeinsamer Familienkalender der Großfamilie Beispielmann-Mustermann mit allen Geburtstagen und Feiern" to CalendarKind.SHARED,
        "Donaudampfschifffahrtsgesellschaftskapitaensmuetze" to CalendarKind.SHARED,
        "Schulferien und Feiertage in Niedersachsen und den angrenzenden Bundesländern" to CalendarKind.SUBSCRIPTION,
    ).mapIndexed { index, (name, kind) ->
        FakeData.calendarInfos[index % FakeData.calendarInfos.size].copy(
            id = CalendarId(index + 1L),
            displayName = name,
            kind = kind,
            shareKind = if (kind == CalendarKind.SHARED) ShareKind.USER else ShareKind.NONE,
            color = CalendarPalette.colorAt(index),
            order = index,
            hidden = index == 1,
        )
    }

    private val demoNotice = Notice(
        id = 1,
        kind = NoticeKind.OBJECT_REJECTED,
        calendarName = "Persönlich",
        eventTitle = "Zahnarzt",
        count = 1,
        createdAt = Instant.now(),
        snackbarShown = false,
        acknowledged = false,
    )

    private fun detail(objectId: Long, title: String, hour: Int, location: String?): EventDetail {
        val zone = ZoneId.systemDefault()
        fun at(h: Int) = LocalDateTime.of(2026, 12, 10, h, 0).atZone(zone).toInstant()
        return EventDetail(
            ref = OccurrenceRef(ObjectId(objectId), ""),
            calendarId = CalendarId(1),
            title = title,
            time = EventTime.Timed(at(hour), at(hour + 1), zone.id),
            description = null,
            location = location,
            reminders = emptyList(),
            recurrence = RecurrenceInfo.None,
            canEdit = true,
            canDelete = true,
            isInvitation = false,
            hasConflict = true,
            uploadRejected = false,
        )
    }

    private fun modifiedDemo(id: Long) = ConflictView(
        ObjectId(id),
        mine = detail(id, "Teamrunde", 9, null),
        server = detail(id, "Teamrunde Quartalsplanung", 10, "Besprechungsraum 5"),
    )

    private fun deletedDemo(id: Long) = ConflictView(ObjectId(id), mine = detail(id, "Elternabend", 19, "Grundschule"), server = null)

    private fun localDeleteDemo(id: Long) = ConflictView(ObjectId(id), mine = null, server = detail(id, "Chorprobe", 18, "Gemeindehaus"))
}

internal val demoTabs = listOf(
    NavItem(NcIcons.Calendar, "Kalender"),
    NavItem(NcIcons.Search, "Suche"),
    NavItem(NcIcons.Settings, "Einstellungen"),
)

/**
 * `AppRoot` with the real drawer content, the calendar top bar with the profile picture button, the account sheet and the conflict flow on a
 * [FakeAppPlatform] with the demo calendars. [prepare] sets the platform up, [start] runs once after the first frame (open the drawer, a
 * sheet, the conflict dialog). With [sheet] the account sheet (KO-07) opens after [start]; [switchTo] then taps the account of that key in it
 * (the platform waits, so the switching overlay stays).
 */
@Composable
internal fun HostScenario(
    prepare: FakeAppPlatform.() -> Unit = {},
    sheet: Boolean = false,
    switchTo: Int? = null,
    start: AppController.(DrawerModel, ConflictFlow) -> Unit = { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    val assets = LocalContext.current.applicationContext.assets
    val appName = stringResource(R.string.app_name)
    val sheetTitle = stringResource(R.string.account_sheet_title)
    val parts = remember {
        val platform = FakeAppPlatform().apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            prepare()
        }
        val controller = AppController(platform, scope)
        HostParts(controller, DrawerModel(platform, scope), ConflictFlow(controller, scope), SettingsModels(platform, scope, AssetLicenseSource(assets), appName, messages = controller.messages))
    }
    val controller = parts.controller
    LaunchedEffect(Unit) {
        controller.start(parts.drawer, parts.flow)
        if (sheet) showAccountSheet(sheetTitle, parts.settings, controller)
        if (switchTo != null) parts.settings.accounts.switchTo(switchTo)
    }
    val openAccounts = rememberShowAccountSheet(parts.settings, controller)
    AppRoot(controller, drawerContent = { DrawerContent(parts.drawer, controller, onImportFile = {}, onOpenAccounts = openAccounts) }) { route ->
        if (route is AppRoute.Main) {
            val settings by parts.settings.settings.state.collectAsState()
            Box(Modifier.fillMaxSize()) {
                CalendarScreen(
                    title = CalendarTitleText("Dezember 2026", "KW 50"),
                    todayHighlighted = true,
                    selectedView = 1,
                    syncHint = null,
                    onMenu = controller::openDrawer,
                    onToday = {},
                    onSelectView = {},
                    onSyncHint = {},
                    onAdd = {},
                    account = settings.account?.let {
                        TopBarAccount(accountInitials(it.displayName, it.loginName), settings.accountAvatarSeed ?: it.shownName(), settings.accountAvatar, it.shownName())
                    },
                    onAccount = openAccounts,
                ) {
                    DemoBackdrop(Modifier.fillMaxSize(), topPadding = 16.dp, bottomPadding = 100.dp)
                }
                Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(demoTabs, 0, {}) }
            }
        }
    }
    AccountSwitchingHost(parts.settings.accounts)
}

private class HostParts(val controller: AppController, val drawer: DrawerModel, val flow: ConflictFlow, val settings: SettingsModels)
