> **Überholt:** Dieses Dokument gilt nicht mehr. Maßgeblich ist allein `klickdummy/DESIGN.md`.

# NC Kalender - Layout nach Vorlage und Termin-Gesten nach Samsung-Art

Stand: 08.12.2026. Ergänzt `DESIGN.md` und `DESIGN-REFERENZ.md`, ändert sie nicht. Teil A beschreibt das Layout aller Bildschirme nach dem Vorbild der Referenz-App "Nextcloud Calendar" (Soluce Technologies, GPL-3.0, nur Gestaltung als Vorbild, kein Code, keine Icons, keine Bilder). Teil B beschreibt das Anlegen, Verschieben und Verlängern von Terminen nach dem Vorbild des Samsung-Kalenders. Teil C listet die nötigen Änderungen an `ANFORDERUNGEN.md` und die offenen Entscheidungen.

Bereits entschieden (vom Projektinhaber): Akzent aus dem Hintergrundbild, sonst Blau `#0878BA` / dunkel `#29AEF7`; Jetzt-Linie immer rot; Umschalter bleibt Glas-Kapsel; Kalender im Formular als Chips; "Termin löschen" rot umrandet unten in der Detailansicht; V6 entfällt, im Monat sind alle Termine gleiche volle Balken; alle Punkte aus "Übernehmen" in `DESIGN-REFERENZ.md`; **Tab-Leiste unten mit Kalender / Suche / Einstellungen, der Tab "Suche" ist im MVP sichtbar, reagiert aber nicht** (Suche bleibt Stufe 2).

Maße in CSS-Pixeln im Dummy (Handy 400 px breit), entsprechen dp in der echten App. Farben, Schrift und Glas wie in `DESIGN.md` mit den Änderungen aus `DESIGN-REFERENZ.md`.

---

## Teil A - Layout

### A.1 Gesamtaufbau und Navigation

```
+------------------------------------------+
| Statusleiste                       32    |
+------------------------------------------+
| Bildschirm (Tab "Kalender" oder          |
| "Einstellungen", oder ein Unterbildschirm)|
|                                          |
|                         (+) Plus  56     |
|      [ Kalender | Suche | Einstellungen ]|  Tab-Leiste 64, schwebend
+------------------------------------------+
| Gestenleiste                       24    |
+------------------------------------------+
```

- **Zwei Ebenen:** Tabs (Kalender, Suche, Einstellungen mit seinen Unterseiten) zeigen die Tab-Leiste. Termin-Detail, Formular, Wiederholung, Import, Login, Warten und Berechtigungen liegen darüber, ohne Tab-Leiste, mit rundem Zurück-Button oben links.
- **Kalenderliste** in einer Seitenleiste (Drawer) von links, geöffnet über das Menü-Symbol oben links. Der bisherige Drei-Punkte-Menü-Button der Hauptansicht entfällt (Kalender wandert in die Seitenleiste, Einstellungen in die Tab-Leiste).
- **Zurück** (Geste, Taste, Esc im Dummy) schließt in dieser Reihenfolge: Dialog, Sheet, Seitenleiste, Auswahl eines Termins (Teil B), Unterbildschirm, Tagesansicht (zurück zum Monat), Einstellungs-Unterseite. Im Tab "Einstellungen" (Wurzel) wechselt Zurück zum Tab "Kalender". Im Tab "Kalender" geht die App in den Hintergrund.

### A.2 Tab-Leiste

- Schwebende Glas-Kapsel (Glas normal, `DESIGN.md` 7.2), 64 hoch, 288 breit (3 x 96), waagerecht mittig, 8 über der Gestenleiste. Radius Kapsel. Der Kalenderinhalt läuft darunter durch (echter Glas-Einsatz).
- Je Tab: Icon 24 über Beschriftung 11/600, Abstand 2, Inhalt mittig. Reihenfolge: **Kalender** (Kalender-Icon), **Suche** (Lupe), **Einstellungen** (Zahnrad).
- Aktiver Tab: Icon und Text in `--accent`, dahinter eine Kapsel `--seg-thumb` (88 x 56, mittig). Inaktiv: Icon und Text `--label`.
- **Suche im MVP:** sieht aus wie ein normaler inaktiver Tab, Tippen hat keine Wirkung (kein Wechsel, kein Hinweis, kein Druck-Effekt). Mit Stufe 2 öffnet er den Suchbildschirm (SU-01, SU-02): oben ein Suchfeld 48 hoch (gefüllt, Radius 12) mit Lupe, darunter Treffer als Liste nach Datum, gruppiert mit Datumsüberschriften.
- Tippen auf den aktiven Tab "Kalender" wirkt wie "Heute" nicht (kein versteckter Sprung). Tippen auf "Einstellungen" bei geöffneter Unterseite führt zur Wurzel der Einstellungen.
- Sichtbar nur auf den drei Tab-Bildschirmen und den Einstellungs-Unterseiten.

### A.3 Hauptansicht (Tab "Kalender")

Von oben nach unten, Hintergrund `--bg`:

1. **Kopfzeile, 44 hoch**, Innenabstand links und rechts 12.
   - Links: Menü-Symbol (drei Striche) 24 in `--accent`, Trefferfläche 44 x 44, öffnet die Seitenleiste.
   - Mitte: Titel, zentriert, 17/700, einzeilig, bei Platzmangel auf 15 verkleinert, dann gekürzt. Arbeitswoche und Woche: "Dezember 2026 · KW 50" (KW-Teil `--label-2`, nur wenn ES-03 an). Über einen Monatswechsel: "Dez. / Jan. 2027 · KW 1". Monat und Tagesansicht: "Dezember 2026".
   - Rechts: "Heute" als Textbutton 15/600 `--accent`, Trefferfläche mindestens 44 x 44, rechtsbündig. Ist heute sichtbar: 35 % Deckkraft (GE-11). Bleibt antippbar (scrollt die Zeitachse zur aktuellen Uhrzeit).
2. **Umschalter-Zeile, 48 hoch:** Glas-Kapsel über die volle Breite mit 12 Rand links und rechts, 40 hoch (3 Innenabstand, Segmente 34), unten 8 Abstand. Drei gleich breite Segmente Arbeitswoche, Woche, Monat (13/500, aktiv 600 mit grauem Daumen). Kein Scrollen, keine weiteren Ansichten. In der Tagesansicht ist kein Segment aktiv (AN-05).
3. **Sync-Hinweis (nur wenn nötig, SY-09), 28 hoch, volle Breite**, Text mittig 12/600 mit Icon 14. Offline oder wartende Änderungen: Fläche `--fill-3`, Text `--label-2` ("Offline - 2 Änderungen warten"). Konflikt oder Anmeldung abgelehnt: Fläche `--warning`, Text weiß ("Konflikt - tippen zum Lösen"). Tippen wie bisher.
4. **Haarlinie** `--sep` als Abschluss des Kopfbereichs.
5. **Inhalt** (Wochenraster, Tagesansicht oder Monat, siehe A.4 bis A.6), füllt den Rest bis zum unteren Bildschirmrand. Er läuft hinter Tab-Leiste und Plus-Button durch, die Zeitachse hat unten so viel Innenabstand (Tab-Leiste + 16), dass 24:00 erreichbar bleibt.
6. **Plus-Button:** 56 Kreis, getöntes Glas in Akzent (`DESIGN.md`), rechts 16, unten 16 über der Oberkante der Tab-Leiste.
7. **Tab-Leiste** (A.2).

### A.4 Arbeitswoche und Woche

- **Stundenspalte** links 50 breit, Uhrzeiten "07:00" 12/400 `--label-2`, mittig in der Spalte, auf der Linie zentriert.
- **Tageskopf** 56 hoch, rechts der leeren Stundenspalte: je Tag oben Wochentag 13/600 `--label-2` ("Mo"), darunter Tageszahl 20/400 in 36er Kreis. Heute: Wochentag `--accent`, Kreis gefüllt `--accent-fill`, Zahl weiß. Senkrechte Spaltenlinien beginnen erst unter dem Kopf.
- **Ganztags-Leiste** direkt unter den Tageszahlen, ohne eigene Überschrift: Balken 18 hoch, Abstand 4, Radius 4, Text 12/600, voll gefärbt (DA-06). Mehrtägige Balken durchgehend. Höchstens 3 Reihen sichtbar, mehr scrollt in der Leiste (ohne Scrollbalken). Leiste fehlt ganz, wenn es keine Ganztags-Termine gibt.
- **Haarlinie**, darunter die **Zeitachse** (scrollt senkrecht): Stundenlinien `--grid`, Halbstundenlinien `--grid-half`, senkrechte Spaltenlinien `--grid`. Stundenhöhe Standard 60 (Pinch-Zoom AN-08). Termine voll gefärbt, Radius 6, 2 Innenabstand oben, 4 seitlich, Titel 12/600 bis zu 3 Zeilen, darunter Uhrzeit 11/400.
- **Jetzt-Linie** rot 2 nur in der heutigen Spalte, links ein Punkt 8, dazu die Uhrzeit in der Stundenspalte (V2).
- **Wochenende** in "Woche" mit `--fill-3` hinterlegt (V3).

### A.5 Tagesansicht

Wie A.4 mit einer Spalte. Tageskopf links ausgerichtet: Kreis mit Tageszahl, rechts daneben Wochentag lang 15/600 ("Dienstag") und darunter "9. Dezember" 13 `--label-2`. Titel oben "Dezember 2026". Kein Segment aktiv.

### A.6 Monat

- **Wochentags-Zeile** 28 hoch: "Mo" bis "So" 11/500 `--label-2`, mittig. Links 28 breit "KW" 11 `--label-3`, wenn ES-03 an.
- **Raster** füllt den Platz bis zum unteren Rand (läuft hinter der Tab-Leiste weiter; die letzte Zeile darf teilweise hinter der Leiste liegen, wie in der Vorlage). Waagerechte und senkrechte Linien `--grid`.
- **Zelle:** Tageszahl 13/500 oben mittig, 6 vom oberen Rand, in 24er Kreis. Heute: Kreis `--accent-fill`, Zahl weiß. Ausgewählt: Zelle `--fill-3`, Zahl im Kreis `--label` mit Schrift `--bg` (ausgewählt und heute: Akzentkreis plus Zellfläche). Andere Monate: Zahl `--label-3`, Balken mit 50 % Deckkraft.
- **Balken:** 16 hoch, Abstand 2, Radius 4, 11/600, voll gefärbt, Beginn 32 unter Zellenoberkante, 2 Rand links und rechts. Alle Termine gleich (AN-04, V6 entfällt). "+N" 11/600 `--label-2` mittig in der letzten Reihe.
- **KW-Spalte** 28 breit, Zahl 11 `--label-3` auf Höhe der Tageszahl.

### A.7 Seitenleiste (Kalender)

- Von links, Breite min(320, 86 % der Bildschirmbreite), volle Höhe ab Oberkante (unter der Statusleiste beginnt der Inhalt). Fläche Glas dick (`DESIGN.md` 7.2), rechts weicher Schatten. Abdunklung des Rests 35 %. Die Tab-Leiste liegt darunter (wird überdeckt).
- Öffnen nur über das Menü-Symbol (kein Wischen vom Rand, siehe C.2). Schließen: Tippen auf die Abdunklung, Zurück, Wischen der Leiste nach links.
- Innenabstand 16, oben 16 unter der Statusleiste. Inhalt von oben:
  1. **Konto-Karte:** Gruppe Radius 16, 72 hoch: Kreis 44 mit Initialen (Akzent 15 % Fläche, Akzent-Schrift 17/600), daneben Anzeigename 16/600 und darunter Server 13 `--label-2` (gekürzt). Pfeil rechts. Tippen öffnet Einstellungen > Konto. Nur ein Konto (KO-01), kein Konto-Wechsel.
  2. Abschnitt **"Eigene Kalender"**, **"Geteilt"**, **"Gruppen"** (nur vorhandene): Überschrift 13/600 `--label-2`, 24 oben, 8 unten, 6 eingerückt. Gruppe Radius 16, Zeilen 52: Farbpunkt 14 (Tippen klappt darunter eine Reihe Farbfelder 28 auf, KA-03), Name 16 und bei Bedarf "nur lesen" 12 `--label-2`, rechts Schalter (KA-02). Platz für eine Glocke (Änderungsbenachrichtigung ER-08) ist links vom Schalter vorgesehen, erscheint erst mit Stufe 2.
  3. Hinweis 12 `--label-2`: "Ausgeblendete Kalender werden weiter abgeglichen. Die Einstellung gilt nur auf diesem Gerät."
  4. Optional (E-L1): Zeile ".ics-Datei importieren" als eigene Gruppe mit Datei-Icon.

### A.8 Gemeinsamer Aufbau der Unterbildschirme

- **Kopf:** Zeile 44 hoch, 4 oben, 16 links und rechts. Links runder Glas-Button 44 (Zurück-Pfeil oder Schließen). Rechts 0 bis 2 runde Glas-Buttons 44 mit 8 Abstand. Die Hauptaktion (Speichern, Fertig) ist ein runder Button mit Akzentfläche und weißem Haken.
- **Großer Titel** im Inhalt, 8 unter dem Kopf, 16 seitlich, 28/34 700 (Einstellungen-Wurzel 32/38).
- **Gruppen:** 16 seitlich, Radius 16, Fläche `--group`, Zeilen 12 oben und unten, 16 seitlich, Icon 20 und 16 Abstand zum Text, Trennlinien ab der Textspalte.
- **Abschnittsüberschriften** 13/600 `--label-2`, 24 oben, 8 unten, 22 vom Bildschirmrand.
- **Felder:** Beschriftung 13/600 `--label-2` darüber, 6 Abstand, Feld gefüllt `--group`, Radius 12, mindestens 48 hoch, 14 seitlich, Text 15. Zwischen Feldern 16.
- Der Inhalt scrollt unter dem Kopf durch (Scroll-Kante, `DESIGN.md` 7.1).

### A.9 Termin-Detail

Von oben: Kopf (Zurück; rechts Bearbeiten-Stift in `--accent`, nur bei beschreibbaren Kalendern; ein "Mehr"-Button kommt erst mit Duplizieren und Teilen in Stufe 2), **Farbstreifen** 4 hoch über die volle Breite in Kalenderfarbe direkt unter dem Kopf, **Titel** 28/700 (16 oben), Hinweise (nur lesbar, Konflikt) als Hinweiskasten, dann:

1. Gruppe: Zeit (Uhr-Icon, "Di., 9. Dez. 2026" und darunter "10:00 - 11:30" bzw. "Ganztägig"), Wiederholung (falls Serie), Kalender (Farbpunkt 12 statt Icon, Name, darunter "Gruppenkalender - nur lesen" 13 `--label-2`), Ort (Pin, Text, rechts Kreis 36 mit Karten-Icon, TE-03).
2. Abschnitt "Erinnerungen": Gruppe mit einer Zeile je Erinnerung oder "Keine Erinnerung".
3. Abschnitt "Beschreibung" (falls vorhanden): Gruppe mit dem Text 15/21 `--label`, mehrzeilig.
4. **Fußleiste, fest am unteren Rand:** Haarlinie oben, 12 Innenabstand oben, 16 seitlich, unten 12 plus Gestenleiste. Darin "Termin löschen" rot umrandet, volle Breite, 50 hoch, Radius 14, Mülleimer-Icon 20 links vom Text. Fehlt bei nur lesbaren Kalendern (TE-14). Der Inhalt hat unten entsprechend Platz.

### A.10 Formular (Neuer Termin, Termin bearbeiten)

Kopf: links Schließen-Kreis, rechts Speichern-Kreis (Akzent, Haken). Titel "Neuer Termin" bzw. "Termin bearbeiten". Danach Felder untereinander (A.8), in dieser Reihenfolge:

1. **Titel** (Feld, Platzhalter "Titel").
2. **Kalender:** Chips in einer waagerecht scrollbaren Reihe (ohne Scrollbalken), Chip 36 hoch, Kapsel, 14 seitlich, Text 15/500, inaktiv `--fill-2`, aktiv in der Kalenderfarbe mit automatischer Schriftfarbe. Nur beschreibbare Kalender (TE-14). Bei "Nur dieser Termin" alle Chips 40 % und darunter 12 `--label-2` "Bei einem einzelnen Serientermin nicht änderbar".
3. **Ganztägig:** Zeile 44: Text 15 `--label-2` links, Schalter rechts.
4. **Beginn:** Zeile 52: Text links, rechts Datums-Pille und (nicht ganztägig) Uhrzeit-Pille, je 40 hoch, Kapsel, `--fill-2`, 15/500, 8 Abstand.
5. **Ende:** wie Beginn, darunter ggf. Fehler 13 `--danger`.
6. **Wiederholung:** Feld mit Zusammenfassung ("Jede Woche am Montag") und Pfeil rechts, öffnet A.11.
7. **Erinnerungen:** Chips mit Umbruch: je Erinnerung ein Chip "15 Minuten vorher" mit x rechts (entfernt), danach Chip "+ Erinnerung" (Akzent-Text, `--fill-3`), öffnet ein Sheet mit der Auswahl. Darunter bei geteilten und Gruppenkalendern der Hinweis aus ER-11 (12 `--label-2`).
8. **Ort:** Feld mit Karten-Button (Kreis 36) rechts im Feld (TE-03).
9. **Beschreibung:** mehrzeiliges Feld, mindestens 120 hoch.

Unten 32 Abstand. Keine Fußleiste.

### A.11 Wiederholung

Kopf: Zurück, rechts Fertig-Kreis (Akzent). Titel "Wiederholung". Felder: "Wiederholen" als Chips (Nie, Täglich, Wöchentlich, Monatlich, Jährlich); "Intervall" als Gruppe mit Zeile "Alle [ - 2 + ] Wochen"; bei Wöchentlich "Wochentage" als sieben Kreise 40 (aktiv `--accent-fill`, weiß); bei Monatlich Gruppe mit Auswahlzeilen (Radio); "Ende" als Gruppe mit drei Auswahlzeilen (Nie, Am [Datum], Nach [ - 10 + ] Terminen); zum Schluss Gruppe mit der Zusammenfassung 15 `--label`.

### A.12 Einstellungen (Tab)

**Wurzel:** kein Zurück-Button, Titel "Einstellungen" 32/38. Dann:

1. **Konto-Karte** wie in der Seitenleiste (Kreis 52, Name 17/600, Server), Pfeil, öffnet "Konto".
2. Abschnitt **"Allgemein"**, Gruppe mit Zeilen 52, je Icon-Kachel 30 (Radius 8, `--accent-fill`, weißes Icon 18), Titel 16, Pfeil `--label-3`: **Darstellung**, **Kalender**, **Erinnerungen**.
3. Abschnitt **"Synchronisation"**: **Synchronisation**.
4. Abschnitt **"App"**: **Updates**, **Über die App**.

**Unterseiten** (mit Tab-Leiste, Zurück-Kreis, großer Titel), Optionen als Chip-Reihen mit Beschriftung darüber, Schalter als Gruppenzeile:

| Unterseite | Inhalt (ES-01) |
|---|---|
| Konto | Gruppe: Server, Benutzer. Darunter "Abmelden" rot umrandet, volle Breite (KO-06) |
| Darstellung | "Design": Chips System, Hell, Dunkel (DA-02) |
| Kalender | "Wochenbeginn": Chips Montag, Samstag, Sonntag; Gruppe mit Schalter "Kalenderwochen anzeigen"; "Standarddauer": Chips 15, 30, 45, 60, 90, 120 Min. |
| Erinnerungen | "Standard für Termine mit Uhrzeit": Chips (ES-05); "Standard für ganztägige Termine": Chips (ES-06); Abschnitt "Berechtigungen": Gruppe Benachrichtigungen, Genaue Alarme mit Status "Erlaubt" oder Button "Öffnen" (ER-07) |
| Synchronisation | Gruppe: Letzter Sync, Wartende Änderungen, Fehler; "Intervall": Chips 15 Minuten, 1 Stunde, Nur manuell; Button "Jetzt synchronisieren" volle Breite, `--fill-2`, Akzent-Text (SY-05, SY-10) |
| Updates | Gruppe: Installierte Version; Button "Nach Updates suchen" (UP-01) |
| Über die App | Gruppe: Version, Lizenz GPLv3; Text: inoffizielle App, Nextcloud ist eine Marke der Nextcloud GmbH |

### A.13 Login, Warten, Berechtigungen

- **Login:** kein Kopf. 56 unter der Statusleiste, 24 seitlich, linksbündig: Zeile "NC Kalender" 15/600 `--accent`; Titel "Mit Nextcloud verbinden" 32/38 700, 4 darunter; 32 Abstand; Feld "Serveradresse" (A.8, 52 hoch, Platzhalter "https://cloud.beispiel.de"); darunter 13 `--label-2` "Nur HTTPS. Die Anmeldung läuft im Browser, die App sieht dein Passwort nie."; Fehler 13 `--danger`; 16 Abstand; Button "Im Browser anmelden" volle Breite, 52 hoch, Radius 12, `--accent-fill`, Icon links. Am unteren Rand mittig 12 `--label-3` "Inoffizielle App für Nextcloud · GPLv3". Kein QR-Code, kein App-Passwort, keine Sprachflagge (C.2).
- **Warten:** gleiches Raster: Zeile "NC Kalender", Titel "Anmeldung im Browser", Text 15 `--label-2`, Spinner 24 links neben "Warte auf Bestätigung ...", Button "Abbrechen" volle Breite 52, `--fill-2`, Akzent-Text.
- **Berechtigungen:** Titel "Fast geschafft", Text, zwei Gruppen (Benachrichtigungen, Genaue Alarme) mit Erklärung 13 `--label-2` und rechts "Öffnen" bzw. "Erlaubt" mit Haken in `--positive`. Fußleiste fest unten mit "Weiter zum Kalender" (volle Breite, Akzent).

### A.14 Import (.ics)

Eigener Unterbildschirm statt Sheet (wie die Vorlage): Kopf mit Schließen, Titel "Termine importieren", Zeile 13 `--label-2` mit Dateiname und Anzahl. Je Termin eine Gruppe (Titel 16/600, Datum und Zeit, Ort, ggf. Hinweis "Schon vorhanden - wird aktualisiert"). Feld "Kalender" als Chips (nur beschreibbare, IM-02). Fußleiste mit "Importieren" (volle Breite, Akzent).

### A.15 Sheets, Dialoge, Meldungen

- **Sheets** (jetzt nur noch: Erinnerung hinzufügen, Auswahllisten): am unteren Rand angesetzt, volle Breite, oben Radius 20, Glas dick, Griff 40 x 4 (DA-05), Innenabstand 16, 8 oben, Inhalt mit 12 Abstand, unten 16 plus Gestenleiste. Auswahl als Liste von Zeilen 48 mit Haken in `--accent` beim gewählten Eintrag.
- **Dialoge:** 86 % Breite, höchstens 340, Radius 24, Glas dick, Innenabstand 24, Titel 20/700 und Text 15 `--label-2` **mittig**. Buttons untereinander, volle Breite, 48 hoch, Radius 12, 8 Abstand: Hauptaktion `--accent-fill` weiß, zerstörend rot umrandet, Abbrechen `--fill-2` mit `--label`. Serienauswahl (WH-05): drei Buttons "Nur dieser Termin", "Dieser und alle folgenden", "Alle Termine" (`--fill-2`), darunter "Abbrechen" als Textbutton.
- **Datum und Uhrzeit** bleiben Dialoge (wie Android-Systemauswahl), im Stil der Dialoge.
- **Snackbar:** über der Tab-Leiste (bzw. über der Fußleiste), 12 seitlich, Glas dick, Radius 16.
- **Benachrichtigung** unverändert (`DESIGN.md` 9.20).

---

## Teil B - Termine anlegen, verschieben und verlängern (Samsung-Art)

### B.1 Wie es der Samsung-Kalender macht

Quellenlage dünn: Samsungs Hilfeseiten beschreiben nur "Termin gedrückt halten" zum Löschen und seit Kalender-Version 12.6 "gedrückt halten und auf ein anderes Datum ziehen". Ziehgriffe, Einrasten und Haptik sind nirgends offiziell beschrieben. Das Folgende beruht auf allgemeiner Kenntnis der App (One UI 5 bis 8) und der Beschreibung des Projektinhabers ("die 2 Punkte beim lange gedrückt halten und dem Bewegen") und sollte auf seinem Gerät kurz gegengeprüft werden:

- Langes Drücken auf freie Zeit in Tag- oder Wochenansicht erzeugt sofort einen markierten Entwurfsblock an dieser Stelle (eine Stunde lang) mit **zwei runden Ziehpunkten**, einem an der Oberkante und einem an der Unterkante.
- Ziehen am oberen Punkt ändert den Beginn, am unteren das Ende, Ziehen am Block verschiebt ihn. Der Block bleibt nach dem Loslassen markiert, man kann mehrmals nachjustieren.
- Tippen auf den markierten Entwurf öffnet das Anlegen mit dieser Zeit. Tippen daneben verwirft ihn.
- Langes Drücken auf einen vorhandenen Termin markiert ihn ebenso mit zwei Punkten. Verschieben und Ändern der Dauer funktionieren gleich, auch auf einen anderen Tag.
- Beim Ziehen gibt es ein spürbares Tippen (Haptik) und die Zeiten rasten ein.

Zum Vergleich: Google Kalender verschiebt nach langem Drücken in 15-Minuten-Schritten und bestätigt mit einer Meldung mit "Rückgängig" (9to5Google, 2017). Apple Kalender markiert Termine ebenfalls mit zwei Punkten (oben rechts, unten links).

### B.2 Unser Modell: Auswahlmodus mit zwei Ziehpunkten

Gilt in Arbeitswoche, Woche und Tagesansicht. Begriffe: **Auswahl** = ein markierter Termin oder Entwurf mit Ziehpunkten.

**Erkennen der Geste (ohne Konflikt mit Blättern und Scrollen)**

- Langes Drücken = 400 ms ohne Bewegung über 8 px. Bewegt sich der Finger vorher waagerecht, ist es Blättern (GE-10). Senkrecht ist es Scrollen. Erst nach 400 ms gehört die Geste dem Termin.
- Löst das lange Drücken aus: kurze Haptik (Android "Long press"), Auswahl erscheint. Bleibt der Finger liegen und zieht weiter, geht das Ziehen ohne Absetzen direkt weiter (wie heute).
- Solange eine Auswahl besteht: **waagerechtes Wischen blättert nicht** (Schutz vor Verlust). Senkrechtes Ziehen auf freier Fläche scrollt weiterhin, Pinch-Zoom geht weiterhin.

**Aussehen der Auswahl**

- Block angehoben: `--lift-shadow`, 2 px Ring in `--bg` und außen 1,5 px Ring in der Kalenderfarbe (dunkler gemischt), voll deckend, liegt über Nachbarn.
- **Ziehpunkte:** Kreis 12, weiße Füllung, 2 px Rand in der Kalenderfarbe, leichter Schatten. **Oberer Punkt mittig auf der Oberkante, rechts mit 12 Einzug; unterer Punkt mittig auf der Unterkante, links mit 12 Einzug** (versetzt, damit beide auch in schmalen Spalten und bei kurzen Terminen greifbar sind). Trefferfläche je Punkt 44 x 44, darf über den Block hinausragen.
- Im Block stehen Beginn und Ende ("10:15 - 11:30") und aktualisieren sich beim Ziehen. In der Stundenspalte erscheint auf Höhe der gezogenen Kante eine Zeitpille (Akzent, weiße Schrift 11/600).

**Ziehen**

- Oberer Punkt: Beginn, unterer Punkt: Ende. Mindestdauer 15 Minuten, die Punkte können sich nicht überholen. Ende höchstens 24:00, Beginn mindestens 0:00 desselben Tages.
- Block: verschiebt in 15-Minuten-Schritten, in Arbeitswoche und Woche auch auf andere sichtbare Tage (GE-03, kein Blättern beim Ziehen). Dauer bleibt.
- **Einrasten** auf 15 Minuten (GE-02). Bei jedem Schritt ein leichtes Tippen (Android "Segment tick" bzw. "Clock tick"), beim Wechsel des Tages ein deutlicheres.
- **Automatisches Scrollen:** Ist der Finger beim Ziehen innerhalb 56 px vom oberen Rand der Zeitachse bzw. von der Oberkante der Tab-Leiste, scrollt die Zeitachse mit, Tempo steigt linear bis etwa eine Stunde pro Sekunde am Rand.
- Überlappende Termine: Während des Ziehens nimmt der Block die volle Spaltenbreite ein. Nach dem Loslassen gilt wieder das Nebeneinander (AN-10).

**Neuer Termin auf freier Zeit**

- Langes Drücken erzeugt einen **Entwurf**: Beginn an der gedrückten Stelle auf 15 Minuten abgerundet, Dauer = Standarddauer (ES-04), Farbe des vorausgewählten Kalenders (TE-15), Text "Neuer Termin". Zieht der Finger ohne abzusetzen weiter, legt er wie bisher das Ende fest (GE-02).
- Nach dem Loslassen bleibt der Entwurf markiert und kann mit Punkten und Ziehen angepasst werden.
- **Tippen auf den Entwurf** öffnet das Formular mit diesem Zeitraum. Ein kleiner Glas-Hinweis über dem Entwurf "Tippen zum Anlegen" (13/600) erscheint beim ersten Entwurf je App-Start (optional, E-B3).
- **Tippen daneben, Zurück, Wechsel der Ansicht** verwerfen den Entwurf ohne Rückfrage.

**Vorhandener Termin**

- Langes Drücken wählt ihn aus (Punkte erscheinen). Verschieben und Ändern von Beginn oder Ende wie oben.
- Tippen auf den ausgewählten Termin öffnet die Detailansicht (GE-04).
- **Speichern** (Vorschlag, E-B1): beim Beenden der Auswahl, also bei Tippen daneben, Zurück, Tippen auf einen anderen Termin (beendet nur die Auswahl, öffnet nichts) oder wenn die App in den Hintergrund geht. Danach Meldung "Termin geändert". Ohne Änderung wird nichts gespeichert.
- **Serientermin:** Die Frage "Nur dieser Termin / Dieser und alle folgenden / Alle Termine" (WH-05) kommt einmal beim Beenden der Auswahl. "Abbrechen" setzt den Termin auf den alten Stand zurück.
- **Nur lesbarer Kalender** (TE-14): langes Drücken tut nichts (keine Auswahl, keine Haptik). Tippen öffnet wie immer die Detailansicht.
- **Konflikt-Termin** (SY-08): wie ein normaler Termin, die Änderung kommt zusätzlich in die Warteschlange.

**Ganztägige und mehrtägige Balken** (Arbeitswoche, Woche)

- Langes Drücken auf einen Balken wählt ihn aus. Ziehpunkte **an der linken und rechten Kante, senkrecht mittig**, Kreis 12, Trefferfläche 44.
- Ziehen am Balken verschiebt um ganze Tage (GE-09), Ziehen an einem Punkt ändert Beginn- bzw. Endtag (GE-12). Mindestens ein Tag. Nur sichtbare Tage.
- Speichern, Serien und nur lesbare Kalender wie oben.
- Tagesansicht: Balken lassen sich nicht auswählen (GE-09).
- **Neu (Vorschlag, E-B4):** langes Drücken auf eine freie Stelle der Ganztags-Leiste erzeugt einen ganztägigen Entwurf an diesem Tag mit zwei Punkten. Tippen öffnet das Formular (ganztägig).

**Monat** bleibt wie heute (GE-05 bis GE-07): Tippen wählt, erneutes Tippen öffnet, langes Drücken und Ziehen über Tage legt an. Keine Ziehpunkte im Monat.

### B.3 Ablauf im Überblick

```
Freie Zeit:   lang drücken -> Entwurf (2 Punkte) -> [ziehen/anpassen] -> Tippen auf Entwurf -> Formular
                                                                      -> Tippen daneben    -> verworfen
Termin:       lang drücken -> Auswahl (2 Punkte) -> [ziehen/anpassen] -> Tippen daneben    -> speichern (Serie: Frage)
                                                                      -> Tippen auf Termin -> Detail
Balken:       lang drücken -> Auswahl (Punkte links/rechts) -> [Tage ändern] -> Tippen daneben -> speichern
```

---

## Teil C - Änderungen an den Anforderungen und offene Entscheidungen

### C.1 Nötige Änderungen an GE-xx

| ID | Bisher | Neu |
|---|---|---|
| GE-01 | Tippen auf freie Zeit tut nichts. | Tippen auf freie Zeit tut nichts, **außer bei bestehender Auswahl: dann beendet es die Auswahl** (Entwurf verwerfen bzw. Änderung speichern). Tageskopf unverändert ohne Wirkung. |
| GE-02 | Langes Drücken und Ziehen legt den Zeitraum fest, **Loslassen öffnet das Formular**. | Langes Drücken legt einen **Entwurf** mit Standarddauer an (oder mit gezogenem Zeitraum), der nach dem Loslassen **markiert bleibt und zwei Ziehpunkte** hat. **Tippen auf den Entwurf öffnet das Formular**, Tippen daneben verwirft ihn. 15-Minuten-Raster bleibt. |
| GE-03 | Langes Drücken und Ziehen verschiebt, **Ziehen an der Unterkante** ändert die Dauer, **gespeichert beim Loslassen**, Serienfrage dabei. | Langes Drücken **wählt den Termin aus** (zwei Ziehpunkte). Ziehen am Block verschiebt (auch auf andere sichtbare Tage), **oberer Punkt ändert den Beginn, unterer das Ende**. Mehrfaches Nachjustieren möglich. **Gespeichert beim Beenden der Auswahl** (E-B1), Serienfrage einmal dabei, "Abbrechen" macht rückgängig. |
| GE-04 | Tippen öffnet die Detailansicht. | Unverändert, aber: Besteht eine Auswahl, beendet Tippen auf einen anderen Termin nur die Auswahl. |
| GE-09 | Langes Drücken und Ziehen verschiebt Balken. | Langes Drücken wählt den Balken aus (Punkte links und rechts), Ziehen am Balken verschiebt. Speichern wie GE-03. |
| GE-10 | Wischen blättert. | Unverändert, **außer während einer Auswahl: dann blättert Wischen nicht**. |
| GE-12 | Ziehen am Rand eines Balkens nach langem Drücken ändert die Tage. | Ziehen an den **Ziehpunkten** des ausgewählten Balkens ändert Beginn- bzw. Endtag. Speichern wie GE-03. |
| neu GE-13 | - | **Automatisches Scrollen** beim Ziehen nahe dem oberen und unteren Rand der Zeitachse. |
| neu GE-14 | - | **Haptik:** beim Auslösen des langen Drückens, bei jedem 15-Minuten-Schritt und beim Tageswechsel. |
| neu GE-15 (Vorschlag E-B4) | - | Langes Drücken auf eine freie Stelle der Ganztags-Leiste legt einen ganztägigen Entwurf an. |

Unverändert: GE-05, GE-06, GE-07, GE-08, GE-11 (Darstellung siehe A.3).

### C.2 Widersprüche und nötige Ergänzungen in `ANFORDERUNGEN.md` durch das Layout

1. **Tab-Leiste und Suche:** SU-01/SU-02 sind SOLL (Stufe 2). Neue Anforderung nötig: Tab-Leiste Kalender / Suche / Einstellungen im MVP, Tab "Suche" sichtbar ohne Funktion bis Stufe 2. Hinweis: Ein Tab ohne Reaktion kann wie ein Fehler wirken. Das ist so entschieden und hier nur vermerkt.
2. **DA-01** nennt Glas auf "Button Heute, Umschalter, Plus-Button, Menüs, ...". Anpassen: "Heute" ist jetzt ein reiner Textbutton ohne Glas, das Drei-Punkte-Menü entfällt; neu mit Glas: Tab-Leiste, Seitenleiste, runde Kopf-Buttons der Unterbildschirme.
3. **Seitenleiste per Wischen vom linken Rand** (in der Vorlage möglich) widerspricht GE-10 (Wischen blättert) und der Android-Zurück-Geste am Rand. Daher nur über das Menü-Symbol.
4. **Mehrere Konten und Konto-Wechsel** der Vorlage widersprechen KO-01 (genau ein Konto). Konto-Karte ohne Wechsel.
5. **Anmeldung per QR-Code oder App-Passwort** der Vorlage widerspricht KO-02 (nur Login Flow v2). Nicht übernommen.
6. **Ansichten 3 Tage, Tag, Agenda im Umschalter** widersprechen AN-01 und AN-05. Nicht übernommen.
7. **Sprachflagge im Login** widerspricht DA-04 (Sprache folgt dem Gerät). Nicht übernommen.
8. **Glocke je Kalender** in der Seitenleiste gehört zu ER-08 (SOLL, Stufe 2). Im MVP nicht sichtbar.
9. **".ics-Datei importieren" in der Seitenleiste** (Vorlage): IM-01 sieht den Import nur über "Öffnen mit" und Teilen vor. Ein eigener Eintrag bräuchte eine Dateiauswahl (neue Funktion). Entscheidung E-L1.
10. **Sync-Hinweis als Streifen** unter dem Umschalter: mit SY-09 vereinbar (nur sichtbar, wenn nötig). Der orange Streifen der Vorlage wäre nicht "dezent", daher neutral bei Offline und orange nur, wenn der Nutzer handeln muss.
11. **Einstellungen mit Unterseiten und Chips statt Auswahldialogen:** Inhalt von ES-01 unverändert, nur die Aufteilung ändert sich. Kein Widerspruch, aber ES-01 sollte die Gliederung (Konto, Darstellung, Kalender, Erinnerungen, Synchronisation, Updates, Über) nennen.
12. **Kalenderliste:** bisher Sheet aus dem Menü, jetzt Seitenleiste. KA-01 bis KA-03 unverändert erfüllt.
13. **Import als eigener Bildschirm** statt Sheet: IM-02 unverändert erfüllt.
14. **Termin-Detail ohne "Mehr"-Button** im MVP: TE-09/TE-10 (Duplizieren, Teilen) sind Stufe 2, der Button kommt dann dazu.

### C.3 Offene Entscheidungen

- **E-B1 Wann gespeichert wird:** (a) beim Beenden der Auswahl, Serienfrage einmal (Empfehlung, kein Dialog-Gewitter beim Nachjustieren); (b) bei jedem Loslassen wie bisher in GE-03, bei Serien dann bei jedem Loslassen die Frage.
- **E-B2 "Rückgängig" in der Meldung** nach dem Speichern einer Verschiebung (wie Google Kalender). Gibt es bisher nicht in den Anforderungen. Empfehlung ja.
- **E-B3 Einmaliger Hinweis "Tippen zum Anlegen"** am ersten Entwurf. Empfehlung ja, sonst ist der neue Ablauf nicht selbsterklärend.
- **E-B4 Ganztägigen Entwurf** per langem Drücken in der Ganztags-Leiste (neu GE-15).
- **E-B5 Lage der Ziehpunkte:** versetzt (oben rechts, unten links, Empfehlung) oder beide mittig. Bitte am eigenen Samsung-Gerät vergleichen.
- **E-L1 ".ics importieren" in der Seitenleiste** mit Dateiauswahl (neue Funktion) oder nur wie bisher über "Öffnen mit" und Teilen.
- **E-L2 Abdunklung beim Öffnen der Seitenleiste:** Tab-Leiste mit abdunkeln (wie Vorlage) oder Tab-Leiste darüber sichtbar lassen. Empfehlung: mit abdunkeln.

### C.4 Quellen

- Referenz-App: https://github.com/SoluceTechnologies/nextcloud-calendar-mobile (README, Screenshots `.github/assets`, `src/theme.ts`, `src/features/calendar/components/CalendarTopBar.tsx`, `TimeGridHeader.tsx`, `src/features/calendar/constants.ts`, `app/(tabs)/_layout.tsx`, `src/ui/components/*`). Lizenz GPL-3.0. Übernommen sind nur Anordnung und Maße als Vorbild.
- Samsung Hilfe "How to add and manage events using the Calendar app": https://www.samsung.com/uk/support/mobile-devices/how-to-add-and-manage-events-using-the-calendar-app-on-your-samsung-galaxy-phone/ (nur Anlegen per Plus, Löschen per langem Drücken).
- SamMobile zu Kalender 12.6.01.17: https://sammobile.com/news/samsung-calendar-update-12-6-01-17-four-major-features ("press and hold on an event and then move it to another date").
- Samsung Community "Another big update for calendar app": https://community.samsung.com/in/conversations/Tech-Talk/Another-big-update-for-calander-app/r2_17980034 ("Drag to move an event directly to the desired date").
- 9to5Google zu Google Kalender: https://9to5google.com/2017/07/19/google-calendar-android-quick-time-edit-gesture/ (15-Minuten-Schritte, Meldung mit Rückgängig).
- Zwei Ziehpunkte, Lage der Punkte, Entwurf bleibt markiert, Tippen zum Anlegen, Haptik: allgemeine Kenntnis von Samsung- und Apple-Kalender sowie Beschreibung des Projektinhabers, nicht durch eine Quelle belegt.
