package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.viewlogic.color.AvatarPalette
import de.lulurobb.nckalender.viewlogic.color.avatarInkFor
import de.lulurobb.nckalender.ui.common.SyncHintBar
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcAddChip
import de.lulurobb.nckalender.ui.components.NcAccountAvatar
import de.lulurobb.nckalender.ui.components.NcAvatar
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcCalendarChip
import de.lulurobb.nckalender.ui.components.NcChipRow
import de.lulurobb.nckalender.ui.components.NcChoiceChip
import de.lulurobb.nckalender.ui.components.NcColorDot
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcInputChip
import de.lulurobb.nckalender.ui.components.NcKeyValueRow
import de.lulurobb.nckalender.ui.components.NcLargeTitle
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcPill
import de.lulurobb.nckalender.ui.components.NcRadio
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSelectRow
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcSegmentedSwitch
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcSwitch
import de.lulurobb.nckalender.ui.components.NcSwitchRow
import de.lulurobb.nckalender.ui.components.NcSwitcherRow
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import java.util.Locale

/** One gallery entry. [content] gets a callback that returns to the overview. */
internal class Scenario(
    val id: String,
    val group: String,
    val title: String,
    val content: @Composable (onBack: () -> Unit) -> Unit,
)

/**
 * All scenarios of the gallery (9.10, AP-06: all building blocks; light and dark through the `theme` extra). Later UI
 * packages add their screens here. The ids are used by `adb shell am start ... -e scenario <id>`.
 */
internal object Scenarios {

    val all: List<Scenario> = listOf(
        Scenario("tokens", "Grundlagen", "Farben, Formen") { TokensScenario() },
        Scenario("typography", "Grundlagen", "Schriftstufen") { TypographyScenario() },
        Scenario("icons", "Grundlagen", "Symbole") { IconsScenario() },
        Scenario("top-bar", "Leisten", "Obere Leiste: Varianten") { TopBarScenario() },
        Scenario("main-chrome", "Leisten", "Hauptansicht: Leisten über dem Raster") { MainChromeScenario(hint = null) },
        Scenario("main-chrome-offline", "Leisten", "Hauptansicht mit Hinweis: offline, 3 wartend") { MainChromeScenario(hint = SyncHint.Offline(3)) },
        Scenario("main-chrome-conflict", "Leisten", "Hauptansicht mit Hinweis: Konflikt") { MainChromeScenario(hint = SyncHint.Conflict) },
        Scenario("main-chrome-auth", "Leisten", "Hauptansicht mit Hinweis: Anmeldung abgelehnt") { MainChromeScenario(hint = SyncHint.AuthRejected) },
        Scenario("footer-bar", "Leisten", "Fußleiste und Detail-Leiste") { FooterBarScenario() },
        Scenario("buttons", "Bausteine", "Buttons, Symbol-Buttons, Plus-Button") { ButtonsScenario() },
        Scenario("chips", "Bausteine", "Chips, Pillen, Umschalter") { ChipsScenario() },
        Scenario("controls", "Bausteine", "Schalter, Radio, Fortschritt") { ControlsScenario() },
        Scenario("fields", "Bausteine", "Felder") { FieldsScenario() },
        Scenario("groups", "Bausteine", "Gruppen, Zeilen, Auswahlzeilen, Hinweise") { GroupsScenario() },
        Scenario("select-menu", "Bausteine", "Auswahlzeile mit geöffnetem Menü") { SelectMenuScenario() },
        Scenario("dialog", "Überlagerungen", "Dialog: zwei Buttons") { DialogScenario(DialogKind.Standard) },
        Scenario("dialog-stacked", "Überlagerungen", "Dialog: vier Buttons untereinander") { DialogScenario(DialogKind.Stacked) },
        Scenario("dialog-destructive", "Überlagerungen", "Dialog: zerstörend") { DialogScenario(DialogKind.Destructive) },
        Scenario("dialog-wide", "Überlagerungen", "Dialog: breit mit zwei Spalten") { DialogScenario(DialogKind.Wide) },
        Scenario("sheet", "Überlagerungen", "Bottom Sheet (am Griff nach unten ziehen)") { SheetScenario() },
        Scenario("drawer", "Überlagerungen", "Seitenleiste") { DrawerScenario() },
        Scenario("menu", "Überlagerungen", "Menü (drei Punkte)") { MenuScenario() },
        Scenario("snackbar", "Überlagerungen", "Snackbar") { SnackbarScenario() },
        Scenario("app-root", "Gerüst", "AppRoot: Routen, Zurück, Snackbar, Überlagerungen") { AppRootScenario() },
    ) + WeekScenarios.all + MonthDayScenarios.all + DrawerScenarios.all + SettingsScenarios.all + SetupScenarios.all + EventScenarios.all + ImportScenarios.all + SearchScenarios.all + ComfortScenarios.all + AttendeeScenarios.all + WidgetScenarios.all + CalendarAdminScenarios.all + SharingScenarios.all + ChangeNotificationScenarios.all + MapScenarios.all

    fun find(id: String): Scenario? = all.firstOrNull { it.id == id }
}

private fun hex(color: Color): String = "#%08X".format(Locale.ROOT, color.toArgb())

// ---------------------------------------------------------------------------------------------------------------
// Basics
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun TokensScenario() = GalleryPage("Farben, Formen") {
    val c = NcTheme.colors
    val tokens: List<Pair<String, Color>> = listOf(
        "bg" to c.bg, "bgGrouped" to c.bgGrouped, "group" to c.group, "bar" to c.bar, "barSolid" to c.barSolid,
        "glassSolid" to c.glassSolid, "label" to c.label, "label2" to c.label2,
        "label3" to c.label3, "outline" to c.outline, "sep" to c.sep, "grid" to c.grid, "gridHalf" to c.gridHalf,
        "fill" to c.fill, "fill2" to c.fill2, "fill3" to c.fill3, "press" to c.press, "accent" to c.accent,
        "accentFill" to c.accentFill, "accentSoft" to c.accentSoft, "dayCircle" to c.dayCircle, "dayInk" to c.dayInk,
        "onAccent" to c.onAccent, "now" to c.now, "danger" to c.danger, "warning" to c.warning,
        "warningSoft" to c.warningSoft, "positive" to c.positive, "inverse" to c.inverse, "onInverse" to c.onInverse,
        "inverseAccent" to c.inverseAccent, "scrim" to c.scrim,
    )
    NcGroup {
        tokens.forEachIndexed { index, (name, color) ->
            if (index > 0) NcRowDivider(startInset = 16.dp)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(NcShapes.chip).background(c.bg).background(color))
                Column(Modifier.weight(1f)) {
                    Text(name, style = NcTheme.type.bodySmallMedium, color = c.label)
                    Text(hex(color), style = NcTheme.type.label, color = c.label2)
                }
            }
        }
    }
    Demo("Kalenderfarben (PAL) mit gewählter Schrift") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalendarPalette.COLORS.forEach { argb ->
                Box(Modifier.size(36.dp).clip(NcShapes.event).background(Color(argb)), contentAlignment = Alignment.Center) {
                    Text("Aa", style = NcTheme.type.labelStrong, color = Color(ColorMath.inkFor(argb)))
                }
            }
        }
    }
    Demo("Radien: 4, 6, 8, 12, 16, 20, 28, Kapsel") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(NcShapes.bar, NcShapes.event, NcShapes.chip, NcShapes.field, NcShapes.fab, NcShapes.group, NcShapes.dialog, NcShapes.capsule)
                .forEach { Box(Modifier.size(32.dp).clip(it).background(c.fill)) }
        }
    }
}

@Composable
private fun TypographyScenario() = GalleryPage("Schriftstufen") {
    val t = NcTheme.type
    val samples = listOf(
        "Display 32/40" to t.display, "Titel groß 28/36" to t.titleLarge, "Titel 22/28" to t.title,
        "Titel klein 18/24" to t.titleSmall, "Text 16/24" to t.body, "Text betont 16/24" to t.bodyStrong,
        "Text klein 14/20" to t.bodySmall, "Text klein mittel 14/20" to t.bodySmallMedium, "Button 14/20" to t.button,
        "Label 12/16" to t.label, "Label stark 12/16" to t.labelStrong, "Klein 11/14" to t.caption,
        "Klein stark 11/14" to t.captionStrong,
    )
    samples.forEach { (name, style) ->
        Text(name, style = style, color = NcTheme.colors.label, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
    Text("Ziffern tabellarisch: 0123456789 und 11:11", style = NcTheme.type.body, color = NcTheme.colors.label2, modifier = Modifier.padding(16.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconsScenario() = GalleryPage("Symbole") {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NcIcons.all.forEach { (name, icon) ->
            Column(Modifier.size(width = 76.dp, height = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                NcIcon(icon, contentDescription = name, tint = NcTheme.colors.label)
                Text(name, style = NcTheme.type.caption, color = NcTheme.colors.label2, maxLines = 1)
            }
        }
    }
    Demo("In Akzent, 16 und 20") {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            NcIcon(NcIcons.Calendar, null, tint = NcTheme.colors.accent)
            NcIcon(NcIcons.Warning, null, tint = NcTheme.colors.warning, size = 16.dp)
            NcIcon(NcIcons.Delete, null, tint = NcTheme.colors.danger, size = 20.dp)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Bars
// ---------------------------------------------------------------------------------------------------------------

private val viewNames = listOf("Arbeitswoche", "Woche", "Monat")

private val tabItems = listOf(
    NavItem(NcIcons.Calendar, "Kalender"),
    NavItem(NcIcons.Search, "Suche"),
    NavItem(NcIcons.Settings, "Einstellungen"),
)

@Composable
private fun TopBarScenario() = Column(Modifier.fillMaxSize().background(NcTheme.colors.bg), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    var view by remember { mutableIntStateOf(0) }
    NcTopBar(
        title = "Dezember 2026",
        titleSecondary = "KW 50",
        navigation = NavAction(NcIcons.Menu, "Menü") {},
        separator = true,
        actions = { NcBarTextButton("Heute", {}) },
        below = { NcSwitcherRow(viewNames, view, { view = it }) },
    )
    NcTopBar(
        title = "Dezember 2026",
        titleSecondary = "KW 50",
        navigation = NavAction(NcIcons.Menu, "Menü") {},
        separator = true,
        withStatusBar = false,
        actions = { NcBarTextButton("Heute", {}, color = NcTheme.colors.label3) },
        below = {
            NcSwitcherRow(viewNames, null, {})
            SyncHintBar(SyncHint.Waiting(2), {})
        },
    )
    NcTopBar(
        title = null,
        navigation = NavAction(NcIcons.Back, "Zurück") {},
        withStatusBar = false,
        actions = {
            NcIconButton(NcIcons.Edit, "Bearbeiten", {}, tint = NcTheme.colors.label)
            NcIconButton(NcIcons.More, "Weitere Aktionen", {}, tint = NcTheme.colors.label)
        },
    )
    NcTopBar(
        title = "Neuer Termin",
        titleAlign = TopBarTitleAlign.Start,
        navigation = NavAction(NcIcons.Close, "Schließen") {},
        withStatusBar = false,
        actions = { NcButton("Speichern", {}, horizontalPadding = 20.dp) },
    )
}

@Composable
private fun MainChromeScenario(hint: SyncHint?) = Box(Modifier.fillMaxSize()) {
    var view by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    DemoBackdrop(Modifier.fillMaxSize(), topPadding = 200.dp, bottomPadding = 160.dp)
    NcTopBar(
        title = "Dezember 2026",
        titleSecondary = "KW 50",
        navigation = NavAction(NcIcons.Menu, "Menü") {},
        separator = true,
        modifier = Modifier.align(Alignment.TopCenter),
        actions = {
            NcBarTextButton("Heute", {})
            NcIconButton(NcIcons.Add, "Termin anlegen", {}, tint = NcTheme.colors.accentInk)
        },
        below = {
            NcSwitcherRow(viewNames, view, { view = it })
            if (hint != null) SyncHintBar(hint, {})
        },
    )
    Column(Modifier.align(Alignment.BottomCenter)) {
        NcNavigationBar(tabItems, tab, { tab = it })
    }
}

@Composable
private fun FooterBarScenario() = Box(Modifier.fillMaxSize()) {
    DemoBackdrop(Modifier.fillMaxSize(), topPadding = 80.dp, bottomPadding = 160.dp)
    NcTopBar(
        title = null,
        navigation = NavAction(NcIcons.Back, "Zurück") {},
        modifier = Modifier.align(Alignment.TopCenter),
        actions = { NcIconButton(NcIcons.Edit, "Bearbeiten", {}, tint = NcTheme.colors.label) },
    )
    NcFooterBar(Modifier.align(Alignment.BottomCenter)) {
        NcButton("Termin löschen", {}, style = NcButtonStyle.OutlinedDestructive, wide = true, icon = NcIcons.Delete)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonsScenario() = GalleryPage("Buttons") {
    Demo("Gefüllt, tonal, Rahmen, zerstörend, Text") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NcButton("Speichern", {})
            NcButton("Jetzt synchronisieren", {}, style = NcButtonStyle.Tonal)
            NcButton("Abbrechen", {}, style = NcButtonStyle.Outlined)
            NcButton("Abmelden", {}, style = NcButtonStyle.OutlinedDestructive)
            NcTextButton("Später", {})
            NcTextButton("Löschen", {}, destructive = true)
        }
    }
    Demo("Breit (48), klein (32), mit Symbol, gesperrt") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NcButton("Im Browser anmelden", {}, wide = true)
            NcButton("Hinzufügen", {}, style = NcButtonStyle.Tonal, small = true)
            NcButton("Person hinzufügen", {}, style = NcButtonStyle.Tonal, icon = NcIcons.PersonAdd)
            NcButton("Gesperrt", {}, enabled = false)
        }
    }
    Demo("Symbol-Buttons (48 Trefferfläche, 24 Symbol)") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NcIconButton(NcIcons.Menu, "Menü", {}, tint = NcTheme.colors.label)
            NcIconButton(NcIcons.Edit, "Bearbeiten", {})
            NcIconButton(NcIcons.Place, "Karte", {}, filled = true)
            NcIconButton(NcIcons.Share, "Teilen", {}, enabled = false)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsScenario() = GalleryPage("Chips, Pillen, Umschalter") {
    var weekStart by remember { mutableIntStateOf(0) }
    var calendar by remember { mutableIntStateOf(1) }
    Demo("Auswahl-Chips (an: getönt mit Häkchen)") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Montag", "Samstag", "Sonntag").forEachIndexed { i, name -> NcChoiceChip(name, weekStart == i, { weekStart = i }) }
            NcChoiceChip("Gesperrt", selected = false, onClick = {}, enabled = false)
        }
    }
    Demo("Kalender-Chips in einer scrollbaren Reihe", fullWidth = true) {
        NcChipRow {
            FakeData.demoCalendars.take(5).forEachIndexed { i, cal ->
                NcCalendarChip(cal.name, Color(cal.color), calendar == i, { calendar = i })
            }
        }
    }
    Demo("Eingabe-Chips und Hinzufügen") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NcInputChip("15 Minuten vorher", {}, "Entfernen")
            NcInputChip("1 Tag vorher, 18:00", {}, "Entfernen")
            NcAddChip("Erinnerung", {})
        }
    }
    Demo("Datums- und Uhrzeit-Pillen") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NcPill("Mi., 9. Dez. 2026", {})
            NcPill("14:30", {})
            NcPill("Gesperrt", {}, enabled = false)
        }
    }
    Demo("Umschalter: Arbeitswoche | Woche | Monat, darunter keiner gewählt (Tagesansicht)") {
        var sel by remember { mutableIntStateOf(1) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NcSegmentedSwitch(viewNames, sel, { sel = it })
            NcSegmentedSwitch(listOf("Zusagen", "Vielleicht", "Absagen"), null, {})
        }
    }
    Demo("Avatar: Chip-Stil, Profilbild, Abzeichen") {
        val sample = rememberSampleAvatars()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NcAvatar("AM")
            NcAvatar("BB", size = 48.dp)
            NcAccountAvatar("AM", "Anna Muster", sample[1], size = 48.dp)
            NcAccountAvatar("BB", "Ben Beispiel", sample[2], badge = true)
            NcAccountAvatar("CL", "carla", null, badge = true)
        }
    }
    Demo("Avatar: alle 18 Palettenfarben mit Initialen") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AvatarPalette.COLORS.forEachIndexed { index, color ->
                Box(Modifier.size(40.dp).clip(NcShapes.circle).background(Color(color)), contentAlignment = Alignment.Center) {
                    Text("%02d".format(index), color = Color(avatarInkFor(color)))
                }
            }
        }
    }
}

@Composable
private fun ControlsScenario() = GalleryPage("Schalter, Radio, Fortschritt") {
    var a by remember { mutableStateOf(false) }
    var b by remember { mutableStateOf(true) }
    var radio by remember { mutableIntStateOf(1) }
    Demo("Schalter: aus, an, gesperrt") {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            NcSwitch(a, { a = it })
            NcSwitch(b, { b = it })
            NcSwitch(checked = true, onCheckedChange = {}, enabled = false)
        }
    }
    Demo("Radio") {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            (0..2).forEach { i ->
                Box(Modifier.clip(NcShapes.circle).clickable { radio = i }.padding(4.dp)) { NcRadio(radio == i) }
            }
        }
    }
    Demo("Fortschritt") { NcSpinner() }
}

@Composable
private fun FieldsScenario() = GalleryPage("Felder") {
    var address by remember { mutableStateOf("") }
    var filled by remember { mutableStateOf("Teamrunde") }
    var location by remember { mutableStateOf("Besprechungsraum 2") }
    var note by remember { mutableStateOf("Wagen 5, Platz 61 und 62") }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NcTextField(address, { address = it }, label = "Serveradresse", placeholder = "nextcloud.example.org", note = "Die Adresse deines Nextcloud-Servers.")
        NcTextField(filled, { filled = it }, label = "Titel")
        NcTextField("nextcloud.example.org", {}, label = "Serveradresse", error = "Server nicht erreichbar.")
        NcTextField(
            location,
            { location = it },
            label = "Ort",
            trailing = { NcIconButton(NcIcons.Place, "Karte öffnen", {}, filled = true) },
        )
        NcTextField(note, { note = it }, label = "Beschreibung", singleLine = false)
    }
}

@Composable
private fun GroupsScenario() = GalleryPage("Gruppen, Zeilen, Auswahlzeilen, Hinweise") {
    var weekNumbers by remember { mutableStateOf(true) }
    NcLargeTitle("Einstellungen", big = true)
    NcGroup {
        NcListRow(
            title = "Anna Muster",
            subtitle = FakeData.SERVER_HOST,
            icon = NcIcons.Person,
            onClick = {},
            trailing = { NcIcon(NcIcons.ChevronRight, null) },
        )
    }
    NcSectionHeader("Allgemein")
    NcGroup {
        NcListRow("Darstellung", icon = NcIcons.Appearance, subtitle = "System", onClick = {}, trailing = { NcIcon(NcIcons.ChevronRight, null) })
        NcRowDivider()
        NcListRow("Erinnerungen", icon = NcIcons.Bell, subtitle = "15 Minuten vorher", onClick = {}, trailing = { NcIcon(NcIcons.ChevronRight, null) })
        NcRowDivider()
        NcListRow("Kalenderwochen anzeigen", icon = NcIcons.Event, trailing = { NcSwitch(weekNumbers, { weekNumbers = it }) })
    }
    NcSectionHeader("Auswahlzeilen")
    var weekStart by remember { mutableStateOf("Montag") }
    var duration by remember { mutableIntStateOf(60) }
    NcGroup {
        NcSelectRow("Wochenbeginn", listOf("Montag", "Samstag", "Sonntag"), weekStart, { it }, { weekStart = it })
        NcRowDivider(startInset = 16.dp)
        NcSwitchRow("Kalenderwochen anzeigen", weekNumbers, { weekNumbers = it })
        NcRowDivider(startInset = 16.dp)
        NcSelectRow("Standarddauer", listOf(15, 30, 45, 60, 90, 120), duration, { "$it Min." }, { duration = it })
        NcRowDivider(startInset = 16.dp)
        NcSelectRow("Gesperrt", listOf("Montag", "Sonntag"), "Montag", { it }, {}, enabled = false)
    }
    NcSectionHeader("Wert-Gruppe")
    NcGroup {
        NcKeyValueRow("Server", FakeData.SERVER_HOST)
        NcRowDivider(startInset = 16.dp)
        NcKeyValueRow("Benutzer", "anna")
    }
    NcSectionHeader("Hinweise")
    NcNotice("Dieser Kalender ist nur lesbar.")
    NcNotice("Konflikt mit der Server-Version.", warning = true, action = { NcTextButton("Lösen", {}) })
    Demo("Kalender-Punkte") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CalendarPalette.COLORS.take(4).forEach { NcColorDot(Color(it)) } }
    }
}

/** The stateless select row with its menu open, so the menu can be looked at without a tap (DESIGN 5). */
@Composable
private fun SelectMenuScenario() = GalleryPage("Auswahlzeile mit geöffnetem Menü") {
    val options = listOf("Montag", "Samstag", "Sonntag")
    NcSectionHeader("Kalender")
    NcGroup {
        NcSelectRow("Wochenbeginn", options, "Sonntag", { it }, {}, expanded = true, onExpandedChange = {})
        NcRowDivider(startInset = 16.dp)
        NcSelectRow("Standarddauer", listOf(30, 60, 90), 60, { "$it Min." }, {})
    }
}
