# NC Kalender - Design

Stand: 10.12.2026. Dieses Dokument beschreibt die App, wie sie gebaut ist. Es ist aus dem Code abgeleitet (`app/src/main/kotlin/de/lulurobb/nckalender/ui/*`, `widget/*`, `res/values*`, `viewlogic`). Bei Abweichungen gilt der Code, dann wird dieses Dokument angepasst.

Anforderungen stehen in `ANFORDERUNGEN.md` (Kennungen wie AN-05, GE-03, TE-01), die Architektur in `docs/architektur.md`. Maße sind in dp, Schriftgrößen in sp. Namen von Farben und Maßen sind die Namen im Code (`NcColors`, `NcDimens`, `NcTypography`, `NcShapes`, `NcMotion`). Sichtbare Texte sind die deutschen Texte aus `res/values/strings*.xml`. Englisch liegt in `res/values-en` und folgt der Gerätesprache (DA-04).

Inhalt: 1 Grundsätze, 2 Farben und Tokens, 3 Typografie, 4 Maße und Abstände, 5 Komponenten, 6 Bildschirme, 7 Gesten und Bedienung, 8 Meldungen, 9 Widgets, Benachrichtigungen und App-Icon, 10 Barrierefreiheit, 11 Bekannte Abweichungen und offene Punkte.

---

## 1. Grundsätze

Eine klare Android-App mit etwas Transparenz. Aufbau und Eindruck folgen der Vorlage-App "Nextcloud Calendar" (nur Anordnung und Eindruck, kein Code, keine Icons, keine Bilder). Die Termin-Gesten folgen dem Samsung-Kalender (7). Die Bedienelemente folgen Android: angedockte Leisten, Pfeil nach links zum Zurückgehen, Android-Schalter, Android-Dialoge, Bottom Sheets mit Griff, Menüs mit drei Punkten.

1. **Termine sind das Farbigste.** Voll gefärbt, Schrift automatisch weiß oder dunkel (DA-06). Alles andere ist neutral, dazu ein Akzent (standardmäßig die Farbe des Nextcloud-Servers, alternativ Systemakzent oder Blau, 2.2).
2. **Angedockt statt schwebend.** Leisten reichen von Rand zu Rand. Nichts schwebt als Kapsel oder Kreis über dem Inhalt. Es gibt keinen schwebenden Plus-Button: Der Button "+" für einen neuen Termin sitzt in der oberen Leiste der Hauptansicht (6.2, GE-08).
3. **Transparenz nur auf Leisten.** Obere Leiste, Navigationsleiste und Fußleiste sind leicht durchscheinend mit Unschärfe, wenn Inhalt darunter läuft (2.4). Seitenleiste, Bottom Sheets, Dialoge, Menüs, Ortsvorschläge und Snackbar sind deckend. Raster, Termine, Listen und Felder sind nie transparent.
4. **Rückmeldung beim Drücken:** Material-Ripple auf allen anklickbaren Elementen. Gedrückt-Anteil 10 % (hell) bzw. 12 % (dunkel) der Inhaltsfarbe, auf gefüllten Flächen 24 %. Runde Elemente (Icon-Buttons, Farbkreise, Wochentagskreise, Schalter-Knopf, Zähler-Knöpfe) haben einen runden Ripple. Der Fokus zeigt sich als Ring, nur bei Tastaturbedienung. Kein Schrumpfen.
5. **Ein Raster:** 4er-Abstände, feste Schriftstufen, feste Radien.
6. **Hell und Dunkel sind gleichwertig.** Text hat mindestens 4,5:1 Kontrast (WCAG AA), auch Akzenttext auf getönten Flächen.

Nicht gemacht, mit Absicht:

- Keine schwebenden Kapseln, keine runden Glas-Knöpfe, keine Lichtkanten, keine grünen iOS-Schalter, keine "<"-Pfeile.
- Keine Verläufe als Schmuck, kein Glühen, keine farbigen Schatten, keine Bounce-Kurven, kein Animieren von Breite, Höhe oder Position über das Layout.
- Keine Großbuchstaben-Überschriften, keine farbigen Abschnittsüberschriften, keine Karte in der Karte.
- Mehrere Konten mit genau einem aktiven Konto sind vorgesehen (KO-01, 6.13), der Kontowechsel steht nur unter Einstellungen > Konten und nicht in der Seitenleiste oder im Umschalter. Kein QR- oder App-Passwort-Login (KO-02), keine weiteren Ansichten im Umschalter (AN-01), kein Öffnen der Seitenleiste durch Wischen vom Rand (KA-07, GE-10).

---

## 2. Farben und Tokens

Alle Farben kommen aus `NcColors` (`NcTheme.colors`). Bildschirme und Komponenten lesen keine Material-Rollen. Material 3 bekommt ein abgeleitetes Farbschema (Primär = `accentFill`, Container = `accentSoft`, Fehler = `danger`, alle Flächen aus den Tokens), damit Material-Bausteine (Datums- und Zeitwähler, Cursor) zum Rest passen. Das Fenster hat die Hintergrundfarbe `bg` (`nck_window_background`), damit beim Start nichts in der falschen Farbe aufblitzt.

### 2.1 Farbtabelle

Alpha-Angaben in Prozent sind die Deckkraft der genannten Farbe.

| Token | Hell | Dunkel | Verwendung |
|---|---|---|---|
| `bg` | `#FFFFFF` | `#121212` | App-Hintergrund |
| `bgGrouped` | `#FFFFFF` | `#121212` | Hintergrund von Bildschirmen mit Gruppen (gleicher Wert wie `bg`) |
| `group` | `#F3F3F6` | `#1E1E1E` | Gruppen, Felder, Konto-Karte, Spalten im Konfliktdialog |
| `bar` | `#FFFFFF` 90 % | `#121212` 88 % | obere Leiste und Fußleiste, durchscheinend |
| `overlayBar` | `#FFFFFF` 94 % | `#121212` 92 % | Navigationsleiste, dichter, weil hohe Terminblöcke dahinter stehen |
| `barSolid` | `#FFFFFF` | `#121212` | Leisten ohne Transparenz (Rückfall) |
| `glassSolid` | `#F7F7F9` | `#262628` | deckende Fläche von Dialogen, Menüs, Ortsvorschlägen, Seitenleiste, Sheets |
| `label` | `#1B1B1F` | `#E6E6EA` | Haupttext |
| `label2` | `#5F636B` | `#A9ACB3` | Nebentext, Hilfetexte, Symbole |
| `label3` | `#8E9099` | `#72757D` | Unwichtiges, Platzhalter, blasses "Heute", Pfeile |
| `outline` | `#C4C6CF` | `#44474E` | Umrisse von Umschalter, Chips, Schalter, Rahmen-Buttons, Griff |
| `sep` | `#E4E4EA` | `#2A2A2D` | Trennlinien, Linien unter Köpfen |
| `grid` | `#ECECF0` | `#222224` | Stundenlinien, Spaltenlinien, Monatsraster |
| `gridHalf` | `#F4F4F7` | `#1A1A1C` | Halbstundenlinien |
| `fill` | `#787880` 20 % | `#787880` 36 % | Spur des Spinners |
| `fill2` | `#787880` 12 % | `#787880` 24 % | Datums- und Zeitpillen, Schalterspur aus, Zähler, Hinweisfläche neutral, Knopf "Karte" |
| `fill3` | `#787880` 7 % | `#787880` 14 % | Wochenende in der Woche, neutraler Sync-Hinweis |
| `press` | `#1B1B1F` 10 % | `#FFFFFF` 12 % | Alpha des Ripples |
| `accent` | Systemton 40 | Systemton 80 | Fokusring, Cursor, Spinner, blasses "Heute" aktiv (2.2) |
| `accentInk` | `accent` abgedunkelt | `accent` aufgehellt | Text und Symbole im Akzent (2.2) |
| `accentFill` | Systemton 40 | Systemton 40 | gefüllte Flächen mit weißer Schrift, Heute-Kreis, Zeitpille |
| `accentSoft` | `accent` 14 % | `accent` 22 % | gewähltes Segment, Navigations-Indikator, gewählte Chips, Avatar, Bereich beim Ziehen im Monat |
| `dayCircle` | `accent` 18 % | `accentSoft` | Kreis des gewählten Tages im Monat und der Tageszahl in der Tagesliste |
| `dayInk` | `accent` mit 20 % Schwarz | `accent` | Ziffern auf `dayCircle` |
| `onAccent` | `#FFFFFF` | `#FFFFFF` | Schrift auf `accentFill` |
| `now` | `#E5322D` | `#FF5A52` | Jetzt-Linie und Jetzt-Markierung, immer rot (AN-13) |
| `danger` | `#C62828` | `#FF6B63` | Löschen, Konto entfernen, Fehler, "Nicht erlaubt" |
| `warning` | `#B25000` | `#FF9F0A` | Konflikt, abgelehnte Anmeldung, "Vielleicht" |
| `warningSoft` | `warning` 14 % | `warning` 14 % | Hinweisfläche einer Warnung, markierter Unterschied im Konfliktdialog |
| `onWarning` | weiß | `#1C1C1E` | Schrift auf `warning` (nach `ColorMath.inkFor`) |
| `positive` | `#1E8A3C` | `#30D158` | "Erlaubt", "Zugesagt" |
| `inverse` | `#2F3033` | `#E4E2E6` | Snackbar |
| `onInverse` | `#F1F0F4` | `#303033` | Text der Snackbar |
| `inverseAccent` | `#9CCBFF` | `#0878BA` | Aktion der Snackbar |
| `scrim` | `#000000` 32 % | `#000000` 50 % | Abdunklung hinter Seitenleiste, Sheets, Dialogen |
| `pastFade` | 0,35 | 0,35 | Anteil der Seitenfarbe in vergangenen Terminen (AN-15) |

`now` und `danger` folgen dem Akzent nie.

### 2.2 Akzent

`AccentPalette` leitet die Akzentfarben aus zwei Tönen ab: Ton 40 für Hell und Ton 80 für Dunkel (DA-01). Die Töne liefert die Quelle, die die Einstellung "Akzentfarbe" wählt (DA-07, 6.13). Die Ableitung ist reine Rechnung und auf der JVM getestet. Jede Textfarbe wird in 4-%-Schritten abgedunkelt (hell) bzw. aufgehellt (dunkel), bis sie 4,5:1 erreicht.

**Quellen** (Einstellung "Akzentfarbe", gilt für alle Konten):

| Wert | Ton 40 (hell), Ton 80 (dunkel) | Ersatz |
|---|---|---|
| Nextcloud (Standard) | Farbe des Servers: die eigene Primärfarbe des Nutzers, wenn er sie gesetzt hat, sonst die des Administrators. Zuletzt gelesener Wert des aktiven Kontos (Capabilities, `theming.color`), erneuert nach jedem erfolgreichen oder teilweise erfolgreichen Abgleich und einmal bei jedem Start der App, höchstens alle 10 Minuten. Ein Konto, das seit dieser Version noch nie aktiv war, hat noch keinen gespeicherten Wert: Das erste Bild nach dem ersten Wechsel auf dieses Konto ist Standardblau, bis das erste Lesen fertig ist (einmal je Konto, danach steht der Wert im Konten-Verzeichnis) | Standardblau, wenn keine verwendbare Farbe vorliegt (D2) |
| Hintergrundbild | Systemakzent (Android 12 und neuer): `system_accent1_600` (Ton 40) und `system_accent1_200` (Ton 80) | Standardblau, wenn das System keine Farbe liefert (vor Android 12 oder nicht lesbar) |
| Standard | festes Blau: Ton 40 `#0878BA`, Ton 80 `#29AEF7` | - |

Die Einstellung wählt genau eine Quelle, es gibt keine Rangfolge zwischen den Quellen: Nextcloud fällt bei fehlender Farbe nicht auf das Hintergrundbild zurück, sondern auf Standardblau. Nur Hintergrundbild fällt bei fehlender Systemfarbe auf Standardblau zurück. Die Systemfarbe liest die App einmal je Aktivität bzw. je Zeichnen eines Widgets, nicht laufend: Ein Wechsel des Hintergrundbilds während die App offen ist, zeigt sich erst beim nächsten Öffnen.

**Serverfarbe begrenzen:** Die Farbe des Servers ist oft sehr hell, sehr dunkel oder sehr gesättigt und taugt so nicht als Akzent. Die App rechnet sie in CIELAB (LCh) um und begrenzt nur die Helligkeit L*, Farbton und Buntheit bleiben (fällt das Ergebnis aus dem sRGB-Bereich, sinkt die Buntheit, bis es passt). Ton 40 (hell): L* von 30 bis 50. Ton 80 (dunkel): L* von 65 bis 80. Eine Farbe, die schon im Bereich liegt, bleibt unverändert. Die beiden Töne laufen danach unverändert durch die Ableitung unten, die weiter 4,5:1 erzwingt. **Neutrale Farben** (Buntheit C* unter 10, z. B. Schwarz, Weiß, Grau, ein fast farbloses Marken-Grau) ergäben keinen erkennbaren Akzent und gelten als nicht verwendbar: Standardblau. Ebenso bei fehlendem oder ungültigem Eintrag und bei einem Server ohne Themenangaben. Nur `#rgb` und `#rrggbb` werden gelesen.

Flächen bleiben in allen Fällen neutral (Tabelle 2.1), `now` und `danger` folgen dem Akzent nie, Kalender- und Terminfarben sind unberührt (2.3).

**Ableitung** der Tokens aus den zwei Tönen:

| Token | Hell | Dunkel |
|---|---|---|
| `accent` | Ton 40, abgedunkelt bis 4,5:1 auf `bg` | Ton 80, aufgehellt bis 4,5:1 auf `bg` |
| `accentFill` | Ton 40, abgedunkelt bis Weiß darauf 4,5:1 hat | Ton 40, ebenso |
| `accentSoft` | `accent` 14 % | `accent` 22 % |
| `dayCircle` | `accent` 18 % | `accentSoft` |
| `dayInk` | `accent` mit 20 % Schwarz, abgedunkelt bis 4,5:1 auf dem Kreis | `accent`, aufgehellt bis 4,5:1 auf dem Kreis |
| `accentInk` | `accent`, abgedunkelt bis 4,5:1 auf `bg`, `group`, `glassSolid` und `accentSoft` darauf | ebenso, aufgehellt |

Text und Symbole im Akzent (Buttons, Chips, "+" in der Leiste, Links) nehmen `accentInk`, nicht `accent`. `accent` selbst ist für Fokusring, Cursor, Spinnerbogen und das hervorgehobene "Heute".

### 2.3 Kalender- und Terminfarben

Kalenderfarben sind die Farben des Servers. Ohne Serverfarbe gilt die Palette (`CalendarPalette`, gleiche Farben wie die Terminfarben der Formulars, TE-05):

| Name | Wert | Name | Wert |
|---|---|---|---|
| Blau | `#2D6FD6` | Pink | `#D6336C` |
| Grün | `#23824A` | Petrol | `#0F7C84` |
| Orange | `#E07A1F` | Braun | `#9A6B4A` |
| Violett | `#7E57C2` | Grau | `#66707A` |

- Schrift auf einer Terminfarbe: `ColorMath.inkFor`, weiß oder `#1C1C1E`, was besser lesbar ist. Reicht keins von beiden für 4,5:1, ist sie schwarz (DA-06).
- Eine eigene Terminfarbe (TE-05) ersetzt die Kalenderfarbe.
- Vergangene Termine (AN-15): Füllung und Schrift 35 % zur Seitenfarbe gemischt.
- Farbmarken (Farbkreise, Punkt der Seitenleiste, vergrößerte Vorschau) bekommen eine Kontur von 1 `outline`, wenn die Farbe auf der Fläche weniger als 3:1 Kontrast hat. Terminblöcke haben sie nicht. Das ist eine Sehhilfe, kein Konformitätsnachweis.

### 2.4 Transparenz und Material der Flächen

- **Durchscheinend** sind die obere Leiste (mit Umschalter und Sync-Hinweis), die Navigationsleiste und die Fußleiste. Der Inhalt der Bildschirme ist die Quelle der Unschärfe (Haze, `barSource`): Unschärfe 20, Tönung `bar` bzw. `overlayBar`, keine Sättigungsverstärkung, kein Rauschen, Kanten auf die Leiste begrenzt. Unter der Unschärfe liegt immer die deckende Farbe `barSolid`.
- **Deckend** sind Seitenleiste und Sheets (`glassSolid`, ohne Unschärfe), Dialoge, Menüs, Ortsvorschläge und die Snackbar. Bei einer Tönung von 90 % schienen die Terminfarben als Wolken durch.
- **Deckender Rückfall** (`BarMaterial.Opaque`): bei eingeschaltetem Energiesparmodus des Geräts. Dann sind alle Leisten `barSolid`. Eine eigene Einstellung gibt es nicht.
- Eine Ansicht-Leiste (7.7) bleibt deckend, solange noch nichts unter ihr gescrollt wurde. Sonst verschmierte die Unschärfe den großen Titel in ihre Unterkante.

---

## 3. Typografie

Systemschrift (Roboto bzw. die Schrift des Geräts), keine Webfonts. Ziffern sind überall tabellarisch (`tnum`). Größen sind sp, die Systemschriftgröße gilt. Ausnahme: Das Monatsraster hat feste Größen (6.5).

| Stil (`NcTypography`) | Größe/Zeile | Gewicht | Verwendung |
|---|---|---|---|
| `display` | 32/40 | Bold | Titel der Anmeldung, Wurzel der Einstellungen |
| `titleLarge` | 28/36 | Bold | großer Titel auf Ansicht-Bildschirmen, Termintitel |
| `title` | 22/28 | Medium | Titel in Bearbeiten-Leisten, Dialog- und Sheet-Überschriften |
| `titleSmall` | 18/24 | SemiBold | Titel der Hauptansicht, Tageszahl im Wochenkopf, Name der Konto-Karte |
| `body` | 16/24 | Normal | Listen, Felder, Menüs |
| `bodyStrong` | 16/24 | Medium | Wochentag in der Tagesliste |
| `bodySmall` | 14/20 | Normal | Nebentext, Hinweisflächen, Dialogtext |
| `bodySmallMedium` | 14/20 | Medium | Feldbeschriftung, Chips, Umschalter, Eintrag der Seitenleiste |
| `button` | 14/20 | SemiBold | Buttons, Aktion der Snackbar |
| `label` | 12/16 | Medium | Tab-Beschriftung, Wochentage, Stundenspalte |
| `labelStrong` | 12/16 | SemiBold | Termintitel im Raster, aktiver Tab, Sync-Hinweis, Wochentag im Kopf |
| `note` | 12/16 | Normal | der eine Stil für Hilfetexte unter Feldern und Gruppen und in der Seitenleiste (`label2`) |
| `caption` | 11/14 | Normal | Zeile unter dem Titel eines Termins im Raster, KW-Zahlen |
| `captionStrong` | 11/14 | SemiBold | Balken im Monat, Zeitpille |

Weitere feste Größen: Avatar-Initialen 15 (unter 32 dp Durchmesser 10/600), Zeitpille des Ziehens 11/600 auf 18 Höhe.

---

## 4. Maße und Abstände

### 4.1 Raster

- Abstände 4, 8, 12, 16, 24, 32. Seitenrand der Bildschirme 16. Kleinste Trefferfläche 48 x 48.
- Einspaltige Bildschirme sind im Querformat und auf Tablets höchstens 560 breit und zentriert (`ncContentWidth`). Der Bildlauf nutzt die ganze Breite.

### 4.2 Höhen und Größen (`NcDimens`)

| Element | Maß |
|---|---|
| obere Leiste | 56 plus Statusleiste |
| Umschalter-Zeile | 52 (Umschalter 36, oben 4, unten 12) |
| Sync-Hinweis | mindestens 32 |
| Navigationsleiste | mindestens 72 plus Gesten-Bereich, Indikator 56 x 32 |
| Fußleiste | 12 oben, Button 48, 12 unten (73 mit Linie), plus Gesten-Bereich |
| Listenzeile | mindestens 56, zweizeilig 72 |
| Menüzeile | mindestens 48 |
| Feld | mindestens 52, mehrzeilig mindestens 120 |
| Button | 40, breit 48, klein 32 |
| Chip | mindestens 32, Datums- und Zeitpille mindestens 36 |
| Icon | 24 (in Hinweisen und Buttons 20, im Sync-Hinweis 16) |
| Icon-Button | Trefferfläche 48, Ripple 40 |
| Avatar | 40 (Konto-Karte 48, Teilnehmer-Chip 24) |
| Schalter | 52 x 32, Knopf aus 16, an 24 |
| Radio | Ring 20, Punkt 10 |
| Snackbar | mindestens 48 |
| Nadel der Karte | Icon 40 (Spitze 15 unter der Icon-Mitte), Mittelpunkt 4; "Mein Standort" Trefferfläche 48, 12 vom Rand; Trefferliste der Karte höchstens 360 hoch, 5 Zeilen |
| Dialog | Breite 312 (höchstens Bildschirm minus 48), breit: Bildschirm minus 24 |
| Seitenleiste | das Kleinere aus 320 und 86 % der Breite |
| Sheet-Griff | 32 x 4 in einer Fläche von 22 Höhe |
| Innenabstand unten in Seitenleiste und Sheets | 80 (die letzten Einträge scrollen über die Snackbar) |

### 4.3 Radien (`NcShapes`)

| Radius | Verwendung |
|---|---|
| 4 | Monatsbalken, Ganztagsbalken, Snackbar, Griff des Sheets, markierter Unterschied |
| 6 | Termine im Raster |
| 8 | Chips, Datums- und Zeitpillen |
| 12 | Felder, Menüs, Hinweisflächen, Ortsvorschläge, Spalten im Konfliktdialog |
| 16 | Navigations-Indikator, Seitenleiste rechts oben und unten |
| 20 | Gruppen |
| 26 | Suchfeld (Pille) |
| 28 | Dialoge, Sheets oben |
| Kapsel | Buttons, Umschalter, Schalter |

### 4.4 Schatten

Als Erhebungen für `Modifier.shadow`, näherungsweise: `el1` 3 (Seitenleiste, Sheet, Menü, Ortsvorschläge), `el3` 6 (Dialog, Snackbar), `lift` 12 (angehobener Termin bei der Auswahl, mit eigenen zwei Schatten, im Dunkeln stärker).

### 4.5 Bewegung (`NcMotion`)

| Wert | Dauer | Für |
|---|---|---|
| `DUR_1` | 100 ms | Ripple, Farbwechsel, Ausblenden eines Dialogs, Bewegung bei reduzierter Animation |
| `DUR_2` | 200 ms | Bildschirmwechsel, Dialog, Menü, Snackbar, Wechsel der Ansicht, Schließen von Sheet und Seitenleiste |
| `DUR_3` | 300 ms | Blättern, Öffnen von Sheet und Seitenleiste |

- Kurven: Erscheinen `CubicBezier(0,2; 0; 0; 1)`, Schließen `CubicBezier(0,3; 0; 0,8; 0,15)`. Kein Federn.
- **Bildschirm öffnen:** der neue Bildschirm kommt 24 von rechts und blendet ein (200 ms). Zurück: er geht nach rechts und blendet aus. Tabs und Einstellungen-Unterseiten der Hauptansicht sind kein Bildschirmwechsel.
- **Blättern:** Seiten gleiten 24 % der Breite zur Seite und blenden über (300 ms). Ein Wechsel der Ansichtsart (Umschalter) blendet nur über (200 ms).
- **Sheet** von unten, **Seitenleiste** von links, **Dialog:** einblenden mit Skalierung 0,9 auf 1. **Snackbar:** einblenden und 8 von unten.
- **Reduzierte Animation** (Systemanimation aus): alles blendet nur über (100 ms). Die App liest den Wert laufend.

---

## 5. Komponenten

Alle Bausteine liegen in `ui/components`. Fokusring: 2 dp in `accent`, nur bei Tastatur, D-Pad oder Schaltersteuerung.

- **Obere Leiste** (`NcTopBar`): volle Breite, 56 hoch plus Statusleiste, Material der Leiste (2.4), keine Linie. Links Icon-Button (Menü, Zurück oder Schließen), sein Icon steht 16 vom Rand. Rechts Aktionen, 8 Randabstand. Titel mittig 18/600 (Hauptansicht) oder links 22/500 (Bearbeiten-Bildschirme). Ansicht-Bildschirme haben keinen Titel in der Leiste. Der zentrierte Titel steht in der Mitte, solange er dort bei voller Größe zwischen die gleich breit gedachten Seiten passt. Sonst nimmt er den Platz zwischen Menü-Icon und Aktionen ein, schrumpft bis auf 13 und wird erst dann mit "..." gekürzt. Er überlappt die Symbole nie (AN-17). Der Titel ist eine Überschrift für Screenreader.
- **Umschalter** (`NcSegmentedSwitch`): Segmentbutton Kapsel, mindestens 36 hoch, 1 `outline`, Trennstriche 1. Gewählt: `accentSoft`, Schrift `accentInk` 600. Sonst `label` 500, 14. Kein Häkchen. Kein Segment gewählt in der Tagesansicht. Die Segmente sind eine Auswahlgruppe von Radio-Buttons. Dieselbe Komponente zeigt "Zusagen | Vielleicht | Absagen" (6.8).
- **Navigationsleiste** (`NcNavigationBar`): angedockt, `overlayBar`, 1 `sep` oben, Ziele gleich breit. Icon 24 im Indikator 56 x 32 (Radius 16), darunter die Beschriftung 12. Aktiv: Indikator `accentSoft`, Icon `accentInk`, Text `label` 600. Inaktiv: Icon und Text `label2`. Der Ripple liegt nur auf dem Indikator. Bei großer Schrift wächst die Leiste.
- **Sync-Hinweis** (`NcSyncHint`): volle Breite, mindestens 32, Text mittig 12/600 mit Icon 16, ein Block. Neutral: `fill3` und `label2`. Warnung: `warning` mit `onWarning`. Ganze Fläche ist ein Button.
- **Fußleiste** (`NcFooterBar`): angedockt unten, Material der Leiste, 1 `sep` oben, 12 oben und unten, 16 seitlich, ein breiter Button.
- **Buttons** (`NcButton`): Kapsel, 40 hoch, breit 48, klein 32, Text 14/600, mindestens 24 seitlich (klein 16). Varianten: gefüllt (`accentFill`, `onAccent`), tonal (`accentSoft`, `accentInk`), Rahmen (1 `outline`, `accentInk`), zerstörend (1 `danger`, Text `danger`). Optional ein Icon 20 davor. Deaktiviert: grau (`fill2` und `label3`), Rahmen `sep`. Textbutton (`NcTextButton`): Text `accentInk`, zerstörend `danger`, 48 hoch in der Leiste. Die Trefferfläche ist immer mindestens 48 x 48. Aktion einer Leiste (`NcBarButton`): gefüllt, 20 seitlich, rechter Rand 16.
- **Icon-Button:** Trefferfläche 48, Icon 24 in `label2` (in Leisten `label`), runder Ripple. Mit `filled` liegt ein Kreis 40 in `fill2` dahinter (Karten-Knopf).
- **Schalter** (`NcSwitch`): 52 x 32. Aus: Spur `fill2` mit 2 `outline`, Knopf 16 in `outline`. An: Spur `accentFill`, Knopf 24 weiß. Der Knopf bewegt sich in 200 ms per Grafikebene. Eine Zeile mit Schalter (`NcSwitchRow`) ist ein Element für Screenreader (Rolle Schalter), Tippen irgendwo auf die Zeile schaltet.
- **Radio:** Ring 20 mit 2 `label2`. Gewählt: Ring `accentInk` mit Punkt 10. Eine Zeile mit Radio (`NcRadioRow`) ist ein Element.
- **Chips:** Auswahl-Chip (`NcChoiceChip`) mindestens 32 hoch, Radius 8, 14/500. Aus: 1 `outline`. An: `accentSoft`, `accentInk`, Häkchen 18 davor. Mehrfachauswahl ist für Screenreader eine Checkbox, sonst ein Radio-Button. Kalender-Chip (`NcCalendarChip`): aus mit Punkt 12 in der Kalenderfarbe, an gefüllt mit der Kalenderfarbe und lesbarer Schrift. Eingabe-Chip (`NcInputChip`, Erinnerung, Teilnehmer): 1 `outline`, rechts ein x 18 mit Trefferfläche 48, links optional ein Avatar 24. Hinzufügen-Chip (`NcAddChip`): Plus 18 und Text in `accentInk`. Chipzeile (`NcChipRow`): waagerecht scrollbar, 8 Abstand, die 16 Rand liegen im Bildlauf.
- **Auswahlzeile** (`NcSelectRow`, Entscheidung vom 10.12.2026): Auswahlwerte in den Einstellungen sind keine Chips, sondern eine normale Zeile (`NcListRow`, mindestens 72): Titel 16, darunter der aktuelle Wert 14 `label2`, rechts ein Pfeil nach unten 20 `label3`. Tippen öffnet an der Zeile ein Menü (`NcDropdownMenu`, verankert an der Zeile, nicht unten). Die Zeile hat für Screenreader die Rolle Dropdown-Liste, sagt Titel und Wert an und meldet "geöffnet" oder "geschlossen". Das Menü ist 16 von der Zeilenkante nach innen versetzt (`offset`) und schließt, wenn die Zeile gesperrt wird. **Menüeintrag zur Auswahl** (`NcMenuChoiceItem`): Menüzeile mit Text 16, vorn ein festes Feld von 24 (bei allen Einträgen gleich, damit die Texte bündig stehen), darin beim gewählten Wert das Häkchen 24 in `accentInk`, der Text des gewählten Werts in `accentInk` und Medium, für Screenreader ein Radio-Button (gewählt oder nicht gewählt). Nach der Wahl schließt das Menü. Regel für Pfeile: Pfeil nach rechts öffnet eine Seite, Pfeil nach unten wählt direkt hier, Schalter bleiben Schalter (`NcSwitchRow`). **Ausweichregel:** Hat eine Auswahl mehr als etwa 8 Optionen oder brauchen die Optionen erklärende Unterzeilen, öffnet die Zeile stattdessen ein Bottom Sheet mit `NcRadioRow`. Chips bleiben im Terminformular und beim Teilen (TE-16, IM-02), nicht in den Einstellungen.
- **Pille** (`NcPill`): Datum oder Uhrzeit im Formular, mindestens 36 hoch, Radius 8, `fill2`, 16/500, 12 seitlich. Gesperrt bleibt die Fläche, der Text wird `label2`.
- **Felder** (`NcTextField`): Beschriftung 14/500 `label2` darüber (6 Abstand), Feld `group`, Radius 12, mindestens 52 hoch, 16 seitlich, Text 16. Ein Tipp irgendwo auf die Fläche gibt den Fokus. Fokus: 2 `accent` als Ring. Fehler: Ring und Meldung `danger`. Hilfetext darunter 12 `label2`. Deaktiviert: 38 % Deckkraft. Die Beschriftung ist für Screenreader die Beschreibung des Feldes, ein Fehler wird angesagt.
- **Suchfeld** (`NcSearchField`): Pille, 52 hoch, Radius 26, `group`, Lupe links, x rechts solange Text da ist, 16 seitlich.
- **Gruppen:** `group`, Radius 20, 16 seitlich. Zeilen (`NcListRow`) mindestens 56 (zweizeilig 72), 16 seitlich, Icon 24 `label2`, 16 bis zum Text. Trennlinien (1 `sep`) ab der Textspalte (56 vom Gruppenrand) oder ab 16. Personenzeile (`NcPersonRow`): mindestens 72 (im Detail 64), Avatar oder Icon in einer Spalte von 40, Name 16, Zusatz 14 `label2`. Schlüssel-Wert-Zeile (`NcKeyValueRow`): Schlüssel `label2` links, Wert rechts. Passt der Wert nicht daneben, steht er unter dem Schlüssel.
- **Abschnittsüberschrift:** 14/500 `label2`, 24 oben, 8 unten, 32 vom Rand. **Feldbeschriftung** über Chipzeilen und Farbkreisen: 14/500 `label2`, 16 vom Rand, 16 oben, 6 unten. **Großer Titel:** 28/36 Bold (Wurzel der Einstellungen 32/40), 8 unter der Leiste, 16 seitlich. Alle drei sind Überschriften für Screenreader.
- **Hinweisfläche** (`NcNotice`): Radius 12, Text 14/20 `label`, Icon 20 davor, 16 seitlich, 12 innen. Neutral: Info-Icon `label2` auf `fill2`. Warnung: Warn-Icon `warning` auf `warningSoft`. Optional ein Textbutton am Ende.
- **Dialog** (`NcDialog`): `glassSolid`, Radius 28, `el3`, Innenabstand 24 (unten 20). Überschrift 22/28, Text 14/20 `label2`, Inhalt darunter. Buttons als Textbuttons rechts, 8 Abstand. Ab drei Buttons stehen sie untereinander, rechtsbündig. Bei einer Auswahl (`choices`) stehen volle tonale Buttons unter dem Text und "Abbrechen" rechts darunter. Ist der Dialog höher als 86 % des Bildschirms, scrollen Überschrift, Text und Inhalt, die Buttons bleiben. Der Dialog hat ein eigenes Fenster. Zurück und Tippen daneben rufen die Abbrechen-Wirkung auf. Erscheint in 200 ms mit Skalierung 0,9 auf 1, geht in 100 ms.
- **Bottom Sheet** (`NcSheetHost`): im selben Fenster wie der Inhalt, volle Breite, oben Radius 28, deckend `glassSolid`, `el1`, Griff 32 x 4 `outline`, 16 seitlich, höchstens Bildschirmhöhe minus 48, über der Tastatur. Titel (`NcSheetTitle`) 22/28, 8 oben und unten. Es liegt über der Navigationsleiste. Schließen: Ziehen am Griff nach unten (nach einem Drittel der Höhe oder schnellem Wisch), Tippen auf die Abdunklung, Zurück. Öffnet in 300 ms, schließt in 200 ms.
- **Seitenleiste** (`NcDrawerHost`): von links, das Kleinere aus 320 und 86 % der Breite, volle Höhe, Radius rechts 16, `glassSolid`, `el1`. Abdunklung über allem, auch über der Navigationsleiste. Schließen: Tippen auf die Abdunklung, Zurück, Wischen nach links (Regel wie beim Sheet). Kein Öffnen durch Wischen vom Rand. Öffnet in 300 ms.
- **Menü** (`NcDropdownMenu`): Radius 12, `glassSolid`, `el1`, mindestens 200 breit, 8 oben und unten. Zeile mindestens 48, 16 seitlich, Icon 24 `label2` und Text 16, 12 dazwischen. Zerstörend: `danger`. `NcDropdownMenu` hat den Parameter `offset` (Versatz zum Anker, Standard null). Im dunklen Design hat jedes Menü einen Rand von 1 `sep`, weil seine Fläche kaum heller ist als eine Gruppe darunter und der Schatten dort nicht trägt; das gilt für alle Menüs, auch "Mehr" im Detail.
- **Snackbar** (`NcSnackbar`): `inverse`, Text `onInverse` 14, Radius 4, mindestens 48 hoch, 16 seitlich (rechts 8 mit Aktion), `el3`. Aktion ("Rückgängig") 14/600 `inverseAccent`, Trefferfläche 48. Platz und Zeiten: 8.
- **Spinner** (`NcSpinner`): Ring 24 in `fill` mit rotierendem Bogen in `accent` (0,9 s). **Fortschrittsbalken:** 4 hoch, `fill` und `accent`.
- **Avatar** (`NcAvatar(initials, image, seed, size, badge)`): Kreis, Standardgröße 40 (Konto-Karte 48, Kopfzeile 32, Zeilen in Auswahl und Verwaltung 40, Dialog 40, Rückkehr-Zeile 24). Mit **Bild** (eigenes Profilbild aus Nextcloud, KO-12, 256 x 256 quadratisch gespeichert) füllt es den Kreis. Ohne Bild stehen **Initialen** (Schrift in Größe 0,4 x Durchmesser, Gewicht 600) auf einer Farbe aus der **Nextcloud-Palette**: md5 des kleingeschriebenen Namens (`seed`: Anzeigename, sonst Benutzer-ID), die Summe der Hexziffern modulo 18 wählt aus 18 Farben, die aus den Mischreihen Rot (182, 70, 157) nach Gelb (221, 203, 85), Gelb nach Blau (0, 130, 201) und Blau nach Rot mit je 6 Schritten entstehen. Die Schrift ist **weiß oder schwarz nach Kontrast** (bewusste Abweichung von der Nextcloud-App, die immer weiß schreibt), mindestens 4,5:1 (`inkFor`: Weiß, `#1C1C1E` oder Schwarz über `ColorMath.inkFor`). Palette und Wahl sind reine Funktionen. Die Rundung der Palette ist nicht gegen die offizielle App geprüft. Die Initialen sind für TalkBack überall verborgen. Alle Stellen (Kopfzeile, Seitenleiste, Sheet, Verwaltungsseite) nehmen dieselben Buchstaben aus `accountInitials` (erste Buchstaben der ersten zwei Wörter). Mit `badge = true` sitzt rechts unten ein **Häkchen-Abzeichen** (Kreis 18 in `accent`, Häkchen weiß 12, 2 Rand in der Flächenfarbe darunter), es kennzeichnet das aktive Konto. Der Avatar ist **rein dekorativ** (keine eigene Beschreibung), die Bedeutung trägt der Text der Zeile. In Dunkel ändert sich nur die Flächenfarbe hinter dem Rand, nicht das Bild und nicht die Palette. Die Kreise der Teilnehmer und Freigabe-Chips bleiben bei Initialen auf `accentSoft`. **Farbpunkt** (`NcColorDot`): Kreis 16 (im Detail 12).
- **Datums- und Zeitwähler:** Material-Dialoge mit dem Farbschema der Tokens, Zeitwähler mit 24-Stunden-Zifferblatt. Das Datum des Wiederholungsendes lässt keine Tage vor dem Beginn zu.
- **Icons** (`NcIcons`): eigene Strich-Icons als Vektor-Drawables (`nc_ic_*`), 24 x 24, Strichstärke 1,75 (Mehr 3, Kalender 1,9, Häkchen fett 2,4), runde Enden und Ecken, keine Füllung. Eingefärbt wird beim Anzeigen. Der Satz: Zurück, Schließen, Plus, Minus, Mehr, Stift, Löschen, Ort, Termin, Glocke, Wiederholen, Wolke aus, Sync, Häkchen, Einstellungen, Pfeile (rechts, links, unten), Uhr, Text, Warnung, Menü, Suche, Datei, Extern, Darstellung, Herunterladen, Info, Person, Gruppe, Person hinzufügen, Teilen, Kopieren, Brief, Link, Hilfe, Auge, Foto, Kalender.

---

## 6. Bildschirme

### 6.1 Navigation und Schichten

- Drei Tabs in der Navigationsleiste: **Kalender**, **Suche**, **Einstellungen** (AN-16). Die Leiste steht auf den drei Tabs und auf den Unterseiten der Einstellungen. Detail, Formular, Wiederholung, Ort wählen (Karte), Import, Kalender-Einstellungen, Freigaben, Abonnement, Lizenzen, Anmeldung, Warten und die Einrichtungsseite "Fast geschafft" liegen darüber, ohne Navigationsleiste. Die Unterseite "Berechtigungen" der Einstellungen (6.13) steht dagegen mit Navigationsleiste in der Hauptansicht.
- Schichten von unten nach oben: Bildschirm (mit Navigationsleiste), Seitenleiste, Sheet, Snackbar. Der Dialog hat ein eigenes Fenster und liegt oben. Offene Seitenleiste oder Sheet verbergen den Inhalt dahinter für Screenreader und Tastatur.
- Zurück folgt AN-18 in dieser Reihenfolge: Dialog, Sheet, Seitenleiste, Auswahl oder Entwurf, Anmeldeschritt (bricht ab), offener Bildschirm (ein Formular mit Änderungen fragt "Änderungen verwerfen?"), Tagesansicht (zum Monat mit dem Tag ausgewählt), Einstellungen-Unterseite (zur Wurzel, aus dem Konto der Seitenleiste direkt zum Kalender), Tab Suche oder Einstellungen (zum Kalender), sonst geht die App in den Hintergrund.
- Alle Bildschirme sind im Hoch- und im Querformat benutzbar. Ränder des Systems (Statusleiste, Gesten-Bereich, Tastatur) sind berücksichtigt.

### 6.2 Hauptansicht (Tab "Kalender")

Von oben nach unten:

1. **Obere Leiste 56** mit Linie `sep` darunter. Links das Menü-Icon (öffnet die Seitenleiste, Beschreibung "Menü"). Mitte: Titel 18/600, einzeilig, gemessen mit einem `TextMeasurer`: Er steht mittig, solange er neben den Icons passt, sonst so nah an der Mitte, wie die Icons es erlauben. Reicht auch das nicht, schrumpft er von 18 sp bis höchstens 13 sp, dann folgt die Auslassung. In Arbeitswoche und Woche "Dezember 2026 · KW 50" (der Teil "· KW 50" in `label2`, nur bei eingeschalteten Kalenderwochen, ES-03). Reicht die Woche über zwei Monate, "Dez. / Jan. 2027 · KW 1". Im Monat und in der Tagesansicht "Dezember 2026". Rechts: **"Heute"** als Textbutton (48 hoch, 16 seitlich) und dahinter **"+"** (Icon-Button 48 x 48, Plus 24 in `accentInk`, Beschreibung "Termin anlegen", GE-08) und ganz rechts die **Profilbild-Aktion** (KO-07, KO-12): das Profilbild des aktiven Kontos, Bild 32 in einer Trefferfläche 48 x 48, ohne Rahmen. Beschreibung "Konto <Name>. Konten wechseln und verwalten" (englisch "Account <name>. Switch and manage accounts"). Tippen öffnet die Kontenauswahl (6.13a). Ohne Bild stehen Initialen auf der Palettenfarbe (5). Bei großer Systemschrift (Skalierung bis 2,0) wird es eng: der Titel schrumpft zuerst, dann bekommt "Heute" Vorrang vor Titelbreite, notfalls erscheint "Heute" als Symbol statt als Text (Beschreibung bleibt "Heute"). "Heute" ist `accent`, wenn heute nicht zu sehen ist, sonst `label3` und trotzdem antippbar (GE-11).
2. **Umschalter-Zeile 52:** Segmentbutton "Arbeitswoche | Woche | Monat" (AN-01), 16 Rand, 4 oben, 12 unten.
3. **Sync-Hinweis 32**, nur wenn nötig (SY-09), höchstens einer, nach Rang: "Anmeldung abgelehnt - hier tippen zum Anmelden" (Warnung, startet die erneute Anmeldung), "Konflikt - hier tippen zum Lösen" (Warnung, öffnet den Konfliktdialog), "Offline" bzw. "Offline - n Änderungen warten" (Wolke aus), "n Änderungen warten" (Sync-Pfeile, erst wenn die älteste Änderung länger als 60 s wartet oder der letzte Upload scheiterte). Offline und wartend sind neutral. Ein Tipp öffnet die Sync-Details, bei Konflikt oder abgelehnter Anmeldung die jeweilige Aktion.
4. **Inhalt** (6.3 bis 6.5) bis zum unteren Rand. Er läuft unter der durchscheinenden Navigationsleiste durch und ist die Quelle ihrer Unschärfe.
5. **Navigationsleiste.**

Wochenansichten und Tagesliste enden unten an der **gemessenen Höhe der Navigationsleiste plus 8 Innenabstand** (mindestens 72 plus 8 plus Gesten-Bereich des Systems; bei großer Systemschrift ist die Leiste höher und der Abstand wächst mit). So steht 24:00 bzw. der letzte Termin am Ende des Bildlaufs knapp über der Leiste. Der Monat hat unten nur die Navigationsleiste. Die Ansicht beim Start ist die zuletzt gewählte (AN-06), anfangs die Arbeitswoche.

### 6.3 Arbeitswoche und Woche

Fünf bzw. sieben Spalten (AN-02, AN-03), Wochenbeginn nach ES-02.

- **Stundenspalte** links 50 breit: "07:00" in `label2` 12, mittig auf der Linie. Bei heute steht die aktuelle Uhrzeit in `now` (fett) auf der Jetzt-Linie, die Stundenbeschriftung daneben entfällt, wenn sie näher als 14 dran steht (AN-13). 24:00 hat keine Beschriftung.
- **Tageskopf 56:** Wochentag 12/600 `label2` oben, Tageszahl 18 (Normal) in einem Kreis von 36. Heute: Wochentag `accent`, Kreis `accentFill`, Zahl `onAccent`. 1 `sep` darunter. Kein KW im Kopf.
- **Ganztagsleiste** direkt darunter, nur wenn es Ganztagstermine gibt: Balken 18 hoch, 4 Abstand, 4 Rand oben und unten, Radius 4, Titel 12/600, voll gefärbt, alle Reihen sichtbar (AN-12). Mehrtägige Balken laufen über die Tage, an offenen Enden eckig.
- **Zeitachse:** Stundenhöhe 60, per Pinch 14 bis 160 (AN-08), nie kleiner als die 24 Stunden im Fenster. Stundenlinien `grid`, Halbstundenlinien `gridHalf`, Spaltenlinien `grid`. Wochenende in der Woche `fill3` (AN-14). Beim Öffnen steht die aktuelle Uhrzeit bei 40 % der Höhe (AN-07). Unten 80 frei (6.2).
- **Termine** (AN-10, AN-15): voll gefärbt, Radius 6, innen eine Linie von 1 in der Schriftfarbe zu 30 %, außen 1 in `bg`. Titel 12/600 (11 bei schmalem Block), darunter die Uhrzeit 11. Überlappende Termine stehen immer nebeneinander in Spuren (`100 % / Spuren`), nie übereinander. Der Text richtet sich nach dem Block (Innenmaß ohne Innenabstand 2 / 4 / 2 / 5 oben, rechts, unten, links, in einer Spur unter 44 Breite 2 / 1 / 2 / 2): eine Zeile bis 34 Höhe oder bis 20 Breite, vier Zeilen ab 90, sonst zwei. Die Uhrzeit steht nur über 50 Höhe und über 44 Breite. Titel 11 mit engerem Abstand bis 63 Breite. Wörter werden nie mitten im Wort getrennt, ein zu langes Wort endet mit "...". Nur lesbare Termine haben eine Schraffur (1 breit alle 7, 135 Grad, Schriftfarbe zu 18 %). Ein Konflikt zeigt ein Warnsymbol 11 vor dem Titel. Vergangene Termine sind abgeschwächt.
- **Jetzt-Linie** (AN-13): 2 in `now` über die heutige Spalte mit Punkt 8 am linken Rand, über die anderen Spalten 1 in `now` zu 40 %. Sie liegt über den Terminen.
- **Ausgewählter Termin und Entwurf** (7): angehoben mit Schatten, Ring 2 in `bg` plus 1,5 in dunklerer Kalenderfarbe, zwei Ziehpunkte oben und unten mittig (12, weiß, 2 Rand in der Kalenderfarbe, Trefferfläche 44), Zeitpille in der Stundenspalte (`accentFill`, 11/600, 18 hoch). Der Block an seiner alten Stelle bleibt abgeblendet (35 %).
- Leere Wochen zeigen nur das Raster.

### 6.4 Tagesansicht

Vollbild-Liste der Termine eines Tages, ohne Zeitachse (AN-05, AN-19). Sie steht nicht im Umschalter (kein Segment gewählt). Erreichbar durch erneutes Tippen auf den gewählten Tag mit Terminen im Monat (GE-06), im Widget (WI-04) und über die Benachrichtigung "Termin gelöscht" (ER-08). Obere Leiste, Umschalter und Navigationsleiste wie in 6.2.

- **Kopf 56** mit 1 `sep` darunter: links der Zurück-Pfeil (Icon-Button von 4 bis 52, Beschreibung "Zurück zum Monat"), dann der Kreis 36 mit der Tageszahl (ab 56). Heute: `accentFill` mit `onAccent`. An anderen Tagen `dayCircle` mit `dayInk`. Rechts davon ab x = 100 der Wochentag 16/500 (heute `accentInk`) und das Datum "9. Dezember" 14 `label2`, beide einzeilig. Der Text beginnt an derselben Kante wie die Zeilentitel. Der Pfeil führt zum Monat des gezeigten Tages mit diesem Tag ausgewählt.
- **Liste:** scrollbar, 8 oben, unten 80 (6.2). **Zeile:** mindestens 56 hoch, 16 seitlich, 8 oben und unten, 12 zwischen den Teilen, neutral ohne Füllung. Von links: Zeitspalte 56 (Beginn 14/500 `label` über Ende 12 `label2`, bei Ganztag "Ganztägig" 12/500 `label2`), Farbbalken 4 breit über die Zeilenhöhe, Radius 2, dann Titel 16/24 (höchstens zwei Zeilen) und die Unterzeile 14 `label2` (einzeilig).
- **Reihenfolge:** zuerst Ganztägige und Mehrtägige (längere zuerst, dann Beginn, dann Titel), dann, nur wenn es beide Arten gibt, eine Linie (1 `sep`, 4 Abstand, 16 seitlich), dann die Termine mit Uhrzeit nach Beginn, Ende, Titel. Mehrtägige Termine mit Uhrzeit zeigen am ersten Tag "Beginn" mit der Zeit, dazwischen "Ganztägig", am letzten Tag "Ende" mit der Zeit.
- **Unterzeile:** bei eintägigen Terminen der Ort. Bei mehrtägigen der Zeitraum (Datum bzw. Datum und Uhrzeit von Beginn und Ende), dann " · Ort".
- **Jetzt-Markierung** nur an heute, 16 hoch: links die Uhrzeit in der Zeitspalte (12, fett, `now`), daneben eine Linie von 2 in `now` mit Punkt 8. Sie steht vor der ersten Zeile mit Uhrzeit, die nach jetzt beginnt, sonst am Ende. Ohne Termine mit Uhrzeit gibt es sie nicht. Sie wandert mit der Uhr (jede Minute).
- **Vergangen:** nur Titel, Farbbalken und Beginn sind abgeschwächt. **Konflikt:** Warnsymbol 14 `warning` vor dem Titel. Nur lesbare Termine sind in der Liste nicht gekennzeichnet (offen, siehe `PROJEKTSTAND.md` Abschnitt 5).
- **Leerer Tag:** "Keine Termine an diesem Tag." (14 `label2`).
- **Bedienung:** Tippen auf eine Zeile öffnet das Detail (GE-04). Wischen zur Seite wechselt den Tag (GE-10). "Heute" springt zu heute und scrollt dort zur Jetzt-Markierung (GE-11). Keine Termin-Gesten: kein langes Drücken, kein Ziehen, kein Pinch, kein Doppeltippen. Neue Termine nur über "+" (GE-08).
- **Erste Position:** andere Tage oben. Heute so, dass die Markierung etwa 72 unter dem oberen Rand steht, wenn sie sonst nicht zu sehen wäre.

### 6.5 Monat

- Wochentage 28 hoch, 11/500 `label2`. Links die KW-Spalte 28 breit ("KW", Zahlen 11 `label3`), nur bei ES-03.
- Raster mit Linien `grid`, 4 bis 6 Zeilen. Tageszahl 12/500 in einem Kreis von 24, oben mittig, 4 unter der Linie. Heute: Kreis `accentFill`, Zahl `onAccent`. Gewählter Tag: Kreis `dayCircle`, Zahl `dayInk`, Gewicht 600, ohne Rand, Ring, Schatten, Zelltönung (GE-05). Heute bleibt gefüllt, auch wenn gewählt. Tage anderer Monate: Zahl `label3`, ihre Balken zu 50 % abgeblendet. Beim Ziehen über mehrere Tage sind die Zellen in `accentSoft` getönt (GE-07).
- **Balken** (AN-04): 16 hoch, 2 Abstand, Radius 4, 1 Rand zur Zelle, 4 Textrand, Titel 11/600, voll gefärbt, ab 30 unter der Zellenoberkante. Alle Termine gleich, längere und Ganztägige zuerst. Ein Konflikt zeigt ein Warnsymbol 11. Was nicht passt, zählt "+N" (11/600 `label2`). Niedrigere Zeilen (Querformat) haben keine Balken, nur "+N" mit der Zahl aller Termine des Tages, rechts in der Zeile der Tageszahl.
- Text und Zahlen haben feste Größen und folgen der Systemschrift nicht, damit sie in Kreis und Balken passen. Screenreader und Tagesansicht folgen ihr.
- Einzelne Termine sind im Monat nicht antippbar. Bedienung: 7.

### 6.6 Seitenleiste

Öffnet nur über das Menü-Icon (KA-07). Inhalt als Android-Liste, ohne Karten, von oben:

1. **Kontokopf:** 24 oben, 28 seitlich, Avatar 40 (Profilbild, sonst Initialen auf der Palettenfarbe, 5), Name 16/600 und Server 14 `label2`. Er zeigt immer das aktive Konto (KO-07), ohne eigene Bedienung für den Wechsel in der Seitenleiste selbst. Tippen schließt die Seitenleiste und öffnet die Kontenauswahl (6.13a), Beschreibung "Konto <Name>. Konten wechseln und verwalten". Darunter 1 `sep` mit 28 Rand.
2. **Gruppen** "Eigene Kalender", "Geteilt", "Abonnements" (nur vorhandene): Überschrift 14/500 `label2` (16 oben, 8 unten, 28 seitlich), darunter je Kalender eine Zeile von mindestens 56: **[Farbpunkt 16][Name][Stift][Schalter]**. Punkt 28 vom Rand, nur Anzeige (mit Kontur bei hellen Farben). Name 16 ab 60, höchstens zwei Zeilen, darunter bei Bedarf "nur lesen" oder "Abonnement" (12 `label2`). Stift (Icon-Button, "Einstellungen von <Name> öffnen") öffnet die Kalender-Einstellungen, auch bei geteilten, nur lesbaren und Abo-Kalendern. Schalter zeigt die Sichtbarkeit (KA-02). **Tippen auf die Zeile schaltet die Sichtbarkeit.** Ein Schalter-Knoten für Screenreader: "<Name> anzeigen, <Hinweis>", der Stift getrennt.
3. 16 Luft, Linie 1 `sep` (28 Rand), 8 Luft.
4. **Einträge** (mindestens 56, 28 seitlich, Icon 24 `label2`, Text 14/500): "Neuer Kalender", "Abonnement hinzufügen", ".ics-Datei importieren" (öffnet die Dateiauswahl, IM-05).

Die Seitenleiste schließt vor dem Öffnen eines Bildschirms.

### 6.7 Aufbau der Unterbildschirme

- **Ansicht-Bildschirme** (Detail, Einstellungen, Kalender-Einstellungen, Freigaben, Lizenzen): obere Leiste 56 mit Zurück-Pfeil links und Aktionen rechts, ohne Titel in der Leiste. Großer Titel im Inhalt (28/36 Bold, Wurzel der Einstellungen 32/40 ohne Zurück). Der Inhalt scrollt unter der durchscheinenden Leiste durch, die Leiste ist bis dahin deckend.
- **Bearbeiten-Bildschirme** (Formular, Wiederholung, Neuer Kalender, Neues Abonnement, Teilnehmer hinzufügen, Termine importieren): Leiste mit Schließen-x links (bei der Wiederholung und dem Teilen Zurück-Pfeil), Titel 22/500 links daneben, rechts der gefüllte Button ("Speichern", "Fertig", "Anlegen", "Hinzufügen", "Importieren"). Kein großer Titel im Inhalt.
- **Fußleiste** wo vorgesehen (Detail, Kalender-Einstellungen, Berechtigungen).
- Alle haben einen Innenabstand unten von Gesten-Bereich plus 24 bis 32.

### 6.8 Termin-Detail

Leiste: Zurück-Pfeil. Rechts der Stift "Bearbeiten" (`accentInk`, nur wenn der Kalender beschreibbar ist und der Termin keine Einladung, TN-04) und das Menü "Mehr" (drei Punkte) mit "Duplizieren" (Kopieren-Icon, öffnet das Formular "Neuer Termin" mit allen Angaben, TE-09) und "Teilen" (Teilen-Icon, TE-10). "Teilen" öffnet ein Sheet "Termin teilen" mit "Als .ics-Datei" und "Als Text", danach das Teilen-Menü von Android. Darunter, scrollbar:

1. **Farbstreifen 4** über die volle Breite in Termin- bzw. Kalenderfarbe.
2. **Titel** 28/36 Bold, 16 oben ("(Ohne Titel)" wenn leer).
3. **Hinweisflächen:** "Dieser Kalender ist nur lesbar." (neutral). "Einladung - nur lesbar." bzw. "Einladung von <Name> - nur lesbar." Konflikt: "Konflikt mit der Server-Version." mit dem Textbutton "Lösen" (Warnung). Abgelehnt: "Nicht hochgeladen - der Server hat die Änderung abgelehnt." mit "Sync-Details" (Warnung).
4. **Einladung** (wenn man eingeladen ist und antworten kann, TN-03): Gruppe mit "Einladung von <Name>" 14 `label2` und dem Segmentbutton "Zusagen | Vielleicht | Absagen" über die volle Breite, die eigene Antwort gewählt. Bei einer Serie "Die Antwort gilt für alle Termine der Serie." Danach die Snackbar "Antwort gesendet" bzw. "Antwort wird gesendet, sobald der Server erreichbar ist".
5. **Gruppe:** Uhr: Zeit (Zeile 1 `label`, darunter bei Bedarf Zeile 2 14 `label2`, "Ganztägig", "Ganztägig, 3 Tage", "bis ..."), Wiederholung (Zusammenfassung oder "Benutzerdefiniert" mit "Regel aus einer anderen App - bleibt unverändert."), Kalender (Farbpunkt 12, Name, darunter "Eigener Kalender", "Mit dir geteilt", "Gruppenkalender" oder "Abonnement", bei nur lesbar mit Zusatz "- nur lesen"; "Kalender nicht verfügbar" wenn unbekannt), Ort (Icon Ort, Text auswählbar, ohne Karten-Knopf; die Karte gibt es nur im Formular, 6.20), Sichtbarkeit nur wenn nicht öffentlich ("Nur belegt anzeigen" oder "Privat"). Zeilen mindestens 56, 16 seitlich.
6. **"Teilnehmer"** (TN-02): Gruppe, Zeilen 64: Avatar 40, Name 16, E-Mail 14 `label2`, rechts der Status mit Icon 20 und Text 14: "Zugesagt" (Häkchen, `positive`), "Abgesagt" (x, `danger`), "Vielleicht" (Fragezeichen, `warning`), "Offen" (Uhr, `label3`). Der Organisator trägt "· Organisator", man selbst "(du)".
7. **"Erinnerungen":** Gruppe, je Erinnerung eine Zeile mit Glocke, z. B. "15 Minuten vorher", "Am Vortag um 18:00 Uhr". Ohne: "Keine Erinnerung".
8. **"Beschreibung":** Gruppe, Text 16/24, auswählbar. Nur wenn vorhanden.
9. **Fußleiste** mit "Termin löschen" (Rahmen-Button `danger`, Papierkorb 20, volle Breite, TE-08). Fehlt bei nur lesbaren Kalendern und Einladungen.

Ist der Termin weg, steht "Termin nicht gefunden." Vor Ändern und Löschen einer Serie fragt ein Dialog (7, WH-05): "Was soll geändert werden?" bzw. "Was soll gelöscht werden?" mit "Nur dieser Termin", "Dieser und alle folgenden", "Alle Termine" und "Abbrechen". Einzeltermine fragen vor dem Löschen "Termin löschen?" mit dem Text "<Titel>" wird gelöscht." und "Abbrechen", "Löschen". Danach die Snackbar "Termin gelöscht" mit "Rückgängig".

### 6.9 Formular (Vollbild)

Leiste: x, "Neuer Termin" bzw. "Termin bearbeiten" (22/500), "Speichern" (deaktiviert, solange das Formular lädt oder speichert). Der Inhalt rückt über die Tastatur. Felder von oben, 16 Abstand:

1. **Titel:** Feld mit Platzhalter "Titel" (keine Beschriftung darüber).
2. **"Kalender":** Beschriftung und Chipzeile, nur beschreibbare Kalender, der gewählte in seiner Farbe. Bei "Nur dieser Termin" einer Serie gesperrt (38 %) mit dem Hinweis "Bei einem einzelnen Serientermin nicht änderbar". Ohne beschreibbaren Kalender: "Kein beschreibbarer Kalender vorhanden."
3. **Gruppe:** "Ganztägig" mit Schalter, "Beginn" und "Ende" je mit Datumspille und (bei Terminen mit Uhrzeit) Zeitpille, 8 Abstand. Fehler darunter in `danger` 12: "Das Ende liegt vor dem Beginn." bzw. "Das Ende muss nach dem Beginn liegen." Das Datum ist gesperrt, wenn es sich bei dieser Wiederholung nicht für alle Termine ändern lässt (Hinweis darunter). Die Pillen öffnen die Material-Wähler.
4. **"Wiederholung":** Feld mit der Zusammenfassung ("Keine Wiederholung", "Jede Woche am Montag") und Pfeil, öffnet 6.10. Bei einem einzelnen Serientermin gesperrt, nur ein Hinweis. Eine Regel aus einer anderen App heißt "Benutzerdefiniert" und bleibt unverändert. Wer die Wiederholung entfernt, sieht den Warnhinweis "Geänderte Einzeltermine dieser Serie gehen dabei verloren."
5. **"Erinnerungen":** Eingabe-Chips (x entfernt, Beschreibung "Erinnerung entfernen") und der Chip "Erinnerung" mit Plus. Er öffnet ein Sheet "Erinnerung hinzufügen" mit einer Zeile (56) je noch nicht eingetragener Vorgabe (nur Vorgaben passend zu Termin mit Uhrzeit bzw. Ganztag), sonst "Alle Vorgaben sind schon eingetragen." In geteilten Kalendern steht darunter "In geteilten Kalendern gelten Erinnerungen für alle Nutzer." (ER-11).
6. **"Ort":** Feld mit dem Karten-Knopf rechts im Feld (Kreis 40 `fill2` mit Icon "Ort", Beschreibung "Ort auf der Karte wählen", immer aktiv). Er öffnet den Bildschirm "Ort wählen" (6.20). Beim Tippen erscheinen darunter Ortsvorschläge (TE-04): Fläche mit Radius 12, `glassSolid`, `el1`, höchstens 5 Zeilen à 48, Uhr-Icon 20 `label3` und der Ort 16 mit fett hervorgehobenem Treffer. Tippen übernimmt den Ort. Die Karte öffnet sich nie von selbst, nur auf Tippen des Knopfs (TE-03).
7. **"Teilnehmer"** (TN-01): Eingabe-Chips mit Avatar 24 und Name, Chip "Teilnehmer" mit Plus öffnet 6.11. Bei externen Adressen steht darunter 12 `warning`: "Externe Teilnehmer können nicht antworten - dein Server ist von außen nicht erreichbar." Das Formular scrollt so, dass der Hinweis sichtbar ist. Nur in eigenen Kalendern.
8. **"Farbe"** (TE-05): Chipzeile mit "Kalenderfarbe" (Auswahl-Chip) und den acht Farbkreisen 32 (2.3), der gewählte mit Ring 2 in `label`. Namen für Screenreader: Blau, Grün, Orange, Violett, Pink, Petrol, Braun, Grau.
9. **"Sichtbarkeit"** (TE-06): Auswahl-Chips "Öffentlich", "Nur belegt", "Privat". Nur in eigenen Kalendern.
10. **"Beschreibung":** mehrzeiliges Feld, mindestens 120 hoch.

Zurück oder x bei Änderungen: Dialog "Änderungen verwerfen?" - "Der Termin wurde noch nicht gespeichert." mit "Weiter bearbeiten" und "Verwerfen". Nach dem Speichern die Snackbar "Termin gespeichert" bzw. "Termin geändert" (mit "Rückgängig"), in einen ausgeblendeten Kalender "Gespeichert, aber der Kalender ist ausgeblendet".

### 6.10 Wiederholung (Vollbild)

Leiste: Zurück-Pfeil, "Wiederholung", "Fertig". Von oben:

1. **"Wiederholen":** Auswahl-Chips Nie, Täglich, Wöchentlich, Monatlich, Jährlich. Bei einer fremden Regel steht eine Hinweisfläche ("Regel aus einer anderen App - bleibt unverändert, bis du eine neue wählst.") und kein Chip ist gewählt.
2. **"Intervall":** Gruppe "Jede Woche", "Alle 2 Wochen" mit dem Zähler: Kapsel `fill2` mit zwei Knöpfen (48 breit, Minus und Plus, halten wiederholt nach 400 ms alle 100 ms) und dem Wert dazwischen. Das Wort vor dem Zähler heißt bei 1 "Jeden", "Jede", "Jedes", sonst "Alle".
3. **Wöchentlich:** sieben Wochentagskreise (Mo bis So), bis 40 breit, 48 hoch, gewählt `accentFill`. Die Zeile passt auch auf 320 breit.
4. **Monatlich:** Gruppe mit Radio-Zeilen "Am 9. des Monats", "Am zweiten Mittwoch", gegebenenfalls "Am letzten Mittwoch". **Jährlich:** Hinweis "Jedes Jahr am 9. Dezember."
5. **"Ende":** Gruppe mit Radio-Zeilen "Nie", "Am [Datumspille]", "Nach [Zähler, Standard 10] Terminen". Datum und Anzahl stehen immer da. Wer die Pille oder den Zähler anfasst, wählt die Zeile.
6. **Zusammenfassung** als Gruppe mit dem Satz ("Jede Woche am Montag und Mittwoch, bis 31. Dezember 2026").

### 6.11 Teilnehmer hinzufügen und Einladungen

Vollbild "Teilnehmer hinzufügen" mit "Fertig": Suchfeld "Name oder E-Mail-Adresse", darunter die gewählten Teilnehmer als Eingabe-Chips. Sieht die Eingabe wie eine Adresse aus, steht oben die Zeile "E-Mail-Adresse hinzufügen: <Adresse>". Dann die Abschnitte "Nextcloud-Nutzer" und "Kontakte" (Beschriftung 14/500, Zeilen 72 ohne Gruppenfläche: Avatar 40, Name, Adresse). Zustände: "Mindestens zwei Zeichen eingeben.", "Suche läuft …", "Keine Treffer", offline "Suche braucht eine Verbindung zum Server. E-Mail-Adressen kannst du trotzdem eingeben." und bei einem Fehler die Warnung "Die Suche hat nicht geklappt. E-Mail-Adressen kannst du trotzdem eingeben." Zurück schließt den Dialog.

Einladungen: Antwort im Detail (6.8), Status der Teilnehmer ebenfalls. Eingeladene Termine sind nur lesbar (TN-04).

### 6.12 Suche (Tab)

Kein Leistentitel. Oben das Suchfeld (Pille, 52, Platzhalter "Termine suchen", Beschreibung "Suche", Tastatur-Aktion Suchen). Darunter:

- Weniger als zwei Zeichen: "Mindestens zwei Zeichen eingeben." (14 `label2`).
- Keine Treffer: "Keine Treffer für "<Eingabe>"."
- Treffer nach Tag gruppiert (alle Termine, auch vergangene, in Titel, Ort und Beschreibung, nach Datum sortiert): Datumsüberschrift 14/500 `label2` ("Mittwoch, 9. Dezember 2026", 16 oben, 4 unten), Zeilen mindestens 72 mit Farbbalken 4 x 40 links (Radius 2), Titel 16, darunter Zeit ("09:00 - 10:00" bzw. "Ganztägig") und Ort 14 `label2`. Vergangene Treffer sind abgeschwächt. Liegt ein Treffer außerhalb des gespeicherten Zeitraums, steht dazu "Serie oder Termin außerhalb des gespeicherten Zeitraums". Gibt es mehr Treffer: "Weitere Treffer - Suche verfeinern". Tippen öffnet das Detail (SU-02).
- Eine neue Eingabe scrollt zum ersten kommenden Treffer. Beim Zurück aus dem Detail bleibt die Position. Unten Platz für die Navigationsleiste plus 16.

### 6.13 Einstellungen (Tab)

Alle Seiten sind Ansicht-Bildschirme mit der Navigationsleiste (Zurück-Pfeil links, außer in der Wurzel).

**Wurzel** (ES-01): "Einstellungen" 32/40 Bold, die Konto-Karte (Gruppe, mindestens 72: Avatar 48 mit Profilbild, Name 18/600, Server 14 `label2`, Pfeil, öffnet "Konten verwalten"; zeigt das aktive Konto). Die Wurzelzeile zur Konten-Seite darf weiter "Konten" heißen. Dann "Allgemein" (Darstellung, Kalender, Erinnerungen), "Synchronisation" (Synchronisation), eine eigene Gruppe "Berechtigungen" (Berechtigungen) und "App" (Updates, Über die App). Zeilen mindestens 72 mit Icon 20 in einem Kreis 40 (`accentSoft`, `accentInk`), Titel 16, aktuellem Wert 14 `label2` und Pfeil 20 `label3`. Der Wert der Zeile "Berechtigungen" ist "Alles erlaubt" oder, in `danger`, "Benachrichtigungen nicht erlaubt", "Genaue Alarme nicht erlaubt" bzw. "Zwei Berechtigungen fehlen". Die Zeilen der Wurzel öffnen Seiten (Pfeil nach rechts).

| Seite | Inhalt |
|---|---|
| Konten | Seite "Konten verwalten" (KO-07, KO-10, KO-12; die Wurzelzeile heißt weiter "Konten"). Oben bei Bedarf Hinweisflächen: ist beim aktiven Konto die Anmeldung abgelehnt, eine Warnfläche "Die Anmeldung wurde vom Server abgelehnt." mit "Erneut anmelden"; scheitert das Entfernen eines Kontos, eine Meldung mit "Erneut versuchen". Darunter **eine Gruppe mit allen Konten** (das aktive Konto zuerst, die übrigen nach Schlüssel geordnet, also stabil; Entscheidung bei der Umsetzung von AP-47): je Konto eine Zeile von mindestens 72 mit Avatar 40 (Profilbild oder Initialen, 5), beim aktiven Konto mit dem Häkchen-Abzeichen 18 in `accent` unten rechts am Avatar, Name 16/600, "Benutzer@Server" 14 `label2` und, bei abgelaufener Anmeldung, "Anmeldung abgelaufen" in `danger`. **Tippen auf eine nicht aktive Zeile wechselt das Konto** (D1: kurzer App-Neustart): ein Vollbild-Overlay mit Spinner und "Wechsle zu <Name> ..." deckt den Neustart ab (es liegt an der Wurzel der App und gilt auch für den Wechsel aus der Kontenauswahl, 6.13a), die Zeilen sind währenddessen gesperrt. Die Zeile des aktiven Kontos ist nicht antippbar (nur ihr Menü). Am Zeilenende ein **Menü-Button** (40 dp, Trefferfläche 48, "Weitere Optionen für <Name>") mit den Einträgen "Zu diesem Konto wechseln" (nicht beim aktiven Konto) und "Konto entfernen" (`danger`, KO-06, KO-10). Das Entfernen eines Kontos zeigt "Entferne Konto ..." als Spinner in dessen Zeile, die Zeile ist währenddessen gesperrt. Dialog **"Konto entfernen?"**: oben der Kontokopf (Avatar 40, Name 16/600, "Benutzer@Server" 14 `label2`), darunter "Beim Entfernen werden alle lokalen Daten des Kontos gelöscht, auch wartende Änderungen." mit fetter Warnung "Achtung: n Änderungen wurden noch nicht hochgeladen und gehen beim Entfernen verloren." (auch Konflikte und abgelehnte), Buttons "Abbrechen", "Entfernen" (`danger`). Dieselbe Warnung und derselbe Dialog gelten für jedes Konto, mit dessen Daten und dessen wartenden Änderungen. Es gibt keine Löschung des Kontos in Nextcloud. Als letzte Zeile "Konto hinzufügen" mit dem Icon `PersonAdd` in einem Kreis 40 (`accentSoft`, `accentInk`, Pfeil 20 `label3`), die in die Einrichtung im Hinzufügen-Modus führt (6.19). Fußnote 12 `label2`: "Erinnerungen, Benachrichtigungen und Widgets gelten nur für das aktive Konto." Entfallen sind die Kopfzeile "Aktives Konto", die Wertegruppe "Server" und "Benutzer" und der große rote Knopf "Abmelden". Kam man aus der Kontenauswahl ("Konten verwalten", 6.13a), führt Zurück in den Kalender, sonst zur Wurzel der Einstellungen. Der Avatar ist rein dekorativ, die Zeile ist für TalkBack ein einziger Knoten ("<Name>, <Benutzer@Server>[, Aktives Konto][, Anmeldung abgelaufen]", Aktion "Zu <Name> wechseln" bei nicht aktiven Konten), das Menü ein eigener. Das Overlay "Wechsle zu <Name> ..." gibt es nur beim Wechseln, beim Hinzufügen nicht. Alle Einstellungen außer denen zum Konto selbst (Design, Wochenbeginn, Standarddauer, Standarderinnerungen, Sync-Intervall) gelten für alle Konten (D3) |
| Darstellung | Auswahlzeile "Design": System, Hell, Dunkel (DA-02). Danach die Auswahlzeile "Akzentfarbe" (`NcSelectRow`, DA-07): Nextcloud (Standard), Hintergrundbild, Standard (Blau) (so lauten die Optionen im Menü), mit dem gewählten Wert als zweiter Zeile. Ein Wechsel färbt App und Widgets sofort um (2.2). Zeile "Sprache" mit Extern-Icon, öffnet die Spracheinstellung des Geräts (DA-04) |
| Kalender | Auswahlzeile "Wochenbeginn": Montag, Samstag, Sonntag. Schalter "Kalenderwochen anzeigen". Auswahlzeile "Standarddauer": 15, 30, 45, 60, 90, 120 ("60 Min.") |
| Erinnerungen | Gruppenüberschrift "Standard für neue Termine", darunter die Auswahlzeilen "Termine mit Uhrzeit" (Keine, Zu Beginn, 5, 10, 15, 30 Minuten vorher, 1 Stunde vorher, 1 Tag vorher) und "Ganztägige Termine" (Keine, Am selben Tag um 9 Uhr, Am Vortag um 9 Uhr, Am Vortag um 18 Uhr). Keine Berechtigungszeilen mehr. Fehlt eine Berechtigung, steht oben eine Warnfläche (`NcNotice`) mit dem Textbutton "Berechtigungen", der die Seite "Berechtigungen" öffnet (Zurück führt von dort zur Wurzel der Einstellungen, AN-18) |
| Berechtigungen | Eigene Seite (ER-07), erreichbar über die Gruppe "Berechtigungen" der Wurzel. Zwei Zeilen "Benachrichtigungen" und "Genaue Alarme" im selben Aufbau wie in der Einrichtung (6.19): "Erlaubt" (`positive`) oder Status "Noch nicht erlaubt" in `danger` und der gefüllte Knopf "Erlauben" mit Extern-Icon, die ganze Zeile tippbar |
| Synchronisation | Wertegruppe: "Letzter Sync", "Wartende Änderungen", "Konflikte" (nur wenn welche da sind), "Fehler", "Letzter Lauf" (nach einem Lauf, z. B. "Erfolgreich, 2 hochgeladen, 5 geladen"). "Hinweise" (einmalige Hinweise des Syncs mit "OK", bleiben bis zur Bestätigung). "Abgelehnte Änderungen": je Termin Titel, Zeit, Kalender und "Erneut versuchen", "Server-Version übernehmen" (Dialog "Server-Version übernehmen?") bzw. "Vom Gerät entfernen". Auswahlzeile "Intervall" (an derselben Stelle wie zuvor): Alle 15 Minuten, Jede Stunde, Nur manuell. Tonaler breiter Button "Jetzt synchronisieren" ("Synchronisiere ..." während des Laufs) |
| Updates | Wertegruppe "Installierte Version", "Letzte Prüfung"; "Nach Updates suchen". Zustände: nicht eingerichtet (Text, Button gedimmt), Suche (Spinnerzeile), "Du nutzt die neueste Version.", "Update verfügbar" mit Version, Größe und "Aktualisieren", Download mit Prozent und Balken, "Erlaubnis nötig" mit Erklärung und "Einstellung öffnen", Installation, Fehlertexte (neutral bei Betriebsfällen, Warnung bei Defekten) |
| Über die App | Wertegruppe "Version", "Build", "Commit" (nur bekannt), "Lizenz" GPLv3, der Hinweis "Inoffizielle App für Nextcloud. Nextcloud ist eine Marke der Nextcloud GmbH. ...", die Zeile "Open-Source-Lizenzen" |
| Open-Source-Lizenzen | Liste: "Diese App" (GPLv3), dann "Bibliotheken" nach Name mit Lizenz, zuletzt der Abschnitt "Kartendaten und Dienste" (TE-03): eine Gruppe mit vier Zeilen ohne Tippen, je Titel und Untertitel: "OpenStreetMap-Mitwirkende" (Kartendaten und Adressen, Open Database License (ODbL) 1.0), "Nominatim" (Ortssuche und Adressen, nominatim.openstreetmap.org), "OpenFreeMap" (Kartenkacheln und Kartenstil, tiles.openfreemap.org), "OpenMapTiles" (Schema der Kartenkacheln); darunter ein Satz in `bodySmall` `label2` als Offenlegung: "Nur solange die Karte offen ist: Suchtext und Kartenposition gehen an Nominatim (OpenStreetMap), Kartenkacheln kommen von OpenFreeMap. Keine anderen Termindaten." (sonst gibt es keinen Hinweis auf der Karte selbst). Tippen auf eine Bibliothek öffnet die Lizenz: Name als großer Titel, Wertegruppe "Lizenz", "Projekt", darunter der Lizenztext als Absätze 14/20 |

Optionen sind Auswahlzeilen mit Menü (`NcSelectRow`, 5), Schalter sind Gruppenzeilen, Werte sind Gruppen mit Schlüssel links und Wert rechts. Chips kommen in den Einstellungen nicht vor.

### 6.13a Kontenauswahl (Sheet)

Bottom Sheet (`AppSheet` im `NcSheetHost`, Haze, Ziehen zum Schließen, `NcSheetTitle` "Konten", englisch "Accounts"; Entscheidung D-A1 vom 15.12.2026: Sheet, kein Dialog). Geöffnet von der Profilbild-Aktion der Kopfzeile (6.2) und vom Kontokopf der Seitenleiste (6.6). Beim Öffnen stößt die App eine (durch die Frist von 1 Stunde begrenzte) Aktualisierung der Profilbilder an (KO-12). Von oben:

1. **Karte des aktiven Kontos**, mindestens 72: Avatar 48, Name 16/600, "Benutzer@Server" 14 `label2`, am Ende ein Häkchen-Kreis 24 in `accent` (dekorativ). Tippen schließt das Sheet. Ist die Anmeldung abgelaufen (KO-04): zusätzlich "Anmeldung abgelaufen" in `danger` und ein tonaler Knopf "Erneut anmelden" (startet die erneute Anmeldung, 6.19). TalkBack: ein Knoten "Aktives Konto: <Name>, <Benutzer@Server>[, Anmeldung abgelaufen]".
2. **Trennlinie** 1 `sep`.
3. **Weitere Konten**, je Zeile mindestens 72: Avatar 40, Name 16/600, "Benutzer@Server" 14 `label2`, bei abgelaufener Anmeldung "Anmeldung abgelaufen" in `danger`. **Ein Tipp wechselt das Konto** (kurzer App-Neustart mit dem Overlay "Wechsle zu <Name> ...", 6.13), kein Menü in der Zeile. TalkBack: ein Knoten mit der Klick-Beschreibung "Zu <Name> wechseln".
4. **"Konto hinzufügen"** (Icon `PersonAdd` in einem Kreis 40 in `accentSoft`): startet die Einrichtung im Hinzufügen-Modus (KO-08, 6.19).
5. **"Konten verwalten"** (Icon Einstellungen): schließt das Sheet und öffnet Einstellungen > Konten verwalten (6.13). Zurück führt von dort in den Kalender.

Während ein Wechsel oder Hinzufügen läuft, sind die Zeilen gedimmt und gesperrt. Das Overlay "Wechsle zu <Name> ..." liegt an der Wurzel der App und verdeckt das Sheet. Zurück oder Tippen auf die Abdunklung schließt das Sheet. Es gibt keinen Online-Status (D-A3).

### 6.14 Kalender-Einstellungen

Aus dem Stift der Seitenleiste (KA-08). Ansicht-Bildschirm, großer Titel ist der Kalendername. Am Ende des Titels dreht ein kleiner Spinner, solange gespeichert wird ("Wird gespeichert …", kein Sprung im Layout).

- **Eigener Kalender:** Feld "Name" (wird beim Verlassen gespeichert), "Farbe" (Farbkreise 36 in Reihen, KA-03, dann der Kreis "Eigene Farbe"), Gruppe mit Schalter "Anzeigen" (KA-02), Abschnitt "Freigaben" mit der Zeile "Personen und Gruppen" und Pfeil (6.16), Fußleiste "Kalender löschen" (Rahmen-Button `danger`, KA-05). Der Dialog "Kalender löschen?" sagt: "Alle Termine in „<Name>“ werden gelöscht, auch für alle, mit denen der Kalender geteilt ist." und, wenn nötig, "n nicht hochgeladene Änderungen gehen verloren." Buttons "Abbrechen", "Löschen" (`danger`). Danach die Snackbar "Kalender gelöscht".
- **Geteilter oder Gruppenkalender:** der Name als Text, darunter "Geteilt von <Name>" bzw. "Geteilt" und "Nur lesen" oder "Lesen und schreiben". Farbe (gilt je Nutzer), Schalter "Anzeigen", Schalter "Bei Änderungen durch andere benachrichtigen" (ER-08, Standard aus, nur auf diesem Gerät). Kein Umbenennen, kein Löschen.
- **Abonnement** (FR-04): "Abonnement" und die Adresse als Text (14 `label2`, umbrechend), "Zuletzt aktualisiert am 9. Dezember 2026, 14:05" bzw. "Noch nicht aktualisiert", Farbe, Schalter "Anzeigen", Fußleiste "Abonnement entfernen" (Dialog "Abonnement entfernen?": "„<Name>“ wird auch in Nextcloud entfernt."). Liefert der Server die Termine gerade nicht, steht eine Warnfläche "Der Server liefert die Termine gerade nicht. Gespeicherte Termine bleiben erhalten."
- **Systemkalender** (z. B. Geburtstage): "Nur lesen. Diesen Kalender verwaltet Nextcloud selbst." Kein Farbabschnitt.
- Der Abschnitt "Farbe" fehlt, wo der Server die Farbe nicht ändern lässt. Jede Wahl geht an den Server (KA-03).
- **Eigene Farbe:** Dialog mit einer Vorschau ("Termin", Schrift automatisch), Reglern "Farbton" (0 bis 360 Grad), "Sättigung" und "Helligkeit" (Prozent), dem Hex-Feld "Hex-Wert" (`#RRGGBB`, Fehler "Format #RRGGBB") und "Abbrechen", "OK" (nur bei gültiger Farbe). Der Kreis "Eigene Farbe" zeigt die Farbe mit Auswahlring, wenn die Serverfarbe keine Palettenfarbe ist, sonst einen Farbverlauf mit Plus.
- **Fehler** vom Server (KA-06) erscheinen als Dialog mit "OK": "Keine Verbindung" ("Server nicht erreichbar (Heimnetz oder VPN?)."), "Nicht erlaubt", "Kalender nicht gefunden", "Das hat nicht geklappt", "Sync läuft gerade". Nur Anzeigen geht offline.

### 6.15 Neuer Kalender und Neues Abonnement

Beides sind Bearbeiten-Bildschirme.

- **"Neuer Kalender"** mit "Anlegen" (deaktiviert bei leerem Namen oder während der Anfrage): Feld "Name" (Platzhalter "z. B. Familie"), "Farbe" (Farbkreise 36 und "Eigene Farbe"). Danach die Snackbar "Kalender angelegt".
- **"Neues Abonnement"** (Aufruf: "Abonnement hinzufügen" in der Seitenleiste) mit "Hinzufügen": Feld "Adresse" (Platzhalter "https- oder webcal-Adresse der ICS-Datei", Fehler "Bitte eine https- oder webcal-Adresse angeben."), Feld "Name" (wird aus der Adresse vorbelegt, solange der Nutzer keinen eigenen Namen schreibt), "Farbe". Danach die Snackbar "Abonnement hinzugefügt".
- Während die Anfrage läuft, zeigt eine Zeile den Spinner, die Felder sind gesperrt.

### 6.16 Freigaben

- **"Freigaben"** (FR-01, FR-02, aus 6.14): großer Titel, darunter der Kalendername. Tonaler breiter Button "Person oder Gruppe hinzufügen" (mit Person-plus-Icon). Gruppe mit Zeilen 72: Avatar 40 (Gruppen mit Gruppen-Icon), Name 16, darunter "Nutzer" bzw. "Gruppe" 14 `label2`, rechts der Rechte-Chip "Nur lesen" bzw. "Lesen und schreiben" mit Pfeil. Anders angelegte Freigaben: "Anders geteilt - im Webkalender verwalten". Leer: "Noch mit niemandem geteilt." Bei einem Lesefehler eine Warnfläche mit "Erneut versuchen".
- **Sheet** des Chips ("Berechtigung"): Radio-Zeilen "Nur lesen", "Lesen und schreiben" und "Freigabe entfernen" in `danger`.
- **"Teilen mit":** Zurück-Pfeil, Suchfeld "Name von Person oder Gruppe", Zeilen 72 (Avatar, Name, "Nutzer"/"Gruppe", Adresse), Tippen teilt mit "Nur lesen" und zeigt die Snackbar "Mit <Name> geteilt" (oder "Mit <Name> konnte nicht geteilt werden"). Hinweise: "Mindestens zwei Zeichen eingeben.", "Wird gesucht …", "Niemand gefunden." und die Fehlertexte aus KA-06.

### 6.17 Konfliktdialog

Breiter Dialog (Bildschirm minus 24, SY-08). Aufruf: Tipp auf den Sync-Hinweis oder "Lösen" im Detail. Überschrift "Konflikt" bzw. "Konflikt 1 von 2". Darunter ein Satz: "Der Termin wurde auch auf dem Server geändert. Welche Version soll gelten?" (oder "Dieser Termin wurde auf dem Server gelöscht." bzw. "Du hast den Termin gelöscht, er wurde aber auf dem Server geändert. Welche Version soll gelten?"). Zwei Spalten (`group`, Radius 12, 12 innen, 8 Abstand): "Deine Version" und "Server-Version", je mit den Feldern Titel, Datum, Zeit, Ort (Beschriftung 12 `label2`, Wert 14 `label`). Was sich unterscheidet, hat `warningSoft` hinter dem Wert. Unter jeder Spalte ein Button: "Meine behalten" (tonal) und "Server übernehmen" (gefüllt). Bei einer eigenen Löschung heißt der linke "Löschung behalten". Ist er auf dem Server gelöscht, steht in der rechten Spalte "Termin gelöscht" und drei Textbuttons stehen untereinander: "Später", "Löschung übernehmen" (`danger`), "Eigene Version behalten". "Später", Zurück und Tippen daneben lassen alles offen. Nach der Wahl kommt der nächste Konflikt oder der Dialog schließt mit einer Snackbar ("Deine Version wird hochgeladen", "Server-Version übernommen", ...).

### 6.18 Import (.ics)

Bearbeiten-Bildschirm "Termine importieren" ohne Navigationsleiste, mit "Importieren" (IM-02). Aufruf: ".ics-Datei importieren" in der Seitenleiste, "Öffnen mit" und "Teilen" einer .ics-Datei aus einer anderen App (eigene Activity im Task der aufrufenden App) und "Zum Kalender hinzufügen" anderer Apps (öffnet das Formular mit den übergebenen Angaben). Von oben: Zeile "Datei: <Name>" und die Zählung ("3 Termine in der Datei", "1 neuer Termin", "1 Termin wird aktualisiert", "1 Termin wird übersprungen (vorhandener ist neuer)", "1 Aufgabe in der Datei wird übersprungen"), je Termin eine Gruppe (Titel, Zeit, Ort, bei vorhandenen "Schon vorhanden - wird aktualisiert"), dann "Kalender" als Chips. Ein Problem der Datei ersetzt alles durch eine Hinweisfläche ("Die Datei enthält keine Termine.", "Die Datei konnte nicht gelesen werden.", "Die Datei ist zu groß. Es sind höchstens 10 MB möglich."). Das Ergebnis erscheint als Snackbar ("2 Termine importiert, 1 Termin aktualisiert"). Ohne Konto zeigt der Aufruf aus einer anderen App "Noch nicht angemeldet" mit "NC Kalender öffnen".

### 6.19 Anmeldung, Warten, Berechtigungen

Ohne Leiste und Navigationsleiste. Raster: 56 unter der Statusleiste, 24 seitlich, linksbündig, der Inhalt scrollt und rückt über die Tastatur.  Keine Fußzeile (der Hinweis "Inoffizielle App für Nextcloud" steht nur unter "Über die App").

- **Serveradresse** (KO-02): "NC Kalender" 14/600 in `accentInk`, Titel "Mit Nextcloud verbinden" (`display`), 32 Abstand, Feld "Serveradresse" (Platzhalter "cloud.example.org", Tastatur-Aktion "Los"), kein Hilfetext unter dem Feld (die Meldung "Nur HTTPS-Verbindungen sind erlaubt." erscheint nur als Fehler), Fehler in `danger`, Button "Im Browser anmelden" (gefüllt, breit 48, mit dem Symbol `Login`: Pfeil in eine offene Klammer). Fehlertexte für Adresse, Zertifikat, falschen Server, Wartungsmodus u. a. stehen unter dem Feld.
- **Konto hinzufügen** (KO-08, Hinzufügen-Modus): dieselben Schritte wie oben, aber oben über dem Titel eine Textzeile mit Pfeil "Zurück zu <Name>" (14, `accentInk`, 48 hoch, optional mit dem Avatar 24 des Kontos vor dem Text) und unter dem Feld "Serveradresse" der Hinweis 14 `label2` "Im Browser noch mit einem anderen Konto angemeldet? Dort zuerst abmelden." Zurück (Systemgeste, Pfeil oder "Zurück zu <Name>") bricht das Hinzufügen ab: ein kurzer Neustart führt ins vorige Konto, ohne Meldung. Ist das Konto schon vorhanden: Fehler in `danger` "Konto bereits vorhanden." Nach der Einrichtung zeigt der Schritt Berechtigungen nur dann etwas, wenn eine Berechtigung fehlt.
- **Erneut anmelden** (KO-04): Titel "Erneut anmelden", Erklärung ("Nextcloud hat die Anmeldung dieses Geräts abgelehnt. Deine Termine und noch nicht hochgeladene Änderungen bleiben erhalten."), die Serveradresse als Text (nicht änderbar), "Im Browser anmelden" und "Später".
- **Prüfen und Einrichten:** Titel "Server wird geprüft" bzw. "Konto wird eingerichtet" mit Spinner und Statuszeile ("Prüfe die Serveradresse ...", "Lade dein Konto und deine Kalender ...").
- **Warten:** Titel "Anmeldung im Browser", Text "Melde dich im Browser an und erlaube den Zugriff.", Spinner mit "Warte auf Bestätigung ..." (live), Buttons "Anmeldeseite noch einmal öffnen" und "Abbrechen". Ist der Server nicht erreichbar: "Server nicht erreichbar (Heimnetz oder VPN?). Die App versucht es weiter." Zurück bricht die Anmeldung ab.
- **Berechtigungen** (ER-07, einmalig nach der ersten Anmeldung): großer Titel "Fast geschafft", "Angemeldet als <Name>." (ohne bekannten Namen entfällt die Zeile), die Gruppenüberschrift "Berechtigungen" (`NcSectionHeader`), zwei Zeilen "Benachrichtigungen" und "Genaue Alarme" (nur der Titel, keine Beschreibung) mit "Erlaubt" (`positive`) bzw. dem Status "Noch nicht erlaubt" in `danger` unter dem Titel und rechts dem gefüllten Knopf "Erlauben" (Hauptstil `accentFill`, normale Höhe 40, Trefferfläche 48, mit nachgestelltem Symbol `External`, weil er in die Systemeinstellung führt); die ganze Zeile löst dieselbe Aktion aus (Ripple, für TalkBack ein Knopf "<Name> erlauben", der innere Knopf ohne eigene Fokusstelle). Dieselbe Zeile (gleicher Aufbau, gleicher Status "Noch nicht erlaubt", gleicher Knopf "Erlauben") steht unter Einstellungen > Berechtigungen (6.13), die Fußleiste "Weiter zum Kalender". Die Seite blockiert nie. Beim Zurückkehren aus den Systemeinstellungen liest sie die Rechte neu.
- **Startfehler:** "Die Kalenderdaten konnten nicht geöffnet werden." mit "Erneut versuchen". Ein unterbrochenes Abmelden: "Abmelden nicht abgeschlossen" - "Nicht alle Daten konnten gelöscht werden." mit "Erneut versuchen".

### 6.20 Ort wählen (Karte im Formular)

Vollbild ohne Navigationsleiste (TE-03). Aufruf: der Karten-Knopf im Feld "Ort" des Formulars (6.9), nie von selbst. Die Karte kommt von MapLibre (Stil "liberty" von OpenFreeMap, Daten von OpenStreetMap). Von oben nach unten:

1. **Obere Leiste 56** (deckend, ohne Unschärfe, `blur` aus): links der Zurück-Pfeil (Beschreibung "Zurück"), Titel "Ort wählen" linksbündig.
2. **Suchfeld** (`NcSearchField`, Pille, Komponenten in 5): Platzhalter und Beschreibung "Adresse oder Ort suchen", x "Suche leeren", Tastatur-Aktion Suchen. Gesucht wird erst mit dieser Taste, nie beim Tippen. Darunter eine Linie `sep`.
3. **Kartenfläche** (füllt den Rest, Hintergrund `fill2`):
   - die Karte; sie lässt sich mit einem Finger verschieben und mit zwei Fingern zoomen (Pinch). Drehen und Kippen sind aus, es gibt keinen Kompass und kein MapLibre-Logo;
   - **Nadel** in der Mitte: Icon "Ort" 40 in `accent`, die Spitze steht genau auf der Kartenmitte (15 unter der Icon-Mitte), dazu ein Punkt 4 in `accent` auf der Mitte. Beschreibung "Gewählter Ort";
   - **"Mein Standort"** unten rechts, 12 vom Rand: runder Icon-Button (Kreis `group`, `el1`, Trefferfläche 48, Beschreibung "Mein Standort"), gesperrt, solange ein Standort gesucht wird (die einzige Stelle, an der ein Knopf über dem Inhalt schwebt, Ausnahme von Grundsatz 2, weil er über einer Karte liegt);
   - **Herkunftshinweis** unten links, 8 vom Rand, immer sichtbar und antippbar, Trefferfläche 48 hoch (die sichtbare Fläche bleibt klein und steht mittig darin; Beschreibung "Urheberrecht der Kartendaten im Browser öffnen", öffnet https://www.openstreetmap.org/copyright im Browser): "© OpenFreeMap © OpenMapTiles © OpenStreetMap-Mitwirkende" (`caption`, `label2`, Fläche `bg` mit 80 % Deckkraft, Radius der Leiste, höchstens zwei Zeilen, rechts 72 frei für den Standort-Knopf);
   - oben über der Karte (voll breit, deckend `bg`, Inhaltsbreite wie sonst): die **Trefferliste** und die **Hinweise** (5).
4. **Trefferliste:** höchstens 5 Zeilen (`NcListRow`, Icon "Ort", Titel = kurze Adresse, darunter die lange Bezeichnung des Dienstes in `label2`), Trennlinien zwischen den Zeilen, höchstens 360 hoch (scrollt darüber hinaus). Tippen auf eine Zeile verschiebt die Karte dorthin (Zoom 16, bei Straße oder Stadt auf deren Ausdehnung), schließt die Liste und zeigt die Bezeichnung des Treffers als Adresse unter der Karte. Ein Tipp auf die Karte schließt die Liste ebenfalls.
5. **Hinweise** (`NcNotice`, im Inhalt oben, mit Linie darunter), mehrere gleichzeitig möglich in dieser Reihenfolge:
   - "Suche läuft" (Spinner 16 und Text `label` in `label2`),
   - "Die Karte ist auf diesem Gerät nicht verfügbar." (Warnung; die Suche und die Trefferliste gehen weiter, die Karte fehlt),
   - "Karte konnte nicht geladen werden." (Warnung, mit Textbutton "Erneut versuchen"; die Karte und ihre Knöpfe sind dann ausgeblendet),
   - "Offline. Die Karte zeigt nur schon geladene Bereiche, Suche und Adressen gehen erst wieder mit Internet." (neutral; folgt der Internetverbindung des Geräts, nicht dem Sync-Zustand). Offline steht nur dieser Hinweis. Ist die Karte nach einem gescheiterten Stil ausgeblendet, lautet er "Offline. Karte, Suche und Adressen gehen erst wieder mit Internet." und hat "Erneut versuchen". Kommt das Internet zurück, versucht die App das Laden selbst erneut, höchstens alle 5 Sekunden. Fehler, nachdem der Stil geladen war (einzelne Kacheln), werden ignoriert.
   - eine Meldung mit x (Beschreibung "Schließen"): "Mindestens 3 Zeichen eingeben.", "Nichts gefunden.", "Suche gerade nicht möglich. Später erneut versuchen.", "Ohne Standortfreigabe kann die Karte deinen Standort nicht zeigen." (bei dauerhafter Ablehnung mit dem Textbutton "Einstellungen", er öffnet die App-Einstellungen), "Der Standort ist ausgeschaltet." (mit "Einstellungen", öffnet die Standort-Einstellungen des Geräts), "Standort nicht gefunden.", "Nur ungefährer Standort."
6. **Karte unten** (`NcFooterBar`, Gesten-Bereich berücksichtigt): eine Zeile mindestens 48 hoch, darunter "Übernehmen" (breiter Button, volle Breite, 48). Die Zeile zeigt, in dieser Rangfolge: Spinner 20 mit "Adresse wird gesucht"; die Adresse an der Nadel (Icon "Ort" in `accent`, Text 16, höchstens zwei Zeilen); sonst einen Hinweis in `bodySmall` `label2`: "Hier keine Adresse gefunden." bzw. "Adresse gerade nicht abrufbar.", bei zu weitem Herauszoomen "Zum Auswählen näher heranzoomen.", sonst "Verschiebe die Karte, bis der Pin auf dem gewünschten Ort steht." "Übernehmen" ist nur aktiv, wenn eine Adresse an der Nadel steht und die Karte nicht bewegt wird, und wirkt nur einmal.
7. **Tastatur:** Der Bildschirm rückt über die Tastatur (`imePadding`), sodass die Karte unten mit "Übernehmen" sichtbar bleibt. Ein Tipp auf die Karte blendet die Tastatur aus.

**Verhalten:**

- **Adresse an der Nadel:** Sie wird erst gesucht, wenn die Karte 600 ms still steht, nur ab Zoom 15 und nur nach einer Bewegung von mindestens 10 m. Beginnt ein Finger die Karte zu bewegen, zeigt die Zeile "Adresse wird gesucht" und "Übernehmen" ist gesperrt, aber nur ab Zoom 15 (darunter folgt keine Abfrage). Nach "Mein Standort" wartet die Abfrage auf das Ende der Kartenbewegung, höchstens 3 Sekunden; ein neu angelegtes Kartenfenster (Drehen des Geräts) löst die Abfrage an der Kameraposition selbst aus, damit "Übernehmen" nicht gesperrt bleibt.
- **Start:** Steht im Feld "Ort" ein Text, der wie eine Adresse aussieht (3 bis 200 Zeichen, mindestens ein Buchstabe, nicht überwiegend Ziffern, kein Link, keine E-Mail-Adresse, kein "/", "@", "?", "=", kein Domainname, kein Wort ab 6 Zeichen aus Buchstaben und Ziffern wie "abcXYZ12", kein Stichwort "Passwort", "Password", "PWD", "PIN", "Code", "Meeting" oder "ID" (ganzes Wort) mit Doppelpunkt oder Zahl dahinter; ein Meeting-Link oder eine Zugangsangabe wird nicht gesucht), springt die Karte nach einer automatischen Suche zum ersten Treffer (Suchfeld mit dem Text gefüllt, die erste Bewegung ohne Animation). Sonst zeigt sie eine Übersicht von Deutschland. Die Position des Geräts wird beim Start nie gelesen, nur nach Tipp auf "Mein Standort".
- **"Mein Standort":** Fragt bei Bedarf die Standortfreigabe (genau oder ungefähr), holt eine einzelne Position und zentriert die Karte: bei genauer Position Zoom 17, bei ungefährer Zoom 13 mit dem Hinweis "Nur ungefährer Standort."
- **Übernehmen:** Die Karte schließt, der Text im Feld "Ort" wird durch die kurze Adresse ersetzt (z. B. "Musterstraße 12, 12345 Musterstadt"). Zurück (Pfeil oder Systemgeste) lässt den Text unverändert. Das Formular behält alle anderen Eingaben.
- **Internet:** Nur Suche, Adresse und Kacheln brauchen es. Offline bleibt das Formular voll nutzbar, die Karte meldet es.

---

## 7. Gesten und Bedienung

Eine einzige Zustandsmaschine je Ansicht (`viewlogic/gesture`) entscheidet, was eine Berührung bedeutet. Der Adapter (`TimeGridGestures`, `PageGestures`) wandelt Zeigerereignisse und setzt die Wirkung um. Schwellen: Berührungstoleranz 8, Doppeltipp-Toleranz 24, Wischstrecke 70 (halb bei einem schnellen Wisch unter 300 ms), langes Drücken 400 ms, Doppeltipp 300 ms, Einrasten 15 Minuten, Mindestdauer 15 Minuten.

**Alle Ansichten:** Waagerechtes Wischen blättert (GE-10): Arbeitswoche und Woche um eine Woche, Monat um einen Monat, Tagesansicht um einen Tag. Die Seite folgt dem Finger zu 40 %. Senkrechtes Bewegen scrollt (nicht beansprucht). Eine Übergangsanimation läuft, Berührungen währenddessen werden ignoriert.

**Arbeitswoche und Woche** (GE-01 bis GE-04, GE-09, GE-12 bis GE-15, TE-14):

| Berührung | Wirkung |
|---|---|
| Tippen auf einen Termin oder Balken | öffnet das Detail |
| Tippen auf freie Zeit, Tageskopf | nichts. Ein zweiter Tipp auf freie Zeit innerhalb von 300 ms und 24 öffnet das Formular für einen neuen Termin an dieser Stelle (Beginn auf 15 Minuten abgerundet, Standarddauer, GE-15). Nicht, wenn ein Entwurf oder eine Auswahl besteht |
| Langes Drücken auf freie Zeit | Entwurf "Neuer Termin" in der Farbe des vorausgewählten Kalenders (TE-15), Standarddauer, weiterziehen legt die Dauer fest. Er bleibt nach dem Loslassen markiert |
| Langes Drücken auf einen Termin oder Ganztagsbalken (beschreibbarer Kalender) | wählt ihn aus: angehoben, zwei Ziehpunkte (Balken: links und rechts), Haptik. Gleich weiterziehen verschiebt ihn |
| Ziehen am ausgewählten Termin | verschiebt ihn, auch auf einen anderen sichtbaren Tag, in 15-Minuten-Schritten. Der Block hat dabei die volle Spaltenbreite. Eine Zeitpille in der Stundenspalte zeigt die gezogene Kante |
| Ziehen am oberen oder unteren Punkt | ändert Beginn bzw. Ende (mindestens 15 Minuten) |
| Ziehen eines Balkens bzw. seiner Punkte | verschiebt ihn um Tage bzw. ändert Beginn oder Ende in Tagen |
| Tippen auf den Entwurf | öffnet das Formular |
| Tippen auf den ausgewählten Termin | beendet die Auswahl, speichert und öffnet das Detail |
| Tippen daneben, Zurück, anderer Termin, Ansichtswechsel, "+" | beendet die Auswahl: ein Entwurf wird verworfen, eine Änderung gespeichert |
| Zwei Finger | Pinch ändert die Stundenhöhe (14 bis 160, AN-08), auch mit Auswahl, nicht beim Ziehen. Der Wert wird gespeichert |
| Ziehen nahe dem Rand der Zeitachse | scrollt automatisch (Zone 56 am oberen Rand bzw. über der Navigationsleiste, bis 1 Stunde je Sekunde am Rand, GE-13) |

- Haptik (GE-14): beim Auslösen des langen Drückens, bei jedem 15-Minuten-Schritt und beim Wechsel des Tages.
- Während einer Auswahl blättert Wischen nicht (senkrechtes Scrollen geht). Nur lesbare Termine und Einladungen reagieren auf langes Drücken nicht.
- Eine Änderung eines Termins aus einer Serie fragt einmal "Serientermin ändern" - "Welche Termine der Serie sollen geändert werden?" mit "Nur dieser Termin", "Dieser und alle folgenden", "Alle Termine", "Abbrechen" (WH-05, "Abbrechen" setzt zurück). Läuft die App dabei in den Hintergrund, bleibt die Änderung stehen, bis sie zurückkehrt. Nach dem Speichern: Snackbar "Termin geändert" mit "Rückgängig" (8 s).
- Screenreader verändern die Zeit eines Termins nicht über die Ziehpunkte, sondern über das Formular. Ein Block bietet die Aktion "Termin öffnen".

**Monat** (GE-05 bis GE-07):

| Berührung | Wirkung |
|---|---|
| Tippen auf einen Tag | wählt den Tag (Kreis `dayCircle`) |
| Tippen auf den gewählten Tag | öffnet die Tagesansicht, bei einem leeren Tag das Formular für einen neuen Termin |
| Langes Drücken und Ziehen über mehrere Tage | markiert einen Bereich (`accentSoft`), beim Loslassen öffnet das Formular mit diesem Zeitraum als Ganztagstermin |
| Wischen | blättert |

Es gibt keinen senkrechten Bildlauf, kein Pinch und keine Auswahl, die eine Berührung überdauert. Ein Screenreader tippt eine Zelle mit derselben Entscheidung wie ein Finger.

**Tagesansicht:** nur Wischen (Tag wechseln), Tippen auf eine Zeile (Detail), senkrechter Bildlauf. Keine Termin-Gesten (6.4).

**Karte "Ort wählen" (6.20):** Ein Finger verschiebt die Karte, zwei Finger zoomen (Pinch). Drehen und Kippen sind abgeschaltet. Ein Tipp auf die Karte setzt keinen Ort (er schließt nur die Trefferliste): Die Nadel steht fest in der Mitte, gewählt wird durch Verschieben der Karte und "Übernehmen".

**Heute (GE-11):** Springt zum Zeitraum mit heute. In der Tagesansicht zu heute, ist heute gezeigt, zur Jetzt-Markierung. In der Woche scrollt es die Zeitachse zur aktuellen Uhrzeit. Es gibt keine Datumsauswahl über den Titel.

---

## 8. Meldungen

- **Snackbar:** immer nur eine. Neue Meldungen ersetzen die alte. Dauer 4 s, mit Aktion ("Rückgängig") 8 s, verlängert nach der Empfehlung des Barrierefreiheitsdienstes. Der Zähler pausiert, solange die App im Hintergrund ist. Sie blendet in 200 ms ein und aus und bewegt sich 8 nach oben. Die Aktion ist ab dem Ausblenden gesperrt. Sie steht über der Tastatur.
- **Platz** (`SnackbarPlacement`): auf den drei Tabs (auch im Kalender) **12 über der Navigationsleiste** (72 plus Gesten-Bereich, bei höherer Leiste um deren Mehrhöhe angehoben, `LocalNavigationBarExtra`). Auf Bildschirmen ohne Navigationsleiste und bei offener Seitenleiste oder offenem Sheet **16 über dem unteren Rand**. Seitenleiste und Sheet haben dafür unten 80 Innenabstand.
- **Wortlaute:** "Termin gespeichert", "Termin geändert" (mit "Rückgängig"), "Termin gelöscht" (mit "Rückgängig"), "Gespeichert, aber der Kalender ist ausgeblendet", "Änderung zurückgenommen", "Das Zurücknehmen hat nicht geklappt.", "Änderung konnte nicht gespeichert werden", "Dieser Kalender ist nur lesbar.", "Der Termin wurde nicht gefunden.", "Das Ende liegt vor dem Beginn.", "Das lässt sich für diesen Umfang nicht ändern.", "Teilnehmer lassen sich hier nicht ändern.", "Teilen nicht möglich.", "Synchronisiert", "Server nicht erreichbar (Heimnetz oder VPN?).", "Kalender angelegt", "Kalender gelöscht", "Mit <Name> geteilt", "Abonnement hinzugefügt", "Abonnement entfernt", "Antwort gesendet", die Ergebnisse des Imports und der Konfliktlösung, einmalige Hinweise des Syncs (z. B. "Den Kalender „<Name>“ gibt es auf dem Server nicht mehr." und "In „<Name>“ darfst du nicht mehr schreiben. n Änderungen wurden verworfen.").
- **Einmaliger Hinweis (Konto gelöscht, KO-09):** Wurde ein Konto auf Anweisung des Servers (Remote-Wipe) vom Gerät gelöscht, erscheint nach dem Start einmal ein Dialog mit "OK": "Die Daten eines Kontos wurden auf Anweisung des Servers vom Gerät gelöscht." Er bleibt, bis er mit "OK" bestätigt ist: Schließen mit Zurück oder durch Tippen auf die Abdunklung blendet ihn nur für diesen Start aus, beim nächsten Start kommt er wieder. Ein gescheiterter Widerruf des App-Passworts (beim Abmelden oder beim Abbrechen des Hinzufügens, KO-08) nutzt denselben Dialog mit eigenem Text.
- **Dialoge:** nur dort, wo eine Entscheidung nötig ist: "Änderungen verwerfen?", "Termin löschen?", die Serienfrage, "Kalender löschen?", "Abonnement entfernen?", "Konto entfernen?", "Server-Version übernehmen?", "Vom Gerät entfernen?", der Konfliktdialog, die Serverfehler (6.14) und "Eigene Farbe". Buttons rechts als Textbuttons, Standardaktion zuletzt.
- **Hinweisflächen** (`NcNotice`) stehen im Inhalt (Detail, Formular, Import, Einstellungen, Karte "Ort wählen" mit Offline, Suche, Standort und Kartenfehler, 6.20). **Sync-Hinweis** (6.2) nur in der Hauptansicht.
- **Toast** (Android): keiner. Die Karte meldet sich mit Hinweisflächen (6.20), nicht mit Toast oder Snackbar.
- Beim Anzeigen sagt der Screenreader den Text an (Live-Region).

---

## 9. Widgets, Benachrichtigungen und App-Icon

### 9.1 Gemeinsames

Zwei Startbildschirm-Widgets mit Jetpack Glance (WI-01, WI-02). Sie zeichnen nur, was `WidgetBuilders` liefert. Kein periodisches Update, sie werden nach jedem Sync, jeder eigenen Änderung und nach Mitternacht neu gezeichnet (WI-03). Fläche: `bg` zu 92 % (`#FFFFFF` hell, `#121212` dunkel), Radius 24, Innenabstand 12 / 8 / 12 / 12 (links, oben, rechts, unten). Farben `label`, `label2`, `label3` und `accentFill` wie die App: `accentFill` kommt aus derselben Quelle wie der Akzent der App (Einstellung "Akzentfarbe", 2.2, DA-07) und wird bei einer Änderung der Einstellung und nach dem Lesen einer neuen Serverfarbe neu gezeichnet. Die Vorschau der Widgets im Auswahlmenü des Startbildschirms zeigt weiter das Standardblau. Die Widgets folgen dem Hell-Dunkel-Modus des Geräts, nicht der Einstellung der App. Ohne Konto: "In NC Kalender anmelden", vor dem ersten Start "NC Kalender öffnen" (14/500 `label2`, mittig). Termine kommen nur aus sichtbaren Kalendern (KA-02). Die Widgets zeigen nur das aktive Konto (KO-09) und zeichnen sich nach einem Kontowechsel beim Start neu. Gibt es kein aktives Konto (z. B. beim Hinzufügen), gilt "In NC Kalender anmelden".

### 9.2 Monat und Woche

- **Monats-Widget** (4 x 4 Zellen, Mindestgröße 250 x 250, verkleinerbar bis 180 x 180): Kopf 44 mit dem Monat 16/700 links (Tippen öffnet die App im Monat mit diesem Datum) und zwei Pfeilen 40 mit Icon 24 (vorheriger, nächster Monat, pro Widget, der Stand gilt nur für den Tag, an dem er gesetzt wurde). Wochentage 11 `label2`. Sechs Wochen à sieben Tage, Zahl 12 in einem Kreis von 22 (heute `accentFill`, `onAccent`), Tage anderer Monate `label3`. Darunter in einer Zeile bis zu drei Punkte 5 x 5 in der Kalenderfarbe (3 Abstand), bei mehr Terminen ein vierter Punkt in `label3`. Tippen auf einen Tag öffnet die Tagesansicht dieses Tages (WI-04).
- **Wochen-Widget** (4 x 2, Mindestgröße 250 x 110, verkleinerbar bis 180 x 110): sieben Spalten. Wochentag 11 `label2` und Tageszahl 14/500 (heute Kreis 24 `accentFill`) öffnen die Tagesansicht. Darunter bis zu drei Termin-Balken (16 hoch, Radius 4, 3 Abstand, voll gefärbt, Titel 10/700 in der Schriftfarbe der Terminfarbe, einzeilig), Reihenfolge wie die Tagesliste (6.4). Was nicht passt, zählt "+N" (10/700 `label2`, öffnet die Tagesansicht). Tippen auf einen Balken öffnet das Detail.
- Widget-Namen im Auswahlmenü: "Monat" ("Der aktuelle Monat mit deinen Terminen.") und "Woche" ("Die Termine der aktuellen Woche.").

### 9.3 Benachrichtigungen des Systems

Android zeichnet sie selbst. Kleines Symbol der App, Kategorie Termin.

- **Erinnerung** (ER-03, Kanal "Erinnerungen", hohe Wichtigkeit): Titel ist der Termintitel ("(Ohne Titel)"), Text die Zeitzeile ("Heute, 14:00 - 15:00", "Morgen, ...", sonst "Mi., 9. Dez., ...", ganztägig "..., ganztägig"). Mit Ort steht er in der ausgeklappten Ansicht. Auf dem Sperrbildschirm erscheint nur "Termin-Erinnerung". Zu viele auf einmal fasst "n weitere Erinnerungen" zusammen. Tippen öffnet das Detail.
- **Änderung in einem geteilten Kalender** (ER-08, Kanal "Änderungen in geteilten Kalendern", opt-in je Kalender): Titel "Neuer Termin", "Termin geändert" oder "Termin gelöscht", Text "<Name> hat „<Titel>“ angelegt" (bzw. geändert, gelöscht; ohne Namen "„<Titel>“ wurde angelegt"), mit Zeit nach " · ". Gruppiert je Kalender, ab mehreren eine Zusammenfassung "n Änderungen in <Kalender>". Tippen öffnet das Detail, bei "gelöscht" die Tagesansicht des Tages.
- **Update bereit** (Kanal "Updates"): "Update bereit" - "Zum Installieren tippen".

### 9.4 App-Icon

Adaptives Icon (`mipmap-anydpi/ic_launcher.xml` und `ic_launcher_round.xml`, beide gleich) aus drei Vector-Drawables auf 108 x 108 (`res/drawable/ic_launcher_background`, `_foreground`, `_monochrome`). Eigene Zeichnung, kein Nextcloud-Logo (ANFORDERUNGEN 1).

- **Hintergrund:** helle Kachel, Verlauf diagonal von `#FFFFFF` (oben links) nach `#DDEBF7` (unten rechts).
- **Vordergrund:** ein blaues Kalenderblatt 48 x 48 (ab 30 / 32, Radius 10) mit Verlauf `#2AA2E8` nach `#0661A6` und einem flachen Schatten 2 darunter (`#00264D` zu 12 %). Oben zwei Ringe 6 x 12 in `#0A3D66`. Auf dem Blatt ein Raster aus fünf gleichen Tagen (9 x 9, Radius 2,6, Weiß zu 42 %), drei oben und zwei unten. Den Platz des sechsten Tages nimmt die umgeschlagene Ecke unten rechts ein (15, Rückseite `#9ED6F8`). Kein Tag ist hervorgehoben, kein Datum: ein Launcher-Icon kann den Tag nicht zeigen.
- **Monochrom** (Themed Icons ab Android 13): dieselbe Form in einer Farbe, auf 0,84 verkleinert, die Tage ausgeschnitten, Ringe und Ecke durch eine Fuge von etwa 2 abgesetzt.
- **Sicherheitszone:** Alles liegt im Kreis von 66 der Sicherheitszone, das Icon funktioniert unter Kreis-, Squircle- und abgerundeter Maske und bei 48 auf hellen und dunklen Hintergründen.
- **Dev-Variante** (Build-Typ `dev`, `app/src/dev/res/drawable` überschreibt die drei Ebenen): Blatt grün (`#43B45E` nach `#1D6B31`, Ecke `#A8E2B5`, Ringe `#124A22`), Kachel Weiß nach `#DDF0E1`, dazu unten links ein Abzeichen (Kreis 8,5 in `#1B2A33` mit weißem "</>", weißer Rand 2). Im monochromen Icon ist das Abzeichen mit einer Fuge ausgeschnitten, so dass sich die Dev-App auch bei Themed Icons unterscheidet. Release und Debug haben kein Abzeichen.
- **Vorlagen:** `design/logo/launcher-*.svg` (Release) und `launcher-dev-*.svg` (Dev). Sie haben dieselben Pfaddaten wie die Vector-Drawables (nur Pfade mit Bögen, lineare Verläufe, gerade-ungerade Füllung, im Dev-Monochrom ein Clip-Pfad). Bei einer Änderung werden Vorlage und Drawable zusammen angepasst.
- Das kleine Symbol der Benachrichtigungen (`platform_ic_notification`, 9.3) ist ein eigenes, einfaches Kalendersymbol und gehört nicht zu diesem Icon.

---

## 10. Barrierefreiheit

- **Trefferflächen** sind überall mindestens 48 x 48, auch bei kleineren Symbolen (Chips, Pillen, Icon-Buttons, kleine Buttons, Zähler, Chip-x).
- **Kontrast:** Text mindestens 4,5:1 in beiden Themen. Akzenttext auf Flächen nimmt `accentInk` (2.2). Schrift auf Termin-, Warn- und Akzentflächen wird per `inkFor` bestimmt (DA-06). Kalender- und Terminfarben, die zu hell für ihre Fläche sind, bekommen an Farbmarken eine Kontur.
- **Schriftgröße:** Alle Texte folgen der Systemschrift. Leisten und Buttons haben Mindesthöhen und wachsen. Ausnahme: das Monatsraster (6.5).
- **Screenreader:** Überschriften sind als Überschriften markiert (Titel der Leiste, große Titel, Abschnitts- und Feldüberschriften, Überschriften von Dialogen und Sheets). Schalter, Radio-Buttons und Chips haben ihre Rolle und ihren Zustand. Eine Zeile mit Schalter ist ein Element. Der Umschalter ist eine Auswahlgruppe, die Navigationsleiste eine Tab-Gruppe. Das Feld sagt seine Beschriftung und seinen Fehler an. Terminblöcke und -balken sind ein Element mit Beschreibung ("Titel, 09:00 bis 10:00 Uhr, Ort, Kalender X, nur lesbar, Konflikt, vergangen", mehrtägig "vom 9. Dezember bis 11. Dezember") und der Aktion "Termin öffnen". Die Zeitachse meldet Bildlaufposition und -bereich. Eine Auswahl und ein Entwurf sagen Termin und Zeit an und folgen jedem Schritt. Monatszellen sagen Tag, Zahl der Termine und "ausgewählt" an. Die Abdunklung hinter Seitenleiste, Sheet und Dialog ist die Schaltfläche "Schließen". Der Inhalt hinter einem offenen Overlay ist für Screenreader und Tastatur verborgen. Hinweise und Statuszeilen sind Live-Regionen.
- **Tastatur und Schaltersteuerung:** Fokusring 2 in `accent`, nur bei Tastaturbetrieb. Die Reihenfolge folgt dem Aufbau von oben nach unten.
- **Beschreibungen:** Icon-Buttons haben Beschreibungen ("Menü", "Zurück", "Schließen", "Termin anlegen", "Bearbeiten", "Mehr", "Ort auf der Karte wählen", "Mein Standort", "Suche leeren", "Erinnerung entfernen", "<Name> entfernen", "Eingabe löschen", "Einstellungen von <Name> öffnen", "Weitere Optionen für <Name>"). Rein dekorative Icons haben keine.
- **Konten und Profilbilder (KO-07, KO-12):** Avatare sind dekorativ, die Bedeutung steht im Text der Zeile. Die Profilbild-Aktion der Kopfzeile und der Kontokopf der Seitenleiste heißen "Konto <Name>. Konten wechseln und verwalten" (englisch "Account <name>. Switch and manage accounts"). In der Kontenauswahl (6.13a) ist die Karte des aktiven Kontos ein Knoten "Aktives Konto: <Name>, <Benutzer@Server>[, Anmeldung abgelaufen]", jede weitere Zeile ein Knoten "<Name>, <Benutzer@Server>[, Anmeldung abgelaufen]" mit der Klick-Beschreibung "Zu <Name> wechseln"; das Sheet ist mit Titel als Überschrift markiert. Auf der Seite "Konten verwalten" ist jede Zeile ein Knoten (zusätzlich ", Aktives Konto" beim aktiven Konto), das Menü ein eigener Knoten "Weitere Optionen für <Name>" mit den Einträgen "Zu diesem Konto wechseln" und "Konto entfernen". Der Dialog "Konto entfernen?" liest den Kontokopf als einen Knoten vor.
- **Karte "Ort wählen":** Die Nadel heißt "Gewählter Ort", der Knopf "Mein Standort". Die gewählte Adresse steht als Text unter der Karte. Die Hinweisflächen sind Live-Regionen. Die Karte selbst ist eine Fläche zum Verschieben und Zoomen mit Gesten; eine eigene Bedienung für Screenreader gibt es nicht (nicht geprüft). Wer die Karte nicht nutzen kann, tippt den Ort wie bisher ins Feld. Die Suche (Treffer als Liste) und "Übernehmen" sind normale Bedienelemente.
- **Zeitlimits:** Snackbars verlängern sich nach der Empfehlung des Systems (8). Es gibt keine Zeitlimits in Dialogen.
- **Reduzierte Animation** und der Energiesparmodus (deckende Leisten) werden beachtet (2.4, 4.5).
- **Kein Hinweis nur durch Farbe:** Konflikt trägt ein Warnsymbol, nur lesbar eine Schraffur, vergangen abgeschwächt und beschrieben, der gewählte Chip ein Häkchen.

---

## 11. Bekannte Abweichungen und offene Punkte

- **Karte "Ort wählen" (TE-03, 10.12.2026):** Gebaut und JVM-getestet, auf dem Emulator nur teilweise geprüft (Stil, Kacheln, Nadel, Adressabfrage beim Verschieben). Durchgesehen, alle 12 Befunde behoben. Die echte Karte lief noch nie auf einem Gerät (das Formular braucht eine Nextcloud-Anmeldung). Auf dem Gerät noch zu prüfen: erste Bewegung, Kacheln über den App-Client unter R8, Zurück und Übernehmen, echte Standortabfrage und Berechtigungsdialog, Kacheln über den App-Client (Host-Liste, User-Agent), "Erneut versuchen" nach einem Kartenfehler, der ganze Ablauf aus dem echten Formular.
- **Karte, Größe:** Die Karte macht die App rund 11,5 MB größer (Release-APK 18,1 MB, nur `arm64-v8a`).
- **Öffentlicher Link (FR-03, KANN):** nicht gebaut. Die Kalender-Einstellungen haben den Platz dafür, aber keinen Inhalt.
- **Zeitwähler:** immer 24 Stunden, auch in englischer Sprache (`Pickers.kt`). Datum und Uhrzeit in Listen folgen dagegen der Gerätesprache (AppLocale).
- **Widgets** folgen dem Modus des Geräts, nicht der Einstellung "Design" der App.
- **Durchscheinende Leisten:** keine eigene Einstellung, nur der Energiesparmodus macht sie deckend.
- **Akzentfarbe aus Nextcloud (DA-01, DA-07, 2.2):** Die Helligkeitsgrenzen L* 30 bis 50 (hell) und 65 bis 80 (dunkel) und die Buntheitsgrenze 10 sind Annahmen, auf dem Gerät mit echten Farben zu prüfen (Handprüfung `docs/servertest-plan.md` Nr. 47 bis 52, Servercheck a2b). Die Vorschau der Widgets im Auswahlmenü des Startbildschirms bleibt Standardblau (sie ist ein statisches Bild). Die Systemfarbe der Quelle Hintergrundbild wird nur je Aktivität bzw. Widget-Zeichnung gelesen.
- **Systemakzent:** Ob One UI die Systemfarben (`system_accent1_*`) liefert, ist auf dem Gerät noch zu prüfen. Sonst gilt Blau.
- **Sprache:** keine Auswahl in der App. Die Zeile "Sprache" öffnet die Spracheinstellung des Geräts (DA-04).
- **Geräteprüfung:** Aussehen auf dem Samsung-Gerät des Projektinhabers (Unschärfe, Systemakzent, Widgets) ist nur dort prüfbar (`docs/servertest-plan.md`).
