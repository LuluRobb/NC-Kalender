# NC Kalender - Designkonzept (Klickdummy)

Stand: 08.12.2026, Fassung 4, mit Nachträgen vom 09.12.2026 aus der Rückmeldung zur App in 12.5 (Rückmeldung beim Drücken, Zeile der Seitenleiste, Kalender-Einstellungen, weniger Text; **der HTML-Klickdummy ist dafür nicht nachgezogen**, in diesen Punkten gilt dieses Dokument vor dem Dummy). **Dieses Dokument ist die einzige gültige Designvorgabe.** Es ersetzt die früheren Fassungen von `DESIGN.md` sowie `DESIGN-REFERENZ.md` und `DESIGN-LAYOUT.md`. Diese beiden Dateien bleiben nur zur Nachvollziehbarkeit liegen und gelten nicht mehr.

Grundlage: `ANFORDERUNGEN.md`, die Vorlage-App "Nextcloud Calendar" von Soluce Technologies (GPL-3.0, nur Anordnung und Eindruck als Vorbild, kein Code, keine Icons, keine Bilder), der Samsung-Kalender für die Termin-Gesten und die Entscheidungen des Projektinhabers vom 08.12.2026.

**Der Dummy zeigt alle besprochenen Funktionen als normalen Teil der App.** Ausbaustufen (MVP, Stufe 2, später) sind nur für die Umsetzung wichtig. Sie stehen in diesem Dokument als Hinweis für die Entwickler (Markierung [S2] = Stufe 2, [KANN] = später), erscheinen aber nirgends im Dummy, weder im Handy noch in der Seitenleiste.

Inhalt: 1 Richtung, 2 Nicht machen, 3 Tokens, 4 Komponenten, 5 Layout je Bildschirm, 6 Funktionen der Stufe 2 und später, 7 Termin-Gesten, 8 Bewegung, 9 Markup-Änderungen und Umbenennungen, 10 CSS, 11 Anforderungen anzupassen, 12 Entscheidungen, 13 Abnahme, 14 Quellen.

---

## 1. Richtung

**Eine klare Android-App mit etwas Transparenz.** Aufbau und Eindruck folgen der Vorlage-App (kräftige Termine, große Tageszahlen, ruhige Flächen, Seitenleiste, Tab-Leiste, große Titel). Die Bedienelemente folgen Android: angedockte Leisten über die volle Breite statt schwebender Inseln, Pfeil nach links zum Zurückgehen, eckig-runder Plus-Button, Android-Schalter, Android-Dialoge, Bottom Sheets mit Griff, Menüs mit drei Punkten. Die angedockten Leisten oben und unten, die Seitenleiste und die Bottom Sheets sind leicht durchscheinend mit Unschärfe. Dialoge, Menüs und der Kalenderinhalt sind deckend.

Leitsätze:

1. **Termine sind das Farbigste.** Voll gefärbt, Schrift automatisch weiß oder dunkel. Alles andere neutral, ein blauer Akzent (bzw. aus dem Hintergrundbild).
2. **Angedockt statt schwebend.** Leisten reichen von Rand zu Rand. Nichts schwebt als Kapsel oder Kreis über dem Inhalt außer dem Plus-Button.
3. **Transparenz nur auf Leisten und schiebenden Flächen,** unter denen Inhalt durchläuft (obere Leiste, Navigationsleiste, Fußleiste, Seitenleiste, Bottom Sheets). Nicht auf Raster, Terminen, Listen, Feldern.
4. **Android-Rückmeldung:** Material-Ripple auf allen anklickbaren Elementen (12.5): Gedrückt-Anteil 10 % (hell) bzw. 12 % (dunkel) der Inhaltsfarbe, auf gefüllten Flächen (gefüllter Button, Plus-Button, gewählter Chip, Aktion der Snackbar) 24 %. Runde Elemente (Icon-Buttons, Farbkreise, Wochentagskreise, Schalter-Knopf, Zähler-Knöpfe) haben einen runden, ungebundenen Ripple. Der Fokus zeigt sich am Fokusring, nicht am Ripple. Kein Schrumpfen.
5. **Ein Raster:** 4er-Abstände, feste Schriftstufen, feste Radien.
6. **Hell und Dunkel gleichwertig,** Text mindestens WCAG AA.

## 2. Nicht machen

- Keine schwebenden Kapseln oder runden Glas-Knöpfe (Apple-Inseln): keine schwebende Tab-Kapsel, keine runden Kopf-Buttons, kein schwebender Umschalter.
- Keine Apple-typischen Elemente: keine Lichtkanten oder Verlaufsränder auf Glas, keine iOS-Schalter in Grün, keine zentrierten Dialoge mit untereinander gestapelten Kapsel-Buttons, keine iOS-Pfeile ("<").
- Keine Verläufe als Schmuck (Ausnahme: Hintergrundbild im Startbildschirm-Demo), kein Glühen, keine farbigen Schatten.
- Keine Karte in der Karte, keine Icon-Kachel über Überschriften.
- Keine Großbuchstaben-Überschriften, keine farbigen Abschnittsüberschriften.
- Keine sichtbaren Scrollbalken im Handy, kein seitliches Überlaufen.
- Keine Bounce-Kurven, kein Animieren von width, height, top, left.
- Keine Hinweise auf Ausbaustufen im Dummy.
- Nichts von der Vorlage, das den Anforderungen widerspricht: kein Konto-Wechsel (KO-01), kein QR- oder App-Passwort-Login (KO-02), keine zusätzlichen Ansichten (3 Tage, Tag, Agenda) im Umschalter (AN-01). Die Tagesansicht ist eine Liste für einen Tag, erreichbar über den Monat, das Widget und die Benachrichtigung "Termin gelöscht", und steht nicht im Umschalter (AN-05, 5.4), keine Sprachflagge (DA-04), kein Öffnen der Seitenleiste durch Wischen vom Rand (GE-10).

## 3. Tokens

Alle Werte als CSS-Variablen im Block in Abschnitt 10.

### 3.1 Farben

| Token | Hell | Dunkel | Verwendung |
|---|---|---|---|
| `--page` | `#E8E8EC` | `#1A1A1C` | Seite um das Handy |
| `--bg` | `#FFFFFF` | `#121212` | App-Hintergrund |
| `--bg-grouped` | `#FFFFFF` | `#121212` | Hintergrund mit Gruppen (wie Vorlage: weiß, Gruppen grau) |
| `--group` / `--surface` | `#F3F3F6` | `#1E1E1E` | Gruppen, Felder, Konto-Karte |
| `--bar` | `rgba(255,255,255,.90)` | `rgba(18,18,18,.88)` | Leisten oben und unten, durchscheinend |
| `--bar-solid` | `#FFFFFF` | `#121212` | Leisten ohne Transparenz |
| `--glass-thick` | `rgba(250,250,252,.90)` | `rgba(32,32,34,.90)` | derzeit nicht verwendet (Reserve) |
| `--glass-solid` | `#F7F7F9` | `#262628` | dieselben ohne Transparenz |
| `--label` | `#1B1B1F` | `#E6E6EA` | Haupttext |
| `--label-2` | `#5F636B` | `#A9ACB3` | Nebentext (mind. 4,5:1) |
| `--label-3` | `#8E9099` | `#72757D` | Unwichtiges, Platzhalter |
| `--outline` | `#C4C6CF` | `#44474E` | Umrisse von Umschalter, Chips, Schalter, Rahmen-Buttons |
| `--sep` | `#E4E4EA` | `#2A2A2D` | Trennlinien |
| `--grid` / `--grid-half` | `#ECECF0` / `#F4F4F7` | `#222224` / `#1A1A1C` | Stunden- und Halbstundenlinien |
| `--fill`, `--fill-2`, `--fill-3` | Grau 20 / 12 / 7 % | Grau 36 / 24 / 14 % | Flächen für Pillen, gedrückt, Hinweise |
| `--press` | `rgba(27,27,31,.10)` | `rgba(255,255,255,.12)` | Gedrückt-Anteil (Ripple 10 % hell bzw. 12 % dunkel der Inhaltsfarbe, 12.5) |
| `--accent` | `#0878BA` | `#29AEF7` | Akzent für Text, Linien, Symbole |
| `--accent-fill` | `#0878BA` | `#0878BA` | gefüllte Flächen mit weißer Schrift |
| `--accent-soft` | Akzent 14 % | Akzent 22 % | ausgewähltes Segment, Navigations-Indikator, gewählte Chips, Zellentönung beim Ziehen im Monat (`.mc.hl`) |
| `--day-circle` | Akzent 18 % (`color-mix`, durchscheinend) | `--accent-soft` | getönter Kreis: ausgewählter Tag im Monat (5.5) und Tageszahl im Kopf der Tagesliste an Tagen, die nicht heute sind (5.4) |
| `--day-ink` | Akzent 80 % mit Schwarz gemischt | `--accent` | Ziffern auf `--day-circle` (Kontrast 5,29:1 hell, 5,27:1 dunkel) |
| `--on-accent` | `#FFFFFF` | `#FFFFFF` | Schrift auf `--accent-fill` |
| `--now` | `#E5322D` | `#FF5A52` | Jetzt-Linie und Jetzt-Markierung der Tagesliste (5.4), immer rot (AN-13) |
| `--danger` | `#C62828` | `#FF6B63` | Löschen, Abmelden, Fehler |
| `--warning` | `#B25000` | `#FF9F0A` | Konflikt, "Vielleicht" |
| `--positive` | `#1E8A3C` | `#30D158` | "Erlaubt", "Zugesagt" |
| `--inverse` / `--on-inverse` / `--inverse-accent` | `#2F3033` / `#F1F0F4` / `#9CCBFF` | `#E4E2E6` / `#303033` / `#0878BA` | Snackbar, Tooltip |

Akzent aus dem Hintergrundbild (DA-01): `--accent` = Systemton 40 (hell) bzw. 80 (dunkel), `--accent-fill` = Ton 40. Sonst gelten die Werte oben. `--now` und `--danger` folgen dem Akzent nie.

**Kalenderfarben:** `PAL=['#2D6FD6','#23824A','#E07A1F','#7E57C2','#D6336C','#0F7C84','#9A6B4A','#66707A']`. Jeder Termin setzt `--c` (Farbe) und `--ink` (Schrift, per `inkFor()` nach WCAG weiß oder `#1C1C1E`). Vergangene Termine (Klasse `past`): Farbe und Schrift 35 % zum Hintergrund hin gemischt.

### 3.2 Schrift

`--font: system-ui, Roboto, "Segoe UI Variable Text", "Segoe UI", -apple-system, "Noto Sans", sans-serif` (auf Android Roboto bzw. die One-UI-Schrift). Zahlen immer `tabular-nums`. Keine Webfonts.

| Stufe | Größe/Zeile | Gewicht | Verwendung |
|---|---|---|---|
| Display | 32/40 | 700 | Login-Titel, Einstellungen-Wurzel |
| Titel groß | 28/36 | 700 | Großer Titel auf Unterseiten, Termin-Titel |
| Titel | 22/28 | 500 | Titel in Formular-Leisten, Dialog-Überschrift, Sheet-Titel |
| Titel klein | 18/24 | 600 | Titel der Hauptansicht, Tageszahlen im Wochenkopf |
| Text | 16/24 | 400, betont 500 | Listen, Felder, Menüs |
| Text klein | 14/20 | 400, Buttons 600 | Nebentext, Buttons, Chips, Umschalter, Snackbar |
| Label | 12/16 | 500 bis 600 | Termintitel im Raster, Tab-Beschriftung, Wochentage |
| Klein | 11/14 | 400 bis 600 | Monatsbalken, KW, Zusatzzeile im Termin |

### 3.3 Abstände, Radien, Höhen, Schatten

- Abstände 4, 8, 12, 16, 24, 32. Seitenrand 16. Trefferflächen mindestens 48.
- Radien: Monatsbalken und Snackbar 4, Termine 6, Chips und Datums-Pillen 8, Felder 12, Plus-Button und Navigations-Indikator 16, Gruppen 20, Dialoge und Sheets 28, Buttons und Umschalter Kapsel.
- Höhen: obere Leiste 56, Umschalter-Zeile 52, untere Navigationsleiste 72, Gestenleiste 24, Listenzeile 56 (zweizeilig 72), Feld 52, Button 40 (breit 48), Chip 32.
- Schatten: `--el1: 0 1px 2px rgba(0,0,0,.12), 0 1px 3px 1px rgba(0,0,0,.06)` (Seitenleiste, Menü), `--el3: 0 1px 3px rgba(0,0,0,.14), 0 4px 8px 3px rgba(0,0,0,.08)` (Plus-Button, Dialog), `--lift-shadow` (gezogener Termin). Dunkel jeweils stärker.

### 3.4 Transparenz

```css
background: var(--bar);
-webkit-backdrop-filter: blur(20px) saturate(160%);
backdrop-filter: blur(20px) saturate(160%);
```

**Durchscheinend** (`--bar` mit derselben Unschärfe) sind die angedockten Leisten, unter denen Inhalt durchläuft: obere Leiste (mit Umschalter und Sync-Hinweis), Navigationsleiste, Fußleiste, dazu **Seitenleiste und Bottom Sheets** im selben Material. Die höhere Deckkraft von `--bar` (90 / 88 %) verhindert farbige Flecken der Termine dahinter. **Dialoge, Menüs, Ortsvorschläge und die Benachrichtigung sind deckend** (`--glass-solid`, ohne Unschärfe). Keine Lichtkanten, keine Innenschatten. Rückfall ohne `backdrop-filter`, bei `prefers-reduced-transparency` und beim Demo-Schalter `html[data-glass="off"]`: deckend `--bar-solid` bzw. `--glass-solid`.

## 4. Komponenten

- **Obere Leiste:** volle Breite, 56 hoch, `--bar` mit Unschärfe, keine Linie (der Inhalt läuft auf Unterseiten darunter durch). Links Icon-Button 48 (Menü oder Zurück-Pfeil), sein Icon steht 16 vom linken Rand (wie die Zurück-Pfeile der Unterbildschirme und der Tagesansicht), rechts Aktionen als Icon-Buttons 48 oder ein gefüllter Button.
- **Umschalter Arbeitswoche | Woche | Monat** (Android-Segmentbutton): Teil der oberen Leiste, nicht schwebend. 36 hoch, volle Breite mit 16 Rand, Kapsel mit 1 px `--outline`, Trennstriche 1 px. Gewählt: Fläche `--accent-soft`, Schrift `--accent` 600. Sonst `--label` 500, 14. Kein Häkchen. In der Tagesansicht keins gewählt. Durchscheinend nur durch die Leiste dahinter.
- **Untere Navigationsleiste:** volle Breite, 72 hoch, `--bar` mit Unschärfe, 1 px `--sep` oben, darunter die Gestenleiste. Drei gleich breite Ziele: Icon 24 in einem Indikator 56 x 32 (Radius 16), darunter Beschriftung 12/500. Aktiv: Indikator `--accent-soft`, Icon `--accent`, Text `--label` 600. Inaktiv: Icon und Text `--label-2`.
- **Plus-Button:** 56 x 56, Radius 16, `--accent-fill`, Plus 24 weiß, `--el3`. Deckend.
- **Buttons:** gefüllt (`--accent-fill`, weiß), tonal (`--accent-soft`, `--accent`), Rahmen (1 px `--outline`, Schrift `--accent`; zerstörend: Rahmen und Schrift `--danger`), Text (`--accent`). Alle Kapsel, 40 hoch, breit 48, 14/600.
- **Icon-Buttons:** 48 Trefferfläche, Icon 24 `--label-2`, gedrückt runder, ungebundener Ripple (12.5).
- **Schalter (Android):** 52 x 32. Aus: Spur `--fill-2` mit 2 px `--outline`, Knopf 16 `--outline`. An: Spur `--accent-fill`, Knopf 24 weiß.
- **Radio:** Ring 20, 2 px `--label-2`; gewählt Ring `--accent` mit Punkt 10.
- **Chips:** 32 hoch, Radius 8, 14/500. Auswahl-Chip aus: 1 px `--outline`; an: `--accent-soft`, Schrift `--accent`, Häkchen 18 davor. Kalender-Chip an: Kalenderfarbe mit `--ink`. Eingabe-Chip (Erinnerung, Teilnehmer): Rahmen, x rechts.
- **Felder:** Beschriftung 14/500 `--label-2` darüber (6 Abstand), Feld `--group`, Radius 12, 52 hoch, 16 seitlich, Text 16. Fokus: 2 px Ring `--accent`. Fehler: Ring und Text `--danger`.
- **Gruppen:** 16 seitlich, Radius 20, `--group`. Zeilen 56 (zweizeilig 72), 16 seitlich, Icon 24 `--label-2`, 16 Abstand zum Text, Trennlinien ab der Textspalte (56 vom Gruppenrand).
- **Abschnittsüberschrift:** 14/500 `--label-2`, 24 oben, 8 unten, 32 vom Bildschirmrand.
- **Dialog (Android):** Breite 312 (höchstens Bildschirm minus 48), Radius 28, deckend `--glass-solid`, `--el3`, Innenabstand 24. Überschrift 22/28 links, Text 14/20 `--label-2`. Buttons rechts als Textbuttons 14/600 `--accent`, zerstörend `--danger`, 8 Abstand. Ab drei Buttons untereinander rechtsbündig.
- **Bottom Sheet:** volle Breite, oben Radius 28, durchscheinend `--bar` mit Unschärfe, Griff 32 x 4 `--outline` mittig 22 hoch, Inhalt 16 seitlich, Zeilen 56. Schließen durch Ziehen am Griff (DA-05).
- **Menü (drei Punkte):** Radius 12, deckend `--glass-solid`, `--el1`, mindestens 200 breit, 8 oben und unten, Zeilen 48, Icon 24 und Text 16.
- **Snackbar:** `--inverse`, Schrift `--on-inverse` 14, Radius 4, 48 hoch, 16 seitlich, Aktion ("Rückgängig") 14/600 `--inverse-accent` rechts. 12 über Navigationsleiste bzw. Plus-Button. Ist die Seitenleiste oder ein Sheet offen, steht sie 16 über dem unteren Rand (Klasse `lo`), und Seitenleiste bzw. Sheet haben unten 80 Innenabstand, damit ihre letzten Einträge über die Snackbar gescrollt werden können. Deckend.
- **Tooltip** ("Tippen zum Anlegen"): in der App entfernt (12.5). Der Dummy zeigt ihn noch; Stil: `--inverse`, 12/500, Radius 4, 4 x 8 Innenabstand.
- **Rückmeldung beim Drücken (Ripple):** In der App Material-Ripple mit 10 % (hell) bzw. 12 % (dunkel) der Inhaltsfarbe, auf gefüllten Flächen 24 % (12.5). Der HTML-Dummy zeigt dafür nur die graue Fläche `background-image: linear-gradient(var(--press), var(--press))`, 100 ms; sie ist die Annäherung im Dummy, nicht die Vorgabe für die App.

## 5. Layout je Bildschirm

Handy 400 breit. Von oben: Statusleiste 32, Bildschirm, Gestenleiste 24. Die Navigationsleiste (72) liegt im Bildschirm unten.

### 5.1 Navigation

- Tabs **Kalender**, **Suche**, **Einstellungen** in der Navigationsleiste. Sichtbar auf den drei Tabs und den Einstellungs-Unterseiten. Termin-Detail, Formular, Wiederholung, Import, Kalender-Einstellungen, Freigaben, Abonnements, Teilnehmer-Suche, Login, Warten, Berechtigungen liegen darüber ohne Navigationsleiste.
- **Suche:** Der Tab öffnet im Dummy eine funktionierende Suche (5.13) über alle Termine, auch vergangene, in Titel, Ort und Beschreibung, nach Datum sortiert. Tippen auf einen Treffer öffnet die Detailansicht. In der App ist die Suche Stufe 2 (SU-01, SU-02).
- **Zurück** in der Reihenfolge von AN-18.

### 5.2 Hauptansicht (Tab "Kalender")

1. **Obere Leiste 56** (`--bar`): links Menü-Icon (drei Striche, `--label`, 16 vom Rand, Klasse `.top .mbtn` ohne Außenabstand), öffnet die Seitenleiste. Mitte: Titel 18/600, zentriert, einzeilig: Arbeitswoche und Woche "Dezember 2026 · KW 50" (KW-Teil `--label-2`, nur bei ES-03), Monatswechsel "Dez. / Jan. 2027 · KW 1", Monat und Tagesansicht "Dezember 2026". Rechts "Heute" als Textbutton 14/600 (16 seitlich, 48 hoch): `--accent`, wenn heute nicht sichtbar ist, sonst `--label-3` (GE-11, bleibt antippbar).
2. **Umschalter-Zeile 52** (gleiche Fläche `--bar`): Segmentbutton 36 hoch, 16 Rand, unten 12 Abstand.
3. **Sync-Hinweis 32** (nur wenn nötig, SY-09): volle Breite, Text mittig 12/600 mit Icon 16. Offline oder wartend: `--fill-3`, `--label-2`. Konflikt oder Anmeldung abgelehnt: `--warning`, weiß.
4. 1 px `--sep`.
5. **Inhalt** (5.3 bis 5.5) bis zum unteren Rand, läuft unter der Navigationsleiste durch (dort unscharf sichtbar). Die Zeitachse und die Liste der Tagesansicht haben unten 160 Innenabstand (Navigationsleiste 72 + Plus-Button 56 + 2 x 16), damit auch der letzte Termin unter dem Plus-Button hervorgescrollt werden kann.
6. **Plus-Button** rechts 16, 16 über der Navigationsleiste.
7. **Navigationsleiste 72.**

### 5.3 Arbeitswoche und Woche

- Stundenspalte links 50, Uhrzeiten "07:00" 12 `--label-2`, mittig, auf der Linie zentriert. Aktuelle Uhrzeit in `--now` 12/700 auf Höhe der Jetzt-Linie, die Stundenbeschriftung daneben wird bei Überschneidung ausgeblendet (AN-13).
- Tageskopf 56: Wochentag 12/600 `--label-2` oben, Tageszahl 18/400 in Kreis 36. Heute: Wochentag `--accent`, Kreis `--accent-fill`, Zahl weiß. Kein KW im Kopf.
- Ganztagsleiste direkt darunter: Balken 18 hoch, 4 Abstand, Radius 4, 12/600, voll gefärbt, alle Reihen sichtbar (keine Höhenbegrenzung, kein inneres Scrollen). Fehlt ohne Ganztags-Termine.
- 1 px `--sep`, dann die Zeitachse: Stundenhöhe Standard 60, per Pinch (AN-08) zwischen 14 (24 Stunden passen auch auf kleine Bildschirme) und 160, Stunden- und Halbstundenlinien, Spaltenlinien `--grid`. Wochenende in "Woche" `--fill-3` (AN-14).
- Termine: voll gefärbt, Radius 6, Innenlinie 1 px `--ink` 30 %, außen 1 px `--bg`. Titel 12/600, höchstens 2 Zeilen mit "..." (ab 90 Blockhöhe 4 Zeilen), darunter Uhrzeit 11. **Überlappende Termine stehen immer nebeneinander** (AN-10), jede Spur `100 % / Spuren` breit mit 1 px Abstand, auch wenn eine Spur schmal wird; nie versetzt übereinander gestapelt. Schmale Spuren kürzen nur den Text. Kurz (unter 34 hoch): eine Zeile. Schmal (unter 44 breit): Titel 11, ohne Uhrzeit. Nur lesbar: helle Schraffur. Vergangen: abgeschwächt (AN-15). Eigene Terminfarbe [S2] ersetzt `--c`.
- Jetzt-Linie: 2 px `--now` in der heutigen Spalte mit Punkt 8 links, über die anderen Spalten 1 px `--now` 40 %.

### 5.4 Tagesansicht

Vollbild-Liste der Termine eines Tages (Agenda, wie im Samsung-Kalender), ohne Zeitachse, Stundenspalte und Raster (AN-05, AN-19). Obere Leiste (Menü, Titel, "Heute"), Umschalter (kein Segment gewählt), Plus-Button und Navigationsleiste wie in 5.2. Die Tagesansicht steht nicht im Umschalter. Erreichbar über erneutes Tippen auf den ausgewählten Tag mit Terminen im Monat (GE-06), über Tippen auf einen Tag im Widget (WI-04, 6.13) und über die Benachrichtigung "Termin gelöscht" (ER-08, 6.12).

- **Kopf** `.ag-head`: 56 hoch, 4 Innenabstand links, 16 rechts, 1 px `--sep` unten. Ganz links der Icon-Button mit Zurück-Pfeil (`ibtn dback`, Button von 4 bis 52, Icon 24 in `--label`, dadurch 16 vom Rand wie die Zurück-Pfeile der Unterbildschirme und das Menü-Icon der Hauptleiste), dann der Kreis 36 mit der Tageszahl von 56 bis 92 (`.dd`, Außenabstand 0 8px 0 4px, 18/400; an Tagen, die nicht heute sind, getönt: Fläche `--day-circle`, Ziffern `--day-ink`; heute `--accent-fill` mit `--on-accent`), daneben ab x = 100 Wochentag 16/500 (`.dn`, `--label`, heute `--accent`) und Datum "9. Dezember" 14 `--label-2` (`.dt`), beide einzeilig mit "...". Der Kopf hat keinen `gap`, die Abstände stehen in den Außenabständen. Der Text beginnt damit an derselben linken Kante (x = 100) wie die Titel der Zeilen. Der Pfeil wirkt wie Zurück in der Tagesansicht (AN-05): zurück zur Monatsansicht mit dem Monat des gerade gezeigten Tages und diesem Tag ausgewählt, auch nach Wischen auf einen anderen Tag.
- **Liste** `.ag-scroll`: senkrecht scrollbar, 8 Innenabstand oben, 160 unten (5.2).
- **Zeile** `.ag-row`: mindestens 56 hoch, 16 seitlich, 8 oben und unten, 12 Abstand zwischen den Teilen. Neutral, ohne Füllung in der Kalenderfarbe (wie die Suchtreffer 5.13 und die Tagesliste des Samsung-Kalenders). Ripple beim Drücken (4, 12.5), mit Maus leichte Hover-Fläche. Von links nach rechts:
  - Zeitspalte `.ag-time`, 56 breit, tabellarische Ziffern: Beginn 14/500 `--label` über Ende 12 `--label-2`. Bei ganztägigen Terminen "Ganztägig" 12/500 `--label-2` (`.ag-time.ad`).
  - Farbbalken `.ag-bar`: 4 breit, volle Zeilenhöhe, Radius 2, Kalenderfarbe (`--c`, bzw. eigene Terminfarbe [S2]).
  - `.ag-ev` mit Titel `.ag-t` (16/24, höchstens 2 Zeilen mit "...") und optional der Unterzeile `.ag-s` (14 `--label-2`, eine Zeile mit "...").
- **Reihenfolge:** zuerst ganztägige und mehrtägige Termine (längere zuerst, dann nach Beginn, dann Titel), Zeitspalte "Ganztägig". Mehrtägige Termine mit Uhrzeiten zeigen am ersten Tag den Beginn über "Beginn", an den Tagen dazwischen "Ganztägig", am letzten Tag das Ende über "Ende". Danach, nur wenn es beide Arten gibt, die Trennlinie `.ag-sep` (1 px `--sep`, 4 Abstand oben und unten, 16 seitlich), dann die Termine mit Uhrzeit nach Beginn, Ende, Titel.
- **Unterzeile:** bei eintägigen Terminen nur der Ort. Bei mehrtägigen Terminen der Zeitraum (Datum bzw. bei Terminen mit Uhrzeit Datum und Uhrzeit von Beginn und Ende), dann " · Ort".
- **Überlappende Termine** sind aufeinanderfolgende Zeilen, keine Spuren (AN-10).
- **Jetzt-Markierung** `.ag-now` (`id="agnow"`), nur an heute: 16 hoch, links die aktuelle Uhrzeit in der Zeitspalte (12/700 `--now`, Zeilenhöhe 16), daneben die Linie `.ag-nl` (2 px `--now`) mit Punkt 8 am linken Ende. Sie steht vor der ersten Zeile mit Uhrzeit, die nach jetzt beginnt, bzw. nach der letzten, wenn keine mehr folgt. Ohne Termine mit Uhrzeit gibt es sie nicht. Die Uhrzeit und die Stelle werden laufend nachgeführt (`updateNow()`).
- **Vergangene Termine:** abgeschwächt wie in der Woche (Klasse `past`, `--past-fade`, AN-15), aber nur Titel (`.ag-t`), Farbbalken (`.ag-bar`) und Beginnzeit (`.ag-time b`). Endzeit, Unterzeile und "Ganztägig" behalten ihre normalen Farben. **Konflikt:** Warnsymbol 14 in `--warning` vor dem Titel. **Nur lesbare Kalender:** keine Kennzeichnung in der Liste (der Dummy hat dafür kein Symbol, die Wochenansichten behalten die Schraffur).
- **Leerer Tag:** Text "Keine Termine an diesem Tag." (`.empty-t.ag-empty`, 14 `--label-2`, 16 Abstand oben).
- **Bedienung:** Tippen auf eine Zeile öffnet die Detailansicht (GE-04), Zurück führt zur Liste an derselben Scrollposition. **Keine Termin-Gesten:** langes Drücken tut nichts, kein Verschieben, keine Dauer-Änderung, kein Pinch, kein Strg + Mausrad-Zoom, kein Doppeltippen (7). Neue Termine nur über den Plus-Button (GE-08). Wischen nach links oder rechts wechselt den Tag (GE-10). "Heute" springt zu heute und scrollt, wenn heute gezeigt wird, zur Jetzt-Markierung (GE-11). Zurück-Pfeil, Esc und Zurück-Geste führen zum Monat des gezeigten Tages mit diesem Tag ausgewählt. Der Wechsel in eine Wochenansicht beginnt die Zeitachse bei der aktuellen Uhrzeit.
- **Erste Scrollposition:** andere Tage oben. Heute so, dass die Jetzt-Markierung etwa 72 vom oberen Rand der Liste steht, wenn sie sonst nicht sichtbar wäre.

### 5.5 Monat

- Wochentage 28 hoch, 11/500 `--label-2`. KW-Spalte 28 breit links ("KW", Zahlen 11 `--label-3`), nur bei ES-03.
- Raster mit waagerechten und senkrechten Linien `--grid`. Tageszahl 12/500 in Kreis 24, oben mittig, 4 vom Rand. Heute: Kreis `--accent-fill`. Ausgewählt: die Zahl steht in einem getönten Kreis (`--day-circle`, Ziffern `--day-ink`, 24 wie der Kreis von heute, Gewicht 600; `--accent-soft` bleibt unverändert), ohne Umrandung, Ring, Schatten, Zelltönung und fette Zahl, ohne Layoutsprung (`.mc.sel .dn`). Heute bleibt gefüllt, auch wenn ausgewählt (`.mc.td.sel .dn`, Gewicht 500). Die Tönung der Zellen beim Ziehen eines mehrtägigen Bereichs (`.mc.hl`) bleibt. Andere Monate: Zahl `--label-3`, Balken 50 %.
- Balken 16 hoch, 2 Abstand, Radius 4, 11/600, voll gefärbt, ab 30 unter Zellenoberkante, alle Termine gleich (AN-04). "+N" 11/600 `--label-2`.

### 5.6 Seitenleiste (Android-Navigationsschublade)

- Von links, Breite min(320, 86 %), volle Höhe, Radius rechts 16, durchscheinend `--bar` mit Unschärfe, `--el1`. Abdunklung 32 % über allem Übrigen einschließlich Navigationsleiste. Öffnen nur über das Menü-Icon, schließen über Abdunklung, Zurück oder Wischen nach links.
- Inhalt, ohne Karten, als Android-Liste:
  1. **Kontokopf** 88: 24 oben, 28 seitlich: Avatar 40 (Initialen, `--accent-soft`, `--accent`), daneben Name 16/600 und Server 14 `--label-2`. Tippen öffnet Einstellungen > Konto; Zurück führt von dort direkt zum Kalender (nicht zur Einstellungs-Wurzel, 12.5). Darunter 1 px `--sep` mit 28 Rand.
  2. Je Gruppe ("Eigene Kalender", "Geteilt", "Gruppen", "Abonnements" [S2]) eine Überschrift 14/500 `--label-2` (16 oben, 8 unten, 28 seitlich) und Zeilen 56 mit 28 seitlich, in dieser Reihenfolge: **[Farbpunkt 16][Name][Stift][Schalter]**. Farbpunkt nur Anzeige (kein Farbblatt mehr, die Farbe wird nur in den Kalender-Einstellungen geändert), Name 16 und darunter bei Bedarf "nur lesen" bzw. "Abonnement" 12 `--label-2`, Stift 40 öffnet die Kalender-Einstellungen [S2] (6.1), auch bei nur lesbaren, geteilten und Abo-Kalendern, Schalter (KA-02). **Tippen auf die Zeile blendet den Kalender ein oder aus.** Die Glocke für Änderungsbenachrichtigungen ist aus der Seitenleiste entfernt (der Schalter steht in den Kalender-Einstellungen, ER-08). TalkBack: ein Schalter-Knoten "<Name> anzeigen, <Hinweis>" und getrennt der Stift.
  3. (Entfallen am 09.12.2026: der Hinweis "Ausgeblendete Kalender werden weiter abgeglichen ..." steht nicht mehr in der Seitenleiste, 12.5.)
  4. 1 px `--sep`, dann Einträge 56 mit Icon 24 und Text 14/500 (28 seitlich): "Neuer Kalender" [S2], "Abonnement hinzufügen" [S2], ".ics-Datei importieren" (IM-05).

### 5.7 Gemeinsamer Aufbau der Unterbildschirme

- **Ansicht-Bildschirme** (Detail, Einstellungen, Kalender-Einstellungen, Freigaben): obere Leiste 56 mit Zurück-Pfeil links, Aktionen rechts, ohne Titel in der Leiste. Großer Titel im Inhalt 28/36 700, 8 unter der Leiste, 16 seitlich (Einstellungen-Wurzel 32/40 ohne Zurück). Inhalt scrollt unter der durchscheinenden Leiste durch.
- **Bearbeiten-Bildschirme** (Formular, Wiederholung, Neuer Kalender, Abonnement hinzufügen, Import): Android-Vollbilddialog: Leiste 56 mit Schließen-x links, Titel 22/500 links daneben, rechts gefüllter Button "Speichern" (bzw. "Fertig", "Anlegen", "Hinzufügen", "Importieren"). Kein großer Titel im Inhalt.
- **Fußleiste** (wo vorgesehen): angedockt unten, `--bar` mit Unschärfe, 1 px `--sep` oben, 12 Innenabstand oben und unten, 16 seitlich, Button volle Breite 48.

### 5.8 Termin-Detail

Leiste: Zurück; rechts Bearbeiten-Stift (nur bei beschreibbaren Kalendern und nicht bei Einladungen, TN-04) und Menü mit drei Punkten [S2] ("Duplizieren", "Teilen", 6.11). Darunter:

1. Farbstreifen 4 über die volle Breite in Kalender- bzw. Terminfarbe.
2. Titel 28/700, 16 oben.
3. Hinweise (nur lesbar, Konflikt) als Hinweisfläche `--fill-3` bzw. `--warning` 14 %, Radius 12.
4. **Einladung** [S2] (wenn man eingeladen ist): Gruppe mit "Einladung von Anna Muster" 14 `--label-2` und darunter Segmentbutton "Zusagen | Vielleicht | Absagen" volle Breite, gewählte Antwort `--accent-soft` (6.9).
5. Gruppe: Zeit, Wiederholung, Kalender (Farbpunkt 12, Name, "Gruppenkalender - nur lesen"), Ort mit Karten-Button 40 rechts, Sichtbarkeit [S2] ("Nur belegt anzeigen", wenn nicht öffentlich).
6. "Teilnehmer" [S2]: Gruppe, Zeilen 64: Avatar 40, Name 16 und E-Mail 14 `--label-2`, rechts Status (6.9). Organisator mit Zusatz "Organisator".
7. "Erinnerungen": Gruppe.
8. "Beschreibung": Gruppe, Text 16/24.
9. Fußleiste mit "Termin löschen": Rahmen-Button rot, volle Breite, Mülleimer 20 (TE-08). Fehlt bei nur lesbaren Kalendern und bei Einladungen.

### 5.9 Formular (Vollbilddialog)

Leiste: x, "Neuer Termin" bzw. "Termin bearbeiten", "Speichern". Felder mit 16 Abstand:

1. Titel (Feld).
2. Kalender: Chips in einer waagerecht scrollbaren Reihe, nur beschreibbare Kalender, gewählter in seiner Farbe. Bei "Nur dieser Termin" gesperrt (40 %) mit Hinweis 12.
3. Gruppe: "Ganztägig" mit Schalter; "Beginn" und "Ende" mit Datums- und Uhrzeit-Pille (36 hoch, Radius 8, `--fill-2`, 16/500). Fehler darunter.
4. Wiederholung: Feld mit Zusammenfassung und Pfeil, öffnet 5.10.
5. Erinnerungen: Eingabe-Chips mit x und Chip "+ Erinnerung" (öffnet ein Sheet mit Auswahl). Hinweis ER-11 bei geteilten Kalendern.
6. Ort: Feld mit Karten-Button rechts im Feld. Ortsvorschläge [S2] beim Tippen (6.10).
7. Teilnehmer [S2]: Eingabe-Chips mit Avatar 24 und Name, "+ Teilnehmer" öffnet die Suche (6.8).
8. Farbe [S2]: Chip "Kalenderfarbe" und dahinter Farbkreise 32 aus `PAL`, gewählt mit 2 px Ring `--label` (TE-05).
9. Sichtbarkeit [S2]: Auswahl-Chips "Öffentlich", "Nur belegt", "Privat", Hinweis 12 darunter (TE-06).
10. Beschreibung: mehrzeiliges Feld, mindestens 120 hoch.

### 5.10 Wiederholung (Vollbilddialog)

Leiste: Zurück-Pfeil, "Wiederholung", "Fertig". "Wiederholen": Auswahl-Chips Nie, Täglich, Wöchentlich, Monatlich, Jährlich. "Intervall": Gruppe "Alle [-] 2 [+] Wochen" (Stepper als Kapsel `--fill-2`, Buttons 40). Wöchentlich: sieben Kreise 40 (gewählt `--accent-fill`). Monatlich: Gruppe mit Radio-Zeilen. "Ende": Gruppe mit Radio-Zeilen Nie, Am [Datum], Nach [-] 10 [+] Terminen. Zusammenfassung als Gruppe.

### 5.11 Einstellungen (Tab)

- **Wurzel:** "Einstellungen" 32/40, Konto-Karte (Gruppe, 72: Avatar 48, Name 18/600, Server 14), dann Abschnitte "Allgemein" (Darstellung, Kalender, Erinnerungen), "Synchronisation" (Synchronisation), "App" (Updates, Über die App). Zeilen 72 zweizeilig: Icon in Kreis 40 (`--accent-soft`, `--accent`), Titel 16, aktueller Wert 14 `--label-2`, Pfeil rechts.
- **Unterseiten** (Zurück, großer Titel, Navigationsleiste sichtbar): Optionen als Auswahl-Chips mit Beschriftung darüber, Schalter als Gruppenzeile, Werte als Gruppe mit Schlüssel links und Wert rechts.

| Unterseite | Inhalt |
|---|---|
| Konto | Server, Benutzer; "Abmelden" Rahmen-Button rot, volle Breite (KO-06) |
| Darstellung | Design: System, Hell, Dunkel (DA-02); Sprache: folgt dem Gerät, Hinweis mit Link zur Android-Spracheinstellung [S2, DA-04] |
| Kalender | Wochenbeginn; Kalenderwochen anzeigen (Schalter); Standarddauer |
| Erinnerungen | Standard für Termine mit Uhrzeit; Standard für ganztägige Termine; Berechtigungen (Zeilen mit "Erlaubt" oder "Öffnen") |
| Synchronisation | Letzter Sync, Wartende Änderungen, Fehler; Intervall; "Jetzt synchronisieren" (tonal, volle Breite) |
| Updates | Installierte Version; "Nach Updates suchen" |
| Über die App | Version, Lizenz GPLv3, Hinweis "inoffiziell" |

### 5.12 Login, Warten, Berechtigungen, Import

- **Login:** ohne Leiste, 56 unter der Statusleiste, 24 seitlich, linksbündig: "NC Kalender" 14/600 `--accent`, Titel "Mit Nextcloud verbinden" 32/40, 32 Abstand, Feld "Serveradresse", Hilfetext 14 `--label-2`, Fehler `--danger`, 16 Abstand, Button "Im Browser anmelden" gefüllt, volle Breite 48. Unten mittig 12 `--label-3` "Inoffizielle App für Nextcloud · GPLv3".
- **Warten:** gleiches Raster, Text, Spinner 24 mit "Warte auf Bestätigung ...", Button "Abbrechen" tonal volle Breite.
- **Berechtigungen:** großer Titel "Fast geschafft", Text, zwei Gruppen mit Erklärung und rechts "Öffnen" (tonal klein) bzw. "Erlaubt" `--positive`. Fußleiste "Weiter zum Kalender".
- **Import (.ics):** Vollbilddialog "Termine importieren" mit "Importieren". Zeile mit Dateiname, je Termin eine Gruppe, "Kalender" als Chips (IM-02).

### 5.13 Suche (Aufbau für später)

Leiste mit Suchfeld (52, Radius 26, `--group`, Lupe links, x rechts), darunter Treffer nach Datum gruppiert: Datumsüberschrift 14/500, Zeilen 72 mit Farbbalken 4 x 40 links (Radius 2), Titel 16, Zeit und Ort 14 `--label-2`. Tippen öffnet die Detailansicht (SU-02). Im Dummy über den Tab "Suche" erreichbar.

### 5.14 Benachrichtigungen

Android-Benachrichtigung oben (8 unter der Statusleiste, 8 seitlich, Radius 24, deckend `--glass-solid` wie eine echte Android-Benachrichtigung): Kopfzeile 12 `--label-2` mit App-Symbol 18 und Zeit, Titel 16/500, Text 14 `--label-2`. Erinnerung (ER-03) und Änderungsbenachrichtigung [S2] (6.12) sehen gleich aus.

## 6. Funktionen der Stufe 2 und später (im Dummy normal sichtbar)

### 6.1 Kalender-Einstellungen [S2]

Aus der Seitenleiste (Stift in der Zeile des Kalenders). Ansicht-Bildschirm, großer Titel = Kalendername. Ein kleiner Drehkreis am Ende des Titels zeigt, dass gespeichert wird (kein Sprung im Layout).

- **Eigener Kalender:** Feld "Name" (Speichern beim Verlassen des Feldes, KA-04); "Farbe": Farbkreise 36 in Reihen (KA-03), danach der Kreis "Eigene Farbe" (Dialog siehe unten); jede Wahl geht an den Server (offline: Dialog aus KA-06, Farbe unverändert); der Abschnitt fehlt bei Kalendern, deren Farbe der Server nicht ändern lässt (Systemkalender); Gruppe mit Schalter "Anzeigen" (KA-02); Abschnitt "Freigaben" (6.4) mit Zeile "Geteilt mit 2 Personen" und Pfeil; Abschnitt "Öffentlicher Link" [KANN] (6.5); Fußleiste "Kalender löschen" Rahmen-Button rot (KA-05).
- **Geteilter oder Gruppenkalender:** Name nur als Text, darunter "Geteilt von Anna Muster" bzw. "Gruppe Familie" und "Nur lesen" oder "Lesen und schreiben"; Farbe (auch bei nur lesbaren Kalendern, gilt je Nutzer); Schalter "Anzeigen"; Schalter "Bei Änderungen durch andere benachrichtigen" (ER-08, Standard aus) (der Hinweis zum nächsten Sync ist entfallen, 12.5). Kein Löschen.
- **Abonnement** [S2]: Name, Farbe (änderbar), Adresse als Text (14 `--label-2`, umbrechend), Schalter "Anzeigen", Hinweis "Abonnements sind nur lesbar."
- **Eigene Farbe:** Nach den 8 Palettenkreisen folgt ein Kreis "Eigene Farbe"; er ist gewählt, wenn die Serverfarbe keine Palettenfarbe ist. Er steht auch in "Neuer Kalender" und "Abonnement hinzufügen". Er öffnet den Dialog "Eigene Farbe" mit einer Vorschau "Termin" (Schriftfarbe automatisch), den Reglern Farbton (0 bis 360), Sättigung und Helligkeit (je 0 bis 100; Fokusring bei Tastaturfokus), einem Hex-Feld #RRGGBB (Fehler erst beim Verlassen des Feldes oder bei "Fertig", solange der Wert ungültig ist; beim Einfügen von #RRGGBBAA bleiben die ersten 6 Ziffern) und den Knöpfen "Abbrechen" und "OK" (OK nur bei gültiger Farbe). Der Dialog rückt über die Tastatur. Sehr helle Farben bekommen an Farbkreisen, am Punkt der Seitenleiste und an der Vorschau eine dünne Kontur (Sehhilfe, kein WCAG-Nachweis).
- Ohne Serververbindung zeigen Aktionen, die den Server brauchen (Umbenennen, Löschen, Freigaben, Link, Farbe), einen Dialog "Keine Verbindung zum Server. Dafür musst du im Heimnetz oder per VPN verbunden sein." (KA-06). Nur Anzeigen geht offline.

### 6.2 Neuer Kalender [S2]

Vollbilddialog "Neuer Kalender" mit "Anlegen": Feld "Name", "Farbe" (Farbkreise und "Eigene Farbe"). Danach Snackbar "Kalender angelegt" und der Kalender erscheint in der Seitenleiste.

### 6.3 Kalender löschen [S2]

Dialog "Kalender löschen?", Text: "Alle Termine in "Persönlich" werden gelöscht, auch für alle 2 Personen, mit denen der Kalender geteilt ist. Das lässt sich nicht rückgängig machen." Buttons "Abbrechen", "Löschen" (`--danger`).

### 6.4 Freigaben [S2]

Ansicht-Bildschirm "Freigaben" (aus 6.1):

- Oben Button "Person oder Gruppe hinzufügen" (tonal, volle Breite mit Personen-Plus-Icon).
- Gruppe mit Zeilen 72: Avatar 40 (Gruppen mit Gruppen-Icon statt Initialen), Name 16, darunter "Nutzer" bzw. "Gruppe" 14 `--label-2`, rechts Rechte-Chip "Nur lesen" bzw. "Lesen und schreiben" mit Pfeil nach unten. Tippen auf den Chip öffnet ein Sheet: zwei Radio-Zeilen "Nur lesen", "Lesen und schreiben" und darunter Zeile "Freigabe entfernen" in `--danger` (FR-02).
- Leerer Zustand: Text 14 `--label-2` "Noch mit niemandem geteilt."
- **Hinzufügen:** Vollbild "Teilen mit": Suchfeld (wie 5.13) mit Platzhalter "Name von Person oder Gruppe", Ergebnisse als Zeilen 72 (Avatar, Name, "Nutzer"/"Gruppe"), Tippen fügt mit "Nur lesen" hinzu, Snackbar "Mit Anna Muster geteilt". Ohne Verbindung Hinweis wie KA-06.

### 6.5 Öffentlicher Link [KANN]

In 6.1 Gruppe "Öffentlicher Link": Schalter "Link aktiv". Ist er an: darunter der Link 14 `--label-2` (einzeilig gekürzt) und zwei Textbuttons "Kopieren" und "Teilen" (Android-Teilen). Hinweis 12: "Der Link funktioniert nur für Leute, die deinen Server erreichen (Heimnetz oder VPN)." Ausschalten fragt per Dialog "Link entfernen?".

### 6.6 Abonnements [S2]

- In der Seitenleiste Abschnitt "Abonnements" mit den in Nextcloud bestehenden Abos (FR-04), Zeilen wie Kalender, Unterzeile "Abonnement".
- **Hinzufügen** (aus der Seitenleiste): Vollbilddialog "Abonnement hinzufügen" mit "Hinzufügen": Feld "Adresse" (Platzhalter "https://... oder webcal://..."), Feld "Name", "Farbe" (Farbkreise und "Eigene Farbe"). Hinweis 12: "Das Abonnement wird in Nextcloud angelegt und ist auch im Webkalender sichtbar." (FR-05).

### 6.7 Einstellungs-Hinweis Sprache [S2]

Keine eigene Sprachauswahl. In "Darstellung" ein Hinweis "Die Sprache folgt deinem Gerät (Deutsch oder Englisch)." mit Textbutton "Android-Spracheinstellung öffnen" (DA-04). Der Dummy bleibt deutsch.

### 6.8 Teilnehmer im Formular [S2]

- Feld "Teilnehmer" (5.9 Punkt 7). "+ Teilnehmer" öffnet den Vollbilddialog "Teilnehmer hinzufügen" mit "Fertig": Suchfeld "Name oder E-Mail-Adresse", darunter Abschnitte "Nextcloud-Nutzer" und "Kontakte" (Zeilen 72: Avatar, Name, E-Mail). Sieht die Eingabe wie eine E-Mail-Adresse aus, steht oben die Zeile "E-Mail-Adresse hinzufügen: name@beispiel.de" mit Brief-Icon. Gewählte Teilnehmer stehen als Eingabe-Chips über den Ergebnissen.
- Ohne Verbindung: Hinweis "Suche braucht eine Verbindung zum Server. E-Mail-Adressen kannst du trotzdem eingeben." (TN-01).
- Sind externe E-Mail-Adressen dabei, steht im Formular unter dem Feld 12 `--warning`: "Externe Teilnehmer können nicht über den Link in der Einladung antworten, weil dein Server nur im Heimnetz oder per VPN erreichbar ist."

### 6.9 Einladungen beantworten und Antworten sehen [S2]

- **Status je Teilnehmer** (Detail, TN-02): Icon 20 und Text 14: "Zugesagt" Häkchen `--positive`, "Abgesagt" x `--danger`, "Vielleicht" Fragezeichen `--warning`, "Offen" Uhr `--label-3`.
- **Eigene Antwort** (TN-03): Segmentbutton "Zusagen | Vielleicht | Absagen" in der Einladungs-Gruppe. Nach dem Tippen Snackbar "Antwort gesendet" bzw. offline "Antwort wird gesendet, sobald der Server erreichbar ist".
- **Eingeladen** (TN-04): kein Bearbeiten-Stift, kein "Termin löschen" (entschieden in 12.3).

### 6.10 Ortsvorschläge [S2]

Beim Tippen ins Feld "Ort" erscheint direkt darunter eine Liste (Menü-Fläche, Radius 12, `--el1`, höchstens 5 Zeilen 48): Uhr-Icon 20 `--label-3`, Ort 16 mit fett hervorgehobenem Treffer. Tippen übernimmt den Ort, die Karte öffnet sich nicht (TE-03, TE-04).

### 6.11 Duplizieren und Teilen [S2]

Menü mit drei Punkten in der Detail-Leiste: "Duplizieren" (Kopieren-Icon) öffnet das Formular "Neuer Termin" mit allen Angaben (TE-09), "Teilen" (Teilen-Icon) öffnet ein Sheet "Termin teilen" mit zwei Zeilen "Als .ics-Datei" und "Als Text" (TE-10). Danach würde das Android-Teilen-Menü erscheinen; der Dummy zeigt eine Snackbar "Android-Teilen-Menü würde sich öffnen".

### 6.12 Änderungsbenachrichtigungen [S2]

Benachrichtigung wie 5.14: Titel "Familie: Termin geändert", Text "Anna Muster hat "Elternabend" auf Do., 11. Dez., 19:00 verschoben." Weitere Fälle "Neuer Termin", "Termin gelöscht". Tippen öffnet die Detailansicht (bei "gelöscht" die Tagesansicht des betreffenden Tages, 5.4). Ein- und ausschalten über die Glocke in der Seitenleiste oder in 6.1. Im Dummy über die Demo-Steuerung auslösbar.

### 6.13 Widgets [S2]

Startbildschirm-Demo, aufrufbar aus der Demo-Steuerung ("Startbildschirm") und mit der Home-Taste der Gestenleiste. Ersetzt den Bildschirm im Handy, ohne App-Leisten:

- Hintergrundbild: ruhige Fläche (hell `linear-gradient(170deg,#C9D3CC,#E7E1D6)`, dunkel `linear-gradient(170deg,#1E2724,#2A2622)`), Statusleiste darüber.
- **Monats-Widget** (4 x 4, WI-01): oben 16, 16 seitlich, Höhe 300, Radius 24, Fläche `--bg` 92 % mit Unschärfe. Kopf 44: "Dezember 2026" 16/600 links, rechts zwei Pfeile 40 (vorheriger, nächster Monat). Wochentage 11 `--label-2`. Raster 6 x 7, Zahl 12 in Kreis 22 (heute `--accent-fill`), darunter in einer Zeile bis zu drei Punkte 5 x 5 in Kalenderfarbe (3 Abstand), bei mehr Terminen ein vierter Punkt in `--label-3`. Keine gestapelten Striche, kein "+" über der Zahl. Unter 640 Fensterhöhe werden beide Widgets kleiner (Zeilenhöhe und Schrift verkleinert, Aufbau gleich).
- **Wochen-Widget** (4 x 2, WI-02): 16 darunter, Höhe 160, gleiche Fläche. Sieben Spalten: Wochentag 11 und Zahl 14 (heute Kreis), darunter bis zu drei Termin-Balken 16 hoch, 10/600, voll gefärbt.
- Darunter eine Reihe mit vier App-Symbolen 56 (NC Kalender: Kalender-Glyphe weiß auf `--accent-fill`, Radius 16; drei neutrale Apps "Uhr", "Fotos", "Notizen" mit passendem Strich-Icon 24 in `--label-2` auf weißer Fläche 80 % bzw. dunkel `#2B2B2E`, keine leeren Kacheln) mit Namen 12/500: hell `#1B1B1F` ohne Schatten, dunkel `#FFFFFF`.
- Tippen auf einen Termin öffnet die App mit dessen Detailansicht, Tippen auf einen Tag die Tagesansicht (WI-04). Zurück zur App über "App öffnen" in der Demo-Steuerung oder Tippen auf das App-Symbol.

### 6.14 Englisch [S2]

Alle Texte liegen in Sprachdateien (DA-03). Englisch folgt der Gerätesprache (DA-04). Der Dummy bleibt deutsch.

## 7. Termin-Gesten (Samsung-Art)

Gilt in Arbeitswoche und Woche. Die Tagesansicht hat keine Termin-Gesten (5.4). Monat bleibt bei GE-05 bis GE-07. Entspricht GE-01 bis GE-04 und GE-09 bis GE-15 in `ANFORDERUNGEN.md`.

- **Erkennen:** langes Drücken 400 ms ohne Bewegung über 8 px. Vorher waagerecht = Blättern, senkrecht = Scrollen. Beim Auslösen Vibration.
- **Auswahl:** Der Block wird angehoben (`--lift-shadow`), bekommt einen Ring 2 px `--bg` plus 1,5 px dunklere Kalenderfarbe und **zwei runde Ziehpunkte oben mittig und unten mittig** (12, weiß, 2 px Rand in Kalenderfarbe, Trefferfläche 44). Ist der Block niedriger als 44, reicht die Trefferfläche der Punkte nur nach außen, damit der Block selbst greifbar bleibt. Balken: Punkte links und rechts mittig.
- **Ziehen:** oberer Punkt = Beginn, unterer = Ende (mindestens 15 Minuten), Block = verschieben (auch auf andere sichtbare Tage), alles in 15-Minuten-Schritten mit Vibration je Schritt und beim Tageswechsel. Zeiten im Block aktualisieren sich, in der Stundenspalte zeigt eine Zeitpille (`--accent-fill`, 11/600) die gezogene Kante. Automatisches Scrollen in 56 px am oberen Rand bzw. über der Navigationsleiste. Während des Ziehens volle Spaltenbreite.
- **Während einer Auswahl:** kein Blättern, Scrollen und Pinch gehen.
- **Neuer Termin:** Entwurf in der Farbe des vorausgewählten Kalenders mit "Neuer Termin", Standarddauer, bleibt nach dem Loslassen markiert. In der App erscheint kein Tooltip "Tippen zum Anlegen" mehr (12.5); der Dummy zeigt ihn noch. Tippen auf den Entwurf öffnet das Formular, Tippen daneben, Zurück oder Ansichtswechsel verwerfen ihn.
- **Vorhandener Termin:** Speichern beim Beenden der Auswahl (Tippen daneben, Zurück, anderer Termin, App im Hintergrund). Serien: einmal die Frage WH-05, "Abbrechen" setzt zurück. Danach Snackbar "Termin geändert" mit "Rückgängig". Tippen auf den ausgewählten Termin öffnet die Detailansicht.
- **Nur lesbar, Einladungen (TN-04):** langes Drücken tut nichts.
- **Ganztags-Balken:** Auswahl nur in Arbeitswoche und Woche (die Tagesansicht hat keine Gesten, 5.4).
- **Doppeltippen (GE-15):** In Arbeitswoche und Woche öffnen zwei Tipps (am PC Doppelklick) auf eine freie Stelle der Zeitachse das Formular für einen neuen Termin direkt: der Tag unter dem Finger, Beginn auf 15 Minuten abgerundet wie beim Entwurf, Standarddauer, kein Entwurfsblock. Zwei Tipps innerhalb von 300 ms und 24 px (`tapOrDouble()`, `newAtPoint()`). Gilt nicht, wenn ein Entwurf oder eine Auswahl bestand, und nicht bei einem Tipp auf Termin, Balken, Ziehpunkt oder Tageskopf. Die Ganztags-Leiste tut nichts. Langes Drücken und Ziehen zum Anlegen bleibt. Nicht in der Tagesansicht. Das Panel "Bedienhilfe" hat dafür die Zeile "Doppeltippen in Arbeitswoche und Woche".

## 8. Bewegung

| Token | Wert | Für |
|---|---|---|
| `--dur-1` | 100 ms | Ripple und Farbwechsel |
| `--dur-2` | 200 ms | Bildschirmwechsel, Dialog, Menü, Snackbar |
| `--dur-3` | 300 ms | Blättern, Sheet, Seitenleiste |
| `--ease-out` | `cubic-bezier(.2,0,0,1)` | Erscheinen (Android "emphasized decelerate" angenähert) |
| `--ease-in-out` | `cubic-bezier(.2,0,0,1)` / `cubic-bezier(.3,0,.8,.15)` beim Schließen | Bewegungen |

- Blättern: 24 % seitlich und Einblenden. Bildschirm öffnen: 24 px von rechts plus Einblenden (Android "shared axis"). Sheet von unten, Seitenleiste von links, Dialog: Einblenden plus Skalierung 0,9 auf 1. Snackbar: 8 px von unten. Kein Federn.
- `prefers-reduced-motion`: nur Einblenden 100 ms.

## 9. Markup-Änderungen und Umbenennungen

Klassennamen bleiben, wo es geht. Änderungen gegenüber dem heutigen `index.html`:

| Bisher | Neu | Grund |
|---|---|---|
| `.appbar .btn.round` (runder Haken) | `.appbar .btn` mit Text "Speichern" / "Fertig" | Android-Vollbilddialog |
| Formular, Wiederholung, Import: `h1.ptitle` im Inhalt | `.appbar .ttl` in der Leiste, `h1.ptitle` entfällt | Vollbilddialog |
| `.appbar .ibtn` (Glas-Kreise) | `.appbar .ibtn` ohne Glas (nur CSS) | Android-Icon-Buttons |
| Zurück-Icon `back` (Chevron) | Pfeil nach links (`M20 12H4M10 6l-6 6 6 6`) | Android |
| `.dialog .dbtns` gestapelte Kapseln, zentriert | rechtsbündige Textbuttons (nur CSS) | Android-Dialog |
| `.fab` Kreis | Radius 16 (nur CSS) | Android-FAB |
| `#tabs` schwebende Kapsel | angedockte Navigationsleiste (nur CSS), Icon in `<span class="ti">` | Android-Navigationsleiste |
| `.drawer .dgrp`, `.drawer .improw`, `.acct` in der Seitenleiste | `.drawer .dgrp` ohne Kartenfläche, `.drawer .improw` als Listeneintrag, Kontokopf `.dhd` statt `.acct` | Android-Schublade |
| `.seg` Glas-Kapsel | `.seg` Segmentbutton mit Umriss (nur CSS) | Android |
| `.sheet` | gleiche Klasse, Griff-Maße neu (nur CSS) | Android |
| `#snackbar` Glas | `--inverse` (nur CSS) | Android |
| `.sel-hint` Glas-Pille | Tooltip `--inverse` (nur CSS) | Android |
| Seitenleiste: Panel-Abschnitt "Noch nicht im Dummy (Stufe 2 und später)" | entfällt ersatzlos | keine Stufen im Dummy |
| `.wk-head.day` (Tageskopf der Zeitachse), Tagesansicht mit Zeitachse | `.ag-head` und die Liste `.ag-scroll` (5.4), `.wk-head.day*` entfällt | Tagesansicht als Terminliste |
| `.mc.sel` (Zellenfläche, fette Zahl) | `.mc.sel .dn` (getönter Kreis), `.mc.td.sel .dn` (5.5) | Rückmeldung zum ausgewählten Tag |
| `.sel` | `.ev.sel,.bar.sel` | Auswahl gibt es nur noch an Terminen und Balken, `.sel` bezeichnet nicht mehr nebenbei die Monatszelle |

Neue Klassen für Abschnitt 6: `.av` (Avatar allgemein), `.prow` (Personenzeile), `.rights` (Rechte-Chip), `.st` mit `.yes`, `.no`, `.maybe`, `.open` (Antwortstatus), `.inv` (Einladungs-Gruppe), `.sugg` (Ortsvorschläge), `.swgrid` und `.sw` (Farbkreise), `.searchbar`, `.linkrow`, `.dhd` (Kontokopf der Seitenleiste), `.ditem` (Listeneintrag der Seitenleiste), `.bell` (Glocke), `.hs`, `.hs-apps`, `.wdg`, `.wdg-m`, `.wdg-w` (Startbildschirm und Widgets), `.ti` (Icon-Indikator der Navigationsleiste), `.tip` (Tooltip).

Neue Klassen der Tagesansicht (5.4): `.ag` (Pager der Ansicht), `.ag-head` (Kopf, mit `.dback`, `.dd`, `.dtx`, `.dn`, `.dt`, heute `.td`), `.ag-scroll` (Liste), `.ag-row` (Zeile, mit `past`), `.ag-time` (Zeitspalte, mit `.ad` für "Ganztägig"), `.ag-bar` (Farbbalken), `.ag-ev` (Titel und Unterzeile), `.ag-t` (Titel), `.ag-s` (Unterzeile), `.ag-sep` (Trennlinie), `.ag-now` mit `.ag-nl` (Jetzt-Markierung, `id="agnow"`), `.ag-empty` (leerer Tag).

Weitere Skript-Punkte: `inkFor()` und `--c`/`--ink` wie bisher; `past` wie bisher; Klasse `here` an "Heute", wenn heute sichtbar; Klasse `we` an Wochenend-Spalten; Startbildschirm als eigener Stapel-Eintrag `{t:'home'}`; die Tagesliste baut `rDay()` mit `agRow()` je Zeile, die Jetzt-Markierung setzt `updateNow()`, das Doppeltippen erkennt `tapOrDouble()` und legt `newAtPoint()` an.

## 10. CSS

Ersetzt den gesamten Inhalt von `<style>`.

```css
/* ====================================================================
   NC Kalender Klickdummy - Fassung 4 (Android, leicht durchscheinend)
   ==================================================================== */

/* ---------- Tokens hell ---------- */
:root{
  color-scheme:light;
  --font:system-ui,Roboto,"Segoe UI Variable Text","Segoe UI",-apple-system,"Noto Sans",sans-serif;

  --page:#E8E8EC;--bg:#FFFFFF;--bg-grouped:#FFFFFF;--group:#F3F3F6;--surface:#F3F3F6;
  --bar:rgba(255,255,255,.90);--bar-solid:#FFFFFF;
  --glass-thick:rgba(250,250,252,.90);--glass-solid:#F7F7F9;
  --frame:#121214;--panel-line:rgba(0,0,0,.08);

  --label:#1B1B1F;--label-2:#5F636B;--label-3:#8E9099;
  --outline:#C4C6CF;--sep:#E4E4EA;--grid:#ECECF0;--grid-half:#F4F4F7;
  --fill:rgba(120,120,128,.20);--fill-2:rgba(120,120,128,.12);--fill-3:rgba(120,120,128,.07);
  --press:rgba(27,27,31,.10);

  --accent:#0878BA;--accent-fill:#0878BA;--on-accent:#FFFFFF;
  --accent-soft:color-mix(in srgb,var(--accent) 14%,transparent);
  --focus:var(--accent);
  --now:#E5322D;--danger:#C62828;--warning:#B25000;--positive:#1E8A3C;
  --inverse:#2F3033;--on-inverse:#F1F0F4;--inverse-accent:#9CCBFF;

  --past-fade:35%;
  --blur:20px;--sat:160%;
  --el1:0 1px 2px rgba(0,0,0,.12),0 1px 3px 1px rgba(0,0,0,.06);
  --el3:0 1px 3px rgba(0,0,0,.14),0 4px 8px 3px rgba(0,0,0,.08);
  --lift-shadow:0 2px 4px rgba(0,0,0,.10),0 10px 24px rgba(0,0,0,.18);
  --scrim:rgba(0,0,0,.32);

  --r-xs:4px;--r-s:6px;--r-chip:8px;--r-m:12px;--r-l:16px;--r-grp:20px;--r-xl:28px;--r-full:999px;
  --dur-1:100ms;--dur-2:200ms;--dur-3:300ms;
  --ease-out:cubic-bezier(.2,0,0,1);--ease-in:cubic-bezier(.3,0,.8,.15);

  /* alte Namen, falls das Skript sie noch nutzt */
  --pri:var(--accent);--on:var(--label);--onv:var(--label-2);--err:var(--danger);
  --errc:color-mix(in srgb,var(--warning) 14%,transparent);
  --glass:var(--bar);--seg-thumb:var(--accent-soft);--overlay-shadow:var(--el3);--glass-shadow:var(--el1);
}

/* ---------- Tokens dunkel ---------- */
:root[data-rt="dark"]{
  color-scheme:dark;
  --page:#1A1A1C;--bg:#121212;--bg-grouped:#121212;--group:#1E1E1E;--surface:#1E1E1E;
  --bar:rgba(18,18,18,.88);--bar-solid:#121212;
  --glass-thick:rgba(32,32,34,.90);--glass-solid:#262628;
  --frame:#0A0A0B;--panel-line:rgba(255,255,255,.08);
  --label:#E6E6EA;--label-2:#A9ACB3;--label-3:#72757D;
  --outline:#44474E;--sep:#2A2A2D;--grid:#222224;--grid-half:#1A1A1C;
  --fill:rgba(120,120,128,.36);--fill-2:rgba(120,120,128,.24);--fill-3:rgba(120,120,128,.14);
  --press:rgba(255,255,255,.12);
  --accent:#29AEF7;--accent-fill:#0878BA;
  --accent-soft:color-mix(in srgb,var(--accent) 22%,transparent);
  --now:#FF5A52;--danger:#FF6B63;--warning:#FF9F0A;--positive:#30D158;
  --inverse:#E4E2E6;--on-inverse:#303033;--inverse-accent:#0878BA;
  --el1:0 1px 2px rgba(0,0,0,.5),0 1px 3px 1px rgba(0,0,0,.3);
  --el3:0 1px 3px rgba(0,0,0,.5),0 4px 8px 3px rgba(0,0,0,.35);
  --lift-shadow:0 2px 6px rgba(0,0,0,.5),0 12px 28px rgba(0,0,0,.55);
  --scrim:rgba(0,0,0,.5);
}

/* Demo: Akzent aus dem Hintergrundbild (Ton 40 hell und für Flächen, Ton 80 dunkel für Text) */
:root[data-accent="wall"]{--accent:#006A60;--accent-fill:#006A60}
:root[data-accent="wall"][data-rt="dark"]{--accent:#53DBC9;--accent-fill:#006A60}
:root[data-accent="wall"][data-wall="violet"]{--accent:#6750A4;--accent-fill:#6750A4}
:root[data-accent="wall"][data-wall="violet"][data-rt="dark"]{--accent:#D0BCFF;--accent-fill:#6750A4}
:root[data-accent="wall"][data-wall="gold"]{--accent:#765B00;--accent-fill:#765B00}
:root[data-accent="wall"][data-wall="gold"][data-rt="dark"]{--accent:#E9C349;--accent-fill:#765B00}

/* ---------- Basis ---------- */
*{box-sizing:border-box}
html,body{height:100%;margin:0}
body{font-family:var(--font);font-size:14px;line-height:20px;background:var(--page);color:var(--label);-webkit-font-smoothing:antialiased}
button{font:inherit;color:inherit;cursor:pointer;-webkit-tap-highlight-color:transparent}
input,textarea{font:inherit;color:inherit}
.ic{display:block;flex:none}
#phone :focus-visible{outline:2px solid var(--focus);outline-offset:2px}
#phone,#phone *{scrollbar-width:none}
#phone *::-webkit-scrollbar{display:none;width:0;height:0}
.scroll,.wk-scroll,.ag-scroll,.wk-ad,.sheet,.dialog,.menu,.drawer,.chiprow{overscroll-behavior:contain}
.muted{color:var(--label-2)}
.small{font-size:14px;line-height:20px}

/* Zustandsfläche beim Drücken: nur im Dummy, die App nutzt Ripple (12.5) */
#phone button,#tabs .tab{transition:background-color var(--dur-1) ease}
#phone button:active{background-image:linear-gradient(var(--press),var(--press))}
@media (hover:hover) and (pointer:fine){#phone button:hover{background-image:linear-gradient(rgba(120,120,128,.06),rgba(120,120,128,.06))}}

/* ---------- Seite, Geraet, System ---------- */
#stage{min-height:100%;display:flex;gap:56px;align-items:center;justify-content:center;padding:24px;flex-wrap:wrap}
#phone{width:400px;height:min(860px,calc(100vh - 68px));min-height:560px;flex:none;box-sizing:content-box;
  border:10px solid var(--frame);border-radius:48px;background:var(--bg);
  box-shadow:0 0 0 1px rgba(255,255,255,.06),0 0 0 1.5px rgba(0,0,0,.3),0 28px 56px -16px rgba(0,0,0,.35);
  display:flex;flex-direction:column;position:relative;overflow:hidden;user-select:none;-webkit-user-select:none;-webkit-touch-callout:none}
#phone input,#phone textarea{user-select:text;-webkit-user-select:text}
#sb{height:32px;flex:none;display:flex;align-items:center;justify-content:space-between;padding:0 22px 0 28px;
  font-size:13px;font-weight:600;font-variant-numeric:tabular-nums;color:var(--label);position:relative;z-index:6}
#sb::after{content:"";position:absolute;left:50%;top:10px;width:12px;height:12px;margin-left:-6px;border-radius:50%;background:#050505}
#sb .r{display:flex;align-items:center;gap:6px}
#sb .wifi.off{opacity:.3}
#demoToggle{display:none;height:22px;margin-right:6px;padding:0 9px;border:0;border-radius:11px;background:var(--fill-2);color:var(--label);font-size:11px;font-weight:600;position:relative}
#demoToggle[aria-expanded="true"]{background:var(--label);color:var(--bg)}
.bat{display:flex;align-items:center;gap:4px;font-size:12px}
.bat b{display:block;width:22px;height:11px;border:1.5px solid currentColor;border-radius:3px;padding:1px}
.bat b i{display:block;height:100%;width:78%;background:currentColor;border-radius:1px}
#appwrap{flex:1;position:relative;overflow:hidden;min-height:0}
#screen{position:absolute;inset:0}
#overlay{position:absolute;inset:0;pointer-events:none;z-index:20}
#overlay>*{pointer-events:auto}
#nav{height:24px;flex:none;position:relative;z-index:6}
#nav::after{content:"";position:absolute;left:50%;bottom:9px;width:108px;height:4px;margin-left:-54px;border-radius:2px;background:var(--label);opacity:.8;pointer-events:none}
#nav .rec{display:none}
#nav .home{position:absolute;left:50%;top:0;width:140px;height:24px;margin-left:-70px;border:0;background:transparent;opacity:0}
#nav button[data-act="back"]{position:absolute;left:12px;top:1px;width:40px;height:22px;border:0;border-radius:11px;background:transparent;color:var(--label-2);display:grid;place-items:center;opacity:.6}
#nav button[data-act="back"] svg{width:14px;height:14px}

/* ---------- Bildschirme ---------- */
.scr{--screen-bg:var(--bg);position:absolute;inset:0;display:flex;flex-direction:column;background:var(--screen-bg);overflow-x:hidden}
.scr.grouped{--screen-bg:var(--bg-grouped)}
.scroll{flex:1;overflow-y:auto;overflow-x:hidden;min-height:0;padding-bottom:32px}
.scr.main .scroll,.scr.settings .scroll{padding-bottom:104px}
.scroll.hasfoot{padding-bottom:96px}
.scroll.noapp{padding-top:16px}

/* Obere Leiste (angedockt, durchscheinend) */
.appbar,.scr.main>.top,.scr.main>.seg,.scr.main>.syncbar{background:var(--bar);-webkit-backdrop-filter:blur(var(--blur)) saturate(var(--sat));backdrop-filter:blur(var(--blur)) saturate(var(--sat))}
.appbar{display:flex;align-items:center;gap:4px;height:56px;padding:0 8px 0 4px;flex:none}
.scr>.appbar{position:absolute;top:0;left:0;right:0;z-index:5}
.scr>.appbar+.scroll{padding-top:64px}
.scr>.appbar+.notice{margin-top:64px}
.appbar .ttl{flex:1;min-width:0;padding-left:4px;font-size:22px;line-height:28px;font-weight:500;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.appbar .grow{flex:1}
.appbar .btn{height:40px;padding:0 20px;margin-left:4px}

/* Buttons */
.ibtn{width:48px;height:48px;border:0;border-radius:50%;background:transparent;color:var(--label-2);display:grid;place-items:center;flex:none;background-clip:content-box;padding:4px}
.ibtn.acc{color:var(--accent)}
.appbar .ibtn{color:var(--label)}
.tbtn{border:0;background:transparent;color:var(--accent);font-size:14px;font-weight:600;height:40px;padding:0 12px;border-radius:var(--r-full)}
.tbtn.danger{color:var(--danger)}
.btn{border:0;border-radius:var(--r-full);height:40px;padding:0 24px;font-size:14px;font-weight:600;
  background:var(--accent-fill);color:var(--on-accent);display:inline-flex;align-items:center;justify-content:center;gap:8px}
.btn.fill{background:var(--accent-fill);color:var(--on-accent)}
.btn.tonal{background:var(--accent-soft);color:var(--accent)}
.btn.outline{background:transparent;color:var(--accent);box-shadow:inset 0 0 0 1px var(--outline)}
.btn.outline.danger,.btn.danger.outline{color:var(--danger);box-shadow:inset 0 0 0 1px var(--danger)}
.btn.wide,.wideb .btn,.foot .btn{width:100%;height:48px}
.btn.sm{height:32px;padding:0 16px;font-size:14px}
.btn:disabled{opacity:.38}
.ok{color:var(--positive);font-weight:600;display:flex;align-items:center;gap:6px}

/* ---------- Hauptansicht ---------- */
.top{display:flex;align-items:center;height:56px;flex:none;padding:0 4px;gap:0;position:relative;z-index:3}
.top .mbtn{width:48px;height:48px;margin-left:0;border:0;border-radius:50%;background:transparent;color:var(--label);display:grid;place-items:center;flex:none}
.top .tt{flex:1;min-width:0;text-align:center}
.top .t1{font-size:18px;line-height:24px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.kw{font-weight:600;color:var(--label-2);margin-left:6px;font-variant-numeric:tabular-nums}
.kw::before{content:"\00B7\00A0"}
.today-btn{flex:none;height:48px;padding:0 16px;border:0;border-radius:var(--r-full);background:transparent;font-size:14px;font-weight:600;color:var(--accent)}
.today-btn.here{color:var(--label-3)}

.seg{display:flex;flex:none;height:52px;padding:4px 16px 12px;position:relative;z-index:3}
.seg button{flex:1;min-width:0;height:36px;border:0;margin:0;background:transparent;font-size:14px;font-weight:500;color:var(--label);
  box-shadow:inset 0 1px 0 var(--outline),inset 0 -1px 0 var(--outline),inset -1px 0 0 var(--outline);white-space:nowrap}
.seg button:first-child{border-radius:18px 0 0 18px;box-shadow:inset 0 0 0 1px var(--outline)}
.seg button:last-child{border-radius:0 18px 18px 0}
.seg button.on{background-color:var(--accent-soft);color:var(--accent);font-weight:600}
.seg .ic{display:none}
.seg.rsvp{height:auto;padding:12px 0 0;background:none;-webkit-backdrop-filter:none;backdrop-filter:none}

.syncbar{display:flex;align-items:center;justify-content:center;gap:6px;width:100%;height:32px;border:0;flex:none;background-color:var(--fill-3);color:var(--label-2);font-size:12px;font-weight:600;position:relative;z-index:3}
.syncbar .ic{width:16px;height:16px}
.syncbar.err{background:var(--warning);color:#fff}
.hair{height:1px;background:var(--sep);flex:none}
.content{flex:1;position:relative;overflow:hidden;min-height:0}
.pager{position:absolute;inset:0;display:flex;flex-direction:column;touch-action:pan-y}
.pager *{touch-action:pan-y}
.anim-r{animation:page-r var(--dur-3) var(--ease-out)}
.anim-l{animation:page-l var(--dur-3) var(--ease-out)}
.fab{position:absolute;right:16px;bottom:88px;width:56px;height:56px;border-radius:var(--r-l);border:0;display:grid;place-items:center;z-index:6;
  background:var(--accent-fill);color:var(--on-accent);box-shadow:var(--el3)}

/* Untere Navigationsleiste */
#tabs{position:absolute;left:0;right:0;bottom:0;height:72px;z-index:8;display:none;border-top:1px solid var(--sep);
  background:var(--bar);-webkit-backdrop-filter:blur(var(--blur)) saturate(var(--sat));backdrop-filter:blur(var(--blur)) saturate(var(--sat))}
#tabs.on{display:flex}
#tabs .tab{flex:1;border:0;background:transparent;display:flex;flex-direction:column;align-items:center;justify-content:flex-start;gap:4px;padding:12px 0 0;
  font-size:12px;line-height:16px;font-weight:500;color:var(--label-2)}
#tabs .tab .ti{width:56px;height:32px;border-radius:var(--r-l);display:grid;place-items:center}
#tabs .tab:active{background-image:none}
#tabs .tab:active .ti{background:var(--press)}
#tabs .tab.on{color:var(--label);font-weight:600}
#tabs .tab.on .ti{background:var(--accent-soft);color:var(--accent)}

/* ---------- Zeitachse ---------- */
.wk{--h:60px;--gut:50px}
.wk-head{display:flex;flex:none;height:56px;border-bottom:1px solid var(--sep)}
.gut{width:var(--gut);flex:none}
.dhs{flex:1;display:flex;min-width:0}
.dh{flex:1;min-width:0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px}
.dh .dn{font-size:12px;line-height:16px;font-weight:600;color:var(--label-2)}
.dh .dd{display:grid;place-items:center;width:36px;height:36px;border-radius:50%;font-size:18px;font-weight:400;font-variant-numeric:tabular-nums}
.dh.td .dn{color:var(--accent)}
.dh.td .dd{background:var(--accent-fill);color:var(--on-accent)}
.wk-ad{display:flex;flex:none;border-bottom:1px solid var(--sep);overflow:hidden}
.wk-ad .bars{flex:1;position:relative;margin:4px 0}
.wk-scroll{flex:1;overflow-y:auto;overflow-x:hidden;min-height:0;position:relative}
.wk-inner{display:flex;height:calc(var(--h)*24 + 160px);position:relative}
.gcol{width:var(--gut);flex:none;position:relative;height:calc(var(--h)*24)}
.hl-lab,.hl-now{position:absolute;left:0;width:var(--gut);text-align:center;font-size:12px;line-height:16px;color:var(--label-2);transform:translateY(-50%);font-variant-numeric:tabular-nums}
.hl-lab.hid{opacity:0}
.hl-now{color:var(--now);font-weight:700}
.hl-pill{position:absolute;left:4px;width:calc(var(--gut) - 8px);text-align:center;font-size:11px;line-height:18px;font-weight:600;background:var(--accent-fill);color:var(--on-accent);
  border-radius:9px;transform:translateY(-50%);z-index:9;pointer-events:none;font-variant-numeric:tabular-nums}
.cols{flex:1;display:flex;position:relative;min-width:0;height:calc(var(--h)*24);
  background-image:linear-gradient(var(--grid) 1px,transparent 1px),linear-gradient(var(--grid-half) 1px,transparent 1px);
  background-size:100% var(--h),100% var(--h);background-position:0 0,0 calc(var(--h) / 2)}
.col{flex:1;min-width:0;position:relative;border-left:1px solid var(--grid)}
.col.we{background-color:var(--fill-3)}
.now{position:absolute;left:0;right:0;height:0;border-top:1px solid color-mix(in srgb,var(--now) 40%,transparent);z-index:4;pointer-events:none}
.now i{position:absolute;top:-1.5px;height:2px;width:0;background:var(--now)}
.now i::before{content:"";position:absolute;left:-4px;top:-3px;width:8px;height:8px;border-radius:50%;background:var(--now)}

/* ---------- Termine ---------- */
.ev,.bar,.mb{background-color:var(--c,#66707A);color:var(--ink,#fff)}
.ev{position:absolute;border-radius:var(--r-s);overflow:hidden;cursor:pointer;padding:2px 4px 2px 5px;line-height:15px;container-type:size;
  box-shadow:inset 0 0 0 1px color-mix(in srgb,var(--ink,#fff) 30%,transparent),0 0 0 1px var(--bg)}
.ev .et{font-size:12px;font-weight:600;overflow-wrap:anywhere;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;line-clamp:2;overflow:hidden}
@container (min-height:90px){.et{-webkit-line-clamp:4;line-clamp:4}}
.ev .es{font-size:11px;line-height:14px;opacity:.85;margin-top:1px}
.ev .ic,.bar .ic,.mb .ic{display:inline-block;vertical-align:-1px;margin-right:2px;color:currentColor}
.ev.ro{background-image:repeating-linear-gradient(135deg,transparent 0 6px,color-mix(in srgb,var(--ink,#fff) 18%,transparent) 6px 7px)}
.ev.past,.bar.past,.mb.past{background-color:color-mix(in srgb,var(--c,#66707A) calc(100% - var(--past-fade)),var(--bg));
  color:color-mix(in srgb,var(--ink,#fff) calc(100% - var(--past-fade)),var(--bg))}
@container (max-height:34px){.et{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.es{display:none}}
@container (max-width:44px){.et{font-size:11px;hyphens:auto}.es{display:none}}
.bar{position:absolute;height:18px;border-radius:var(--r-xs);padding:0 6px;line-height:18px;font-size:12px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;cursor:pointer}
.bar.fl{border-top-left-radius:0;border-bottom-left-radius:0}
.bar.fr{border-top-right-radius:0;border-bottom-right-radius:0}
.lift{z-index:6}
.ph{opacity:.35}
.ghost{z-index:7;pointer-events:none;opacity:.94}
.ev.ghost,.bar.ghost{box-shadow:0 0 0 2px var(--bg),var(--lift-shadow)}

/* Auswahl mit Ziehpunkten (Samsung-Art) */
.ev.sel,.bar.sel{z-index:8;touch-action:none;overflow:visible !important;cursor:grab;opacity:1 !important;left:var(--sl);width:var(--sw);
  box-shadow:0 0 0 2px var(--bg),0 0 0 3.5px color-mix(in srgb,var(--c,#66707A) 70%,#000),var(--lift-shadow) !important}
.sel .hd{position:absolute;width:12px;height:12px;border-radius:50%;background:#fff;box-shadow:inset 0 0 0 2px var(--c,#66707A),0 1px 3px rgba(0,0,0,.3);touch-action:none;z-index:2}
.sel .hd::before{content:"";position:absolute;inset:-16px}
.sel .hd.t{top:-6px;left:50%;margin-left:-6px}
.sel .hd.b{bottom:-6px;left:50%;margin-left:-6px}
.sel .hd.l{left:-6px;top:50%;margin-top:-6px}
.sel .hd.r{right:-6px;top:50%;margin-top:-6px}
.bar.sel .bt{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.sel-hint,.tip{position:absolute;left:50%;bottom:calc(100% + 10px);transform:translateX(-50%);padding:4px 8px;border-radius:var(--r-xs);
  background:var(--inverse);color:var(--on-inverse);font-size:12px;line-height:16px;font-weight:500;white-space:nowrap;pointer-events:none;z-index:3}

/* ---------- Tagesansicht (Terminliste) ---------- */
/* tonal day circle (selected day in the month, day header of a day that is not today); the shared --accent-soft stays untouched */
:root{--day-circle:color-mix(in srgb,var(--accent) 18%,transparent);--day-ink:color-mix(in srgb,var(--accent) 80%,#000)}
:root[data-rt="dark"]{--day-circle:var(--accent-soft);--day-ink:var(--accent)}
.ag-head{display:flex;flex:none;align-items:center;height:56px;padding:0 16px 0 4px;border-bottom:1px solid var(--sep)}
.ag-head .dback{color:var(--label)}
.ag-head .dd{display:grid;place-items:center;flex:none;width:36px;height:36px;margin:0 8px 0 4px;border-radius:50%;background:var(--day-circle);color:var(--day-ink);font-size:18px;font-weight:400;font-variant-numeric:tabular-nums}
.ag-head.td .dd{background:var(--accent-fill);color:var(--on-accent)}
.ag-head .dtx{display:flex;flex-direction:column;align-items:flex-start;min-width:0}
.ag-head .dn{font-size:16px;line-height:22px;font-weight:500;color:var(--label)}
.ag-head .dt{font-size:14px;line-height:20px;color:var(--label-2)}
.ag-head.td .dn{color:var(--accent)}
.ag-head .dn,.ag-head .dt{max-width:100%;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ag-scroll{flex:1;min-height:0;position:relative;overflow-y:auto;overflow-x:hidden;padding:8px 0 160px}
.ag-row{display:flex;align-items:center;gap:12px;min-height:56px;padding:8px 16px;cursor:pointer;color:var(--label)}
.ag-row:active{background-image:linear-gradient(var(--press),var(--press))}
@media (hover:hover) and (pointer:fine){.ag-row:hover{background-image:linear-gradient(rgba(120,120,128,.06),rgba(120,120,128,.06))}}
.ag-row.past .ag-t,.ag-row.past .ag-bar,.ag-row.past .ag-time b{opacity:calc(100% - var(--past-fade))}
.ag-time{flex:none;width:56px;white-space:nowrap;font-variant-numeric:tabular-nums}
.ag-time b{display:block;font-size:14px;line-height:20px;font-weight:500;color:var(--label)}
.ag-time span{display:block;font-size:12px;line-height:16px;color:var(--label-2)}
.ag-time.ad{font-size:12px;line-height:16px;font-weight:500;color:var(--label-2)}
.ag-bar{flex:none;align-self:stretch;width:4px;border-radius:2px;background:var(--c)}
.ag-ev{flex:1;min-width:0;display:flex;flex-direction:column;justify-content:center}
.ag-t{font-size:16px;line-height:24px;font-weight:400;color:var(--label);overflow-wrap:anywhere;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;line-clamp:2;overflow:hidden}
.ag-t .ic{display:inline-block;width:14px;height:14px;vertical-align:-2px;margin-right:2px;color:var(--warning)}
.ag-s{font-size:14px;line-height:20px;color:var(--label-2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ag-sep{height:1px;margin:4px 16px;background:var(--sep)}
.ag-now{display:flex;align-items:center;gap:12px;height:16px;padding:0 0 0 16px}
.ag-now .ag-time{font-size:12px;line-height:16px;font-weight:700;color:var(--now)}
.ag-now .ag-nl{flex:1;position:relative;height:2px;background:var(--now)}
.ag-now .ag-nl::before{content:"";position:absolute;left:0;top:-3px;width:8px;height:8px;border-radius:50%;background:var(--now)}
.ag-empty{padding-top:16px}

/* ---------- Monat ---------- */
.mhead{display:flex;flex:none;height:28px;align-items:center}
.mhead div{flex:1;text-align:center;font-size:11px;font-weight:500;color:var(--label-2)}
.mhead .k{flex:none;width:28px;color:var(--label-3)}
.mbody{flex:1;display:flex;flex-direction:column;min-height:0;padding-bottom:72px}
.mrow{flex:1;display:flex;min-height:0}
.mrow .kwc{width:28px;flex:none;font-size:11px;line-height:14px;color:var(--label-3);text-align:center;padding-top:9px;border-top:1px solid var(--grid);font-variant-numeric:tabular-nums}
.mcells{flex:1;position:relative;display:grid;grid-template-columns:repeat(7,1fr);min-width:0}
.mc{border-top:1px solid var(--grid);border-left:1px solid var(--grid);text-align:center;padding-top:4px;min-width:0}
.mc .dn{display:inline-grid;place-items:center;width:24px;height:24px;border-radius:50%;font-size:12px;font-weight:500;font-variant-numeric:tabular-nums}
.mc.out .dn{color:var(--label-3)}
.mc.td .dn{background:var(--accent-fill);color:var(--on-accent)}
.mc.sel .dn{background:var(--day-circle);color:var(--day-ink);font-weight:600}
.mc.td.sel .dn{background:var(--accent-fill);color:var(--on-accent);font-weight:500}
.mc.hl{background:var(--accent-soft)}
.mev{position:absolute;inset:0;pointer-events:none}
.mb{position:absolute;height:16px;border-radius:var(--r-xs);font-size:11px;font-weight:600;line-height:16px;padding:0 4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-align:left}
.mb.fl{border-top-left-radius:0;border-bottom-left-radius:0}
.mb.fr{border-top-right-radius:0;border-bottom-right-radius:0}
.mm{position:absolute;height:16px;font-size:11px;line-height:16px;font-weight:600;color:var(--label-2);text-align:center}

/* ---------- Unterseiten: Titel, Gruppen, Felder ---------- */
.ptitle{margin:8px 16px 16px;font-size:28px;line-height:36px;font-weight:700;overflow-wrap:anywhere}
.ptitle.big{font-size:32px;line-height:40px}
.ptx{margin:0 16px 12px;font-size:16px;line-height:24px;color:var(--label-2)}
.sect,.grp-label,.gh{padding:24px 32px 8px;font-size:14px;line-height:20px;font-weight:500;color:var(--label-2)}
.grp,.kvbox,.card{margin:0 16px 8px;background:var(--group);border-radius:var(--r-grp);overflow:hidden}
.card{padding:16px}
.kvbox{padding:0 16px}
.grp .notice{margin:0;border-radius:0;background:transparent}
.drow,.frow{position:relative;display:flex;align-items:center;gap:16px;min-height:56px;padding:8px 16px;font-size:16px;line-height:24px}
.drow{align-items:flex-start;padding:16px}
.drow>.ic,.frow>.ic{color:var(--label-2)}
.drow .tx{flex:1;min-width:0;white-space:pre-wrap;overflow-wrap:anywhere}
.drow .tx small{display:block;color:var(--label-2);font-size:14px;line-height:20px}
.drow .mapb{width:40px;height:40px;margin:-8px -8px -8px 0;padding:0;border-radius:50%;background:var(--fill-2);color:var(--label-2)}
.grp>.drow+.drow,.grp>.frow+.frow,.grp>.prow+.prow,.grp>.srow+.srow{box-shadow:inset 56px 1px 0 var(--group),inset 0 1px 0 var(--sep)}
.frow .lbl{flex:1;min-width:0}
.frow .lbl.muted{color:var(--label)}
.kv{display:flex;justify-content:space-between;gap:12px;padding:16px 0;font-size:16px;line-height:24px}
.kv+.kv{border-top:1px solid var(--sep)}
.kv span:first-child{color:var(--label-2);flex:none}
.kv span:last-child{min-width:0;text-align:right;overflow-wrap:anywhere}
.notice{margin:8px 16px;padding:12px 16px;background:var(--fill-3);border-radius:var(--r-m);font-size:14px;line-height:20px;color:var(--label-2)}
.notice.warn{background:color-mix(in srgb,var(--warning) 14%,transparent);color:var(--label)}
.dhead{padding:16px 16px 8px}
.dhead h1{margin:0;font-size:28px;line-height:36px;font-weight:700;overflow-wrap:anywhere}
.dstrip{height:4px;background:var(--c,var(--accent))}
.foot{position:absolute;left:0;right:0;bottom:0;z-index:4;padding:12px 16px;border-top:1px solid var(--sep);
  background:var(--bar);-webkit-backdrop-filter:blur(var(--blur)) saturate(var(--sat));backdrop-filter:blur(var(--blur)) saturate(var(--sat))}
.wideb{margin:16px}

.fld{margin:16px 16px 0}
.fld>.fl{font-size:14px;line-height:20px;font-weight:500;color:var(--label-2);margin:0 0 6px 4px}
.fld>.field,.title-in{display:flex;align-items:center;gap:8px;min-height:52px;padding:0 16px;border-radius:var(--r-m);background:var(--group)}
.title-in{width:100%;border:0;font-size:16px;color:var(--label);outline:none;caret-color:var(--accent)}
.fld>.field input[type=text]{flex:1;min-width:0;border:0;background:transparent;padding:14px 0;font-size:16px;color:var(--label);outline:none;caret-color:var(--accent)}
.fld>.field textarea{flex:1;min-width:0;height:120px;border:0;background:transparent;padding:14px 0;resize:none;font-size:16px;line-height:24px;color:var(--label);outline:none;caret-color:var(--accent)}
.fld>.field.area{align-items:stretch}
.fld>.field:focus-within,.title-in:focus{box-shadow:inset 0 0 0 2px var(--accent)}
/* der Ring des Feldes zeigt den Fokus, kein zweiter Rahmen um das Eingabeelement */
.fld>.field input:focus-visible,.fld>.field textarea:focus-visible,.title-in:focus-visible,.searchbar input:focus-visible{outline:none}
.fld>.field .ibtn{width:40px;height:40px;padding:0;margin-right:-8px;background:var(--fill-2)}
.fld>.fnote{font-size:12px;line-height:16px;color:var(--label-2);margin:6px 4px 0}
.fld>.fnote.warn{color:var(--warning)}
.fld .grp{margin:0}
.fld .sumrow{display:flex;align-items:center;gap:8px;width:100%;min-height:52px;padding:0 16px;border:0;border-radius:var(--r-m);background:var(--group);font-size:16px;color:var(--label);text-align:left}
.fld .sumrow span{flex:1}
.fld .sumrow .ic{color:var(--label-2)}
input::placeholder,textarea::placeholder{color:var(--label-3)}
.err-t{color:var(--danger);padding:4px 16px 8px;font-size:14px}
.errbox{color:var(--danger);font-size:14px;margin-top:4px}
.pill{border:0;background:var(--fill-2);border-radius:var(--r-chip);height:36px;padding:0 12px;font-size:16px;font-weight:500;color:var(--label);font-variant-numeric:tabular-nums}
.pill.dis{opacity:.38;pointer-events:none}
.dotc{width:12px;height:12px;border-radius:50%;flex:none;display:inline-block}

/* Chips */
.chips{display:flex;flex-wrap:wrap;gap:8px}
.chiprow{display:flex;gap:8px;overflow-x:auto;margin:0 -16px;padding:0 16px}
.chipb{display:inline-flex;align-items:center;gap:8px;flex:none;height:32px;padding:0 16px;border:0;border-radius:var(--r-chip);background:transparent;
  box-shadow:inset 0 0 0 1px var(--outline);font-size:14px;font-weight:500;color:var(--label);white-space:nowrap}
.chipb.on{background-color:var(--accent-soft);color:var(--accent);box-shadow:none;padding-left:8px}
.chipb.on::before{content:"";width:18px;height:18px;flex:none;background:currentColor;
  -webkit-mask:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M5 12.5l4.5 4.5L19 7' fill='none' stroke='black' stroke-width='2.4' stroke-linecap='round' stroke-linejoin='round'/%3E%3C/svg%3E") center/18px no-repeat;
  mask:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M5 12.5l4.5 4.5L19 7' fill='none' stroke='black' stroke-width='2.4' stroke-linecap='round' stroke-linejoin='round'/%3E%3C/svg%3E") center/18px no-repeat}
.chipb.cal.on{background-color:var(--c);color:var(--ink,#fff)}
.chipb.cal.on .dotc{display:none}
.chipb.add{color:var(--accent);box-shadow:inset 0 0 0 1px var(--outline)}
.chipb.dis{opacity:.38;pointer-events:none}
.chipb .x{display:inline-grid;place-items:center;width:18px;height:18px;margin-right:-8px;color:var(--label-2)}
.chipb .av{width:24px;height:24px;font-size:11px;margin-left:-12px}

/* Schalter, Radio, Stepper, Wochentage */
.switch{width:52px;height:32px;border-radius:16px;border:0;background:var(--fill-2);box-shadow:inset 0 0 0 2px var(--outline);position:relative;flex:none;padding:0}
.switch::after{content:"";position:absolute;left:8px;top:8px;width:16px;height:16px;border-radius:50%;background:var(--outline);transition:transform var(--dur-2) var(--ease-out),width var(--dur-2),height var(--dur-2)}
.switch.on{background:var(--accent-fill);box-shadow:none}
.switch.on::after{left:4px;top:4px;width:24px;height:24px;background:#fff;transform:translateX(20px)}
.ropt{display:flex;align-items:center;gap:16px;width:100%;min-height:56px;border:0;background:transparent;text-align:left;padding:0 16px;font-size:16px;color:var(--label)}
.rad{width:20px;height:20px;border-radius:50%;box-shadow:inset 0 0 0 2px var(--label-2);flex:none;position:relative}
.ropt.on .rad{box-shadow:inset 0 0 0 2px var(--accent)}
.ropt.on .rad::after{content:"";position:absolute;inset:5px;border-radius:50%;background:var(--accent)}
.stp{display:inline-flex;align-items:center;background:var(--fill-2);border-radius:var(--r-full)}
.stp button{border:0;background:transparent;width:40px;height:40px;border-radius:50%;font-size:20px;color:var(--label)}
.stp span{min-width:28px;text-align:center;font-size:16px;font-weight:600;font-variant-numeric:tabular-nums}
.wdays{display:flex;gap:6px;padding:8px 16px;flex-wrap:wrap}
.wdays button{width:40px;height:40px;border-radius:50%;border:0;background:var(--fill-2);font-size:14px;font-weight:600;color:var(--label);padding:0}
.wdays button.on{background:var(--accent-fill);color:var(--on-accent)}
.sumbox{margin:16px;padding:16px;background:var(--group);border-radius:var(--r-grp);font-size:16px;line-height:24px}

/* Einstellungen */
.srow{display:flex;align-items:center;gap:16px;width:100%;border:0;background:transparent;text-align:left;padding:8px 16px;min-height:56px;color:var(--label)}
.srow>div{flex:1;min-width:0}
.srow .sl{font-size:16px;line-height:24px}
.srow .sv{font-size:14px;line-height:20px;color:var(--label-2)}
.srow>.ic{color:var(--label-3)}
.srow.nav{min-height:72px}
.srow .bad{color:var(--danger)}
.srow .ok,.srow .btn.sm{margin-left:auto}
.grouped .scroll>.srow{background-color:var(--group);margin:0 16px;width:calc(100% - 32px)}
.grouped .scroll>.sect+.srow{border-radius:var(--r-grp) var(--r-grp) 0 0}
.grouped .scroll>.srow:has(+ .sect),.grouped .scroll>.srow:last-child{border-radius:0 0 var(--r-grp) var(--r-grp)}
.grouped .scroll>.sect+.srow:has(+ .sect),.grouped .scroll>.sect+.srow:last-child{border-radius:var(--r-grp)}
.grouped .scroll>.srow+.srow{box-shadow:inset 72px 1px 0 var(--group),inset 0 1px 0 var(--sep)}
.tile{width:40px;height:40px;border-radius:50%;background:var(--accent-soft);color:var(--accent);display:grid;place-items:center;flex:none}
.srow-in{display:flex;align-items:center;justify-content:space-between;min-height:56px;padding:0 16px;border-radius:var(--r-grp);background:var(--group);font-size:16px}
.acct{display:flex;align-items:center;gap:16px;width:calc(100% - 32px);margin:0 16px;height:80px;padding:0 16px;border:0;border-radius:var(--r-grp);background:var(--group);text-align:left;color:var(--label)}
.av,.acct .av{width:40px;height:40px;border-radius:50%;background:var(--accent-soft);color:var(--accent);display:grid;place-items:center;font-size:15px;font-weight:600;flex:none}
.acct .av{width:48px;height:48px;font-size:17px}
.acct .nm{flex:1;min-width:0}
.acct .nm b{display:block;font-size:18px;line-height:24px;font-weight:600}
.acct .nm span{display:block;font-size:14px;line-height:20px;color:var(--label-2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.acct>.ic{color:var(--label-3)}
.card.permc{display:flex;align-items:center;gap:12px}
.card.permc .pt{flex:1;min-width:0}
.card.permc .pt b{font-size:16px;font-weight:500}

/* Login */
.login{align-items:stretch;justify-content:flex-start;padding:56px 24px 24px;gap:0;text-align:left}
.login .brand{font-size:14px;line-height:20px;font-weight:600;color:var(--accent)}
.login h1{margin:4px 0 0;font-size:32px;line-height:40px;font-weight:700}
.login .fld{margin:32px 0 0}
.login .lf{margin:8px 4px 16px;font-size:14px;line-height:20px;color:var(--label-2)}
.login .lfoot{margin-top:auto;text-align:center;font-size:12px;line-height:16px;color:var(--label-3);padding-top:16px}
.login .wtx{font-size:16px;line-height:24px;color:var(--label-2);margin:12px 0 24px}
.login .wrow{display:flex;align-items:center;gap:12px;font-size:16px;margin-bottom:12px}
.spin{width:24px;height:24px;border:2.5px solid var(--fill);border-top-color:var(--accent);border-radius:50%;animation:rot .9s linear infinite}

/* ---------- Seitenleiste (Navigationsschublade) ---------- */
.scrim{position:absolute;inset:0;background:var(--scrim);animation:fade-in var(--dur-2) var(--ease-out)}
.drawer{position:absolute;left:0;top:0;bottom:0;width:min(320px,86%);padding:0 0 80px;overflow-y:auto;overflow-x:hidden;border-radius:0 var(--r-l) var(--r-l) 0;
  background:var(--bar);-webkit-backdrop-filter:blur(var(--blur)) saturate(var(--sat));backdrop-filter:blur(var(--blur)) saturate(var(--sat));
  box-shadow:var(--el1);animation:drawer-in var(--dur-3) var(--ease-out);touch-action:pan-y}
.drawer .dhd,.drawer .acct{display:flex;align-items:center;gap:16px;width:100%;margin:0;height:auto;padding:24px 28px 16px;border:0;border-radius:0;background:transparent;text-align:left;
  border-bottom:1px solid var(--sep)}
.drawer .acct .av{width:40px;height:40px;font-size:15px}
.drawer .acct .nm b{font-size:16px;line-height:24px}
.drawer .gh{padding:16px 28px 8px}
.drawer .dgrp{background:transparent;border-radius:0}
.drawer .crow{display:flex;align-items:center;gap:16px;min-height:56px;padding:0 20px 0 28px}
.drawer .crow+.crow{border-top:0}
.crow .cn{flex:1;min-width:0;font-size:16px;line-height:24px}
.crow .cn small{display:block;color:var(--label-2);font-size:12px;line-height:16px}
.cdotb{width:16px;height:16px;border-radius:50%;border:0;flex:none;padding:0;position:relative}
.cdotb::before{content:"";position:absolute;inset:-14px}
.bell{width:40px;height:40px;border:0;border-radius:50%;background:transparent;color:var(--label-3);display:grid;place-items:center;flex:none}
.bell.on{color:var(--accent)}
.swatches,.swgrid{display:flex;flex-wrap:wrap;gap:12px;padding:4px 28px 12px 60px}
.swgrid{padding:0}
.swatches button,.sw{width:32px;height:32px;border-radius:50%;border:0;padding:0}
.swatches button.on,.sw.on{outline:2px solid var(--label);outline-offset:2px}
.drawer .dnote{padding:8px 28px 16px;font-size:12px;line-height:16px;color:var(--label-2);border-bottom:1px solid var(--sep)}
.drawer .improw,.drawer .ditem{display:flex;align-items:center;gap:16px;width:100%;height:56px;padding:0 28px;border:0;border-radius:0;background:transparent;font-size:14px;font-weight:500;color:var(--label);text-align:left}
.drawer .improw .ic,.drawer .ditem .ic{color:var(--label-2)}

/* ---------- Dialoge, Sheets, Menue ---------- */
.dialog{position:absolute;left:50%;top:50%;width:min(312px,calc(100% - 48px));transform:translate(-50%,-50%);border-radius:var(--r-xl);padding:24px 24px 16px;
  max-height:86%;overflow-y:auto;overflow-x:hidden;text-align:left;animation:dlg-in var(--dur-2) var(--ease-out);
  background:var(--glass-solid);box-shadow:var(--el3)}
.dialog.wide{width:calc(100% - 24px);padding:20px 16px 12px}
.dialog h3{margin:0 0 16px;font-size:22px;line-height:28px;font-weight:500}
.dbody{font-size:14px;line-height:20px;color:var(--label-2)}
.dbtns{display:flex;justify-content:flex-end;flex-wrap:wrap;gap:8px;margin-top:24px}
.dbtns .tbtn{color:var(--accent)}
.dbtns .tbtn.pri{color:var(--accent)}
.dbtns .tbtn.danger{color:var(--danger)}
.dbtns.stack{flex-direction:column;align-items:flex-end;gap:0}
.dopt{display:flex;align-items:center;width:100%;min-height:56px;text-align:left;border:0;background:transparent;padding:0 8px;margin:0;color:var(--label);font-size:16px;border-radius:var(--r-m)}
.cmp{display:flex;gap:8px}
.cmp .cc{flex:1;min-width:0;background:var(--group);border-radius:var(--r-m);padding:12px}
.cmp h4{margin:0 0 6px;font-size:14px;font-weight:600;color:var(--label)}
.cmp dl{margin:0}.cmp dt{font-size:12px;color:var(--label-2);margin-top:6px}.cmp dd{margin:0;font-size:14px;color:var(--label);overflow-wrap:anywhere}
.cmp dd.diff{background:color-mix(in srgb,var(--warning) 18%,transparent);border-radius:4px;padding:0 4px;margin-left:-4px}
.cmp .btn{margin-top:12px;width:100%;padding:0 8px}
.prog{height:4px;background:var(--fill-2);border-radius:2px;overflow:hidden;margin:16px 0 8px}
.prog i{display:block;height:100%;background:var(--accent);width:0}
.pkhead{font-size:22px;line-height:28px;font-weight:500;margin-bottom:8px}
.pkm{display:flex;align-items:center;justify-content:space-between;font-size:14px;font-weight:600;margin:4px 0}
.pkg{display:grid;grid-template-columns:repeat(7,1fr);gap:2px;text-align:center}
.pkg .wd{font-size:12px;font-weight:500;color:var(--label-2);padding:4px 0}
.pkg button{width:40px;height:40px;margin:0 auto;padding:0;border:0;background:transparent;border-radius:50%;font-size:14px;color:var(--label);font-variant-numeric:tabular-nums}
.pkg button.o{color:var(--label-3)}
.pkg button.t{color:var(--accent);box-shadow:inset 0 0 0 1px var(--accent)}
.pkg button.s{background:var(--accent-fill);color:var(--on-accent);box-shadow:none}
.tg{display:grid;gap:4px;margin:8px 0}
.tg.h{grid-template-columns:repeat(6,1fr)}
.tg.m{grid-template-columns:repeat(4,1fr)}
.tg button{border:0;background:var(--fill-3);border-radius:var(--r-chip);height:40px;color:var(--label);font-variant-numeric:tabular-nums}
.tg button.s{background:var(--accent-fill);color:var(--on-accent)}

.sheet{position:absolute;left:0;right:0;bottom:0;border-radius:var(--r-xl) var(--r-xl) 0 0;padding:0 16px 16px;max-height:calc(100% - 48px);overflow-y:auto;overflow-x:hidden;
  background:var(--bar);-webkit-backdrop-filter:blur(var(--blur)) saturate(var(--sat));backdrop-filter:blur(var(--blur)) saturate(var(--sat));
  box-shadow:var(--el1);animation:sheet-in var(--dur-3) var(--ease-out)}
.sheet .grabber{height:22px;display:grid;place-items:center;touch-action:none;cursor:grab}
.sheet .grab{width:32px;height:4px;border-radius:2px;background:var(--outline)}
.sheet h3{margin:8px 8px 8px;font-size:22px;line-height:28px;font-weight:500}
.sheet.dragging{animation:none;transition:none}
.sheet.closing{transition:transform var(--dur-2) var(--ease-in);transform:translateY(110%)}
.picker-row{display:flex;align-items:center;gap:16px;width:100%;min-height:56px;border:0;background:transparent;font-size:16px;color:var(--label);text-align:left;padding:0 8px;border-radius:var(--r-m)}
.picker-row .ic{margin-left:auto;color:var(--accent)}
.picker-row.danger{color:var(--danger)}
.menu,.sugg{position:absolute;min-width:200px;padding:8px 0;border-radius:var(--r-m);z-index:30;transform-origin:top right;animation:pop-in var(--dur-2) var(--ease-out);
  background:var(--glass-solid);box-shadow:var(--el1)}
.menu{right:8px;top:52px}
.menu button,.sugg button{display:flex;align-items:center;gap:12px;width:100%;height:48px;border:0;background:transparent;padding:0 16px;text-align:left;font-size:16px;color:var(--label)}
.menu button .ic,.sugg button .ic{color:var(--label-2)}
.sugg{left:0;right:0;top:calc(100% + 4px);transform-origin:top center}
.sugg b{font-weight:700}

/* ---------- Snackbar, Benachrichtigung ---------- */
#snackbar{position:absolute;left:16px;right:16px;bottom:16px;min-height:48px;padding:12px 16px;border-radius:var(--r-xs);z-index:40;
  background:var(--inverse);color:var(--on-inverse);font-size:14px;line-height:20px;box-shadow:var(--el3);
  opacity:0;transform:translateY(8px);pointer-events:none;transition:opacity var(--dur-2) var(--ease-out),transform var(--dur-2) var(--ease-out)}
#snackbar.show{opacity:1;transform:none}
#snackbar.hi{bottom:160px}
#snackbar.hf{bottom:88px}
#snackbar.lo{bottom:16px}
#appwrap:has(#snackbar.show) .sheet{padding-bottom:80px}
#snackbar.act{pointer-events:auto;display:flex;align-items:center;gap:8px;padding-right:8px}
#snackbar.act span{flex:1}
#snackbar.act button{border:0;background:transparent;color:var(--inverse-accent);font-weight:600;font-size:14px;height:36px;padding:0 8px;border-radius:var(--r-full)}
#notif{position:absolute;left:8px;right:8px;top:40px;z-index:50}
.hun{position:relative;border-radius:24px;padding:12px 12px 16px 16px;touch-action:pan-y;cursor:pointer;animation:hun-in var(--dur-3) var(--ease-out);
  background:var(--glass-solid);box-shadow:var(--el3)}
.hun .hh{display:flex;align-items:center;gap:8px;font-size:12px;line-height:16px;color:var(--label-2)}
.hun .hh .ai{width:18px;height:18px;border-radius:50%;background:var(--accent-fill);color:var(--on-accent);display:grid;place-items:center}
.hun .hh .sp{flex:1}
.hun .hh button{border:0;background:transparent;width:32px;height:32px;border-radius:50%;display:grid;place-items:center;color:var(--label-2)}
.hun .hb{margin-top:6px;font-size:14px;line-height:20px;color:var(--label-2)}
.hun .hb b{display:block;font-size:16px;line-height:24px;font-weight:500;color:var(--label)}

/* ---------- Funktionen Stufe 2 (im Dummy normal) ---------- */
.prow{display:flex;align-items:center;gap:16px;min-height:72px;padding:8px 16px}
.prow .pn{flex:1;min-width:0}
.prow .pn b{display:block;font-size:16px;line-height:24px;font-weight:400;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.prow .pn span{display:block;font-size:14px;line-height:20px;color:var(--label-2);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.rights{display:inline-flex;align-items:center;gap:4px;height:32px;padding:0 8px 0 12px;border:0;border-radius:var(--r-chip);background:transparent;box-shadow:inset 0 0 0 1px var(--outline);font-size:14px;font-weight:500;color:var(--label);flex:none}
.st{display:inline-flex;align-items:center;gap:4px;font-size:14px;flex:none}
.st.yes{color:var(--positive)}.st.no{color:var(--danger)}.st.maybe{color:var(--warning)}.st.open{color:var(--label-3)}
.inv{padding:16px}
.inv .seg{padding:12px 0 0;height:auto}
.searchbar{display:flex;align-items:center;gap:12px;height:52px;margin:8px 16px;padding:0 8px 0 16px;border-radius:26px;background:var(--group)}
.searchbar input{flex:1;min-width:0;border:0;background:transparent;font-size:16px;color:var(--label);outline:none;caret-color:var(--accent)}
.searchbar .ic{color:var(--label-2)}
.linkrow{display:flex;align-items:center;gap:8px;padding:8px 16px 12px 56px}
.linkrow span{flex:1;min-width:0;font-size:14px;color:var(--label-2);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.fld{position:relative}

/* Startbildschirm und Widgets */
.hs{position:absolute;inset:0;padding:16px;display:flex;flex-direction:column;gap:16px;overflow:hidden;background:linear-gradient(170deg,#C9D3CC,#E7E1D6)}
:root[data-rt="dark"] .hs{background:linear-gradient(170deg,#1E2724,#2A2622)}
.wdg{border-radius:24px;padding:8px 12px 12px;background:color-mix(in srgb,var(--bg) 92%,transparent);
  -webkit-backdrop-filter:blur(var(--blur));backdrop-filter:blur(var(--blur));box-shadow:var(--el1);color:var(--label)}
.wdg .wh{display:flex;align-items:center;height:44px;font-size:16px;font-weight:600}
.wdg .wh span{flex:1}
.wdg-m .wg{display:grid;grid-template-columns:repeat(7,1fr);row-gap:2px;text-align:center}
.wdg-m .wd{font-size:11px;color:var(--label-2)}
.wdg-m .wc{height:34px;display:flex;flex-direction:column;align-items:center;gap:2px;font-size:12px;font-variant-numeric:tabular-nums}
.wdg-m .wc .n{width:22px;height:22px;border-radius:50%;display:grid;place-items:center}
.wdg-m .wc.td .n{background:var(--accent-fill);color:var(--on-accent)}
.wdg-m .wc.o{color:var(--label-3)}
.wdg-m .wc .dots{display:flex;gap:3px;height:5px}
.wdg-m .wc .dots i{display:block;width:5px;height:5px;border-radius:50%;background:var(--c,var(--label-3))}
.wdg-w .wg{display:grid;grid-template-columns:repeat(7,1fr);gap:3px}
.wdg-w .wcol{display:flex;flex-direction:column;gap:3px;min-width:0}
.wdg-w .wcol .wday{text-align:center;font-size:11px;color:var(--label-2);line-height:14px}
.wdg-w .wcol .wday b{display:grid;place-items:center;width:24px;height:24px;margin:0 auto;border-radius:50%;font-size:14px;color:var(--label);font-weight:500}
.wdg-w .wcol.td .wday b{background:var(--accent-fill);color:var(--on-accent)}
.wdg-w .we{height:16px;border-radius:4px;padding:0 3px;font-size:10px;line-height:16px;font-weight:600;background:var(--c);color:var(--ink,#fff);overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.hs-apps{display:flex;justify-content:space-around;margin-top:auto;padding:0 8px 8px}
.hs-apps button{display:flex;flex-direction:column;align-items:center;gap:6px;border:0;background:transparent;color:#1B1B1F;font-size:12px;font-weight:500}
:root[data-rt="dark"] .hs-apps button{color:#FFFFFF}
.hs-apps .ico{width:56px;height:56px;border-radius:var(--r-l);display:grid;place-items:center;background:rgba(255,255,255,.8);color:var(--label-2)}
:root[data-rt="dark"] .hs-apps .ico{background:#2B2B2E}
.hs-apps .ico.app{background:var(--accent-fill);color:#fff}

/* ---------- Transparenz-Rueckfall ---------- */
@supports not ((-webkit-backdrop-filter:blur(1px)) or (backdrop-filter:blur(1px))){
  .appbar,.scr.main>.top,.scr.main>.seg,.scr.main>.syncbar,#tabs,.foot,.drawer,.sheet{background-color:var(--bar-solid)}
}
@media (prefers-reduced-transparency:reduce){
  .appbar,.scr.main>.top,.scr.main>.seg,.scr.main>.syncbar,#tabs,.foot,.drawer,.sheet{background-color:var(--bar-solid);-webkit-backdrop-filter:none;backdrop-filter:none}
}
:root[data-glass="off"] :is(.appbar,.scr.main>.top,.scr.main>.seg,.scr.main>.syncbar,#tabs,.foot,.drawer,.sheet){background-color:var(--bar-solid);-webkit-backdrop-filter:none;backdrop-filter:none}
@media (prefers-contrast:more){
  :root{--sep:#C7C7CC;--grid:#D8D8DC;--outline:#74777F;--label-2:#3C3F45}
  :root[data-rt="dark"]{--sep:#48484A;--grid:#3A3A3C;--outline:#8E9099;--label-2:#D1D1D6}
}

/* ---------- Bewegung ---------- */
@keyframes fade-in{from{opacity:0}to{opacity:1}}
@keyframes screen-in{from{opacity:0;transform:translateX(24px)}to{opacity:1;transform:none}}
@keyframes page-r{from{opacity:.2;transform:translateX(24%)}to{opacity:1;transform:none}}
@keyframes page-l{from{opacity:.2;transform:translateX(-24%)}to{opacity:1;transform:none}}
@keyframes sheet-in{from{transform:translateY(100%)}to{transform:none}}
@keyframes drawer-in{from{transform:translateX(-100%)}to{transform:none}}
@keyframes dlg-in{from{opacity:0;transform:translate(-50%,-50%) scale(.9)}to{opacity:1;transform:translate(-50%,-50%)}}
@keyframes pop-in{from{opacity:0;transform:scale(.9)}to{opacity:1;transform:none}}
@keyframes hun-in{from{opacity:0;transform:translateY(-16px)}to{opacity:1;transform:none}}
@keyframes rot{to{transform:rotate(360deg)}}
.scr.enter{animation:screen-in var(--dur-2) var(--ease-out)}
@media (prefers-reduced-motion:reduce){
  .scr.enter,.anim-r,.anim-l,.sheet,.dialog,.menu,.sugg,.hun,.scrim,.drawer{animation:fade-in var(--dur-1) linear !important}
  .dialog{transform:translate(-50%,-50%)}
  #snackbar{transform:none !important}
  .switch::after{transition:none}
}

/* ---------- Seitenleiste neben dem Handy ---------- */
#panel{width:340px;max-width:100%;flex:none;max-height:calc(100vh - 48px);overflow-y:auto;padding:4px 8px 16px 0;
  color:var(--label-2);font-size:13px;line-height:1.5;scrollbar-width:thin;scrollbar-color:var(--fill) transparent}
#panel h1{margin:0 0 6px;font-size:15px;line-height:20px;font-weight:600;color:var(--label)}
#panel h2{margin:20px 0 6px;font-size:13px;font-weight:600;color:var(--label)}
#panel p{margin:0 0 8px}
#panel p,#panel li,#panel td{font-size:13px}
#panel ul{margin:4px 0;padding-left:18px}
#panel table{border-collapse:collapse;width:100%}
#panel td{padding:5px 10px 5px 0;border-top:1px solid var(--panel-line);vertical-align:top}
#panel td:first-child{font-weight:500;color:var(--label);white-space:nowrap}
#panel details{margin-top:14px;border-top:1px solid var(--panel-line)}
#panel summary{cursor:pointer;padding:10px 0 6px;font-size:13px;font-weight:600;color:var(--label);list-style:none;display:flex;align-items:center;gap:6px}
#panel summary::-webkit-details-marker{display:none}
#panel summary::before{content:"";width:6px;height:6px;border-right:1.5px solid var(--label-2);border-bottom:1.5px solid var(--label-2);transform:rotate(-45deg);transition:transform var(--dur-1) ease}
#panel details[open] summary::before{transform:rotate(45deg)}
#panel .pb{display:flex;flex-wrap:wrap;gap:6px;margin:8px 0 4px}
#panel .pb button{height:28px;padding:0 10px;border:0;border-radius:8px;background:var(--fill-2);color:var(--label);font-size:13px;font-weight:500}
#panel .pb button.on{background:var(--label);color:var(--page)}
#panel .pb button i{display:inline-block;width:9px;height:9px;border-radius:50%;margin-right:6px;vertical-align:-.5px}
#panel label{display:flex;align-items:center;gap:8px;margin-top:10px;color:var(--label)}
#panel input[type=checkbox]{accent-color:var(--label);width:15px;height:15px;margin:0}
#panel .note{font-size:12px;line-height:17px;color:var(--label-2)}
@media (hover:hover) and (pointer:fine){#panel .pb button:hover{background:var(--fill)}}

/* ---------- Schmale Fenster ---------- */
@media (max-width:880px){
  html,body{overflow:hidden;position:fixed;inset:0;width:100%}
  #stage{padding:0;gap:0;height:100%;min-height:0;flex-wrap:nowrap}
  #phone{height:min(860px,100%)}
  #demoToggle{display:inline-block}
  #panel{position:fixed;left:0;right:0;bottom:0;z-index:100;width:100%;max-height:62dvh;padding:16px 20px 24px;background:var(--glass-solid);
    border-radius:var(--r-xl) var(--r-xl) 0 0;box-shadow:var(--el3);transform:translateY(105%);visibility:hidden;
    transition:transform var(--dur-3) var(--ease-out),visibility 0s linear var(--dur-3);scrollbar-width:none}
  body.demo-open #panel{transform:none;visibility:visible;transition:transform var(--dur-3) var(--ease-out),visibility 0s}
}
@media (max-width:760px){#phone{width:100%;height:100%;min-height:0;border:0;border-radius:0;box-shadow:none}}
```

Hinweise: Die Zeitachse rechnet mit `--h` aus `S.hourH` (Standard jetzt 60). Die Lanes im Skript (Ganztags-Spur bisher 22, Monat Zahl 24 und Spur 17) passen zu den neuen Maßen: Ganztags-Spur 22 (18 + 4), Monat Beginn 30 und Spur 18 (16 + 2). Diese drei Konstanten im Skript entsprechend setzen.

## 11. Anforderungen

Maßgeblich für alle Anforderungen ist `ANFORDERUNGEN.md`. Die Änderungen, die sich aus diesem Designkonzept ergaben, sind dort mit Stand 08.12.2026 übernommen.

## 12. Entscheidungen

### 12.1 Entschieden vom Projektinhaber

1. **Suche im Dummy:** Die Suche (5.13) funktioniert im Dummy. In der App bleibt sie Stufe 2.

### 12.2 Selbst entschieden (Kleinigkeiten)

- Umschalter ohne eigenes Glas, als Teil der durchscheinenden oberen Leiste.
- Plus-Button und "Heute" deckend; Snackbar deckend (`--inverse`), wie bei Android üblich.
- Formular, Wiederholung, Neuer Kalender, Abonnement, Import als Android-Vollbilddialog (Titel in der Leiste, Button "Speichern"), Detail und Einstellungen mit großem Titel im Inhalt.
- Seitenleiste als Android-Liste ohne Karten. Einstellungen behalten Gruppen (Android 16 und One UI arbeiten ebenfalls mit Gruppen).
- Ausgewählter Tag im Monat: getönter Kreis um die Zahl statt Umrandung oder Zellenfläche (5.5). Vorher war es die ganze Zelle `--accent-soft`, ersetzt nach der zweiten Rückmeldung (12.4).
- Stundenhöhe Standard 60 statt 52 (wie Vorlage).
- Navigationsleiste 72 statt Material-Standard 80, um Platz für die Zeitachse zu lassen.
- Icons der Seitenleiste und Leisten in `--label`, nicht im Akzent.

### 12.3 Selbst entschieden (Funktionsdetails der Stufe 2, im Rahmen der Anforderungen)

- Eingeladene (TN-04) sehen weder Bearbeiten noch "Termin löschen", nur die Antwort.
- Neue Freigaben starten mit "Nur lesen".
- Kalender-Name wird beim Verlassen des Feldes gespeichert, nicht über einen eigenen Button.
- Widgets im Dummy als eigener Startbildschirm, erreichbar über Demo-Steuerung und Home-Bereich der Gestenleiste.

### 12.4 Aus der Design-Abnahme des Dummys (08.12.2026)

Übernommene Abweichungen der Umsetzung (in den Abschnitten oben bereits eingearbeitet):

- Ganztagsleiste ohne Höhenbegrenzung und ohne inneres Scrollen (5.3, CSS `.wk-ad`).
- Zeitachse unten 160 Innenabstand (5.2, CSS `.wk-inner`).
- Trefferfläche der Ziehpunkte bei Blöcken unter 44 nur nach außen (7).
- Termintitel höchstens 2 Zeilen, ab 90 Blockhöhe 4 Zeilen (5.3, CSS `.ev .et`).
- Kleinste Stundenhöhe 14 (5.3).
- Handyhöhe `100vh - 68px` (CSS `#phone`).
- Demo-Schalter für den Hintergrundbild-Akzent mit Petrol, Violett, Gold (CSS am Anfang).
- Widgets werden unter 640 Fensterhöhe kleiner (6.13).
- Seitenleiste neben dem Handy ohne Scrollbalken unter 800 Fensterhöhe (nur Demo-Fläche).

Geändert nach der Abnahme:

- Ersetzt am 08.12.2026 (zweite Rückmeldung, siehe unten): Tagesansicht mit Zurück-Pfeil links neben dem Datum im Tageskopf der Zeitachse (CSS `.wk-head.day .dback`). Der Pfeil sitzt jetzt am linken Rand des Kopfes der Terminliste (5.4, CSS `.ag-head .dback`).
- Benachrichtigung, Dialoge, Menüs und Ortsvorschläge sind deckend; durchscheinend bleiben die angedockten Leisten sowie Seitenleiste und Bottom Sheets im selben Material `--bar` mit Unschärfe (1, 3.4, 4, 5.6, 5.14, CSS).
- Leisten etwas dichter (`--bar` hell 90 %, dunkel 88 %), damit Termine darunter nur weich und nicht als farbige Flecken durchscheinen.
- Überlappende Termine immer nebeneinander, nie versetzt gestapelt (5.3, AN-10).
- Kein doppelter Fokusrahmen in Feldern (CSS `.fld>.field input:focus-visible`).
- Snackbar bei offener Seitenleiste oder offenem Sheet unten (Klasse `lo`), Seitenleiste mit 80 Innenabstand unten (4, CSS).
- Startbildschirm: Punkte statt Striche im Monats-Widget, Platzhalter-Apps mit Icon, lesbare App-Namen (6.13, CSS).

Zweite Rückmeldung des Projektinhabers (08.12.2026), drei Änderungen:

- **Tagesansicht als Terminliste** statt Zeitachse (5.4, 5.2, 7, 9, CSS `.ag*`, AN-05, AN-19): Der Projektinhaber wollte den Pfeil weiter links und statt der Tagesansicht eine Agendaansicht des Tages, nur in der Tagesansicht, wie im Samsung-Kalender. Zurück-Pfeil am linken Rand (Button 4 bis 52, Icon 16 vom Rand), das Menü-Icon der Hauptleiste ebenfalls 16 statt 20 (`.top .mbtn` ohne Außenabstand), damit alle führenden Icons gleich stehen. Von Claude aus den Worten des Projektinhabers gewählt und vom Projektinhaber am 08.12.2026 bestätigt (die App wird so gebaut): die Liste füllt den Bildschirm (statt eines Popups über dem Monat wie im Samsung-Kalender), die Zeilen sind neutral mit Farbbalken (statt in der Kalenderfarbe gefüllter Kacheln). Offen bleibt, ob nur lesbare Kalender in der Liste eine Kennzeichnung bekommen (derzeit keine).
- **Doppeltippen in Arbeitswoche und Woche** legt einen neuen Termin an dieser Stelle an (7, GE-15, Skript `tapOrDouble()` und `newAtPoint()`, Zeile in der Bedienhilfe). Wunsch des Projektinhabers.
- **Ausgewählter Tag im Monat** ohne Umrandung, Ring, Schatten, Zellentönung und fette Zahl, stattdessen die Zahl in einem getönten Kreis (5.5, 12.2, CSS `.mc.sel .dn`, `.mc.td.sel .dn`). Der Projektinhaber fand die Umrandung "Todes hässlich". Die Wahl des getönten Kreises stammt von Claude und ist vom Projektinhaber am 08.12.2026 bestätigt.
- **Feinschliff nach einer Design-Durchsicht (08.12.2026):** (1) Kopf der Tagesliste ohne `gap`, Kreis `.dd` mit Außenabstand `0 8px 0 4px` also von 56 bis 92 (vorher ab 60), Wochentag und Datum ab x = 100, an derselben Kante wie die Zeilentitel (5.4). (2) Tageszahl-Kreis an Tagen, die nicht heute sind, getönt (`--day-circle`, `--day-ink`, 18/400), heute unverändert gefüllt. (3) Zwei neue Tokens `--day-circle` und `--day-ink` (3.1) für den ausgewählten Tag im Monat (Gewicht 600, heute ausgewählt bleibt gefüllt mit 500), `--accent-soft` bleibt unverändert, Kontrast der Ziffern 5,29:1 hell und 5,27:1 dunkel. (4) Vergangene Zeilen der Tagesliste blassen nur Titel, Farbbalken und Beginnzeit ab (5.4, CSS `.ag-row.past ...`). (5) Jetzt-Markierung `.ag-now` 16 statt 12 hoch, Zeilenhöhe der Uhrzeit 16 (5.4).

### 12.5 Rückmeldung zur App (09.12.2026)

Der Projektinhaber hat die App angesehen; in diesen Punkten gilt dieser Abschnitt, **der HTML-Klickdummy ist nicht nachgezogen** (er zeigt noch die graue Zustandsfläche, die Glocke, das Farbblatt, die Hinweistexte und den Tooltip).

- **Rückmeldung beim Drücken (Leitsatz 4 geändert):** Statt der grauen Zustandsfläche ohne Wellen gilt das Material-Ripple auf allen anklickbaren Elementen. Gedrückt-Anteil 10 % (hell) bzw. 12 % (dunkel) der Inhaltsfarbe, auf gefüllten Flächen (gefüllter Button, Plus-Button, gewählter Chip, Aktion der Snackbar) 24 %. Runde Elemente (Icon-Buttons, Farbkreise, Wochentagskreise, Schalter-Knopf, Zähler-Knöpfe) bekommen einen runden, ungebundenen Ripple. Der Fokus wird vom Fokusring gezeigt, nicht vom Ripple. Das Ripple ließ sich im Emulator nicht mit einem Screenshot festhalten; es wird auf dem Telefon geprüft.
- **Zeile der Seitenleiste (5.6, 6.1):** [Farbpunkt][Name][Stift][Schalter]. Tippen auf die Zeile blendet ein oder aus; der Stift öffnet die Kalender-Einstellungen (auch bei nur lesbaren, geteilten und Abo-Kalendern); der Farbpunkt öffnet kein Farbblatt mehr (das Farbblatt ist entfernt, die Farbe ändert man nur in den Kalender-Einstellungen); die Glocke ist aus der Seitenleiste entfernt (Änderungsbenachrichtigungen in den Kalender-Einstellungen). TalkBack: ein Schalter-Knoten "<Name> anzeigen, <Hinweis>" plus getrennt der Stift.
- **Kalenderfarbe, überholt am 09.12.2026 (zweite Entscheidung):** Der Schalter "Farbe auch auf dem Server ändern" und "Zurücksetzen" aus der ersten Fassung sind entfernt. Die Kalenderfarbe ist **immer die Serverfarbe** (Entscheidung des Projektinhabers vom 09.12.2026): Es gibt keine reine Geräte-Farbe mehr, der Schalter "Farbe auch auf dem Server ändern" und "Zurücksetzen" sind entfernt. Jede Wahl geht an den Server; ist er nicht erreichbar, bleibt die Farbe unverändert und der Dialog aus KA-06 erscheint. Wo der Server die Farbe nicht ändern lässt (Systemkalender wie Geburtstage, also eigene Kalender ohne Schreibrechte), fehlt der Abschnitt "Farbe". Geteilte Kalender (Nutzer- und Gruppenfreigaben, auch nur lesend) und Abonnements können die Farbe ändern; bei Freigaben gilt sie je Nutzer, wie im Webkalender von Nextcloud. Geräte-Farben aus älteren Ständen werden ignoriert. Dazu der Farbwähler: Nach den 8 Palettenkreisen folgt ein Kreis "Eigene Farbe"; er ist gewählt, wenn die Serverfarbe keine Palettenfarbe ist. Er steht auch in "Neuer Kalender" und "Abonnement hinzufügen". Er öffnet den Dialog "Eigene Farbe" mit einer Vorschau "Termin" (Schriftfarbe automatisch), den Reglern Farbton (0 bis 360), Sättigung und Helligkeit (je 0 bis 100; Fokusring bei Tastaturfokus), einem Hex-Feld #RRGGBB (Fehler erst beim Verlassen des Feldes oder bei "Fertig", solange der Wert ungültig ist; beim Einfügen von #RRGGBBAA bleiben die ersten 6 Ziffern) und den Knöpfen "Abbrechen" und "OK" (OK nur bei gültiger Farbe). Der Dialog rückt über die Tastatur. Sehr helle Farben bekommen an Farbkreisen, am Punkt der Seitenleiste und an der Vorschau eine dünne Kontur (Sehhilfe, kein WCAG-Nachweis). Der Farbwähler setzt die Textfarbe mit `ColorMath.inkFor` auf mindestens 4,5 zu 1 für jede Farbe (schwarz als Rückfall im Mittelton). Der Drehkreis am Titelende zeigt weiter das Speichern.
- **Navigation:** Vom Kontokopf der Seitenleiste zum Profil (Einstellungen > Konto) führt Zurück direkt zum Kalender. Über den Tab Einstellungen bleibt Zurück bei der Einstellungs-Wurzel (AN-18).
- **Weniger Text:** Etwa 21 Hinweistexte sind entfallen (z. B. "Wird beim Verlassen des Feldes gespeichert", die Erklärungen zur Sichtbarkeit, der Hinweis der Seitenleiste zu ausgeblendeten Kalendern, der Tooltip "Tippen zum Anlegen" samt seiner Logik), etwa 60 Texte sind gekürzt. Wortwahl: "Sync" statt "Abgleich", "Version" statt "Fassung". In 5.6, 6.1 und 6.x können einzelne Anführungszeichen-Texte noch die alte Fassung zeigen; maßgeblich sind die Sprachdateien der App.

## 13. Abnahme

1. Hell und Dunkel auf allen Bildschirmen aus Abschnitt 5 und 6.
2. Keine schwebenden Kapseln oder runden Glas-Buttons mehr, Leisten reichen von Rand zu Rand.
3. Kein Scrollbalken im Handy, kein seitliches Verschieben.
4. Termine voll gefärbt, Schrift lesbar, vergangene abgeschwächt, Jetzt-Linie rot auch mit anderem Akzent.
5. Auswahl mit zwei mittigen Ziehpunkten (in der App ohne Tooltip), Speichern beim Abwählen, Snackbar mit "Rückgängig".
6. Demo-Schalter "Transparenz reduzieren": alle Leisten und Overlays deckend.
7. Keine Stufen-Hinweise im Handy und in der Seitenleiste.
8. Tagesansicht als Liste: keine Zeitachse, Zurück-Pfeil am linken Rand (Menü-Icon und Pfeile 16 vom Rand), Datumskreis von 56 bis 92 und Text ab 100 wie die Zeilentitel, neutrale Zeilen mit Farbbalken, Jetzt-Markierung nur an heute, leerer Tag mit Text, keine Termin-Gesten, hell und dunkel.
9. Monat: ausgewählter Tag als getönter Kreis (`--day-circle`, Ziffern mindestens 4,5:1) ohne Umrandung, heute bleibt gefüllt, hell und dunkel.

## 14. Quellen

- Vorlage-App: https://github.com/SoluceTechnologies/nextcloud-calendar-mobile (README, Screenshots, `src/theme.ts`, Kalender-Komponenten). GPL-3.0, nur als Vorbild.
- Android-Gestaltung: Material Design 3 (Top App Bar, Navigation Bar, Segmented Button, FAB, Switch, Dialog, Bottom Sheet, Snackbar, Navigation Drawer), https://m3.material.io/components. Maße aus allgemeiner Kenntnis, hier vereinfacht.
- Dynamische Farben: https://source.android.com/docs/core/display/dynamic-color, https://developer.android.com/develop/ui/compose/themes.
- Hintergrund-Unschärfe in Compose: https://chrisbanes.github.io/haze/.
- Samsung-Kalender: https://www.samsung.com/uk/support/mobile-devices/how-to-add-and-manage-events-using-the-calendar-app-on-your-samsung-galaxy-phone/, https://sammobile.com/news/samsung-calendar-update-12-6-01-17-four-major-features. Ziehpunkte und Ablauf beruhen auf allgemeiner Kenntnis und der Beschreibung des Projektinhabers.
- Gestaltungsprinzipien gegen beliebige KI-Optik: Anthropic Skill "frontend-design" (https://github.com/anthropics/skills), Impeccable-Anti-Pattern-Katalog (https://github.com/pbakaus/impeccable), Emil Kowalski Animations-Standards.
