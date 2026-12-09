# Test-Harnisch für den Klickdummy (echter Browser)

Steuert Brave (Chromium, headless) über das Chrome DevTools Protocol. Reines Node (ab v22, globales `WebSocket` und `fetch`), keine npm-Pakete, keine Installation.

## Schnellstart

```
node test/run.mjs --parallel          # Desktop + Mobil, hell + dunkel (4 Browser parallel)
node test/run.mjs --parallel --viewport=klein,laptop,schmal --out=test/out/zusatz   # Zusatz-Viewports (siehe Empfehlung unten)
node test/run.mjs                     # dasselbe nacheinander in einem Browser (deutlich länger)
node test/run.mjs --viewport=desktop --theme=light --only=monat   # nur passende Szenarien
node test/run.mjs --list              # alle Szenarien auflisten
```

Hinweis: Auf dem Entwicklungsrechner wurde am 08.12.2026 ein Lauf über mehrere Viewports wegen Speichermangel vom System beendet. Sicherer ist je Aufruf ein Viewport und ein Theme, nacheinander, ohne `--parallel`, jeweils mit eigenem `--out` (Abschnitt "Empfehlung: zwei Läufe").

Ausgabe in `test/out/` (wird bei jedem Lauf geleert):

- `ergebnis.md` - Zusammenfassung: fehlgeschlagene Prüfungen, Konsolenfehler/Exceptions, Layout-Befunde (gruppiert), Notizen
- `ergebnis.json` - alle Rohdaten
- `*.png` - Screenshots, Namensschema `<viewport>-<theme>__<szenario>__<nr>-<bezeichnung>.png`
- `uebersicht.html` - alle Screenshots auf einer Seite
- Exit-Code 1, wenn Prüfungen fehlschlagen, Konsolenfehler auftreten oder schwere Layout-Befunde da sind

Mehrere Screenshots zu einem Bild zusammenfassen (zum schnellen Ansehen):

```
node test/montage.mjs desktop-light__monat --cols=6 --w=250 --out=montage-a.png
```

## Optionen von run.mjs

| Option | Bedeutung |
|---|---|
| `--viewport=desktop,mobile` | `desktop` 1440x1000 (Maus), `laptop` 1280x680 (Maus), `schmal` 800x900 (Maus, Panel als Schublade), `mobile` 412x915 (Touch-Emulation), `klein` 360x640 (Touch) |
| `--theme=light,dark` | wird über `prefers-color-scheme` emuliert (Design "System") |
| `--only=a,b` | nur Szenarien, deren Name oder Dateiname den Text enthält |
| `--now=2026-12-09T10:20` / `--now=real` | feste Uhrzeit (Standard: Mi 09.12.2026 10:20, die Zeit läuft weiter) oder echte Zeit |
| `--parallel` | pro Viewport und Theme ein eigener Browser-Prozess |
| `--url=Pfad` | andere HTML-Datei oder URL testen (Standard: `../index.html`) |
| `--out=Ordner` | Ausgabeordner |

Umgebungsvariablen: `BRAVE_EXE` (Pfad zu brave.exe), `KD_PROFILE_ROOT` (Ordner für das frische, wegwerfbare Browser-Profil; Standard: Scratchpad bzw. Temp). Das eigene Profil des Benutzers wird nie verwendet. Der gestartete Browser wird am Ende (auch bei Fehlern und Strg+C) samt Prozessbaum beendet und das Profil gelöscht.

## Aufbau

- `run.mjs` - Einstieg, Schleife über Viewport x Theme x Szenario, Auswertung
- `lib/browser.mjs` - Brave starten und beenden, CDP-Verbindung
- `lib/tab.mjs` - Seite: Maus/Touch-Eingaben, Pinch, Strg+Rad, Tasten, Screenshots, Konsolen-Sammler, Uhr-Shim
- `lib/ctx.mjs` - Szenario-Kontext `t` mit Helfern (siehe unten)
- `lib/layout-check.mjs` - Layout-Prüfung, wird in die Seite injiziert
- `lib/report.mjs` - Zusammenfassung
- `scenarios/*.mjs` - die Szenarien (Dateinamen sortiert)
- `montage.mjs` - Screenshots zusammenfassen (siehe unten)
- `review/` - fertige Übersichtsbilder für die Design-Durchsicht (siehe unten)
- `BEFUNDE-v1.md` - Fehlerliste zur ersten Version des Dummys (mit Status je Befund nach der Überarbeitung)

## Layout-Prüfung (`t.layout(label)`)

Wird in den Szenarien an wichtigen Stellen aufgerufen (legt auch einen Screenshot ab). Befundtypen:

- `doc-scrollbar`, `doc-scroll-x/y` - Seite selbst scrollt oder hat Scrollbar
- `scrollbar-v/h` - Element mit sichtbarer Scrollbar (belegt Platz, `offsetWidth - clientWidth`)
- `scrollable` - scrollbar, Leiste aber nicht sichtbar (Info)
- `clipped`, `text-out-x/y`, `text-out-box` - Inhalt/Text abgeschnitten oder ragt aus Container
- `ellipsis` - Text mit "..." gekürzt (Info, meist beabsichtigt)
- `out-of-phone` - Element ragt über den Telefonrahmen
- `misaligned` - Tageskopf/Ganztagsleiste passen nicht zu den Spalten der Zeitachse
- `tap-small` - klickbares Element unter 28 px (Info)

Ausgegeben werden Elementselektor, Größe und Kontext. Befunde in Elementen mit `.ev` in schmalen Spalten sind teils erwartbar (Kalender kürzt Texte), das entscheidet der Mensch anhand der Screenshots.

## Szenarien schreiben

Datei `scenarios/NN-name.mjs`:

```js
export const scenarios = [{
  name: 'mein-test', title: 'Kurzbeschreibung',
  // optional: viewports: ['desktop'], themes: ['light'], now: '2026-12-09T23:30:00'
  async run(t) {
    await t.click(t.seg('month'));
    await t.longPress(await t.slot(1, '14:00'));          // Zeitachse: Tag-Index, Uhrzeit
    await t.drag(t.ev('Kundentermin'), await t.slot(3, '15:00'), { hold: 650 });  // lang halten, dann ziehen
    t.expect('Formular offen', (await t.screen()) === 'form');
    await t.layout('formular');                            // Layout prüfen + Screenshot
  },
}];
```

Wichtige Helfer: `click`, `longPress`, `drag` (`hold` = Haltezeit, 0 = Wischen), `dragHold`, `swipe('left'|'right')`, `zoom('in'|'out')` (Strg+Rad bzw. Pinch auf Touch), `wheel`, `escape`, `type`, `clear`, `wait`, `panel(aktion, text)` (Demo-Schaltfläche im Seitenpanel), `eval`, `text`, `texts`, `count`, `exists`, `screen()`, `view()`, `snack()`, `dialog()`, `shot`, `layout`, `expect`, `info`, `step(name, fn)` (Fehler im Schritt brechen das Szenario nicht ab). Ziele: CSS-Selektor, `{sel, text, index, fx, fy, ox, oy, attr}` oder `{x, y}`; `t.ev(titel)`, `t.bar(titel)`, `t.slot(tag, 'HH:MM')`, `t.mcell('JJJJ-MM-TT')`, `t.mcellOff(tage)`, `t.seg('week')`, `t.act('fab')`.

## Grenzen

- Der Zustand des Dummys liegt in einer Closure; geprüft wird nur über das DOM und sichtbare Texte.
- Echte Touch-Gesten (Trägheit, Systemgesten, Bildschirmtastatur, Pinch mit zwei Fingern auf realer Hardware) werden nur über CDP-Ereignisse nachgebildet.
- Scrollbars: Headless-Brave zeigt unter Windows klassische (breite) Scrollbars wie der Desktop-Browser, in der Touch-Emulation (Mobil) dagegen Overlay-Scrollbars.
- Farbkontraste und Typografie werden nicht automatisch bewertet, nur per Screenshot.
- Zeitabhängiges Verhalten (Uhr, Animationen) braucht feste Wartezeiten und kann auf langsamen Rechnern flackern.

## Änderungen für das Redesign (Fassung 4)

- **Seitenpanel als Schublade:** Unter 881 px Fensterbreite ist `#panel` eine Schublade (Schalter `#demoToggle` "Demo" in der Statusleiste). `t.panel()` und `t.click('#offlineChk' | '#glassChk' | '#panel ...')` öffnen und schließen sie selbst (`t.openDrawer()`, `t.closeDrawer()`).
- **Neue Helfer (`lib/ctx.mjs`):** `t.tabTo(name, seite)`, `t.openSettings(seite)`, `t.openCalDrawer()` (Seitenleiste der App), `t.chip(k, v)` (Option-Chips der Einstellungen), `t.sel()` (Zustand der Auswahl im Raster mit Ziehpunkten), `t.centerTime('HH:MM')`, `t.draftForm(von, bis)` (Entwurf per langem Druck und Tippen auf den Entwurf: Formular), `t.screen()` erkennt alle Bildschirme (main, settings, calset, shares, shareadd, newcal, subadd, att, search, home, detail, form, recur, import, login, wait, perm).
- **Tippen auf überlappende Termine:** Ohne feste Position tippt `t.click` auf einen Punkt, an dem das Element wirklich getroffen wird. Liegt ein Element unter dem Plus-Button, wird die Zeitachse vorher gescrollt. `t.slot()` legt Ziele nie in die Auto-Scroll-Zone (56 px) oder unter die Navigationsleiste.
- **Layout-Prüfung:** `covered-by-fab` meldet Termine in der scrollbaren Zeitachse nicht, solange unter der Zeitachse genug Platz bleibt. Text, der per `line-clamp` gekürzt wird, zählt als `ellipsis`.
- **Neue Helfer für die Tagesliste und das Doppeltippen (`lib/ctx.mjs`):** `t.agRow(titel)` (Ziel: die Zeile `.ag-row` der Tagesansicht mit diesem Titel), `t.agTitles()` (Titel aller Zeilen der Tagesliste in der Reihenfolge der Anzeige), `t.dblClick(ziel, {gap})` (Doppeltippen bzw. Doppelklick: zwei kurze Tipps am selben Punkt im Abstand `gap` ms, Standard 110). Die Layout-Prüfung `covered-by-fab` (`lib/layout-check.mjs`) prüft jetzt auch `.ag-row`: Eine Zeile unter dem Plus-Button gilt nicht als Befund, solange die Liste unten genug Innenabstand hat.
- **Szenarien:** `08-redesign.mjs` (V2 bis V5, Akzent und Glas, Regressionen zu den Befunden), `09-gesten-auswahl.mjs` (Entwurf, Auswahl mit Ziehpunkten, Speichern beim Beenden, Rückgängig, Serien, Balken, Auto-Scroll), `10-weitere-funktionen.mjs` (Kalender-Einstellungen, neuer Kalender, Löschen, Freigaben, Link, Abonnements, KA-06 ohne Server, Teilnehmer, Einladung, Ortsvorschläge, Farbe und Sichtbarkeit, Duplizieren und Teilen, Änderungsbenachrichtigung, Startbildschirm mit Widgets, Sprache, Suche), `05` (Seitenleiste, Navigationsleiste, Einstellungen mit Unterseiten).

## Szenario-Dateien (83 Szenarien)

| Datei | Inhalt |
|---|---|
| `01-ansichten` | Start (Arbeitswoche, Layout, Zeitachse), Umschalter und Heute |
| `02-gesten-zeitachse` | Blättern, Scrollen und Zoom, Tippen auf freie Zeit (Anlegen, Verschieben und Ganztags-Balken laufen über `09`). Das Szenario `tagesansicht-balken` ist entfallen, die Tagesansicht hat keine Balken und keine Zeitachse mehr |
| `03-monat-tag` | Monat (Tippen, leerer Tag, langer Druck, Blättern, Überlauf "+N"), Tagesansicht als Liste (Wischen, Heute, Segmentwechsel), Plus-Button (auch spät am Abend) |
| `04-detail-formular` | Detail, Löschen, Formular, Wiederholung, Serie ändern, lange Texte (`lange-texte`, jetzt auch in der Tagesliste: Titel höchstens 2 Zeilen, langer Ort einzeilig mit "...") |
| `05-kalender-einstellungen` | Seitenleiste, Navigationsleiste mit funktionierender Suche, Kalender, Einstellungen mit Unterseiten, Wochenbeginn |
| `06-login-demo` | Login (auch 360x640), Heads-up, Konflikte, .ics-Import, Update, Offline, Neustart, Zurücksetzen, Design, Esc |
| `07-sonstiges` | Seitenpanel, Mobil-Seite scrollt nicht, viele Ganztagstermine, KW im Titel, Jahreswechsel, Mitternacht |
| `08-redesign` | V2 bis V5 und V7, Akzent und Glas, Regressionen zu den Befunden, `regress-design-review` (Material, Fokus, Snackbar, Startbildschirm). Die Prüfungen zur Tagesansicht erwarten jetzt die Liste (`.ag`) statt der Zeitachse |
| `09-gesten-auswahl` | `auswahl-entwurf`, `auswahl-termin`, `auswahl-balken` (Ziehpunkte, Speichern beim Beenden, Rückgängig, Serien, Auto-Scroll) |
| `10-weitere-funktionen` | Kalender-Einstellungen, neuer Kalender, Freigaben, Link, Abonnements, ohne Server, Teilnehmer, Einladung, Ortsvorschläge, Farbe und Sichtbarkeit, Duplizieren und Teilen, Änderungsbenachrichtigung, Startbildschirm, Sprache, Suche, `tagesansicht-zurueck` (Zurück-Pfeil am linken Rand der Tagesliste: Fläche 48x48 ab 4 px, Symbol 24 px bei 16 px wie das Menü-Symbol, Datumskreis von 56 bis 92 px, Wochentag und Datum ab 100 px wie die Zeilentitel, getönter Kreis an einem anderen Tag als heute und gefüllter Kreis im Kopf von heute, Antippen und Esc führen in den Monat mit dem angezeigten Tag, auch nach Wischen) |
| `11-tagesagenda` | `tagesagenda-aufbau` (Liste ohne Zeitachse, Reihenfolge, Zeitspalte, Farbbalken, Jetzt-Markierung, Abstand unten), `tagesagenda-ganztag` (Ganztag und Mehrtag zuerst, Trennlinie, Zeitspalte bei Mehrtag mit Uhrzeit, nur lesbare Termine), `tagesagenda-bedienung` (Tippen, Plus-Button, Wischen, langer Druck und Zoom ohne Wirkung, Heute, Zurück, Wechsel zur Woche, Ziehen), `tagesagenda-leer` (leerer Tag: Text, Plus-Button, Layout), `tagesagenda-lang` (lange Liste scrollt, Kopf bleibt, letzte Zeile frei über dem Plus-Button) |
| `12-doppeltippen-monatsauswahl` | `doppeltippen-woche` (Doppeltippen bzw. Doppelklick auf eine freie Stelle der Zeitachse in Arbeitswoche und Woche öffnet das Formular für einen neuen Termin an dieser Stelle), `monat-auswahl-tonal` (Monat: ausgewählter Tag als getönter Kreis ohne Rahmen, prüft die Tokens `--day-circle` und `--day-ink`, Gewicht 600 und im hellen Design mindestens 4,5:1 Kontrast, heute bleibt gefüllt, kein Layoutsprung) |

## Empfehlung: ein Viewport und ein Theme je Aufruf

Auf dem Entwicklungsrechner hat das System am 08.12.2026 einen Lauf über mehrere Viewports wegen Speichermangel abgebrochen. Deshalb gilt: **je Aufruf ein Viewport und ein Theme, die Aufrufe nacheinander, ohne `--parallel`, jeder mit eigenem `--out`-Ordner** (der Ausgabeordner wird bei jedem Lauf geleert). Beispiel für eine Kombination:

```
node test/run.mjs --viewport=desktop --theme=light --out=test/out/agenda/desktop-light
node test/run.mjs --viewport=mobile --theme=dark --only=tagesagenda,doppeltippen,monat-auswahl --out=test/out/agenda/mobile-dark
```

Alle zehn Kombinationen nacheinander (Git Bash, aus dem Ordner `klickdummy`):

```
for vp in desktop laptop mobile klein schmal; do for th in light dark; do node test/run.mjs --viewport=$vp --theme=$th --out=test/out/agenda/$vp-$th; done; done
```

Jede Kombination muss 0 fehlgeschlagene Prüfungen, 0 Konsolenmeldungen und keine schweren Layout-Befunde melden. Gezielte Läufe nach dem Feinschliff am 08.12.2026: desktop hell, mobile dunkel, klein hell, klein dunkel, je 19 Szenarien und 188 Prüfungen, 0 fehlgeschlagen. Der volle Lauf über alle 83 Szenarien in allen 10 Kombinationen ist am 09.12.2026 nach den Änderungen vom 08.12.2026 (Tagesliste, Doppeltippen, Monatsauswahl, Feinschliff) gelaufen, je Kombination 10 bis 12 Minuten (zusammen etwa 1 Stunde 50 Minuten): 83 Szenarien, insgesamt 7074 Prüfungen (703 desktop, 702 laptop, 713 mobile, 713 klein, 706 schmal je Kombination), 0 fehlgeschlagen, 0 Konsolenmeldungen. Einziger Befund: In `klein` (hell und dunkel, Exit-Code 1) meldet das Szenario `seitenpanel` einen schweren Layout-Befund `out-of-viewport` für die Tabelle "Gesten am PC" im Panel (351 px breit bei 360 px Fenster, weil die erste Spalte `white-space:nowrap` hat und die neuen Doppeltippen-Zeilen lang sind). Der Befund ist reproduzierbar, nicht behoben und in `PROJEKTSTAND.md` Abschnitt 5 beschrieben. Alle anderen 8 Kombinationen melden 0 schwere Layout-Befunde.

### Frühere Empfehlung: zwei Stapel

Ohne `--viewport` laufen nur `desktop` und `mobile`. Der vollständige Lauf über alle fünf Viewports ist `--viewport=desktop,laptop,mobile,klein,schmal`, in der Praxis aber besser in zwei Stapeln:

Alle fünf Viewports (`--viewport=desktop,laptop,mobile,klein,schmal`) in einem Lauf sind zu viel für einen Rechner (vereinzelte Ausreißer bei 10 parallelen Browsern). Besser in zwei Stapeln:

```
node test/run.mjs --parallel --viewport=desktop,mobile --theme=light,dark                       # Stapel 1, Ausgabe test/out
node test/run.mjs --parallel --viewport=klein,laptop,schmal --theme=light,dark --out=test/out/zusatz   # Stapel 2
```

Beide Stapel müssen 0 fehlgeschlagene Prüfungen, 0 Konsolenmeldungen und keine schweren Layout-Befunde melden. Ein einzelner Ausreißer in einem Stapel wird mit `--only=<szenario> --viewport=... --theme=...` einzeln wiederholt.

## Übersichtsbilder (`test/review/`)

Der Ordner enthält zusammengesetzte Bilder für die Sichtung durch Menschen. Sie werden aus den Screenshots in `test/out` erzeugt (zuerst Stapel 1 laufen lassen). `--out` ist relativ zum Quellordner (`--dir`, Standard `test/out`):

```
node test/montage.mjs desktop-light__monat --cols=6 --w=250 --out=../review/<name>.png
```

Stand 09.12.2026: Alle Bilder sind aus dem vollen Lauf vom 09.12.2026 neu erzeugt (Ausgabe in `test/out/voll/<viewport>-<theme>`) und zeigen die Tagesansicht als Liste ohne Zeitachse.

Vorhanden: `screens-light.png`, `screens-dark.png` (je 12 Bildschirme, `mobile-light` bzw. `mobile-dark`, mit `--dir=test/out/voll/mobile-<theme> --cols=6 --w=250`), `gesten-dialoge.png` (12 Gesten und Dialoge, `mobile-dark`), `ansichten-viewports.png` (6 Ansichten aus `desktop`, `schmal` und `klein`, 3 Spalten, Breite 350), `tagesansicht-zurueck-light.png` (Tagesansicht, Desktop hell) und `tagesansicht-zurueck-dark.png` (Tagesansicht, Mobil dunkel). Die beiden Tagesansicht-Bilder sind einzelne Screenshots `__tagesansicht-zurueck__01-tagesansicht.png` aus Szenario `tagesansicht-zurueck` (`desktop-light` bzw. `mobile-dark`), kein Montage-Ergebnis. Die Bilder aus mehreren Viewports (`ansichten-viewports.png`) entstehen, indem man die gewählten Screenshots in einen eigenen Ordner kopiert und diesen mit `--dir` angibt.
