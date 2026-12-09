package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcColorDot
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.components.NcDrawerAccountHeader
import de.lulurobb.nckalender.ui.components.NcDrawerHost
import de.lulurobb.nckalender.ui.components.NcDrawerItem
import de.lulurobb.nckalender.ui.components.NcDrawerNote
import de.lulurobb.nckalender.ui.components.NcDrawerSectionHeader
import de.lulurobb.nckalender.ui.components.NcDropdownMenu
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcMenuItem
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.NcRadio
import de.lulurobb.nckalender.ui.components.NcSheetHost
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.components.NcSnackbar
import de.lulurobb.nckalender.ui.components.NcSwitch
import de.lulurobb.nckalender.ui.components.NcTooltip
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

internal enum class DialogKind { Standard, Stacked, Destructive, Wide }

@Composable
internal fun DialogScenario(kind: DialogKind) = Box(Modifier.fillMaxSize().background(NcTheme.colors.bg)) {
    DemoBackdrop(Modifier.fillMaxSize())
    var open by remember { mutableStateOf(true) }
    if (!open) NcButton("Dialog zeigen", { open = true }, Modifier.align(Alignment.Center), style = NcButtonStyle.Tonal)
    if (open) {
        val close = { open = false }
        when (kind) {
            DialogKind.Standard -> NcDialog(
                title = "Änderungen verwerfen?",
                text = "Der Termin wurde noch nicht gespeichert.",
                onDismissRequest = close,
                buttons = listOf(NcDialogButton("Weiter bearbeiten", close), NcDialogButton("Verwerfen", close, destructive = true)),
            )
            DialogKind.Stacked -> NcDialog(
                title = "Serientermin",
                text = "Was soll geändert werden?",
                onDismissRequest = close,
                choices = listOf(
                    NcDialogButton("Nur dieser Termin", close),
                    NcDialogButton("Dieser und alle folgenden", close),
                    NcDialogButton("Alle Termine", close),
                ),
                buttons = listOf(NcDialogButton("Abbrechen", close)),
            )
            DialogKind.Destructive -> NcDialog(
                title = "Abmelden?",
                onDismissRequest = close,
                buttons = listOf(NcDialogButton("Abbrechen", close), NcDialogButton("Abmelden", close, destructive = true)),
            ) {
                Text(
                    "Achtung: 2 Änderungen wurden noch nicht hochgeladen und gehen beim Abmelden verloren.",
                    style = NcTheme.type.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NcTheme.colors.danger,
                )
            }
            DialogKind.Wide -> NcDialog(
                title = "Konflikt",
                wide = true,
                onDismissRequest = close,
                buttons = listOf(
                    NcDialogButton("Später", close),
                    NcDialogButton("Server übernehmen", close, destructive = true),
                    NcDialogButton("Meine behalten", close),
                ),
            ) {
                Text(
                    "Der Termin wurde auf dem Server geändert, während deine Änderung noch wartete. Welche Version soll gelten?",
                    style = NcTheme.type.bodySmall,
                    color = NcTheme.colors.label2,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VersionBox("Deine Version", "Teamrunde\nDi., 8. Dez., 10:00", Modifier.weight(1f))
                    VersionBox("Server", "Teamrunde\nDi., 8. Dez., 09:00", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun VersionBox(title: String, body: String, modifier: Modifier) {
    Column(modifier.clip(NcShapes.field).background(NcTheme.colors.fill3).padding(12.dp)) {
        Text(title, style = NcTheme.type.bodySmallMedium, color = NcTheme.colors.label)
        Text(body, style = NcTheme.type.bodySmall, color = NcTheme.colors.label2)
    }
}

@Composable
internal fun SheetScenario() = Box(Modifier.fillMaxSize()) {
    var open by remember { mutableStateOf(true) }
    var selected by remember { mutableIntStateOf(1) }
    DemoBackdrop(Modifier.fillMaxSize())
    if (!open) NcButton("Sheet zeigen", { open = true }, Modifier.align(Alignment.Center), style = NcButtonStyle.Tonal)
    NcSheetHost(
        sheet = if (open) {
            {
                NcSheetTitle("Erinnerung hinzufügen")
                listOf("Zum Beginn", "5 Minuten vorher", "15 Minuten vorher", "1 Stunde vorher", "1 Tag vorher").forEachIndexed { index, text ->
                    NcListRow(text, onClick = { selected = index }, trailing = { NcRadio(selected == index) })
                }
            }
        } else {
            null
        },
        onDismiss = { open = false },
    )
}

@Composable
internal fun DrawerScenario() = Box(Modifier.fillMaxSize()) {
    var open by remember { mutableStateOf(true) }
    DemoBackdrop(Modifier.fillMaxSize(), topPadding = 120.dp, bottomPadding = 90.dp)
    NcTopBar(
        title = "Dezember 2026",
        titleSecondary = "KW 50",
        navigation = NavAction(NcIcons.Menu, "Menü") { open = true },
        modifier = Modifier.align(Alignment.TopCenter),
        actions = { NcBarTextButton("Heute", {}) },
    )
    Box(Modifier.align(Alignment.BottomCenter)) {
        NcNavigationBar(
            listOf(NavItem(NcIcons.Calendar, "Kalender"), NavItem(NcIcons.Search, "Suche"), NavItem(NcIcons.Settings, "Einstellungen")),
            0,
            {},
        )
    }
    NcDrawerHost(open = open, onClose = { open = false }) { DrawerDemoContent(onItem = { open = false }) }
}

/** Drawer content built from the generic parts, with synthetic calendars (the real list belongs to the calendar package). */
@Composable
internal fun DrawerDemoContent(onItem: () -> Unit) {
    var visible by remember { mutableStateOf(FakeData.demoCalendars.associate { it.name to it.visible }) }
    NcDrawerAccountHeader("AM", "Anna Muster", FakeData.SERVER_HOST, onItem)
    FakeData.demoCalendars.groupBy { it.group }.forEach { (group, calendars) ->
        NcDrawerSectionHeader(group)
        calendars.forEach { calendar ->
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(start = 28.dp, end = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NcColorDot(Color(calendar.color))
                Column(Modifier.weight(1f)) {
                    Text(calendar.name, style = NcTheme.type.body, color = NcTheme.colors.label, maxLines = 1)
                    if (calendar.note != null) Text(calendar.note, style = NcTheme.type.label, color = NcTheme.colors.label2)
                }
                NcSwitch(
                    checked = visible[calendar.name] == true,
                    onCheckedChange = { visible = visible + (calendar.name to it) },
                )
            }
        }
    }
    NcDrawerNote("Ausgeblendete Kalender werden weiter abgeglichen. Die Einstellung gilt nur auf diesem Gerät.")
    NcDrawerItem(NcIcons.File, ".ics-Datei importieren", onItem)
}

@Composable
internal fun MenuScenario() = Box(Modifier.fillMaxSize()) {
    var expanded by remember { mutableStateOf(true) }
    DemoBackdrop(Modifier.fillMaxSize(), topPadding = 80.dp)
    NcTopBar(
        title = null,
        navigation = NavAction(NcIcons.Back, "Zurück") {},
        modifier = Modifier.align(Alignment.TopCenter),
        actions = {
            NcIconButton(NcIcons.Edit, "Bearbeiten", {}, tint = NcTheme.colors.label)
            Box {
                NcIconButton(NcIcons.More, "Weitere Aktionen", { expanded = true }, tint = NcTheme.colors.label)
                NcDropdownMenu(expanded, { expanded = false }) {
                    NcMenuItem("Duplizieren", { expanded = false }, icon = NcIcons.Copy)
                    NcMenuItem("Teilen", { expanded = false }, icon = NcIcons.Share)
                    NcMenuItem("Löschen", { expanded = false }, icon = NcIcons.Delete, destructive = true)
                }
            }
        },
    )
}

@Composable
internal fun SnackbarScenario() = GalleryPage("Snackbar und Tooltip") {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NcSnackbar("Termin gespeichert")
        NcSnackbar("Termin geändert", actionLabel = "Rückgängig")
        NcSnackbar("Server nicht erreichbar. Bist du im Heimnetz oder per VPN verbunden?")
        NcSnackbar("In \"Familie\" darfst du nicht mehr schreiben. 2 Änderungen wurden verworfen.", actionLabel = "OK")
        Box(Modifier.padding(top = 8.dp)) { NcTooltip("Tippen zum Anlegen") }
    }
}
