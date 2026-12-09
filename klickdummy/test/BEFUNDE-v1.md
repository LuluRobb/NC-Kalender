# Befunde Klickdummy v1 (index.html, Stand 08.12.2026)

Grundlage: automatischer Lauf des Harness (`node test/run.mjs --parallel`, Brave headless, Desktop 1440x1000 mit Maus und Mobil 412x915 mit Touch-Emulation, je hell und dunkel, 43 Szenarien, ca. 1050 Prüfungen, 528 Screenshots) plus Sichtung der Screenshots. Zusätzlich stichprobenartig Viewports 360x640 (`klein`), 1280x680 (`laptop`) und 800x900 (`schmal`).
Alle Screenshots liegen in `test/out/` (Schema `<viewport>-<theme>__<szenario>__<nr>-<name>.png`), Zusatzläufe in `test/out/zusatz/`. Rohdaten: `test/out/ergebnis.md` und `ergebnis.json`.
Teststandard: heute = Mittwoch 09.12.2026, 10:20 (feste Uhr, läuft weiter). Scrollbars: Brave unter Windows zeigt klassische, 15 px breite Scrollbars (wie beim Benutzer).

Endstand nach Überarbeitung (Fassung 4 mit Design-Review und Zurück-Pfeil in der Tagesansicht): 20 Befunde behoben (Nr. 16 mit kleinem Rest), Nr. 19 teilweise (der Stapel bei Tippen auf die Benachrichtigung im Formular bleibt bewusst), siehe die Zeile "Status" je Befund.

Zusammenfassung: 21 Befunde, davon 4 hoch, 6 mittel, 11 niedrig.

Ohne Befund geprüft (laufen laut Harness wie in ANFORDERUNGEN.md): Umschalter und "Heute", Blättern per Wischen (Woche, Monat, Tag, auch Start auf Termin, Kopf, Ganztagsleiste), Zoom per Strg+Mausrad und Pinch (Minimum/Maximum), Anlegen per langem Druck und Ziehen (15-Minuten-Raster), Verschieben auf anderen Tag, Dauer per Unterkante, Ganztagsbalken verschieben und an beiden Kanten ziehen, nur lesbare Kalender, Monat (Tippen, zweites Tippen, leerer Tag, Mehrtages-Ziehen, "+N"), Tagesansicht (Wischen, Esc, Segmentwechsel), Plus-Button je Ansicht, Detail, Löschen (alle Serienvarianten), Formular mit Pickern und Verwerfen-Rückfrage, Wiederholungs-Editor, Serie aufspalten, Kalender-Sheet, alle Einstellungen, Wochenbeginn Samstag/Sonntag, KW 53 und Jahreswechsel, Login mit Fehlerfällen, Heads-up-Benachrichtigung, beide Konflikt-Dialoge, .ics-Import (auch "schon vorhanden"), Update-Ablauf, Offline-Simulation, Neustart, Zurücksetzen, Design-Schalter, keine JavaScript-Exceptions.

---

## Hoch

### 1. Serie "Alle Termine" verschieben ändert nur die Uhrzeit, nicht den Tag
- **Status: Behoben.** `applyChange()` verschiebt bei "Alle Termine" und beim Aufspalten ("Dieser und alle folgenden") jetzt auch die Wochentage der Regel (`shiftRule()`, bei monatlich nach Wochentag auch Wochentag und Ordnungszahl). Regression: `verschieben`, `regress-serie-wochentage`.
- Severity: hoch, Kategorie: Funktion
- Schritte: Arbeitswoche, Mittwoch-Termin "Team-Stand-up" (Serie Mo+Mi) lang drücken, auf Donnerstag ziehen und loslassen, im Dialog "Alle Termine" wählen.
- Soll (WH-05, GE-03): die ganze Serie wandert mit (Mo -> Di, Mi -> Do), oder zumindest erscheint der Termin am Donnerstag.
- Ist: Die Serie bleibt auf Montag und Mittwoch, nur die Uhrzeit ändert sich (hier 07:45). Der Donnerstag zeigt nichts. Der Termin "springt zurück".
- Screenshot: `desktop-light__verschieben__04-serie-alle.png`
- Ursache: `applyChange()` (Zweig `scope==='all'`) verschiebt `e.start` um `dd` Tage, ändert aber `rrule.byday` nicht. `recurDays()` (WEEKLY) erzeugt die Tage ausschließlich aus `byday`, daher bleibt der Wochentag. Gleiches gilt für monatlich nach Wochentag.
- Test: `node test/run.mjs --only=verschieben`

### 2. Mobil: Senkrechtes Ziehen im Monat scrollt die ganze Seite, das Telefon wandert aus dem Bild
- **Status: Behoben.** Auf kleinen Fenstern ist die Seite fest (`position:fixed`, `overflow:hidden`, `overscroll-behavior:none`), das Panel ist eine Schublade, und die Monatsansicht leitet alle Gesten an das Skript (`touch-action:none`). Regression: `mobil-seite-scrollt`.
- Severity: hoch, Kategorie: Layout (Mobil)
- Schritte: Viewport 412x915 (Touch), Monat öffnen, mit dem Finger senkrecht über die Monatsansicht ziehen.
- Soll: Die Monatsansicht bleibt stehen (die App ist eine feste Oberfläche).
- Ist: `window.scrollY` springt von 0 auf 412, das Telefon rutscht nach oben, unten erscheint das Panel "Bedienhilfe". In der Wochenansicht passiert das nicht (dort scrollt die Zeitachse).
- Screenshot: `mobile-light__mobil-seite-scrollt__01-nach-ziehen-monat.png`
- Ursache: Auf Mobil (`@media (max-width:760px)`) ist `#stage` ein Block, `#phone` hat `height:100dvh` und das `#panel` steht darunter, das Dokument ist also höher als das Fenster (`scrollHeight 2040 > 915`). `.pager *{touch-action:pan-y}` erlaubt dem Browser das senkrechte Scrollen der Seite, in der Monatsansicht gibt es keinen inneren Scroll-Container, der die Geste schluckt.
- Test: `node test/run.mjs --viewport=mobile --only=mobil-seite`

### 3. Scrollbar der Zeitachse verschiebt Spalten gegenüber Tageskopf und Ganztagsleiste (bis 15 px)
- **Status: Behoben.** Alle Scrollbalken im Handy sind ausgeblendet (`scrollbar-width:none` plus `::-webkit-scrollbar`), das Scrollen bleibt. Damit sind Kopf, Ganztagsleiste und Spalten deckungsgleich. Regression: `regress-scrollbars` und die Prüfung `misaligned` in allen Szenarien.
- Severity: hoch, Kategorie: Layout
- Schritte: Desktop, Arbeitswoche oder Woche ansehen.
- Soll: Tagesüberschriften, Ganztagsbalken und Zeitachsen-Spalten stehen exakt übereinander, keine sichtbare Scrollbar im Telefon.
- Ist: Die Zeitachse hat eine klassische 15 px breite Scrollbar rechts. Dadurch sind die Spalten des Rasters 15 px schmaler als die Tagesköpfe und die Ganztagsleiste. Der Freitag-Kopf sitzt 15 px neben seiner Spalte, Ganztagsbalken (z. B. "Wanderwochenende") stimmen nicht mit den Spalten darunter überein, die Jetzt-Linie und Termine erscheinen versetzt. Die Scrollbar selbst ist der vom Benutzer gemeldete "Scrollbar an Stellen, wo er nicht hingehört".
- Screenshot: `desktop-light__start__01-start.png` (auch alle Wochen-/Tagesbilder Desktop)
- Ursache: `.wk-scroll{overflow-y:auto}` ohne `scrollbar-gutter` bzw. ohne Ausblenden der Scrollbar; `.wk-head` und `.wk-ad` liegen außerhalb des Scroll-Containers und kennen die Scrollbar-Breite nicht. Harness-Befund `misaligned` (Spalte 5 von 5 bzw. 7 von 7: 15 px) und `scrollbar-v div.wk-scroll`.
- Test: `node test/run.mjs --viewport=desktop --only=start`

### 4. Ganztagsleiste hat bei mehr als 3 Zeilen eine eigene Scrollbar, die 4. Zeile ist abgeschnitten
- **Status: Behoben.** Die Ganztagsleiste hat keine Höhenbegrenzung und keinen Scrollbalken, alle Zeilen sind sichtbar (bewusste Abweichung von DESIGN.md Abschnitt 5.3/10, das höchstens 3 Reihen mit innerem Scrollen vorsieht). Regression: `ganztag-viele`.
- Severity: hoch, Kategorie: Layout
- Schritte: Am selben Tag vier ganztägige Termine anlegen (oder eine Woche mit vielen mehrtägigen Terminen).
- Soll: Alle Balken sichtbar oder bewusst gekürzt mit "+N"; keine Scrollbar in der Leiste.
- Ist: Die Leiste ist auf 74 px begrenzt, die Balken brauchen 94 px. Auf dem Desktop erscheint dort eine 15 px breite Scrollbar (die Balken rutschen dadurch zusätzlich 15 px gegen die Spalten, Befund 3); auf Mobil ist sie unsichtbar, der vierte Balken ist trotzdem verdeckt und nur durch Wischen in der Leiste erreichbar (Wischen dort blättert aber die Woche, siehe Szenario `blaettern-woche`).
- Screenshot: `desktop-light__ganztag-viele__01-vier-ganztag.png`, `mobile-light__ganztag-viele__01-vier-ganztag.png`
- Ursache: CSS `.wk-ad{max-height:74px;overflow-y:auto}`; Höhe der Balken: `lanes*22+6` (Funktion `rGrid`).
- Test: `node test/run.mjs --only=ganztag-viele`

---

## Mittel

### 5. Plus-Button verdeckt Termine und Monatszellen, Tippen trifft den Button
- **Status: Behoben.** Die Zeitachse hat unten 160 px Leerraum (Navigationsleiste, Plus-Button, Rand), alle Termine lassen sich am Plus-Button vorbeischieben. Im Monat bleibt jede Tageszelle antippbar (Leiste und Plus-Button verdecken nie eine ganze Zelle). Die Prüfung `covered-by-fab` wertet Termine in der scrollbaren Zeitachse nicht mehr als Befund, wenn dieser Platz vorhanden ist. Regression: `regress-plus-button`, Läufe `klein` und `laptop`.
- Severity: mittel, Kategorie: Layout/Funktion
- Schritte: Wochenansicht in kleiner Fensterhöhe (360x640 oder 1280x680) oder Termin in der rechten Spalte unten; Monat: letzte Zeile, Samstag/Sonntag.
- Soll: Termine bleiben antippbar.
- Ist: Der Button (56x56, rechts unten) verdeckt 48 bis 59 % von Terminen der Freitag-Spalte (z. B. "Einkaufen", "Mittagessen") und 30 bis 47 % der Zellen unten rechts im Monat. Auf 360x640 öffnet ein Tipp auf "Mittagessen mit Alex" stattdessen das Formular "Neuer Termin". Dauer ändern an der Unterkante eines solchen Termins ist ebenfalls nicht möglich.
- Screenshot: `zusatz/klein-light__loeschen__01-fehler-normalen-Termin-loeschen.png` (Formular statt Detail), `desktop-light__start__01-start.png` (Termin unter dem Button)
- Ursache: `.fab{position:absolute;right:16px;bottom:16px;z-index:4}` über `.content`; keine Aussparung. Harness-Befund `covered-by-fab`.
- Test: `node test/run.mjs --viewport=klein --only=loeschen --out=test/out/zusatz`

### 6. Überlappende Termine werden unlesbar schmal
- **Status: Behoben (Stand Fassung 4 mit Design-Review).** Überlappende Termine stehen immer nebeneinander (DESIGN.md 12.4), die Kaskade mit Versatz unter 56 px ist entfernt. Schmale Spalten kürzen nur den Text (Klasse `nw`, bei sehr schmalen Spalten eine Zeile mit Auslassungspunkten); die Termine bleiben antippbar. Die Prüfung im Harness stellt sicher, dass kein Termin-Rechteck ein anderes überdeckt. Regression: `regress-ueberlappung`, `regress-design-review`.
- Severity: mittel, Kategorie: Layout
- Schritte: Arbeitswoche, Mittwoch 09.12. (Projektbesprechung 10:00, Kundentermin 10:30, Elternabend 11:00 überlappen) oder Tagesansicht mit vielen parallelen Terminen.
- Soll (AN-10): nebeneinander, aber lesbar.
- Ist: In der Arbeitswoche ist jede der drei Spalten nur ca. 18 px breit, in der Woche ca. 11 px; Titel und Zeit sind nicht lesbar ("Pr", "Ku", "Elt"). In der Tagesansicht mit 7 parallelen Terminen je ca. 40 px.
- Screenshot: `desktop-light__start__01-start.png`, `mobile-light__monat-ueberlauf__03-tag-mit-4.png`
- Ursache: `layoutDay()` teilt die Breite durch die Spaltenzahl ohne Mindestbreite und ohne Alternative (z. B. Überlappung mit Versatz, Zähler "+2"). `.ev` kürzt hart (`overflow:hidden`). Harness-Befunde `text-out-x` für `.ev .et/.es`.
- Test: `node test/run.mjs --only=start`

### 7. Dialoge werden bei jeder Interaktion neu aufgebaut: Blinken und verlorene Klicks
- **Status: Behoben.** Overlays haben feste Plätze (Menü, Sheet, Dialog); bei gleichem Overlay wird nur der Inhalt ersetzt, der Fortschrittsdialog aktualisiert nur Zahl und Balken. Keine neu startenden Animationen, keine verlorenen Klicks. Regression: `regress-overlay-stabil`, `demo-update`.
- Severity: mittel, Kategorie: Funktion/Optik
- Schritte: "Update verfügbar" -> Aktualisieren -> "Einstellung öffnen"; während "Update wird geladen" auf "Abbrechen" klicken (mit realistischer Klickdauer ca. 150 ms). Ebenso Datums- und Uhrzeitpicker (jede Auswahl).
- Soll: Dialog bleibt stehen, Klick auf "Abbrechen" funktioniert immer.
- Ist: Der Fortschrittsdialog flackert (Screenshot zeigt ihn halb transparent), und ein Klick auf "Abbrechen" geht verloren, wenn zwischen Drücken und Loslassen der nächste Tick (alle 160 ms) das DOM ersetzt. In 2 von 2 Desktop-Läufen blieb der Dialog nach dem ersten Klick offen. Beim Picker blinkt der ganze Dialog nach jedem Tippen.
- Screenshot: `desktop-light__demo-update__03-download.png`
- Ursache: `startUpdate()` ruft alle 160 ms `renderOverlay()` auf, das `$overlay.innerHTML` komplett ersetzt; `.scrim` und `.dialog` haben `animation:fadein .15s`, die bei jedem Neuaufbau erneut läuft. Dasselbe in `A.pkDay`, `A.pkH`, `A.pkM`, `A.pkNav`.
- Test: `node test/run.mjs --only=demo-update`

### 8. Scrollbars in Einstellungen und Formularen (15 px, schmaler Inhalt)
- **Status: Behoben.** Siehe Befund 3 (gleiche Ursache und Lösung), auch das Beschreibungsfeld hat keine Scrollbar mehr. Regression: `regress-scrollbars`.
- Severity: mittel, Kategorie: Layout
- Schritte: Desktop, Menü -> Einstellungen (und lange Beschreibungstexte im Formular).
- Soll: Keine sichtbaren klassischen Scrollbars im Telefonrahmen.
- Ist: `div.scroll` zeigt eine 15 px breite Scrollbar (Einstellungen, Scrollhöhe 1357 px bei 730 px), das Textfeld "Beschreibung" im Formular zeigt ab 4 Zeilen eine eigene Scrollbar. Der Inhalt ist dadurch 15 px schmaler als die App-Leiste darüber.
- Screenshot: `desktop-light__einstellungen__01-oben.png`, `desktop-light__formular__10-ort-beschreibung.png`
- Ursache: `.scroll{overflow-y:auto}` und `.frow textarea{height:70px}` ohne Scrollbar-Gestaltung; Harness-Befund `scrollbar-v`.
- Test: `node test/run.mjs --viewport=desktop --only=einstellungen,formular`

### 9. Seitenpanel "Bedienhilfe": eigene Scrollbar bzw. Seite scrollt je nach Fenstergröße
- **Status: Behoben.** Das Panel ist kompakter (Gesten und "Noch nicht im Dummy" als zugeklappte Abschnitte) und braucht bei 1000 px Höhe keine Scrollbar. Unter 881 px Breite wird es zur Schublade (Schalter "Demo" in der Statusleiste), die Seite scrollt nie. Regression: `seitenpanel` in allen Viewports.
- Severity: mittel, Kategorie: Layout
- Schritte: Desktop 1440x1000 öffnen, danach 1280x680 und 800x900.
- Soll: Bedienelemente ohne Scrollbar erreichbar.
- Ist: Das Panel (Inhalt 1235 px) hat schon bei 1000 px Fensterhöhe eine eigene 15 px Scrollbar. Bei 1280x680 ist "Zurücksetzen" nicht sichtbar. Unter 760 px Breite steht das Panel unter dem Telefon und die Seite scrollt (Mobil: Demo-Schaltflächen erst nach Scrollen erreichbar, ihr Effekt im Telefon ist dann nicht sichtbar). Bei 800x900 umbricht das Panel unter das Telefon, Dokument-Scrollbar.
- Screenshot: `desktop-light__seitenpanel__01-gesamt.png`, `mobile-light__seitenpanel__01-gesamt.png`
- Ursache: `#panel{max-height:calc(100vh - 40px);overflow-y:auto}`, `#stage{flex-wrap:wrap}` und Media-Query bei 760 px.
- Test: `node test/run.mjs --viewport=desktop,laptop,schmal,mobile --only=seitenpanel`

### 10. Arbeitswoche am Wochenende hängt vom Wochenbeginn ab
- **Status: Behoben.** `workStartOf()` liefert den Montag der Kalenderwoche, unabhängig vom Wochenbeginn (am Wochenende die vergangene Mo-Fr-Woche). Regression: `wochenbeginn-samstag-heute`.
- Severity: mittel, Kategorie: Funktion
- Schritte: Heute = Samstag 12.12.2026. Arbeitswoche zeigen, dann Einstellungen -> Wochenbeginn Samstag.
- Soll (AN-02): Arbeitswoche fest Montag bis Freitag, unabhängig vom Wochenbeginn.
- Ist: Bei Wochenbeginn Montag zeigt die Arbeitswoche am Samstag die vergangene Woche (7. bis 11.12., KW 50), bei Wochenbeginn Samstag dagegen die kommende Woche (14. bis 18.12., KW 51). Dasselbe beim Wechsel von Monat zu Arbeitswoche am Wochenende.
- Screenshot: `desktop-light__wochenbeginn-samstag-heute__01-arbeitswoche-sa.png`
- Ursache: `workStartOf()` sucht den Montag innerhalb von `weekStartOf()` (das vom Wochenbeginn abhängt).
- Test: `node test/run.mjs --only=wochenbeginn-samstag`

---

## Niedrig

### 11. Plus-Button ab 23 Uhr: Beginn liegt in der Vergangenheit
- **Status: Behoben.** Ab 23 Uhr beginnt der neue Termin um 00:00 am Folgetag (nur wenn der gewählte Tag heute ist). Regression: `plus-button-spaet`.
- Severity: niedrig, Kategorie: Funktion
- Schritte: Uhrzeit 23:30, Plus-Button.
- Soll (GE-08): Beginn zur nächsten vollen Stunde (00:00 am Folgetag).
- Ist: Beginn Mi 23:00 (bereits vorbei), Ende Do 00:00.
- Screenshot: `desktop-light__plus-button-spaet__02-formular-23-30.png`
- Ursache: `openNewForm()`: `h=Math.min(now.getHours()+1,23)`.
- Test: `node test/run.mjs --only=plus-button-spaet`

### 12. Termin per Ziehen bis zum Tagesende: Ende erscheint als nächster Tag 00:00
- **Status: Behoben.** Wird ein Termin bis zum Tagesende gezogen, endet er um 23:59 am selben Tag (Anlegen, Verschieben, Dauer). Regression: `anlegen-ziehen` (Schritt "bis zum unteren Rand").
- Severity: niedrig, Kategorie: Funktion/Optik
- Schritte: Lang drücken auf 23:00 und bis zum unteren Rand ziehen.
- Ist: Formular zeigt Ende "Di., 8. Dez. 00:00" statt "24:00" bzw. gleicher Tag; kein Fehler, aber unübersichtlich.
- Screenshot: `desktop-light__anlegen-ziehen__03-mitternacht.png`
- Ursache: `dragUpdate()` begrenzt auf 1440 Minuten, `atMin(day,1440)` ergibt den Folgetag.
- Test: `node test/run.mjs --only=anlegen`

### 13. Esc bricht eine laufende Geste nicht ab
- **Status: Behoben.** Esc bricht eine laufende Geste (Anlegen, Verschieben, Dauer, Balken, Mehrtages-Ziehen, Wischen) ab, ohne zu speichern und ohne Zurück-Aktion. Regression: `verschieben` (Schritt "Abbrechen per Esc").
- Severity: niedrig, Kategorie: Funktion
- Schritte: Termin lang drücken, ziehen, währenddessen Esc, dann loslassen.
- Ist: Der Termin wird trotzdem verschoben (Mittagessen von Freitag nach Mittwoch 13:45); die Back-Taste/Esc beendet die Geste nicht und gibt ggf. nur den Hinweis "Hier würde die App in den Hintergrund gehen".
- Ursache: `keydown`-Handler ruft `back()` auf, ohne `G`/`endG()` zu berücksichtigen.
- Test: `node test/run.mjs --only=verschieben` (Notiz "Esc waehrend Ziehen")

### 14. Lange Wörter im Termintitel werden im Raster abgeschnitten
- **Status: Behoben.** Terminblöcke brechen lange Wörter um und kürzen mit Auslassungspunkten (`line-clamp`), nichts ragt mehr heraus. Regression: `lange-texte`.
- Severity: niedrig, Kategorie: Layout
- Ist: "Außerordentliche Mitgliederversammlung" läuft in schmalen Spalten über die Terminbox hinaus und wird geschnitten, kein Zeilenumbruch innerhalb von Wörtern; Detailansicht und Tagesansicht brechen korrekt um.
- Screenshot: `desktop-light__lange-texte__02-raster-lang.png`
- Ursache: `.ev .et` ohne `overflow-wrap:anywhere`/`hyphens`.

### 15. Kopfzeilen-Titel `.t1`: Text ist 3 px höher als der Container
- **Status: Behoben.** Zeilenhöhe der Titelzeile 32 px, der Inhalt ist nicht mehr höher als der Container. Regression: `regress-titelzeile`.
- Severity: niedrig, Kategorie: Layout
- Ist: Der Titel samt KW-Chip (Zeile 28 px) liegt in einem Container mit `overflow:hidden` und 25 px Höhe; Harness meldet `text-out-y div.tt > div.t1`. Optisch kaum sichtbar, kann aber den Chip oben/unten beschneiden (Sichtprüfung der Screenshots: nicht eindeutig).
- Ursache: `.top .t1{overflow:hidden;line-height:1.2}` mit `.kw{vertical-align:3px;padding:1px 6px}`.

### 16. Zu kleine Tippziele
- **Status: Behoben, mit Rest.** Schalter (::before), Farbpunkte (::before 44 px), Sync-Streifen (volle Breite, 32 px), Schließen-Kreuz der Benachrichtigung und Glocken haben ausreichende Tippflächen. Rest: der kleine Zurück-Pfeil unten im Handy (22 px hoch) ist nur Demo-Hilfe, zusätzlich gibt es Esc; `tap-small` (Info) meldet weiterhin solche Fälle. Regression: `regress-touchziele`.
- Severity: niedrig, Kategorie: Layout
- Ist: Schalter 46x26, Farbpunkte 26x26, Schließen der Benachrichtigung 26x26, Sync-Hinweis in der Kopfzeile nur 15 px hoch ("Offline", "Konflikt - hier tippen zum Lösen"), Segment-Elemente unauffällig. Android empfiehlt mindestens 48 dp.
- Screenshot: `desktop-light__demo-offline__01-offline.png`
- Ursache: `.top .t2{padding:0}`, `.switch`, `.cdotb`, `.hun .hh button`.

### 17. Berechtigungsseite: Zustand "nicht erlaubt" ist im Dummy nicht erreichbar
- **Status: Behoben.** Nach dem Login stehen beide Berechtigungen auf "nicht erlaubt" mit Schaltfläche "Systemeinstellung öffnen" (Hinweis, dass ohne sie Erinnerungen unzuverlässig sind); in den Einstellungen zeigt die Zeile den Zustand und lässt ihn per Tippen erteilen. Regression: `login`.
- Severity: niedrig, Kategorie: Funktion (Dummy-Lücke)
- Ist: Beide Berechtigungen stehen nach dem Login immer auf "Erlaubt", die Schaltflächen "Systemeinstellung öffnen" (ER-07) werden nie gezeigt, daher nicht bewertbar. In den Einstellungen ist der Zustand "Erlaubt - Systemeinstellung öffnen" fest.
- Ursache: `S.notifOk`/`S.alarmOk` starten mit `true` und werden nie auf `false` gesetzt.

### 18. Mobil: Demo-Steuerung liegt unterhalb des Telefons
- **Status: Behoben.** Siehe Befund 2 und 9: Auf kleinen Fenstern öffnet der Schalter "Demo" in der Statusleiste eine Schublade, die Aktion wirkt sichtbar im Handy. Regression: `seitenpanel`.
- Severity: niedrig, Kategorie: Optik/Layout
- Ist: Auf 412x915 sind die Demo-Schaltflächen nur durch Scrollen der Seite erreichbar; ihre Wirkung (Benachrichtigung, Dialoge) ist dann nicht sichtbar, weil das Telefon aus dem Bild ist. Siehe auch Befund 2.
- Screenshot: `mobile-light__mobil-seite-scrollt__02-seite-unten.png`

### 19. Heads-up-Benachrichtigung bleibt unbegrenzt stehen, Tippen im Formular legt Detail über das Formular
- **Status: Teilweise behoben.** Die Benachrichtigung verschwindet nach 8 s von selbst (Regression: `regress-heads-up-auto`); Tippen auf sie löst keinen Geisterklick mehr auf dem darunterliegenden Bedienelement aus. **Offen (bewusst):** Tippen bei offenem Formular legt die Detailansicht über das Formular. Das entspricht dem Android-Stapel (Zurück führt ins Formular, nichts geht verloren). Szenario `demo-erinnerung` hält das als Notiz fest.
- Severity: niedrig, Kategorie: Funktion
- Ist: Die Benachrichtigung verschwindet nur durch Tippen, Wischen oder Schließen (echte Heads-up verschwinden nach einigen Sekunden). Tippen auf die Benachrichtigung bei offenem Formular legt die Detailansicht über das Formular (Stapel Hauptansicht, Formular, Detail), der Formularinhalt geht beim Zurück nicht verloren, aber der Ablauf ist ungewöhnlich.
- Screenshot: `desktop-light__demo-erinnerung__02-ueber-formular.png`

### 20. Dialogtasten brechen auf zwei Zeilen um
- **Status: Behoben.** Ab drei Tasten stehen die Dialogtasten untereinander in voller Breite (je eine Zeile), die zerstörende Aktion ist rot markiert. Regression: `regress-dialoge`.
- Severity: niedrig, Kategorie: Optik
- Ist: Im Dialog "Konflikt: auf Server gelöscht" stehen drei Textbuttons ("Später", "Löschung übernehmen", "Eigene Fassung behalten"), die auf zwei Zeilen umbrechen; die zuletzt gezeigte Primäraktion landet unter den anderen.
- Screenshot: `desktop-light__demo-konflikt__04-geloescht.png`
- Ursache: `.dbtns{flex-wrap:wrap}`.

### 21. Konsole: `navigator.vibrate` blockiert (nur im Harness)
- **Status: Behoben.** Bestätigt als Testartefakt der Touch-Emulation (keine vorherige Nutzeraktivierung); `vib()` ruft `navigator.vibrate` jetzt nur noch nach einer Nutzeraktivierung auf, die Meldung entfällt. Ergebnis: 0 Konsolenmeldungen im Vollauf.
- Severity: niedrig, Kategorie: Funktion (vermutlich Testartefakt)
- Ist: In der Touch-Emulation meldet Chromium "Blocked call to navigator.vibrate because user hasn't tapped on the frame yet" beim langen Druck. Auf echten Geräten erwartbar unkritisch (Chrome verlangt Nutzeraktivierung; nach einer Berührung gegeben); wird als Konsolenmeldung gezählt. `vib()` fängt Fehler ab, es gibt keine Exception.
- Test: `node test/run.mjs --viewport=mobile --only=anlegen`

---

## Hinweise für die Überarbeitung

- Alle Scrollbar-Befunde (3, 4, 8, 9) verschwinden gemeinsam, wenn Scroll-Container im Telefon `scrollbar-width:none` (bzw. dünne Overlay-Scrollbar) bekommen und die Leisten über der Zeitachse dieselbe Breite haben; danach prüft `misaligned` das automatisch.
- Nach der Überarbeitung `node test/run.mjs --parallel` laufen lassen. Erwartung: `ergebnis.md` ohne `scrollbar-*`, `misaligned`, `covered-by-fab`, `out-of-phone` und ohne fehlgeschlagene Prüfungen (die 6 aktuell fehlschlagenden Prüfungen entsprechen den Befunden 1, 4, 2, 7, 10, 12). Prüfungen, die bewusst anders gelöst werden (z. B. Befund 12 oder 10), im Szenario anpassen.
- Selektoren und Texte, auf die die Szenarien zugreifen (`.seg button[data-a]`, `[data-act=...]`, `.ev`, `.bar`, `.mc[data-d]`, `.cols .col`, `.wk-scroll`, `#panel`, `#snackbar`, Dialogtexte wie "Was soll geändert werden?"), sollten beim Redesign erhalten bleiben oder die Szenarien in `test/scenarios/` mit angepasst werden.
- Nicht automatisch prüfbar und deshalb nur per Screenshot beurteilt: Farbkontraste, Typografie, Abstände, Animationsqualität, echtes Fingerverhalten (Trägheit, Systemgesten, Bildschirmtastatur).
