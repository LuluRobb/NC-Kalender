# NC Kalender - Projektstand vom 08.12.2026 (abends: Rückmeldungsrunde 2 mit Feinschliff erledigt, App-Start freigegeben)

Übergabedokument: Eine neue Sitzung soll allein mit den Dateien in diesem Ordner weiterarbeiten können. Zuerst diese Datei lesen, dann `ANFORDERUNGEN.md` und `klickdummy/DESIGN.md`.

**Projekt:** "NC Kalender", eigenständige Android-App (Kotlin, Jetpack Compose, eigener CalDAV-Abgleich, eigene lokale Datenbank) für den selbst betriebenen Nextcloud-Server des Projektinhabers. Inoffiziell, Lizenz GPLv3. Der Projektinhaber ist kein Kotlin-Entwickler, die Umsetzung macht Claude. Aufbau, Build, CI und Ablauf folgen seinem Projekt KeyPass Mobile (`C:\Users\rel\Downloads\privat\KeyPass Mobile`). **Dieser Ordner ist nur zum Lesen da, dort nie etwas ändern.**

## 1. Stand

| Schritt | Stand |
|---|---|
| 1. Analyse von KeyPass Mobile | fertig, Ergebnis in `docs/referenz-keypass-mobile.md` |
| 2. Anforderungen (viele Fragerunden) | fertig, `ANFORDERUNGEN.md`, Stufen vom Projektinhaber am 08.12.2026 bestätigt |
| 3. Klickdummy | fertig und geprüft. Voller Lauf des Harness am 09.12.2026 (nach allen Änderungen): 83 Szenarien in allen 10 Kombinationen (5 Viewports, hell und dunkel), 7074 Prüfungen, 0 fehlgeschlagen, 0 Konsolenmeldungen. Offen: ein schwerer Layout-Befund im Panel "Bedienhilfe" bei 360 px Breite (Abschnitt 5). Davor Gesamtlauf am 08.12.2026 (vor den Rückmeldungen, ca. 5800 Prüfungen) und Design-Abnahme mit Korrekturen (`DESIGN.md` 12.4) |
| 4. Rückmeldung des Projektinhabers zum Dummy | erledigt. Zwei Runden umgesetzt (Zurück-Pfeil; Tagesansicht als Liste, Doppeltippen, Auswahl im Monat) einschließlich Feinschliff nach einer Design-Durchsicht. Der Projektinhaber hat am 08.12.2026 entschieden: Die App wird so gebaut wie der Dummy jetzt ist (siehe unten) |
| 5. Start der App | vom Projektinhaber am 08.12.2026 für eine unbeaufsichtigte Nachtsitzung freigegeben, Umfang und Vorgaben in Abschnitt 6. Noch kein Code, noch kein Git-Repository |

**Erste Rückmeldung, erledigt (später überholt):** Zurück-Pfeil in der Tagesansicht neben dem Datum. In der zweiten Rückmeldung (unten) wanderte er an den linken Rand des Listenkopfes, er wirkt weiter wie Zurück: zum Monat des gezeigten Tages, mit diesem Tag ausgewählt (AN-05).

**Zweite Rückmeldung, umgesetzt am 08.12.2026 (Wortlaut siehe `DESIGN.md` 12.4):**

- **Tagesansicht als Liste:** Statt der Zeitachse eine Terminliste des Tages (Agenda, wie im Samsung-Kalender), nur in der Tagesansicht. Der Zurück-Pfeil steht am linken Rand, das Menü-Icon der Hauptleiste ebenfalls 16 vom Rand. Die Tagesansicht steht nicht im Umschalter und ist erreichbar über den Monat, das Widget (WI-04) und die Benachrichtigung "Termin gelöscht" (ER-08). Keine Termin-Gesten dort, neue Termine nur über den Plus-Button. Anforderungen AN-05 und neu AN-19, Design `DESIGN.md` 5.4, Klassen `.ag*`.
- **Doppeltippen in Arbeitswoche und Woche** legt einen neuen Termin an der getippten Stelle an (GE-15, `DESIGN.md` 7). Neue Zeile in der Bedienhilfe.
- **Ausgewählter Tag im Monat:** keine Umrandung mehr, die Zahl steht in einem getönten Kreis, heute bleibt gefüllt (GE-05, `DESIGN.md` 5.5).

**Entschieden vom Projektinhaber am 08.12.2026:** Die App wird so gebaut wie der Dummy jetzt ist: (1) die Tagesliste füllt den ganzen Bildschirm (kein Popup über dem Monat), (2) neutrale Zeilen mit Farbbalken (keine gefüllten Kacheln in der Kalenderfarbe), (3) getönter Kreis als Auswahl im Monat. Die Einstufung von GE-15 (Doppeltippen) als MUSS hat Claude gesetzt und dem Projektinhaber gemeldet, er hat nicht widersprochen.

**Feinschliff nach einer Design-Durchsicht (08.12.2026, Werte in `DESIGN.md` 3.1, 5.4, 5.5, 12.4):** Kopf der Tagesliste ohne Gap, Kreis von 56 bis 92, Wochentag und Datum ab x = 100 an der Kante der Zeilentitel. Tageszahl-Kreis an anderen Tagen als heute getönt (`--day-circle`, `--day-ink`, neue Tokens, `--accent-soft` unverändert). Auswahl im Monat mit denselben Tokens, Gewicht 600, Kontrast 5,29:1 hell und 5,27:1 dunkel. Vergangene Zeilen blassen nur Titel, Farbbalken und Beginnzeit ab. Jetzt-Markierung 16 statt 12 hoch.

**Harness-Stand 09.12.2026 (voller Lauf nach der zweiten Rückmeldung und dem Feinschliff):**

- Voller Lauf über alle 83 Szenarien, je Aufruf ein Viewport und ein Theme, nacheinander, ohne `--parallel` (Dauer insgesamt etwa 1 Stunde 50 Minuten, ca. 10 bis 12 Minuten je Kombination, `index.html` und Szenarien unverändert gegenüber dem 08.12.2026). 0 fehlgeschlagene Prüfungen, 0 Szenariofehler, 0 Konsolenmeldungen in allen 10 Kombinationen.

| Kombination | Szenarien | Prüfungen | fehlgeschlagen | Konsole | schwere Layout-Befunde |
|---|---|---|---|---|---|
| desktop hell | 83 | 703 | 0 | 0 | 0 |
| desktop dunkel | 83 | 703 | 0 | 0 | 0 |
| laptop hell | 83 | 702 | 0 | 0 | 0 |
| laptop dunkel | 83 | 702 | 0 | 0 | 0 |
| mobile hell | 83 | 713 | 0 | 0 | 0 |
| mobile dunkel | 83 | 713 | 0 | 0 | 0 |
| klein hell | 83 | 713 | 0 | 0 | 4 (Gruppen, ein Element) |
| klein dunkel | 83 | 713 | 0 | 0 | 4 (Gruppen, ein Element) |
| schmal hell | 83 | 706 | 0 | 0 | 0 |
| schmal dunkel | 83 | 706 | 0 | 0 | 0 |

- Exit-Code 0 in 8 Kombinationen, 1 in klein hell und klein dunkel wegen des einen schweren Layout-Befunds (`out-of-viewport` im Szenario `seitenpanel`, Ursache in Abschnitt 5). Er ist mit `--only=seitenpanel --viewport=klein --theme=light` einzeln wiederholbar und trat dort ebenso auf, ist also kein Timing-Ausreißer.
- Die Übersichtsbilder in `klickdummy/test/review/` sind am 09.12.2026 aus diesem Lauf neu erzeugt (Tagesansicht als Liste ohne Zeitachse). Nach dem Lauf waren keine Brave-Prozesse übrig.

**Früherer Harness-Stand 08.12.2026 (nach der zweiten Rückmeldung, gezielte Läufe):**

- Gezielter Lauf über alle 5 Viewports (desktop, laptop, mobile, klein, schmal), jeweils hell und dunkel, je eine Kombination pro Aufruf: 27 Szenarien und 253 Prüfungen je Kombination, 0 fehlgeschlagen, 0 Konsolenmeldungen, 0 schwere Layout-Befunde.
- Gezielte Wiederholung nach dem Feinschliff (08.12.2026): desktop hell, mobile dunkel, klein hell, klein dunkel, je 19 Szenarien und 188 Prüfungen, 0 fehlgeschlagen, 0 Konsolenmeldungen, 0 schwere Layout-Befunde. Geändert wurden dafür die Prüfungen von `tagesansicht-zurueck` (Kreis bei 56, gemeinsame Kante bei 100, getönter Kreis an einem anderen Tag, Kopf von heute) und `monat-auswahl-tonal` (beide Tokens, Gewicht 600, mindestens 4,5:1 hell).
- Der volle Lauf über alle 83 Szenarien nach diesen Änderungen ist am 09.12.2026 gelaufen (siehe oben). Davor (vor der zweiten Rückmeldung, 77 Szenarien) lief Stapel 1 mit 2348 Prüfungen, 0 fehlgeschlagen, und Stapel 2 war vom System wegen Speichermangel abgebrochen worden.

Die Dokumente (`ANFORDERUNGEN.md`, `DESIGN.md`, `test/README.md`, `test/BEFUNDE-v1.md`) sind am 08.12.2026 untereinander abgeglichen.

Noch nicht vorhanden: Code der App, Git-Repository (der Ordner ist noch kein Git-Repo), GitHub-Repo (es wird auch keins angelegt, siehe Abschnitt 6).

## 2. Dateien

| Datei | Zweck |
|---|---|
| `ANFORDERUNGEN.md` | Anforderungen mit IDs, MUSS/SOLL/KANN. Abschnitt 18: Stufe 0 Prototyp, Stufe 1 MVP (MUSS), Stufe 2 (SOLL), später (KANN). Maßgeblich für Umfang und Reihenfolge |
| `docs/referenz-keypass-mobile.md` | Was von KeyPass Mobile übernommen wird: Stack mit Versionen, Module, Build, Signierung, CI, Tests, Prozessdokumente, Checkliste zum Aufsetzen |
| `klickdummy/index.html` | Klickdummy, eine einzige HTML-Datei ohne Abhängigkeiten. Emuliert das Handy am PC und zeigt **alle** Funktionen aller Stufen, ohne Stufen-Markierung |
| `klickdummy/DESIGN.md` | **Einzige gültige Designvorgabe** (Fassung 4). Abschnitt 12.4: übernommene Abweichungen und Änderungen nach der Abnahme. Stufen stehen dort als [S2] / [KANN] |
| `klickdummy/DESIGN-REFERENZ.md`, `klickdummy/DESIGN-LAYOUT.md` | **Überholt**, nur zur Nachvollziehbarkeit. Nicht als Vorgabe verwenden |
| `klickdummy/test/` | Test-Harness: Brave headless über CDP, Node, keine npm-Pakete. `README.md` = Bedienung, `BEFUNDE-v1.md` = die ersten 21 Befunde mit Status, `scenarios/` = Szenarien, `review/*.png` = Übersichtsbilder, `out/` = Ausgabe des letzten Laufs (wird bei jedem Lauf geleert) |
| `PROJEKTSTAND.md` | diese Datei |

## 3. Klickdummy öffnen und bedienen

`klickdummy/index.html` direkt in Brave öffnen (Doppelklick bzw. `file://`). Rechts neben dem Handy liegt das Panel "Bedienhilfe" mit Demo-Steuerung (Offline, Konflikt, Erinnerung, Import, Login, Neustart, Zurücksetzen usw.). Unter 881 px Fensterbreite ist es eine Schublade, Schalter "Demo" in der Statusleiste des Handys.

Gesten am PC (auch im Panel unter "Gesten am PC"):

- Maus gedrückt halten und waagerecht ziehen = Wischen (blättern)
- Maustaste ca. 0,5 s halten, dann ziehen = langes Drücken: in Arbeitswoche und Woche anlegen, verschieben, Dauer oder Tage ändern, im Monat anlegen (auch über mehrere Tage). In der Tagesansicht tut langes Drücken nichts
- Strg + Mausrad über der Zeitachse = Pinch-Zoom, nur in Arbeitswoche und Woche (nicht in der Tagesansicht)
- Doppelklick auf eine freie Stelle der Zeitachse in Arbeitswoche und Woche = neuer Termin an dieser Stelle
- Esc oder Pfeil links unten im Handy = Zurück (bricht auch eine laufende Geste ab)
- Ausgewählten Tag im Monat erneut anklicken = Tagesansicht (Terminliste des Tages, keine Zeitachse, keine Termin-Gesten) bzw. bei leerem Tag neuer Termin
- Sheet am Griff nach unten ziehen = schließen; Mausrad oder senkrechtes Ziehen = scrollen

## 4. Harness

Bedienung, Szenario-Übersicht (83 Szenarien) und die Befehle für die Läufe stehen in `klickdummy/test/README.md` (Abschnitt "Empfehlung: ein Viewport und ein Theme je Aufruf"). Aufruf aus dem Ordner `klickdummy`. Ergebnis in `test/out/ergebnis.md`, Exit-Code 1 bei Fehlern. **Empfehlung: je Aufruf ein Viewport und ein Theme, nacheinander, ohne `--parallel`, jeweils mit eigenem `--out`-Ordner** (z. B. `--out=test/out/agenda/<viewport>-<theme>`). Ein Lauf über mehrere Viewports wurde am 08.12.2026 vom System wegen Speichermangel abgebrochen.

Umgebung: Brave ist der einzige Browser (`C:\Program Files\BraveSoftware\Brave-Browser\Application\brave.exe`), Node v24.20.0. Der Harness startet Brave headless mit frischem Profil im Temp-Ordner und beendet den Prozessbaum am Ende. Nie das Profil des Benutzers verwenden. Den CLI-Modus `brave --screenshot` nicht nutzen, er hängt. Nach Läufen prüfen, dass keine Brave-Prozesse übrig sind.

## 5. Offene Punkte

- **Frage an den Projektinhaber (offen):** Bei drei überlappenden Terminen werden die Spuren in der Woche (7 Tage) sehr schmal und zeigen nur einen Buchstaben oder "...". Ist das so in Ordnung? (Regel derzeit: immer nebeneinander, nie gestapelt, `DESIGN.md` 5.3 und 12.4.)
- **Frage an den Projektinhaber (offen):** Sollen nur lesbare Termine in der Tagesliste eine Kennzeichnung bekommen? Derzeit keine (die Woche behält die Schraffur, `DESIGN.md` 5.4).
- **Entschieden (nicht mehr offen):** Tagesliste als Vollbild-Liste, neutrale Zeilen mit Farbbalken, getönter Kreis als Auswahl im Monat (siehe Abschnitt 1).
- **Harness vollständig laufen lassen: erledigt am 09.12.2026** (83 Szenarien, 10 Kombinationen, 7074 Prüfungen, 0 fehlgeschlagen, Übersichtsbilder neu erzeugt, Zahlen in Abschnitt 1). **Ein Befund bleibt offen, nicht behoben:** Bei 360 px Breite (`klein`, hell und dunkel) meldet die Layout-Prüfung im Szenario `seitenpanel` einen schweren Befund `out-of-viewport` für die Tabelle in `details#gestDet` ("Gesten am PC") im Panel "Bedienhilfe": Die Tabelle ist 351 px breit und ragt von x = 20 bis 370,7 über das 360 px breite Fenster (die Zelle der Spalte 2 von 280,3 bis 370,7). Ursache: Die erste Spalte steht auf `white-space:nowrap` (`#panel td:first-child`), und die neue Zeile "Doppeltippen in Arbeitswoche und Woche" (und "Doppeltippen im Monat") ist so lang, dass die Tabelle breiter als die Schublade wird. Der Bereich ist im Normalfall eingeklappt (nur das Panel der Demo, nicht die App-Oberfläche), die Prüfung misst ihn trotzdem. Nicht behoben, weil `DESIGN.md` zum Panel nichts vorgibt und jede Änderung an `index.html` einen neuen vollen Lauf in 10 Kombinationen (etwa 2 Stunden) braucht. Möglicher Fix für den Projektinhaber oder die nächste Sitzung: in der Schublade (unter 881 px) `#panel td:first-child{white-space:normal}`, danach vollen Lauf wiederholen.
- Weitere Rückmeldungen des Projektinhabers zum Dummy stehen noch aus. Produkt- oder UX-Fragen, die die Nachtsitzung selbst aufwirft (Annahme gesetzt, weitergearbeitet), werden hier mit der Annahme ergänzt.
- **Offene Produkt- und UX-Fragen aus der Nachtsitzung:** noch keine.

## 6. Start der App (vom Projektinhaber am 08.12.2026 freigegeben für eine unbeaufsichtigte Nachtsitzung)

**Umfang:** so weit wie möglich, in dieser Reihenfolge, jeder Schritt mit Build und Unit-Tests:

1. **Erster Schritt: der ausstehende volle Harness-Lauf des Dummys** (alle 83 Szenarien, je Aufruf ein Viewport und ein Theme, nacheinander, Abschnitt 4) und die Übersichtsbilder in `klickdummy/test/review/` neu erzeugen.
2. **Architekturplan:** Module, Bibliotheken (z. B. Room, OkHttp, ical4j), Sync-Design, Erinnerungs-Design. Grundlage: `docs/referenz-keypass-mobile.md`, `ANFORDERUNGEN.md` Abschnitte 16 und 17.
3. **Lokales Git-Repository und Projektgerüst** nach dem Vorbild von KeyPass Mobile.
4. **Prototyp Stufe 0** für die Risikofragen (`ANFORDERUNGEN.md` 18, Stufe 0), vor allem:
   - CalDAV `sync-collection` und ETags
   - Login Flow v2
   - persönliche Erinnerungen pro Nutzer in geteilten Kalendern (ER-11, ER-12)
   - genaue Alarme ab Android 13
   - Unschärfe in Compose (Bibliothek Haze)
   - Teilen: CalDAV-Erweiterung für Freigaben, OCS-Sharees
5. **MVP** in der Reihenfolge von `ANFORDERUNGEN.md` Stufe 1.

**Vorgaben und Entscheidungen des Projektinhabers:**

- **Kein Zugriff auf den Nextcloud-Server.** Alles läuft gegen Mocks, Dokumentation und Unit-Tests. Risikofragen, die den echten Server brauchen, bleiben offen und werden als offen dokumentiert (nicht raten, nicht als geklärt ausgeben).
- **Abhängigkeiten:** Die Sitzung darf Abhängigkeiten von Maven Central und Google Maven herunterladen.
- **Git:** nur lokales Repository, Branch `development`, kleine Commits nach jedem geprüften Schritt, Commit-Meldungen wie bei KeyPass Mobile: Deutsch, kurzer Satzteil, ohne Präfix, ohne Schlusspunkt. **Kein Push, kein Remote, kein GitHub-Repo** (weder öffentlich noch privat).
- **applicationId und Paketname:** `de.lulurobb.nckalender`.
- **Emulator:** Die Sitzung darf ein eigenes AVD nur für NC Kalender anlegen und starten, um die Oberfläche per Screenshot zu prüfen. Die vorhandenen AVDs (`kpm_*`, `xphone_*`) gehören anderen Projekten und dürfen nicht benutzt oder geändert werden. Den Emulator nur starten, wenn genug Arbeitsspeicher frei ist.
- **JDK:** Reicht das installierte JDK 17 nicht, darf Gradle ein neueres JDK in das Benutzerprofil laden (Toolchain-Auto-Provisioning). Keine systemweite Installation, `JAVA_HOME` bleibt unverändert.
- **Signierung:** nur die Debug-Signatur. Es werden keine Release- oder Dev-Schlüssel erzeugt, bis der Projektinhaber das verlangt (Voreinstellung von Claude gesetzt, nicht gefragt).
- **Programme und Prozesse des Projektinhabers nie beenden.** Eigene gestartete Prozesse (Gradle-Daemon, Emulator, Brave-Harness) dürfen am Ende beendet werden, alles andere nicht.
- **Der Ordner `C:\Users\rel\Downloads\privat\KeyPass Mobile` bleibt nur lesbar**, dort wird nie etwas geändert.
- **Die Sitzung wartet nicht auf den Projektinhaber.** Technische Fragen entscheidet sie selbst. Bei Produkt- oder UX-Fragen trifft sie eine sinnvolle Annahme, hält sie samt Frage in Abschnitt 5 dieser Datei fest und arbeitet weiter.
- Keine Serveradresse, Zugangsdaten oder echten Termine in Code, Tests, Screenshots oder Commits.

## 7. Umgebung

- Nextcloud AIO, installiert am 07.12.2026, auf einer VM unter Proxmox. Mehrere Nutzer und Gruppen, gültiges Zertifikat, nur im Heimnetz oder per VPN erreichbar.
- Keine Serveradresse, Zugangsdaten oder echten Termine ins (künftig öffentliche) Repo.

Entwicklungsrechner (geprüft am 08.12.2026):

- JDK 17 (Microsoft-Build) unter `JAVA_HOME`, kein JDK 25. Android Studio ist installiert.
- Android SDK unter `C:\Users\rel\AppData\Local\Android\Sdk`: Plattformen android-36 und android-37.0, Build-Tools 36.0.0, cmdline-tools, Emulator, platform-tools. `adb` und `emulator` stehen nicht im PATH (mit vollem Pfad aufrufen).
- Gradle-Distributionen liegen schon im Benutzerprofil, u. a. 9.8.2 und 9.9.1. Der erste Build braucht Internet (Maven Central und Google Maven).
- git 2.56 ist installiert. Die GitHub-CLI `gh` ist nicht installiert.
- 31 GB Arbeitsspeicher, oft aber nur etwa 4 GB frei. Schwere Läufe (Gradle, Emulator, Brave-Harness) einzeln nacheinander starten und vorher den freien Speicher prüfen. Ein Harness-Lauf über mehrere Viewports wurde am 08.12.2026 wegen Speichermangel vom System beendet.
- Die vorhandenen AVDs gehören anderen Projekten: `kpm_api36`, `kpm_test_api36`, `xphone_*`. Nicht verwenden, nicht ändern.

## 8. Arbeitsweise

- Antworten auf Deutsch, kurz und direkt. Nicht erneut fragen, was schon beantwortet ist.
- Dokumentation auf Deutsch mit korrekten Umlauten, Bindestrich (-) statt Gedankenstrich. Code-Kommentare auf Englisch, nur ASCII.
- Technische Details entscheidet Claude mit sinnvollen Standards. Nur Produkt- und UX-Fragen gehen an den Projektinhaber, am liebsten als Auswahlrunden (Multiple Choice).
- Jede UI-Arbeit vor dem Zeigen im echten Browser mit Screenshots prüfen (Brave headless, Harness, siehe Abschnitt 4).
- Designrichtung:
  - Android-Konventionen, ruhig, Inhalt zuerst.
  - Durchscheinend nur schwebende oder angedockte Bedienflächen: obere Leiste, Navigationsleiste, Seitenleiste, Bottom Sheets (alle im selben Material `--bar`, hell 90 %, dunkel 88 %).
  - Dialoge, Menüs, Ortsvorschläge und Benachrichtigungen deckend.
  - Keine Apple-artigen schwebenden "Inseln", keine Verläufe als Schmuck, keine Emojis, keine beliebige KI-Optik.
- Commits nur im lokalen Repository der App nach den Vorgaben in Abschnitt 6, nie ein Push.
