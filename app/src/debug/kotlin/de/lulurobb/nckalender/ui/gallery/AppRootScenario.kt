package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.FormSessionId
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.components.NcSwitcherRow
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * `AppRoot` with a [FakeAppPlatform] and placeholder screens: tap an event for the detail screen, the plus button for a
 * form, the menu icon for the drawer; the settings tab holds buttons for a dialog, a sheet and snackbars. Back follows
 * AN-18: dialog, sheet, drawer, screen, settings page, tab. A form with changes asks "Änderungen verwerfen?".
 */
@Composable
internal fun AppRootScenario() {
    val scope = rememberCoroutineScope()
    val controller = remember {
        val platform = FakeAppPlatform().apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
        }
        AppController(platform, scope)
    }
    val events = remember { EventScreens(controller, scope) }
    AppRoot(controller, drawerContent = { DrawerDemoContent(onItem = controller::closeDrawer) }) { route ->
        DemoScreen(route, controller, events)
    }
}

@Composable
private fun DemoScreen(route: AppRoute, controller: AppController, events: EventScreens) {
    when (route) {
        is AppRoute.Main -> MainDemo(route, controller)
        AppRoute.LocationPicker ->
            if (events.pickerModel() != null) EventRoute(route, events) else MapScenarios.Standalone(onBack = controller::popScreen)
        is AppRoute.Detail, is AppRoute.Form, AppRoute.Recurrence -> EventRoute(route, events)
        else -> SimpleDemo(route.toString(), controller)
    }
}

private val tabItems = listOf(
    NavItem(NcIcons.Calendar, "Kalender"),
    NavItem(NcIcons.Search, "Suche"),
    NavItem(NcIcons.Settings, "Einstellungen"),
)

@Composable
private fun MainDemo(route: AppRoute.Main, controller: AppController) = Box(Modifier.fillMaxSize()) {
    val tab = route.tab
    if (tab == MainTab.SETTINGS) {
        SettingsDemo(route.settingsPage, controller)
    } else {
        var view by remember { mutableStateOf(0) }
        DemoBackdrop(
            Modifier.fillMaxSize(),
            topPadding = 140.dp,
            bottomPadding = 160.dp,
            onEventClick = { index -> controller.openDetail(OccurrenceRef(ObjectId(index + 1L), "")) },
        )
        NcTopBar(
            title = "Dezember 2026",
            titleSecondary = "KW 50",
            navigation = NavAction(NcIcons.Menu, "Menü", controller::openDrawer),
            separator = true,
            modifier = Modifier.align(Alignment.TopCenter),
            actions = {
                NcBarTextButton("Heute", {})
                NcIconButton(NcIcons.Add, "Termin anlegen", { controller.openForm(FormSessionId(1)) }, tint = NcTheme.colors.accentInk)
            },
            below = { NcSwitcherRow(listOf("Arbeitswoche", "Woche", "Monat"), view, { view = it }) },
        )
    }
    Box(Modifier.align(Alignment.BottomCenter)) {
        NcNavigationBar(tabItems, tab.ordinal, { controller.selectTab(MainTab.entries[it]) })
    }
}

@Composable
private fun SettingsDemo(page: SettingsPage?, controller: AppController) {
    val colors = NcTheme.colors
    Column(Modifier.fillMaxSize().background(colors.bg)) {
        NcTopBar(
            title = null,
            navigation = if (page != null) NavAction(NcIcons.Back, "Zurück") { controller.onBack() } else null,
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 120.dp)) {
            NcLargeTitle(if (page == null) "Einstellungen" else "Seite: ${page.name}", big = page == null)
            NcGroup {
                NcListRow("Dialog öffnen", onClick = { controller.showDialog(demoDialog()) })
                NcRowDivider(startInset = 16.dp)
                NcListRow("Sheet öffnen", onClick = { controller.showSheet(demoSheet()) })
                NcRowDivider(startInset = 16.dp)
                NcListRow("Snackbar einfach", onClick = { controller.messages.post(UiMessage.EventCreated) })
                NcRowDivider(startInset = 16.dp)
                NcListRow("Snackbar mit Rückgängig", onClick = { controller.messages.post(UiMessage.EventChanged(UndoToken(1))) })
                NcRowDivider(startInset = 16.dp)
                NcListRow("Unterseite Darstellung", onClick = { controller.openSettingsPage(SettingsPage.APPEARANCE) }, trailing = { NcIcon(NcIcons.ChevronRight, null) })
                NcRowDivider(startInset = 16.dp)
                NcListRow("Lizenzen", onClick = controller::openLicenses, trailing = { NcIcon(NcIcons.ChevronRight, null) })
            }
        }
    }
}

private fun demoDialog(): AppDialog = AppDialog { actions ->
    NcDialog(
        title = "Beispiel-Dialog",
        text = "Zurück schließt zuerst den Dialog.",
        onDismissRequest = actions.cancel,
        buttons = listOf(NcDialogButton("Schließen", actions.close)),
    )
}

private fun demoSheet(): AppSheet = AppSheet {
    NcSheetTitle("Beispiel-Sheet")
    Text("Am Griff nach unten ziehen, auf die Abdunklung tippen oder Zurück drücken.", style = NcTheme.type.bodySmall, color = NcTheme.colors.label2, modifier = Modifier.padding(8.dp))
}

@Composable
private fun DetailDemo(route: AppRoute.Detail, controller: AppController) {
    Column(Modifier.fillMaxSize().background(NcTheme.colors.bg)) {
        NcTopBar(
            title = null,
            navigation = NavAction(NcIcons.Back, "Zurück") { controller.popScreen() },
            actions = { NcBarTextButton("Bearbeiten", { controller.openForm(FormSessionId(route.ref.objectId.value)) }) },
        )
        NcLargeTitle("Termin ${route.ref.objectId.value}")
        NcGroup { NcListRow("Beispieltermin", subtitle = "Ein erfundener Termin der Galerie", icon = NcIcons.Event) }
    }
}

@Composable
private fun FormDemo(controller: AppController) {
    var title by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(NcTheme.colors.bg)) {
        NcTopBar(
            title = "Neuer Termin",
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, "Schließen") { controller.onBack() },
            actions = { NcButton("Speichern", { controller.popScreen() }, horizontalPadding = 20.dp) },
        )
        NcTextField(
            title,
            {
                title = it
                controller.setFormDirty(it.isNotEmpty())
            },
            modifier = Modifier.padding(16.dp),
            label = "Titel",
            note = "Mit Eingabe fragt Zurück nach \"Änderungen verwerfen?\".",
        )
    }
}

@Composable
private fun SimpleDemo(name: String, controller: AppController) {
    Column(Modifier.fillMaxSize().background(NcTheme.colors.bg)) {
        NcTopBar(title = null, navigation = NavAction(NcIcons.Back, "Zurück") { controller.popScreen() })
        NcLargeTitle(name)
        val state by controller.state.collectAsState()
        NcGroup { NcListRow("Stapel: ${state.stack.size} Bildschirm(e)", subtitle = "Zurück entfernt den obersten") }
        NcGroup(Modifier.padding(top = 8.dp)) {
            NcListRow("Lizenz-Detail öffnen", onClick = { controller.openLicense("beispiel") })
        }
    }
}
