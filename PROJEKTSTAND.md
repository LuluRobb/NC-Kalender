# NC Kalender - Projektstand vom 09.12.2026, spätabends (Stand nach der Server-Prüfung von Stufe 2: Stufe 2 vollständig gebaut, gegen Mocks getestet und am Abend einmal gegen einen echten Nextcloud-Testserver geprüft; alle SOLL-Anforderungen bis auf FR-03, Stufe 1 (AP-01 bis AP-27) unverändert; als Nächstes die Handprüfungen auf dem Telefon des Projektinhabers (`docs/servertest-plan.md` Abschnitt 4); vorher Nachtsitzung um 03:15 vom Nutzungslimit unterbrochen und am Morgen fortgesetzt)

Übergabedokument: Eine neue Sitzung soll allein mit den Dateien in diesem Ordner weiterarbeiten können. Zuerst diese Datei lesen, dann `ANFORDERUNGEN.md` und `klickdummy/DESIGN.md`.

**Projekt:** "NC Kalender", eigenständige Android-App (Kotlin, Jetpack Compose, eigener CalDAV-Abgleich, eigene lokale Datenbank) für den selbst betriebenen Nextcloud-Server des Projektinhabers. Inoffiziell, Lizenz GPLv3. Der Projektinhaber ist kein Kotlin-Entwickler, die Umsetzung macht Claude. Aufbau, Build, CI und Ablauf folgen seinem Projekt KeyPass Mobile (`C:\Users\rel\Downloads\privat\KeyPass Mobile`). **Dieser Ordner ist nur zum Lesen da, dort nie etwas ändern.**

## 1. Stand

| Schritt | Stand |
|---|---|
| 1. Analyse von KeyPass Mobile | fertig, Ergebnis in `docs/referenz-keypass-mobile.md` |
| 2. Anforderungen (viele Fragerunden) | fertig, `ANFORDERUNGEN.md`, Stufen vom Projektinhaber am 08.12.2026 bestätigt |
| 3. Klickdummy | fertig und geprüft. Voller Lauf des Harness am 09.12.2026 (nach allen Änderungen): 83 Szenarien in allen 10 Kombinationen (5 Viewports, hell und dunkel), 7074 Prüfungen, 0 fehlgeschlagen, 0 Konsolenmeldungen. Offen: ein schwerer Layout-Befund im Panel "Bedienhilfe" bei 360 px Breite (Abschnitt 5). Davor Gesamtlauf am 08.12.2026 (vor den Rückmeldungen, ca. 5800 Prüfungen) und Design-Abnahme mit Korrekturen (`DESIGN.md` 12.4) |
| 4. Rückmeldung des Projektinhabers zum Dummy | erledigt. Zwei Runden umgesetzt (Zurück-Pfeil; Tagesansicht als Liste, Doppeltippen, Auswahl im Monat) einschließlich Feinschliff nach einer Design-Durchsicht. Der Projektinhaber hat am 08.12.2026 entschieden: Die App wird so gebaut wie der Dummy jetzt ist (siehe unten) |
| 5. Start der App | vom Projektinhaber am 08.12.2026 für eine unbeaufsichtigte Nachtsitzung freigegeben, Umfang und Vorgaben in Abschnitt 6. Die Nachtsitzung vom 09.12.2026 wurde um 03:15 vom Nutzungslimit unterbrochen (Abschnitt 10) und am Vormittag fortgesetzt, Stand der Arbeitspakete in Abschnitt 9 |
| 6. Architekturplan | fertig (Fassung 2 nach unabhängiger Durchsicht), `docs/architektur.md`: 8 Module, Arbeitspakete AP-01 bis AP-27, offene Punkte und Risiken. Kernentscheidungen siehe unten |
| 7. Recherche Stufe 0 | Schreibtischrecherche fertig, `docs/prototyp-ergebnisse.md`: Antworten auf die Risikofragen aus öffentlicher Dokumentation und öffentlichem Quelltext, mit Listen "Was den echten Server braucht" und "Was ein Gerät braucht". Die Code-Prototypen auf der JVM gegen Mocks (iCalendar-Rundlauf, Zeitzonen und Wiederholungen, Login Flow, CalDAV-Abgleich, Gesten, Datenbank) sind dort im Abschnitt "Code-Prototypen" ausgewertet. Was den Server oder ein Gerät braucht, bleibt offen |
| 8. Git-Repository | lokal angelegt im Projektordner, Branch `development`, kein Remote, kein Push. Erste Commits: Dokumente und Klickdummy, Recherche, Architekturplan. Commit-Identität: siehe Abschnitt 5 und 7 |
| 9. Projektgerüst (AP-01) | gebaut, getestet, committet und durchgesehen (Gradle-Wrapper 9.9.1, Versionskatalog, 8 Module, `LICENSE` GPLv3, Manifest, Platzhalter-Activity, Launcher-Icon, Lizenz-Assets, `tools/gradle-locked.sh`, Quelltext- und Lizenzprüfung). Die Debug-APK baut mit dem Paketnamen `de.lulurobb.nckalender`, minSdk 33, targetSdk 36 |
| 10. Emulator-Gerät | eigenes AVD `nck_api36` angelegt (API 36, Google APIs, x86_64, Profil Pixel 8, 2048 MB) für Screenshot-Prüfungen. Die AVDs anderer Projekte wurden nicht angefasst |
| 11. Erste Emulator-Prüfung | erledigt am 09.12.2026 auf `nck_api36`: 126 Screenshots der Debug-Galerie (Angabe des Orchestrators, nicht aus einer Commit-Meldung). Urteil: "wirkt wie der Klickdummy und wie eine ruhige Android-App". Die gefundenen Abweichungen sind seitdem behoben (Commits 3aab439 und 934251c): Schichtung der Sheets (jetzt über der Navigationsleiste, immer deckend gemalt), Farbwolken in den durchscheinenden Flächen (keine Sättigungsverstärkung mehr, Seitenleiste und Sheets 94 % / 92 % deckend), fehlende Zeitzeile und Umbruch mitten im Wort in den Wochenblöcken, Einzelheiten an Chipzeile und Feldbeschriftung. Weitere Prüfungen folgen mit der Verdrahtung |
| 12. Verdrahtung und zweite Emulator-Prüfung | Stand 09.12.2026 abends: alle Arbeitspakete AP-01 bis AP-26 sind committet, jeweils mit unabhängiger Durchsicht und Korrekturen (AP-11 zurückgestellt, Stufe 2). Die App ist an die echten Dienste verdrahtet (Commits c1e5476 und 762c337), Import und Aufrufe anderer Apps ("Mit NC Kalender öffnen", "Zum Kalender hinzufügen") sind vorhanden. Zweite Emulator-Prüfung auf `nck_api36` erledigt: 137 Screenshots hell und 29 dunkel (Angabe des Orchestrators, nicht aus einer Commit-Meldung); der echte Start erreicht im Hoch- und im Querformat die Einrichtung (Serveradresse). Die Design-Durchsicht ist erledigt (Zeile 14) |
| 13. Gerätetests (AP-27) | Erledigt am 09.12.2026. Erster Lauf auf `nck_api36`: 10 Fehlschläge. Zweiter Lauf nach den Korrekturen: instrumentierte Tests der App 10 von 10 grün (Wochen-Gesten, Monats- und Tagesgesten, Start-Rauchtest), Plattform-Gerätetests 37 von 37 grün. Zwei echte Fehler gefunden und behoben: Wochenblöcke waren etwa eine Stunde zu tief gezeichnet, ein Tippen traf deshalb die freie Zeit darunter; die Zeit des langen Drückens nutzte die falsche Uhr (nur in den Tests sichtbar). Außerdem löscht der Alarm-Planer seinen PendingIntent jetzt vollständig. Lint und Release-Build sind in dieser Sitzung nicht gelaufen |
| 14. Design-Durchsicht der zweiten Prüfung | Urteil: wirkt wie der Dummy und wie eine ruhige Android-App. Behoben: Seitenleiste und Sheets deckend, eine Feldbeschriftung eingerückt, Breitenbegrenzung 560 dp im Querformat, Wortlaut von Knöpfen, Hinweisen und Wiederholung. Geprüft mit 20 Screenshots in `emulator-shots/check3`. Offen: Die Navigationsleiste zeigt einen schwachen Schimmer der Termine dahinter, die Chipzeile der Wiederholung scrollt |
| 15. Stufe 2 (S2-0 bis S2-8) | Stand 09.12.2026 abends: gebaut gegen Mocks und committet (632164f, 43fc267, 9c8d5a0, daf6126, fdc542b, jeweils mit unabhängiger Durchsicht und Korrekturen). Inhalt: Server-Prüflauf `:servercheck` (S2-0), Terminfarbe, Sichtbarkeit, Ortsvorschläge, Duplizieren, Teilen (S2-1), Suche (S2-2), Kalender anlegen, umbenennen, löschen und Kalender-Einstellungen (S2-3), Monats- und Wochen-Widget (S2-4), Freigaben und Abos (S2-5), Teilnehmer und Einladungen (S2-6), Änderungsbenachrichtigungen (S2-7), Englisch (S2-8, DA-04). Stand je Anforderung in Abschnitt 12. Der Server-Prüflauf lief am Abend des 09.12.2026 gegen den Testserver (Zeile 17, Plan: `docs/servertest-plan.md`). Emulator-Prüfung auf `nck_api36` mit 54 Screenshots hell, 10 dunkel und 8 englisch in `emulator-shots/check6`. Eine unabhängige Design-Durchsicht fand die Kernbildschirme von Stufe 2 ruhig und nah am Dummy; Widgets und einige Einzelheiten brauchten Nacharbeit, behoben: Wochen-Widget als sieben Spalten mit Balken, Monats-Widget mit Punkten und Blättern im Widget, Widget-Texte je Sprache, Ortsvorschläge sichtbar, kein Geisterstreifen unter der Leiste, eine Beschriftungseinrückung und ein Stil für Hinweistexte, Teilnehmer-Chips mit Avatar, ein Suchfeld als Pille, Rechte-Chip mit Rahmen, Offline-Text mit Hinweis auf Heimnetz oder VPN, Titel "Neues Abonnement" statt "Abonnement hinzufügen" (passte nicht neben den Knopf). Instrumentierte Tests 11 von 11 grün in Deutsch und Englisch (12 h). Offen für ein Gerät: echte Darstellung der Widgets im Launcher (Glance), Zurücksetzen des Blätterns um Mitternacht, Sprachwahl pro App |
| 16. Datenbank Schema 2 | Migration von Schema 1 auf 2 in `store/src/main/sqldelight/migrations/1.sqm`: `occurrence.event_color` (Terminfarbe), `calendar.notify_changes` (Änderungsbenachrichtigungen, Standard aus), `calendar.subscription_source` (Adresse eines Abos). Getestet mit `MigrationEventColorTest` und `MigrationNotifyChangesTest`. **Der Projektinhaber soll nur die endgültige APK von Stufe 2 installieren.** Sobald ein Stand mit Schema 2 auf einem Gerät installiert ist, muss `1.sqm` eingefroren sein; jede weitere Schemaänderung kommt dann in `2.sqm` (Schema 3), mit Migrationstest. In der Server-Prüfung (Zeile 17) wurde das Schema nicht geändert |
| 17. Server-Prüfung Stufe 2 | Erledigt am Abend des 09.12.2026 mit einem Nextcloud-Testserver des Projektinhabers (Nextcloud 35.0.3 hinter einem Reverse-Proxy, zwei Testkonten). Lauf ohne Konfiguration: alle Prüfungen sauber übersprungen, mit Hinweis. Lauf mit Konfiguration (Schreiben erlaubt, Planung nicht erlaubt, ein öffentlicher Feiertags-Feed als Abo): 24 OK, b15 übersprungen, Aufräumen OK, keine Reste. Bestätigt: Abo-Termine aus dem Server-Zwischenspeicher (nach einer Korrektur, siehe unten), Kalender anlegen, ändern, löschen, bedingtes Schreiben (`If-None-Match`, `If-Match`), `sync-collection` mit Delta, verlustfreier Rundlauf von Serien und Erinnerungen, Freigaben mit Rechten, Principal-Suche (Nutzer und Gruppen), Activity-API. Gefunden und behoben: der Proxy hängt `-gzip` oder `-zstd` an den ETag-Header (Abhilfe: GET mit `Accept-Encoding: identity`), Activity-Felder anders als angenommen (nummerierte Rich-Parameter, kein `affecteduser`), Namensanhang "(Besitzer)" bei geteilten Kalendern, Löschen ohne ETag. Neu bekannt: ein leerer `If-Match`-Header überschreibt am Server ohne Prüfung (die App sendet ihn nie), 405 beim gleichen Namen nach dem Löschen (Papierkorb), 429 nach etwa 10 angelegten Kalendern oder Abos je Stunde. Offen: Einladungen (b15), Widerruf des App-Passworts, alles auf dem Telefon. Einzelheiten: `docs/servertest-plan.md` Abschnitt 6 und `docs/architektur.md` 15.1 und 15.2. Commits seit `7dc0962`: `bcb47fc`, `af1d975`, `6cc642b`, `08dd3d1`, `290663a`, `4eae4a8`, `dd11890`, `58aa547`, `d08939f`, `e82e66a`, `3e6f854`, `8bff877`, `3d0e174`, `25f8dcb`, danach aus den abschließenden Durchsichten `6cc3947`, `98d1d7b`, `b9c193a`, `e111cea`, `397c004`, `e09b6ac`, `0a814cd`, `97a9804`, `361b19e` und zu den Abonnements `c005168`, `f215479`, `0bcf45b`, `0ca224e`. Jede Änderung hatte Build, Tests und unabhängige Durchsicht; alle Durchsichten sind abgeschlossen (Review abgeschlossen; die letzte, zu `361b19e`: freigegeben, kein Blocker, nur ein kleiner Hinweis: der neue `SyncUploadTest` ist eine Absicherung gegen Rückfälle, kein Beweis der Korrektur, akzeptiert); `c005168`, `f215479` und `0bcf45b` sind durchgesehen (in Ordnung, kein Blocker), `0ca224e` ebenfalls (freigegeben, kein Blocker, nichts Wichtiges); Review abgeschlossen Die Durchsichten fanden keine Blocker; ihre Befunde sind in den genannten Folge-Commits behoben. Der Servercheck wurde am 09.12.2026 nach `361b19e` (Stand `2d171b2`) erneut gegen den Testserver gestartet: 24 OK (a1 bis a6, b1 bis b14, b16, b17, b1b), b15 übersprungen (`allowScheduling` nicht gesetzt), Aufräumen OK, keine WARNUNG und kein FEHLER, kein 429. b4 (GET-ETag) funktioniert mit dem neuen gzip- und Leseablauf; b14 sah damals noch 0 Termine im Server-Zwischenspeicher. Ursache und Korrektur (Abonnements lesen ohne `sync-collection`): `sync-collection` liefert für Abonnements keine Objekte (in einer Probe 207 mit 0 Objekten und dem Token `http://sabre.io/ns/sync/1`, im Servercheck-Lauf `InvalidSyncToken`), weil Nextcloud für Abonnements kein Änderungsprotokoll führt. Der Server füllt den Zwischenspeicher sehr wohl (Probe: 57 Termine sofort; Endlauf: 58 Objekte aufgelistet, 58 Termine über den App-Weg gelesen). Der Modus der Hintergrundjobs des Testservers (AJAX oder Webcron, `cron.php` antwortet mit success) war nicht die Ursache. `PROPFIND` Tiefe 1 und `calendar-query` mit dem Header `X-NC-CalDAV-Webcal-Caching: On` listen alle Objekte mit normalen ETags. Die App liest Abonnements deshalb immer über den vollen Abgleich (Commit `c005168`): `calendar-query` mit ETag-Liste, `multiget` in Stapeln zu 50, Entfernen nicht mehr gelisteter Objekte, immer mit dem Caching-Header, nie mit `sync-collection`; es wird kein Sync-Token gespeichert (ein altes `sync/1` wird mit null überschrieben), die ctag-Abkürzung gilt für Abonnements nicht; Kosten: ein `calendar-query` je Abonnement und Abgleich. Eine abgeschnittene oder zu große Liste lässt die gespeicherten Termine stehen und macht den Lauf `PARTIAL`. Schutz vor leerer Liste (`0bcf45b`, `0ca224e`): Die Termine eines Abonnements werden nach einer leeren Liste erst entfernt, wenn eine zweite leere Liste mindestens 10 Minuten nach der ersten kommt (`SyncPolicy.EMPTY_LISTING_MIN_SPAN`). Änderungsbenachrichtigungen gibt es nur für Kalender der Art `SHARED` (auch Gruppenfreigaben); Abonnements melden nie, und `CalendarRepository.setNotifyChanges` lehnt `OWN` und `SUBSCRIPTION` ab. Letzter Lauf nach `0bcf45b`: 24 OK, b15 übersprungen, Aufräumen OK, Aufzeichnungen sauber (0 Treffer für Host, Konten und Abo-Adresse), kein 429; b14: 58 Objekte aufgelistet, 58 Termine gelesen. Die Aufzeichnungen des ersten Laufs sind ebenfalls sauber (0 Treffer für Host, Konten und Abo-Adresse). Höchstens 1 bis 2 Läufe je Stunde (429) |
| 18. Rückmeldung zur App (09.12.2026) | Der Projektinhaber hat die App angesehen; umgesetzt in 17 Commits (`d569aa4` bis `b47d778`, siehe `docs/architektur.md` 15.3), jeweils mit Tests und Durchsicht, Befunde behoben; Review abgeschlossen auch für `1399efa` und `eb1721d` (kein Blocker; der eine wichtige Befund, der zugängliche Name des Zurücksetzen-Knopfs muss die sichtbare Beschriftung enthalten, WCAG 2.5.3, und die kleinen Befunde sind in `b47d778` behoben: Knopf behält "Zurücksetzen" als Namen, "Ursprüngliche Farbe wiederherstellen" als Klick-Beschreibung; Drehkreis an der ersten Titelzeile ausgerichtet und mit Fortschrittssemantik; Speicher-Job erst nach dem Ablegen gestartet; eine wartende Änderung für einen gelöschten Kalender verwirft ihre Farbe; 2 neue Tests). (1) Navigation: Seitenleiste > Profil > Zurück führt direkt zum Kalender (AN-18). (2) Kalenderfarbe (inzwischen durch Zeile 19 ersetzt): Schalter "Farbe auch auf dem Server ändern" in den Kalender-Einstellungen (bei jedem Öffnen an, nicht gespeichert), offline bleibt die Farbe auf dem Gerät, "Zurücksetzen" als kleiner Textknopf. (3) Zeile der Seitenleiste [Farbpunkt][Name][Stift][Schalter], Tippen auf die Zeile schaltet die Sichtbarkeit, der Stift öffnet die Kalender-Einstellungen, Farb-Sheet und Glocke entfernt. (4) Material-Ripple statt grauer Zustandsfläche (`klickdummy/DESIGN.md` Leitsatz 4 und 12.5; der HTML-Dummy ist nicht nachgezogen). (5) Weniger Text: rund 21 Hinweise entfernt (u. a. "Tippen zum Anlegen" samt `draftHintDone`, GE-02), rund 60 Texte gekürzt, "Sync" statt "Abgleich", "Version" statt "Fassung". (6) Fehlerbehebung: Aufrufe der API-Stufe 34 (`LocalDate.ofInstant`, `LocalDate.EPOCH`) hätten auf Android 13 abgestürzt, ersetzt; `ApiLevelRulesTest`, JVM-Module mit `-Xjdk-release=17`. Tests 3384, 0 fehlgeschlagen. Screenshots der Debug-Galerie auf `nck_api36` ohne Layoutprobleme, das Ripple ist im Emulator nicht aufnehmbar. Lint (zuletzt vor `4a20f41` gelaufen, danach nicht erneut): 0 Fehler NewApi; bestehende: 3 in `:app` (Maskierung in `local.properties`, Übersetzung der Debug-Galerie, `exported` im Debug-Manifest) und 4 falsche MissingPermission-Meldungen in `:platform`. Das Schema ist unverändert |
| 19. Kalenderfarbe ist immer die Serverfarbe (09.12.2026) | Entscheidung des Projektinhabers: Es gibt keine reine Geräte-Farbe mehr (der Schalter "Farbe auch auf dem Server ändern" und "Zurücksetzen" aus Zeile 18 sind entfernt). Jede Wahl geht an den Server; ist er nicht erreichbar, bleibt die Farbe und der Dialog aus KA-06 erscheint. Systemkalender (eigene Kalender ohne Schreibrechte, z. B. Geburtstage) haben keinen Farbabschnitt; geteilte Kalender (Nutzer- und Gruppenfreigaben, auch nur lesend) und Abonnements können die Farbe ändern, bei Freigaben je Nutzer. Neuer Kreis "Eigene Farbe" mit Dialog (Vorschau, Regler Farbton, Sättigung, Helligkeit, Hex-Feld), auch in "Neuer Kalender" und "Abonnement hinzufügen". Textfarbe auf Terminen mindestens 4,5 zu 1 für jede Farbe, helle Farben mit dünner Kontur. Geräte-Farben aus älteren Ständen werden ignoriert; die Spalte `color_override` bleibt (Schema eingefroren), wird nie gelesen, keine Schemaänderung. Servercheck (Läufe vom 09.12.2026): Farbe der Kopie bei Nutzer- und Gruppenfreigabe (b11, b12, b13) und bei einem Abonnement (b14) gesetzt und zurückgelesen, die Farbe des Besitzers bleibt, Entfernen der Eigenschaft stellt sie wieder her; a4: das Testkonto hat keine Systemkalender, ob `write-properties` dort fehlt, bleibt offen. 16 Commits (`54b2194` bis `92747ea`, siehe `docs/architektur.md` 15.4), alle durchgesehen, Befunde behoben. Tests 3406, 0 fehlgeschlagen. Emulator-Screenshots ohne Layoutprobleme, Lint: 0 NewApi |
| 20. CI und Veröffentlichung (GitHub Actions, 09.12.2026) | Gebaut und lokal geprüft; Stand 09.12.2026 abends: Schlüssel erzeugt, Fingerabdrücke festgelegt, GitHub eingerichtet und `development` gepusht; die Ergebnisse der ersten CI- und Dev-Läufe stehen auf der Actions-Seite von `LuluRobb/NC-Kalender` (öffentlich). Commits: `5250d60` (Build-Typ `dev`: Paket `.dev`, Name "NC Kalender Dev", eigener Schlüssel über `NCK_DEV_*`, `versionName` `<Basis>-dev.N`, keine Update-Prüfung), `8396dba` (Lint-Korrekturen: `gallery_label`, `exported` im Debug-Manifest, `MissingPermission` in `AndroidConnectivityMonitor`), `adfc296` (Workflows `ci.yml`, `dev.yml`, `release.yml`, `pr-source.yml`, `check-release-version.sh`, SDK-Aktion, `dependabot.yml`), danach die Nachbesserungen nach der Sicherheitsdurchsicht (`f2fcc2e` Release-Lauf aktualisiert ein vorhandenes Release statt es zu löschen und setzt "Latest" nur für die höchste Version, `4cffc4d` Fehler von `gh` in den Schleifen, `c4cadd4` Checkout ohne Token, Schlüsseldatei 0600, Fingerabdruck als erster Schritt, Build-Tools aus der SDK-Aktion) und die Dokumentation (`docs/architektur.md` 2.7 und 2.9). Lokal grün: YAML und Shell-Syntax aller Workflows, `:app:lintDebug` und `:platform:lintDebug` (nur `PropertyEscape` für `local.properties`, das gibt es in der CI nicht), `assembleDebug`, `assembleRelease`, `assembleDev`, `compileDebugAndroidTestKotlin`, Gesamtlauf `test`: **3411 Tests, 0 fehlgeschlagen, 0 übersprungen** (Angabe des Orchestrators; beim Lauf direkt nach den CI-Änderungen waren es 3406). `serverCheck` läuft nie in der CI. **Erledigt am 09.12.2026:** (1) Schlüssel für dev und release erzeugt (PKCS12, Aliase `nc-kalender-dev` und `nc-kalender`, Ordner `%USERPROFILE%\.nck-signing\`) und die öffentlichen SHA-256-Fingerabdrücke in `DEV_CERT_SHA256` (`dev.yml`) und `RELEASE_CERT_SHA256` (`release.yml`) festgelegt; **offen für den Projektinhaber: `release.jks` und `release-password.txt` offline sichern**. Die folgenden Punkte (2) bis (6) wurden per `gh` angelegt (Umgebungen mit Geheimnissen und Branch-Regeln, Actions-Einstellungen, Regelsätze für `development` und `main`, Dependabot-Warnungen); der Regelsatz für `main` verlangt einen Pull Request und die Prüfungen "PR source", "Test", "Lint", "Assemble"; `main` wurde auf dem Wurzel-Commit ohne Workflows angelegt, damit kein Release entsteht, bevor der Inhaber den ersten Pull Request `development` nach `main` selbst zusammenführt (das veröffentlicht `v0.1.0`; Umgebung `release` verlangt dafür die Freigabe des Inhabers). Ursprüngliche Aufgabenliste: (2) Umgebungen anlegen: `dev` (Geheimnisse `NCK_DEV_KEYSTORE_BASE64`, `NCK_DEV_KEYSTORE_PASSWORD`, Regel für Deployment-Branches: nur `development`) und `release` (`NCK_KEYSTORE_BASE64`, `NCK_KEYSTORE_PASSWORD`, nur `main`, dazu ein erforderlicher Prüfer); (3) Einstellungen, Actions: Standard-Token nur lesend, für Pull Requests aus Forks "Require approval for all outside collaborators"; (4) Regelsätze: `main` nur über Pull Request aus `development` mit den Prüfungen "PR source", "Test", "Lint" und "Assemble", kein direkter Push; für `development` optional dieselben CI-Prüfungen; (5) Dependency Graph, Dependabot-Warnungen und Dependabot-Updates für GitHub Actions einschalten; (6) Erst dann `development` pushen (erzeugt das Pre-Release `dev`), dann Pull Request nach `main`. Einzelheiten und Namen: `docs/architektur.md` 2.9 |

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

**Kernentscheidungen des Architekturplans** (`docs/architektur.md` Abschnitt 1, dort mit Gründen):

- Build: Gradle 9.9.1, AGP 9.5.3, Kotlin 2.4.21, compileSdk 37, targetSdk 36, minSdk 33, Compose BOM 2026.09.00; installiertes JDK 17, keine Toolchain. Abhängigkeiten nur von Maven Central und Google Maven.
- 8 Module: `:model`, `:ical`, `:remote`, `:store`, `:core`, `:viewlogic` (rein Kotlin, JVM-testbar), `:platform` (Android-Bibliothek), `:app`.
- Datenbank: SQLite über SQLDelight 2.4.1 in `:store` (läuft auf der JVM gegen echtes SQLite). Pro Termin der unveränderte iCalendar-Text plus abgeleitete Spalten, Vorkommen für ein gleitendes Fenster vorberechnet.
- iCalendar: eigener verlustfreier Textbaum in `:ical` plus dmfs lib-recur 0.17.1 für Wiederholungen (nicht ical4j); Änderungen zeilengenau (TE-13).
- HTTP: OkHttp 5.5.1 mit eigenem schlanken CalDAV-Client in `:remote`, getestet mit `MockWebServer`.
- Sync: erst hochladen, dann herunterladen; `sync-collection` mit Rückfall auf ETag-Liste; `If-Match`/`If-None-Match` bei jedem Schreiben; Fehler je Objekt blockieren den Rest; Konflikte überschreiben nie.
- Zugangsdaten im eigenen Keystore-Speicher (AES-GCM), Hintergrund per WorkManager 2.12.0. Erinnerungen nur aus den VALARMs des Termins, `USE_EXACT_ALARM`, immer nur der nächste Alarm beim System.
- Oberfläche wie KeyPass (Model/Route/Screen, ein ViewModel, keine Navigations- und keine DI-Bibliothek), eigene Wischerkennung und eine Gesten-Zustandsmaschine in `:viewlogic`, Unschärfe mit Haze 2.2.0 hinter einer Komponente mit deckendem Rückfall.
- Update-Prüfung über GitHub-API `releases/latest`, Repository einstellbar (leer = aus); eigene Lizenzliste statt AboutLibraries; kein Logging.
- Ablauf: ein Arbeitsbaum, jeder Gradle-Aufruf über `tools/gradle-locked.sh`, Gradle, Emulator und Harness nie gleichzeitig; Teilen und Activity (AP-11) ist auf Stufe 2 zurückgestellt.

**Was es pro Modul gibt (Stand nach der Server-Prüfung am 09.12.2026. Frischer Gesamtlauf `test` (nach `92747ea`): 3406 Tests, 0 fehlgeschlagen, 0 übersprungen, dazu 10 instrumentierte Tests der App und 37 Plattform-Gerätetests auf dem Emulator (Stand von Stufe 1). Die Zahlen unten sind je Modul aus diesem Lauf):**

| Modul | Inhalt | Tests |
|---|---|---|
| `:model` | gemeinsame Domänentypen, Modelltests je Paket | 48 |
| `:ical` | verlustfreier Textbaum mit Entfalten auf Byte-Ebene, Werte, Zeitzonen (Windows-Namen, `VTIMEZONE`), Wiederholungen mit Ausnahmen, Termine lesen und ändern, Serien teilen (Ausnahmen werden übernommen), Import-Aufteilung mit Versionsschutz | 481 |
| `:remote` | HTTP-Basis, Login Flow v2, App-Passwort-Widerruf, Wipe, Release-Abfrage, APK-Download (nur https und GitHub-Hosts), CalDAV-Client mit `sync-collection`, ETag-Regeln und Rechten, Schutz vor abgeschnittenen und überlangen Antworten, GET mit `Accept-Encoding: identity` und eigenes Entpacken von gzip | 357 |
| `:store` | SQLDelight-Schema, Abfragen, versionsgeschützte Schreiber | 106 |
| `:viewlogic` | Zeiträume, Spuren, Raster-Geometrie, Monat, Tagesliste, Farben, Gesten-Zustandsmaschinen | 299 |
| `:core` | Ports, Zeitquelle, Einstellungen, lokaler Speicher, Kalenderliste, Konto, Vorkommen im Zeitfenster und Abfragen, Sync-Engine mit Herunterladen, Hochladen und Konflikten (AP-13a, AP-13b), Termin-Dienst mit Rückgängig und Import (AP-15), Erinnerungsplanung und Update-Dienst (AP-16), Löschen ohne ETag über einen Multiget | 913 |
| `:platform` | Keystore-Speicher für das App-Passwort, Einstellungen, Datenbanktreiber, Netz und System (AP-17), Hintergrund-Sync, genaue Alarme, Erinnerungs-Benachrichtigungen, Update-Installer (AP-18), Fassade `NcPlatform` mit Startablauf, Neustart nach Abmelden und Wipe, Sync beim Öffnen (Verdrahtung, AP-26) | 199 |
| `:app` | UI-Grundgerüst (AP-06), Arbeitswoche und Woche mit Gesten (AP-19a, AP-19b), Monat und Tagesansicht mit Gesten (AP-20), Anmeldung und Berechtigungen (AP-21), Hauptansicht, Seitenleiste, Konfliktdialog (AP-22), Detail, Formular, Wiederholung (AP-23), Import und Aufrufe von außen (AP-24), Einstellungen (AP-25), Verdrahtung mit `NcPlatformAdapter` (AP-26), Debug-Galerie; `MainActivity` und `ExternalEventActivity` an den echten Diensten | 979 |
| `:servercheck` | Live-Prüfungen gegen einen echten Nextcloud-Testserver (a1 bis a6, b1 bis b17, b1b, `[cleanup]`), nur mit Konfigurationsdatei außerhalb des Repos; `gradlew test` führt nur die Offline-Tests aus (Konfiguration, Maskierung, Überspringen), Sanitizer für die Aufzeichnungen | 24 (Offline-Tests) |

Noch nicht vorhanden: GitHub-Repo (es wird auch keins angelegt, siehe Abschnitt 6), Release- und Dev-Schlüssel. Die App ist verdrahtet und startet auf dem Emulator bis zur Einrichtung. Die Bausteine für Abgleich, Schreiben, Freigaben und Activity sind am 09.12.2026 abends gegen einen Nextcloud-Testserver geprüft (Zeile 17); die Anmeldung mit Login Flow v2, der Widerruf des App-Passworts, Einladungen und alles auf dem Telefon sind nicht geprüft (Abschnitt 11, Liste "Was den echten Server oder ein Gerät braucht").

**Teststand nach der Server-Prüfung und den Durchsichten (09.12.2026, Gesamtlauf nach `92747ea`):** 3406 Tests, 0 fehlgeschlagen, 0 übersprungen (zuvor 3384 nach `b47d778`, 3349 nach `0ca224e`, 3337 nach `361b19e`, 3302 nach `25f8dcb`). Je Modul: `:app` 979, `:core` 913, `:ical` 481, `:model` 48, `:platform` 199, `:remote` 357, `:servercheck` 24 (Offline-Tests), `:store` 106, `:viewlogic` 299. Der veraltete Test im Endlauf von Stufe 2 (`EventModelTest`, erwartete `ChangeRejection`-Reihenfolge) ist behoben (Commit `bcb47fc`). Migrationstests (`MigrationEventColorTest`, `MigrationNotifyChangesTest`) grün, Schema unverändert. Frühere Zahlen in diesem Dokument (Stufe 1: 2967, Zwischenstände je Modul) sind überholt.

**Zu installierende APK:** `app/build/outputs/apk/debug/app-debug.apk` (versionName `0.1.0-dev`, versionCode 1, minSdk 33, targetSdk 36, 51,5 MB). Sie migriert Schema 1 auf 2 und behält Daten und Anmeldung. Sobald sie installiert ist, gilt `1.sqm` als eingefroren; spätere Änderungen kommen in `2.sqm` (Schema 3, mit Migrationstest). Die Server-Prüfung hat das Schema nicht geändert. Die Handprüfungen auf dem Telefon stehen in `docs/servertest-plan.md` Abschnitt 4.

## 2. Dateien

| Datei | Zweck |
|---|---|
| `ANFORDERUNGEN.md` | Anforderungen mit IDs, MUSS/SOLL/KANN. Abschnitt 18: Stufe 0 Prototyp, Stufe 1 MVP (MUSS), Stufe 2 (SOLL), später (KANN). Maßgeblich für Umfang und Reihenfolge |
| `docs/referenz-keypass-mobile.md` | Was von KeyPass Mobile übernommen wird: Stack mit Versionen, Module, Build, Signierung, CI, Tests, Prozessdokumente, Checkliste zum Aufsetzen |
| `klickdummy/index.html` | Klickdummy, eine einzige HTML-Datei ohne Abhängigkeiten. Emuliert das Handy am PC und zeigt **alle** Funktionen aller Stufen, ohne Stufen-Markierung |
| `klickdummy/DESIGN.md` | **Einzige gültige Designvorgabe** (Fassung 4). Abschnitt 12.4: übernommene Abweichungen und Änderungen nach der Abnahme. Stufen stehen dort als [S2] / [KANN] |
| `klickdummy/DESIGN-REFERENZ.md`, `klickdummy/DESIGN-LAYOUT.md` | **Überholt**, nur zur Nachvollziehbarkeit. Nicht als Vorgabe verwenden |
| `klickdummy/test/` | Test-Harness: Brave headless über CDP, Node, keine npm-Pakete. `README.md` = Bedienung, `BEFUNDE-v1.md` = die ersten 21 Befunde mit Status, `scenarios/` = Szenarien, `review/*.png` = Übersichtsbilder, `out/` = Ausgabe des letzten Laufs (wird bei jedem Lauf geleert) |
| `docs/architektur.md` | Architekturplan (Fassung 2, 09.12.2026): Entscheidungen, Build und Versionen, Module, Datenbank, iCalendar, Sync, Erinnerungen, Oberfläche, Teststrategie, Arbeitspakete AP-01 bis AP-27 (13.2), offene Punkte und Risiken (14). Verbindliche Grundlage für die Umsetzung |
| `docs/prototyp-ergebnisse.md` | Ergebnisse Stufe 0 (Schreibtischrecherche) mit Sicherheitsstufen belegt/abgeleitet/offen, Listen "Was den echten Server braucht" und "Was ein Gerät braucht"; Abschnitt "Code-Prototypen" wird mit den Arbeitspaketen gefüllt |
| `LICENSE` | GPLv3 |
| `tools/gradle-locked.sh` | Hilfsskript: serialisiert Gradle-Aufrufe (eine Sperre, ein Daemon). Jeder Gradle-Aufruf läuft darüber |
| `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/`, `gradlew`, `gradlew.bat` | Gradle-Wrapper 9.9.1, Versionskatalog, Build-Einstellungen (AP-01) |
| `model/` | `:model`, Kotlin-JVM: gemeinsame Datentypen (Kalender, Vorkommen, Terminfelder, Erinnerungen, Sync-Status, Einstellungswerte), keine Logik |
| `ical/` | `:ical`, Kotlin-JVM: verlustfreier iCalendar-Textbaum, Zeitzonen, Wiederholungen, Termine lesen und minimal ändern, VALARM, Import-Aufteilung |
| `remote/` | `:remote`, Kotlin-JVM: HTTP zu Nextcloud (CalDAV, Login Flow v2, OCS) und GitHub (Releases), Fehlerklassen |
| `store/` | `:store`, Kotlin-JVM: SQLDelight-Schema, Migrationen, Abfragen |
| `core/` | `:core`, Kotlin-JVM: Fachlogik ohne Android (Sync-Engine, Konflikte, Vorkommen, Erinnerungsplanung, Termin-Dienst, Import, Konto, Update-Prüfung), definiert die Ports für `:platform` |
| `viewlogic/` | `:viewlogic`, Kotlin-JVM: Logik der Kalenderansichten ohne Compose (Zeiträume, Geometrie, Spuren, Monatszeilen, Tagesliste, Kontrast, Gesten-Zustandsmaschinen) |
| `platform/` | `:platform`, Android-Bibliothek: Keystore, Einstellungen, WorkManager, AlarmManager, Benachrichtigungen, Installer, Fassade `NcPlatform` |
| `app/` | `:app`, Android-App `de.lulurobb.nckalender`: Bildschirme (Compose), Zustandshalter, Navigation, Theme, Manifest, Debug-Galerie |
| `servercheck/` | `:servercheck`, Kotlin-JVM, nur Tests: Live-Prüfungen gegen einen echten Nextcloud-Testserver mit Konfigurationsdatei außerhalb des Repos, Aufzeichnungen in `servercheck/recorded/` (git-ignoriert, nur bereinigt). Plan und Ergebnis: `docs/servertest-plan.md` |
| `docs/servertest-plan.md` | Servertest-Plan: Zugangsdaten, Aufruf, Prüfliste a1 bis b17, Ergebnis des Laufs vom 09.12.2026, Handprüfungen auf dem Telefon |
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
- **Entschieden in der Endkontrolle (AP-27, 09.12.2026):** Seitenleiste und Bottom-Sheets sind deckend, nur die obere und die untere Leiste bleiben durchscheinend (Abweichung von `DESIGN.md` 3.4, weil Terminfarben als Wolken durchschienen). Im Querformat ist die Inhaltsbreite auf 560 dp begrenzt. Deaktivierte Knöpfe sind grau statt verblasst. Benutzerdefinierte Erinnerungen zeigen ihren Auslöser ("3 Stunden 30 Minuten vorher", "10 Minuten nach Beginn", "15 Minuten vor Ende", "Am 12. Dez. 2026 um 08:00"); nur ohne bekannten Auslöser steht "Benutzerdefinierte Erinnerung".
- **Entschieden (nicht mehr offen):** Tagesliste als Vollbild-Liste, neutrale Zeilen mit Farbbalken, getönter Kreis als Auswahl im Monat (siehe Abschnitt 1).
- **Harness vollständig laufen lassen: erledigt am 09.12.2026** (83 Szenarien, 10 Kombinationen, 7074 Prüfungen, 0 fehlgeschlagen, Übersichtsbilder neu erzeugt, Zahlen in Abschnitt 1). **Ein Befund bleibt offen, nicht behoben:** Bei 360 px Breite (`klein`, hell und dunkel) meldet die Layout-Prüfung im Szenario `seitenpanel` einen schweren Befund `out-of-viewport` für die Tabelle in `details#gestDet` ("Gesten am PC") im Panel "Bedienhilfe": Die Tabelle ist 351 px breit und ragt von x = 20 bis 370,7 über das 360 px breite Fenster (die Zelle der Spalte 2 von 280,3 bis 370,7). Ursache: Die erste Spalte steht auf `white-space:nowrap` (`#panel td:first-child`), und die neue Zeile "Doppeltippen in Arbeitswoche und Woche" (und "Doppeltippen im Monat") ist so lang, dass die Tabelle breiter als die Schublade wird. Der Bereich ist im Normalfall eingeklappt (nur das Panel der Demo, nicht die App-Oberfläche), die Prüfung misst ihn trotzdem. Nicht behoben, weil `DESIGN.md` zum Panel nichts vorgibt und jede Änderung an `index.html` einen neuen vollen Lauf in 10 Kombinationen (etwa 2 Stunden) braucht. Möglicher Fix für den Projektinhaber oder die nächste Sitzung: in der Schublade (unter 881 px) `#panel td:first-child{white-space:normal}`, danach vollen Lauf wiederholen.
- Weitere Rückmeldungen des Projektinhabers zum Dummy stehen noch aus. Produkt- oder UX-Fragen, die die Nachtsitzung selbst aufwirft (Annahme gesetzt, weitergearbeitet), werden hier mit der Annahme ergänzt.
- **Offene Produkt- und UX-Fragen aus der Nachtsitzung** (Format "Frage - Annahme"; umgesetzt wird die Annahme; Nummern = `docs/architektur.md` 14.1):
  - **Commit-Identität:** Die lokale Commit-Identität des Repositories (Name und E-Mail) ist auf dieselben Werte wie in der Historie von KeyPass Mobile gesetzt, weil die globale git-Identität dieses Rechners eine Firmenadresse ist, die nicht in ein späteres öffentliches Repository gehört. Ist diese Identität richtig? - Annahme: ja.
  - **Layout-Befund im Panel "Bedienhilfe":** Soll die zu breite Tabelle "Gesten am PC" bei 360 px behoben werden (Vorschlag `#panel td:first-child{white-space:normal}` unter 881 px, danach voller Harness-Lauf von ca. 2 Stunden)? - Annahme: nein, bleibt offen, es ist nur das Panel der Demo und nicht die App-Oberfläche.
  - **Update-Prüfung (UP-01):** braucht den Namen des öffentlichen GitHub-Repositories, das es noch nicht gibt. - Annahme: Repository über eine Gradle-Eigenschaft einstellbar, bis dahin meldet die Update-Prüfung "nicht eingerichtet".
  - **Entwicklerverifizierung von Google ab 2027 (Nr. 18):** Betrifft Installationen außerhalb des Play Store, Paketnamen registrieren? (`docs/prototyp-ergebnisse.md` 9.2) - keine Annahme möglich, Entscheidung des Projektinhabers vor der ersten Veröffentlichung, Architektur unberührt.
  - Nr. 1, KA-07: Soll die Überschrift "Gruppen" im MVP entfallen (Gruppenfreigaben sind beim Empfänger nicht von Einzelfreigaben zu unterscheiden)? - Annahme: ja, alle Freigaben unter "Geteilt"; das Modell führt `ShareKind` für später.
  - Nr. 2, ER-07: Reicht die Zeile "Genaue Alarme: Erlaubt" (mit `USE_EXACT_ALARM` gibt es keinen Schalter), ein Hinweis auf Samsungs "Nie schlafende Apps"? - Annahme: Zeile mit "Erlaubt", "Öffnen" nur wenn `canScheduleExactAlarms()` `false` liefert, kein Samsung-Hinweis im MVP.
  - Nr. 3, KA-03: Soll die Kalenderfarbe auch im Webkalender gelten? - Entschieden am 09.12.2026: Die Kalenderfarbe ist immer die Serverfarbe, es gibt keine Geräte-Farbe mehr (bei Freigaben je Nutzer, auch bei nur lesenden; Systemkalender ohne Schreibrechte haben keinen Farbabschnitt).
  - Nr. 4: Was geschieht mit Änderungen, die der Server endgültig ablehnt? - Annahme: nichts wird still verworfen; einmalige Meldung mit Anzahl, Sync-Details zeigen sie ("Erneut versuchen", "Server-Fassung übernehmen"), der Rest synchronisiert weiter.
  - Nr. 5, GE-03: App geht in den Hintergrund, während ein Serientermin per Geste geändert ist? - Annahme: Einzeltermine werden gespeichert; bei Serien bleibt die Änderung erhalten und die Serienfrage (WH-05) erscheint bei der Rückkehr, bei Prozessende ist sie verloren.
  - Nr. 6: "Rückgängig" nach schon hochgeladener Änderung? - Annahme: funktioniert, solange die Snackbar sichtbar ist (als neue Änderung).
  - Nr. 7, TN-04: Einladungen als Teilnehmer, nicht Organisator, im MVP bearbeitbar? - Annahme: nein, nur lesbar, Antworten kommt mit Stufe 2.
  - Nr. 8, IM-04: Gleicher Termin (UID) in mehreren Kalendern, welche Kopie wird aktualisiert? - Annahme: die im Import-Bildschirm gewählte, sonst die erste beschreibbare, sonst neu im gewählten Kalender.
  - Nr. 9, ER-03: Verpasste Erinnerungen nachholen? - Annahme: ja, solange der Termin noch nicht vorbei ist, ohne Kennzeichen "verspätet".
  - Nr. 10, KO-04: Remote-Wipe des Admins befolgen, anderer Nutzer bei erneuter Anmeldung? - Annahme: Wipe wird befolgt (auch mit wartenden Änderungen), anderer Nutzer wird abgelehnt mit Hinweis auf Abmelden.
  - Nr. 11: E-Mail-Erinnerungen und andere Arten aus anderen Programmen? - Annahme: bleiben erhalten, nicht im Formular, keine Benachrichtigung; nicht abbildbare als Chip "Benutzerdefinierte Erinnerung".
  - Nr. 12, KO-06: Welche Einstellungen bleiben nach dem Abmelden? - Annahme: Geräte-Einstellungen (Darstellung, Wochenbeginn, KW, Standarddauer, Standarderinnerungen, Sync-Intervall) bleiben, alles Kontobezogene wird gelöscht.
  - Nr. 13, WH-05: Tagesverschiebung "Alle Termine" bei Regeln, die das Formular nicht abbilden kann? - Annahme: wird dann nicht angeboten.
  - Nr. 14, ER-02/ER-11: Standarderinnerung für Termine aus "Zum Kalender hinzufügen" (IM-03) und Import? - Annahme: IM-03 ja (sichtbar, entfernbar), Import nein.
  - Nr. 15: Leisten im Energiesparmodus ohne Unschärfe? - Annahme: ja, deckend.
  - Nr. 16, SY-09: Anzahl wartender Änderungen auch online sofort zeigen? - Annahme: nur offline, nach 60 s Wartezeit oder nach gescheitertem Upload.
  - Nr. 17: Inhalt der Erinnerung auf dem Sperrbildschirm? - Annahme: folgt der Systemeinstellung für sensible Inhalte, öffentliche Fassung "Termin-Erinnerung".
  - (a) Nr. 19, "Heute" in der Arbeitswoche an einem Samstag oder Sonntag: Was ist dann der Zeitraum von heute? - Annahme: Die Montag-bis-Freitag-Woche der aktuellen Woche gilt als Zeitraum von heute.
  - (b) Nr. 20, letzter Tag eines mehrtägigen Termins, der genau um Mitternacht endet: Wie zeigt ihn die Tagesliste? - Annahme: Die Liste zeigt "24:00" über "Ende".
  - (c) Hinweis zum Ablauf: Ein Paket wird committet, sobald seine eigenen Tests grün sind. Die unabhängige Durchsicht folgt danach, ihre Korrekturen kommen als eigener Commit. Grund: Sonst würde jedes Paket das nächste für die Dauer seiner Durchsicht blockieren. Die Commits einzelner Pakete enthalten deshalb Stand vor der Durchsicht, die Korrekturen stehen im Folge-Commit.
  - (d) Die Tests des Netzwerkmoduls erzeugen ein Wegwerf-TLS-Zertifikat im Speicher (Bibliothek `okhttp-tls`, nur Test). Es gibt keinen Signaturschlüssel, nichts wird auf die Platte geschrieben.
  - (e) Das Sperrskript `tools/gradle-locked.sh` darf nie mit `--stop` aufgerufen werden: Es würde jeden Gradle-Daemon dieser Version auf dem Rechner beenden, auch die anderer Projekte. Der Daemon endet durch seine Leerlaufzeit. In PowerShell löst `bash` auf den WSL-Starter auf, deshalb Git Bash verwenden. Offen: Das Skript ist noch gegen eine Race-Bedingung bei einer verwaisten Sperre zu härten.
  - (f) Serveradresse als IPv6-Literal: wird akzeptiert (Nr. 21 in `docs/architektur.md` 14.1).
  - Erneute Anmeldung verlassen (KO-04): Darf man sie verlassen? - Annahme: Zurück verlässt sie zur Hauptansicht, der Hinweis "Anmeldung abgelehnt" bleibt als Weg zurück. Erneute Anmeldung ist nur möglich, solange das Konto ungültig ist.
  - Neustart nach Abmelden: Annahme: Nach Abmelden oder Fern-Wipe startet die App ihren Prozess neu (technisch nötig, sichtbar als kurzer Neustart).
  - Abbrechen der Anmeldung nach der Freigabe im Browser (KO-06): Was geschieht mit dem neuen App-Passwort? - Annahme: Es wird wieder widerrufen. Scheitert beim Abmelden der Widerruf, wird trotzdem abgemeldet und einmal darauf hingewiesen, dass das Gerät in den Nextcloud-Sicherheitseinstellungen noch steht.
  - Bestätigung eines Fern-Wipes an den Server: Wiederholen? - Annahme: "best effort", kein erneuter Versuch, wenn die Anmeldedaten schon gelöscht sind.
  - App-Passwort vorübergehend nicht lesbar (Keystore direkt nach dem Start): Abmelden? - Annahme: Nein, die App versucht es später wieder und meldet nichts als "abgemeldet".
  - Abgesagte Termine: Anzeigen und erinnern? - Annahme: Termine mit `STATUS:CANCELLED` werden nicht angezeigt und erinnern nicht. Eine anderswo bereits bestätigte Erinnerung (ACKNOWLEDGED) erscheint nicht noch einmal.
  - Serie teilen "dieser und alle folgenden" (WH-05): Was geschieht mit Ausnahmen nach dem Teilungspunkt? - Annahme: Ausgelassene und geänderte Termine werden in die neue Serie übernommen. Der Nextcloud-Webkalender verwirft sie, die App weicht hier bewusst ab, weil sonst Daten verloren gingen.
  - Wiederholung auf "Nie" stellen: Annahme: Das entfernt auch alle geänderten Einzeltermine der Serie. Das Formular soll davor warnen (kommt mit dem Formular, AP-23b).
  - Erster Termin einer Serie: "dieser und alle folgenden" und "alle" sind dort gleichwertig. Annahme: Beide werden angeboten. Frage: Soll eine davon ausgeblendet werden?
  - Import (IM-04): Ältere Fassung, gleiche Fassung, andere Methoden? - Annahme: Eine ältere Fassung (niedrigere SEQUENCE) überschreibt einen vorhandenen Termin nicht. Bei gleicher Fassung bleibt die eigene Zusage oder Absage erhalten. Dateien mit METHOD REPLY, COUNTER, DECLINECOUNTER, REFRESH oder CANCEL werden nicht importiert (eine Absage-Mail löscht im MVP keinen Termin).
  - SEQUENCE: Annahme: Sie wird auch bei Änderung von Ort oder Status erhöht (Teilnehmer werden informiert).
  - "Fünfter Wochentag im Monat" (z. B. der 5. Montag): Annahme: gilt als nicht im Formular darstellbar und bleibt unverändert.
  - Kontrast: Annahme: DESIGN 1.6 "Text mindestens WCAG AA" geht vor einzelnen Tokenwerten. Akzenttext auf getönten Flächen (gewähltes Segment, gewählter Chip, tonaler Button) ist etwas dunkler als `--accent`, der Warnhinweis im dunklen Design hat dunkle statt weiße Schrift.
  - Termintexte in den Wochenansichten: Annahme: Sie folgen den Regeln des Klickdummys (CSS) und nicht der Prosa in `DESIGN.md`, wo beide abweichen.
  - Prozess-Neustart durch Android: Annahme: Gewählter Tab und Kalenderansicht werden wiederhergestellt, geöffnete Unterbildschirme nicht.
  - Snackbar mit "Rückgängig": Annahme: Sie pausiert, solange die App im Hintergrund ist, und bleibt mit Bedienungshilfen so lange stehen, wie Android es empfiehlt.
  - Netz: Was heißt "online"? - Annahme: jede Verbindung mit Internetfähigkeit, auch ohne Prüfung durch Android (für einen Server nur im Heimnetz nötig).
  - Transparenz (DA-01, `DESIGN.md` 3.4): Welche Deckkraft für Seitenleiste und Sheets? - Annahme: ohne Sättigungsverstärkung 94 % / 92 % deckend statt 90 % / 88 %, weil sonst farbige Wolken der Termine durchschienen. Abweichung von `DESIGN.md`.
  - Termintexte in der Woche: Ab welcher Blockbreite steht die Uhrzeit? - Annahme: ab 44 dp (`DESIGN.md` 5.3) statt erst ab 63 dp wie im Dummy, einzeilig mit "...". Kein Umbruch mitten im Wort.
  - Wie weit reichen die Ansichten? - Annahme: zehn Jahre zurück und zehn Jahre voraus (Grenze der vorberechneten Termine).
  - Serien, die zu viele Termine erzeugen (z. B. stündlich): Annahme: Sie werden als "unvollständig" markiert, die Detailansicht soll darauf hinweisen.
  - Drehen des Geräts bei Auswahl oder Entwurf: Annahme: Es beendet weder Auswahl noch Entwurf. Der blasse Platzhalter bleibt bis zum Speichern an der alten Stelle. Menü und Plus-Button warten, bis die Serienfrage beantwortet ist.
  - Monat: Annahme: Tippen auf einen blassen Tag des Nachbarmonats wählt ihn aus, ohne den Monat zu wechseln. "Heute" wählt im Monat heute aus, wenn heute schon sichtbar ist. Im Querformat zeigen zu niedrige Zeilen nur "+N".
  - Verlust der Schreibrechte, verschwundene Kalender, nicht lesbare Termine: Annahme: Neue, noch nie hochgeladene Termine werden nicht gelöscht, sondern als "abgewiesen" behalten. Ein verschwundener Kalender wird frühestens nach 24 Stunden lokal entfernt. Nicht lesbare Termine vom Server erscheinen als Hinweis in den Sync-Details.
  - Rückgängig (Präzisierung zu Nr. 6): Annahme: 10 Sekunden möglich und nur, solange der Termin unverändert ist. Teilen einer Serie und Verschieben in einen anderen Kalender gehen erst, wenn ein Konflikt gelöst ist.
  - Import: Annahme: Ältere Fassungen werden nicht übernommen und in der Vorschau gezählt. Frage: Sollen Import und Kalenderwechsel eigener Termine mit Teilnehmern die Benachrichtigung durch den Server unterdrücken (`x-nc-scheduling`)? - Annahme: nein, nur bei fremden Einladungen.
  - Importierte fremde Einladungen: Annahme: Sie bleiben im MVP nur lesbar (entfernen im Webkalender). Frage: Soll das so bleiben?
  - Erinnerungen: Annahme: Termine, die das Handy erst nach der Erinnerungszeit erfährt (z. B. offline), erinnern noch, solange sie laufen, wenn sie vor der Erinnerungszeit angelegt wurden (CREATED, DTSTAMP, LAST-MODIFIED). Geänderte Einzeltermine einer Serie ohne eigene Erinnerung erben die Erinnerung der Serie nicht (RFC). Frage: Ist das Erben doch gewünscht? Verpasste Erinnerungen bei Terminen ohne Dauer werden bis 30 Minuten danach noch gezeigt. Höchstens 10 Erinnerungen einzeln, der Rest als eine Sammelmeldung. Erinnerungen vibrieren.
  - Updates: Annahme: Vor der Installation prüft die App Paket, höhere Versionsnummer und gleiche Signatur. Ist die App beim Download im Hintergrund, kommt die Bestätigung als Benachrichtigung "Update bereit". Eine gefundene neue Version bleibt über einen Neustart sichtbar.
  - Abmelden und Fern-Wipe: Annahme: Beide starten den App-Prozess neu (wie schon oben unter "Neustart nach Abmelden").
  - **Annahmen der Verdrahtung und der Oberfläche (AP-21 bis AP-26, 09.12.2026):**
  - Abmelden-Dialog (KO-06, 7.11): Soll er auch bei 0 wartenden Änderungen erscheinen? - Annahme: ja, er erscheint immer (Abweichung von 7.11, dort nur bei Anzahl größer 0), damit Abmelden nie versehentlich geschieht.
  - "Server-Fassung übernehmen" bei einem abgewiesenen Termin, den der Server nie kannte: Annahme: Der Termin wird lokal entfernt, der Dialog sagt das vorher ausdrücklich.
  - Abgewiesene Termine: Zeigen die Zeilen den HTTP-Grund? - Annahme: nein, nur eine verständliche Beschreibung ohne HTTP-Code.
  - Anmeldeprüfung nach der Freigabe im Browser: Was bewirkt Zurück? - Annahme: nichts, solange die Prüfung läuft.
  - Erneute Anmeldung mit geändertem Servernamen: Annahme: Es gibt nur "Später", keine Anmeldung an einem anderen Server (KO-01); anderer Server heißt Abmelden und neu einrichten.
  - Berechtigungen (ER-07): Annahme: Die Systemeinstellung öffnet sich erst beim Tippen, nachdem der Nutzer die Abfrage einmal abgelehnt hat (vorher fragt Android selbst).
  - Ausgeblendete Kalender als Ziel (TE-16, IM-02, Kalenderwechsel): Dürfen ausgeblendete Kalender als Ziel für neue Termine, Kalenderwechsel und Importe angeboten werden? - Annahme: nein, sie werden nicht angeboten (so auch TE-15).
  - Formular: Annahme: Speichern ohne Änderung schließt nur das Formular, es wird nichts geschrieben und nichts hochgeladen.
  - Formular: Annahme: Das Umschalten auf ganztägig (und zurück) rechnet die Erinnerungen um (ES-05 nach ES-06 und umgekehrt), statt sie zu behalten oder zu löschen.
  - Einladungen: Annahme: Die Detailansicht nennt den Organisator einer Einladung (Commit d34210f).
  - Anzahl bei Wiederholungen: Annahme: Der Zähler hat Plus und Minus mit Wiederholen bei langem Drücken.
  - Geöffnetes Formular bei Prozessende durch Android: Annahme: Es geht verloren (nur Tab und Kalenderansicht werden wiederhergestellt, siehe oben).
  - Aufrufe anderer Apps ("Mit NC Kalender öffnen", "Zum Kalender hinzufügen"): Annahme: Sie warten auf den Start der App, laufen auch während einer erneuten Anmeldung weiter und werden ohne Konto mit einem Hinweis abgewiesen; der Aufruf wird nicht gemerkt, man ruft nach der Einrichtung erneut auf.
  - `file://`-Adressen beim Import: Annahme: nicht unterstützt, nur `content`-Adressen (Commit 762c337: kein `file`-Schema mehr).
  - Import-Snackbar: Annahme: Sie nennt, wie viele ältere Fassungen übersprungen wurden.
  - Sync beim Start der App (7.9): Annahme: nur wenn der letzte Versuch älter als 5 Minuten ist oder Änderungen warten, damit schnelles Wechseln zwischen Apps keinen Abgleich auslöst.
  - Datenbank, die sich nicht öffnen lässt: Annahme: Die App zeigt einen Fehlerbildschirm mit "Erneut versuchen".

- **Offen nach der Server-Prüfung (Stand 09.12.2026 spätabends):**
  - **Beantwortet: Abo-Termine aus dem Server-Zwischenspeicher.** Der Server füllt den Zwischenspeicher (Probe: 57 Termine sofort; Endlauf: 58 Objekte aufgelistet, 58 Termine über den App-Weg gelesen). Der Modus der Hintergrundjobs des Testservers (AJAX oder Webcron) war nicht die Ursache der früheren "0 Termine", sondern: `sync-collection` liefert für Abonnements keine Objekte, weil Nextcloud dafür kein Änderungsprotokoll führt. Die App liest Abonnements jetzt über `calendar-query` (ETag-Liste) und `multiget` (Commit `c005168`).
  - **Einladungen und Planung (b15, TN-01, TN-03):** nicht geprüft; die Testkonten haben keine Mailadresse und `allowScheduling` stand auf `false`.
  - **Widerruf des App-Passworts (KO-03, KO-04, KO-06, "Server Nr. 3"):** nicht Teil des Servercheck; Handprüfung Nr. 14 und 15 im Servertest-Plan.
  - **Handprüfungen auf dem Telefon (27 Punkte, Stufe 1 und Stufe 2):** noch nicht gelaufen, Liste in `docs/servertest-plan.md` Abschnitt 4. Neu aus der Rückmeldung (Nr. 24 bis 27): Ripple auf Knöpfen und Farbkreisen, Zeile der Seitenleiste mit TalkBack, Kalenderfarbe (Palette, "Eigene Farbe", offline, geteilte Kalender, Abonnement, Systemkalender), Profil > Zurück landet im Kalender.
  - **Durchsichten (Abonnements):** `c005168`, `f215479` und `0bcf45b` durchgesehen, in Ordnung, kein Blocker; `0ca224e` ebenfalls (freigegeben, kein Blocker); Review abgeschlossen.
  - **Durchsichten:** Review abgeschlossen für alle Korrekturen seit `7dc0962` bis `361b19e`, ohne Blocker; die Befunde sind in `6cc3947`, `98d1d7b`, `b9c193a`, `e111cea`, `397c004`, `e09b6ac`, `0a814cd`, `97a9804` behoben, auch die letzte kleine Nachbesserung `361b19e` (Kalenderliste: erneut gelisteter Kalender beginnt die 24 Stunden neu) ist freigegeben (Review abgeschlossen).
  - **Servercheck mehrfach gelaufen (09.12.2026):** letzter Lauf nach `0bcf45b`: 24 OK, b15 übersprungen (`allowScheduling` nicht gesetzt), Aufräumen OK, kein 429, Aufzeichnungen sauber; b4 mit dem neuen gzip- und Leseablauf in Ordnung; b14: 58 Objekte aufgelistet, 58 Termine gelesen. Vor der nächsten serverrelevanten Änderung erneut laufen lassen, höchstens 1 bis 2 Läufe je Stunde.
  - **Bekannte Einschränkungen (akzeptiert, nicht behoben):**
    - Ein Verbindungsabbruch mitten im Body einer Antwort mit `Content-Length` wird als `Protocol(MALFORMED_EXCHANGE)` eingestuft und zählt einen Versuch (auf einem wackeligen Netz nach 5 Versuchen `REJECTED`; schon vorher so).
    - Ein Server, der nie einen brauchbaren ETag liefert (nicht Nextcloud), lässt ein gespeichertes Objekt nach 5 Läufen `REJECTED` werden, obwohl die Daten gespeichert sind.
    - Ein deterministisch nicht lesbares Objekt blockiert die Warteschlange dahinter 4 Läufe lang, bevor es `REJECTED` wird (Entwurf).
    - `STATUS_UNREADABLE` (502) wird nur gespeichert, nicht angezeigt.
    - Ein Grabstein ohne ETag kann über den Download im selben Lauf zum `CONFLICT` werden (schon vorher so).
    - Wird der einzige Kalender des Nutzers am Server gelöscht, bleibt die leere Kalenderzeile lokal stehen, weil die Liste leer ist (schon vorher so).
    - `processPut` ohne lokalen Schnappschuss bleibt ohne Hinweis `PENDING` (Thema der Speicherschicht).
    - Gleiche Namen eigener und geteilter Kalender bleiben mehrdeutig (Entscheidung des Projektinhabers).
    - Ereignis-UIDs hinter der Aggregationsgrenze der Activity-API von Nextcloud fehlen (fail-open, clientseitig nicht behebbar).
    - Eine Abo-Liste, die stark schrumpft, aber nicht leer ist, wird sofort übernommen (kein Schutz gegen starkes Schrumpfen).
    - `share_kind` `GROUP` wird vom Listen-Abgleich nie geschrieben (alle geteilten Kalender stehen als `UNKNOWN`); nur informativ.
    - Die Markierung "leere Liste" liegt nur im Speicher; nach einem Neustart der App wartet das Entfernen ein weiteres 10-Minuten-Fenster.
    - Nach einer ersten leeren Abo-Liste und einer langen Reihe fehlgeschlagener Lesevorgänge entfernt eine spätere leere Liste die Termine schon bei einer einzigen Beobachtung (die Markierung hat kein Höchstalter; stimmig mit der 10-Minuten-Regel).
  - **Servercheck-Läufe begrenzen:** Der Testserver antwortet nach etwa 10 angelegten Kalendern oder Abos je Stunde mit 429, also höchstens 1 bis 2 Läufe je Stunde.
  - **Entschieden (Projektinhaber, 09.12.2026):** Gleiche Namen eigener und geteilter Kalender bleiben in Benachrichtigungen und Konfliktliste mehrdeutig (akzeptiert); die App entfernt nur den Anhang "(Besitzer)" (Commit `08dd3d1`), die Oberfläche zeigt "Geteilt von ...".
  - **Entschieden:** `SubscriptionPolicy.STRATEGY = SERVER_CACHE` ist bestätigt; `LIST_ONLY` ist nicht nötig. Abonnements melden keine Änderungen (nur Kalender der Art `SHARED`, auch Gruppenfreigaben).

- **Fragen an dich (offen, Stand 09.12.2026 abends; gesammelt, jeweils mit gesetzter Annahme):**
  - Ausgeblendete Kalender als Ziel für neue Termine, Kalenderwechsel und Importe verbieten - in Ordnung? (Annahme: ja, verboten.)
  - Sollen geänderte Einzeltermine einer Serie die Erinnerungen der Serie erben, wenn sie keine eigenen haben? (Annahme: nein, wie im RFC; siehe Punkt "Erinnerungen" oben.)
  - Sollen fremde Einladungen auch nach dem Import nur lesbar bleiben? (Annahme: ja, bis Stufe 2 mit TN-03; siehe oben.)
  - Soll `x-nc-scheduling` auch bei eigenen Terminen mit Teilnehmern gesetzt werden (Import, Kalenderwechsel), damit der Server keine Mails verschickt? (Annahme: nein, nur bei fremden Einladungen.)
  - Abmelden-Dialog auch bei 0 wartenden Änderungen zeigen? (Annahme: ja, immer.)
  - Stufe 2: Teilnehmer auch in geteilten Kalendern zulassen? (Annahme: nein, bis geprüft.)
  - Stufe 2: Änderungsbenachrichtigung (Schalter in den Kalender-Einstellungen, nicht mehr als Glocke in der Seitenleiste) auch für eigene Kalender, die mit anderen geteilt sind? (Annahme: nur für Kalender, die andere mit dir geteilt haben.)
  - Stufe 2: Einfache `http`-Abos wirklich ablehnen? (Annahme: ja, nur `https` und `webcal`.)
  - Stufe 2: Englische Begriffe prüfen: "Busy only", "Teal", Wochennummern "W". (Annahme: so stehen lassen.)
  - Stufe 2: Eine Serie als .ics mit allen Teilnehmern teilen, in Ordnung? (Annahme: ja.)
  - Neu nach der Server-Prüfung: Sollen die Testkonten eine Mailadresse bekommen und `allowScheduling=true` erlaubt werden, damit Einladungen (b15) geprüft werden können (der Server sendet dabei echte Mails)? (Annahme: nein, bis du es freigibst.)
  - Weiter offen aus der Nachtsitzung: Spuren bei drei überlappenden Terminen (oben), Kennzeichnung nur lesbarer Termine in der Tagesliste (oben), erster Termin einer Serie mit zwei gleichwertigen Optionen (oben), Entwicklerverifizierung von Google (oben), Layout-Befund im Panel "Bedienhilfe" (oben).

- **Annahmen von Stufe 2 (S2-1 bis S2-8, 09.12.2026; Format "Frage - Annahme"; umgesetzt wird die Annahme):**
  - Terminfarbe (TE-05): Welche Farbwerte? - Annahme: CSS3-Namen im `COLOR` des Termins, die App bildet sie auf ihre Palette ab (Palette-Zuordnung in `EventColors`), damit Nextcloud und andere Programme die Farbe lesen.
  - Sichtbarkeit (TE-06): Annahme: nur in eigenen Kalendern einstellbar, in fremden Kalendern nicht.
  - Duplizieren (TE-09): Annahme: auch aus nur lesbaren Terminen, die Kopie landet im Standardkalender.
  - Teilen als .ics (TE-10): Annahme: Die Datei enthält die Teilnehmer und die ganze Serie.
  - Suche (SU-01): Annahme: pro Termin-Objekt, auch alte Termine (nicht je Vorkommen einer Serie).
  - Widgets (WI-01 bis WI-04): Annahme: folgen dem Nachtmodus des Systems; ein Tippen auf das Widget bei offenem Formular wartet, bis das Formular geschlossen ist.
  - Kalender-Einstellungen (KA-08): Annahme: Farbe des Geräts plus eine optionale Serverfarbe.
  - Kalender löschen (KA-05): Annahme: Der Dialog erwähnt den Papierkorb im Webkalender.
  - Systemkalender (Geburtstage, von Apps erzeugte): Annahme: nicht verwaltbar (kein Umbenennen, Löschen oder Teilen).
  - Kalender-Aktionen (KA-04 bis KA-06): Annahme: warten höchstens 10 Sekunden auf einen laufenden Abgleich (`SyncGate`), danach Hinweis.
  - Freigaben (FR-01, FR-02): Annahme: neue Freigaben sind nur lesend; bestehende Empfänger werden nie herabgestuft; andere Freigabearten werden nur lesend aufgelistet.
  - Abonnements (FR-04, FR-05): Annahme: nur `https` und `webcal`, keine Erinnerungen, Termine aus dem Server-Zwischenspeicher, Anzeige "Zuletzt aktualisiert". Nach der Server-Prüfung bestätigt: Der Server liefert die Termine, gelesen über `calendar-query` und `multiget` statt `sync-collection`; Abonnements melden keine Änderungen.
  - Teilnehmer (TN-01 bis TN-04): Annahme: nur bei eigenen Terminen in eigenen Kalendern (geteilte Kalender bleiben ausgeblendet, bis geprüft); Organisator ist die erste Adresse des Kontos; Antworten gelten für die ganze Serie.
  - Änderungsbenachrichtigungen (ER-08, ER-09): Annahme: nur für geteilte Kalender, Standard aus; mehr als 5 Änderungen je Kalender werden zu einer Sammelmeldung; eigene Änderungen werden am ETag-Echo und über die Activity-API erkannt (Feld `user` gleich der eigenen Benutzer-ID aus dem `current-user-principal`; vom Server abgeschnittene Sammeleinträge sind clientseitig nicht behebbar, die App meldet dann im Zweifel).
  - Englisch (DA-04): Annahme: folgt der Gerätesprache oder der Sprache für diese App; in Englisch folgt 12 oder 24 Stunden dem Gerät.

- **To-dos (vom Projektinhaber am 09.12.2026 nach dem ersten Blick auf das Gerät festgehalten, nicht jetzt umsetzen):**
  - **App-Icon entwerfen:** ein richtiges, ordentlich aussehendes Icon (adaptiv, mit Vorder- und Hintergrund und monochromer Variante für Android 13+), statt des bisherigen Platzhalters.
  - **Einstellungen benutzerfreundlich machen:** alle Einstellungsseiten gemeinsam durchgehen und aus Sicht eines Menschen ordnen und formulieren (was braucht man wirklich, wie heißt es verständlich, was gehört zusammen), nicht aus Sicht der Technik.
  - Erledigt am 09.12.2026: Serienfrage "Was soll geändert werden?" mit deutlich abgesetztem "Abbrechen" (Commit f9a583f).
  - Rückmeldung vom ersten Blick: Teilen, Kalenderverwaltung und Abos fehlen - das ist wie geplant Stufe 2 (`ANFORDERUNGEN.md` Abschnitt 18).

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

- **Kein Zugriff auf den Nextcloud-Server.** Alles läuft gegen Mocks, Dokumentation und Unit-Tests. Risikofragen, die den echten Server brauchen, bleiben offen und werden als offen dokumentiert (nicht raten, nicht als geklärt ausgeben). *Stand 09.12.2026 abends:* Für die Server-Prüfung von Stufe 2 stellte der Projektinhaber einen Nextcloud-Testserver mit zwei Testkonten bereit (Zugang nur über eine Datei außerhalb des Repos, `docs/servertest-plan.md`). Alles andere in diesem Abschnitt gilt unverändert; keine Serveradresse und keine Zugangsdaten im Repo.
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
- Testserver für die Server-Prüfung (seit 09.12.2026): Nextcloud 35.0.3 hinter einem Reverse-Proxy (openresty), zwei Testkonten, Zugang über App-Passwörter in einer Datei außerhalb des Repos. Er beantwortet höchstens etwa 10 angelegte Kalender oder Abos je Stunde (danach 429). Im Repo steht dazu nur "der Testserver".

Entwicklungsrechner (geprüft am 08.12.2026):

- JDK 17 (Microsoft-Build) unter `JAVA_HOME`, kein JDK 25. Android Studio ist installiert.
- Android SDK unter `C:\Users\rel\AppData\Local\Android\Sdk`: Plattformen android-36 und android-37.0, Build-Tools 36.0.0, cmdline-tools, Emulator, platform-tools. `adb` und `emulator` stehen nicht im PATH (mit vollem Pfad aufrufen).
- Gradle-Distributionen liegen schon im Benutzerprofil, u. a. 9.8.2 und 9.9.1. Der erste Build braucht Internet (Maven Central und Google Maven).
- git 2.56 ist installiert. Die GitHub-CLI `gh` ist nicht installiert.
- 31 GB Arbeitsspeicher, oft aber nur etwa 4 GB frei. Schwere Läufe (Gradle, Emulator, Brave-Harness) einzeln nacheinander starten und vorher den freien Speicher prüfen. Ein Harness-Lauf über mehrere Viewports wurde am 08.12.2026 wegen Speichermangel vom System beendet.
- Die vorhandenen AVDs gehören anderen Projekten: `kpm_api36`, `kpm_test_api36`, `xphone_*`. Nicht verwenden, nicht ändern.
- Eigenes AVD für NC Kalender: `nck_api36` (API 36, Google APIs, x86_64, Profil Pixel 8, 2048 MB), angelegt am 09.12.2026, noch nicht gestartet. Nur starten, wenn genug Arbeitsspeicher frei ist und kein Gradle-Lauf oder Harness läuft.
- Git: Das Repository im Projektordner hat eine eigene lokale Commit-Identität (Name und E-Mail wie in der Historie von KeyPass Mobile), nicht die globale Firmenidentität des Rechners. Nicht ändern, bevor die Frage in Abschnitt 5 beantwortet ist. Keine E-Mail-Adresse in Dokumente schreiben.
- Gradle immer über `tools/gradle-locked.sh` starten (serialisiert die Läufe). Nichts im Ordner `KeyPass Mobile` geändert.
- Neuer Rechner: In `local.properties` muss `sdk.dir` mit Schrägstrichen stehen (`C:/Users/<Name>/AppData/Local/Android/Sdk`); die Schreibweise mit maskierten Rückwärtsstrichen ließ Gradle scheitern.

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

## 9. Nachtsitzung 09.12.2026: Arbeitspakete

Quelle: `docs/architektur.md` 13.2 (dort mit Abhängigkeiten, Wellen und Einzelbeschreibung in 13.3). Diese Tabelle wird nach jedem Paket aktualisiert (Stand: 09.12.2026, abends, nach dem Commit 762c337 zur Verdrahtung). "Committet mit Korrekturen" heißt: Paket und die Korrekturen aus der unabhängigen Durchsicht sind committet (Abschnitt 5 (c)). "Korrekturen in Arbeit" heißt: Durchsicht abgeschlossen, Korrekturen noch nicht committet. AP-11 ist zurückgestellt (Stufe 2). Abschnitt 11 listet jede MUSS-Anforderung der Stufe 1 mit ihrem Stand.

| AP | Titel | Modul | Stand |
|---|---|---|---|
| 01 | Projektgerüst und Domänentypen | alle (Gerüst), `:model` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 02 | iCalendar-Textbaum und Werte (Prototyp Rundlauf) | `:ical` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (426 Tests im Modul zuletzt) |
| 03 | HTTP-Basis, Login Flow v2, OCS, GitHub (Prototyp Login) | `:remote` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 04 | Datenbankschema und Abfragen | `:store` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (91 Tests) |
| 05 | Zeiträume, Geometrie, Layouts, Farben | `:viewlogic` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 06 | UI-Grundgerüst: Theme, Bausteine, `AppPlatform`, Routen, Galerie | `:app` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 07 | Zeitzonen und Wiederholungen (Prototyp) | `:ical` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 08 | CalDAV-Client (Prototyp `sync-collection`, ETag) | `:remote` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (278 Tests im Modul) |
| 09 | Gesten-Zustandsmaschinen (Prototyp Gestenlogik) | `:viewlogic` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (292 Tests im Modul) |
| 10a | Termine lesen, Wiederholungs- und Alarm-Codec, neue Termine, Inhaltsgleichheit | `:ical` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 10b | Termine ändern, Serien, Import-Aufteilung | `:ical` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (455 Tests im Modul) |
| 11 | Teilen und Activity (Stufe-0-Prototyp) | `:remote` | zurückgestellt (Stufe 2) |
| 12 Teil 1 | Kern: Ports mit No-op-Umsetzung, Zeit, Einstellungen, lokaler Speicher, Kalender | `:core` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (101 Tests im Modul zu diesem Zeitpunkt) |
| 12 Teil 2 | Kern: Vorkommen-Materialisierer, Terminabfragen | `:core` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (Zeitfenster schrittweise, auf zehn Jahre begrenzt) |
| 13a | Sync: Kalenderliste, Herunterladen, Koordinator, Überblick, Notizen | `:core` | erledigt, committet, Korrekturen committet |
| 13b | Sync: Hochladen, Grabsteine, Fehler je Objekt, Konflikte | `:core` | erledigt, committet, Sync-Engine nach Review gehärtet (665 Tests im Kern) |
| 14 | Konto: Einrichtung, erneute Anmeldung, Wipe, Abmelden (vor den Sync-Paketen, mit Nahtstellen für die Sync-Engine) | `:core` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 15 | Termin-Dienst mit Rückgängig, Import | `:core` | erledigt, committet, Korrekturen committet |
| 16 | Erinnerungsplanung und Update-Dienst | `:core` | erledigt, committet, Korrekturen committet |
| 17 | Plattform-Basis | `:platform` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (97 Tests im Modul) |
| 18 | Hintergrund, Alarme, Benachrichtigungen, Installer | `:platform` | erledigt, committet, Korrekturen committet (144 Tests im Modul) |
| 19a | Arbeitswoche und Woche: Darstellung | `:app` | erledigt, committet, Durchsicht erledigt, Korrekturen committet |
| 19b | Arbeitswoche und Woche: Gesten, Auswahl, Serienfrage, Rückgängig | `:app` | erledigt, committet, Wochenansichten nach Review korrigiert |
| 20 | Monat und Tagesansicht | `:app` | erledigt, committet, Durchsicht erledigt, Korrekturen committet (58bb848) |
| 21 | Anmeldung, Berechtigungen, erneute Anmeldung, `NcPlatformAdapter` | `:app` | erledigt, committet (a104b1b), Korrekturen committet (c1e5476, 762c337) |
| 22a | Hauptansicht und Datenanbindung | `:app` | erledigt, mit der Verdrahtung committet (c1e5476), Korrekturen committet |
| 22b | Seitenleiste, Farbe, Konfliktdialog, Notizen | `:app` | erledigt, committet (14f6375, 64 Tests), Korrekturen committet |
| 23a | Detailansicht, Serienumfang, Löschen, Rückgängig | `:app` | erledigt, committet (ee097d2), Korrekturen committet (c1e5476, d34210f) |
| 23b | Formular, Wiederholung, Erinnerungen | `:app` | erledigt, committet (ee097d2), Korrekturen committet (c1e5476) |
| 24 | Import und Aufrufe von außen | `:app` | erledigt, committet (c1e5476), Korrekturen committet (762c337) |
| 25a | Einstellungen, Konto/Abmelden, Darstellung, Sync-Details | `:app` | erledigt, committet (9f8862a), Korrekturen committet (c1e5476) |
| 25b | Updates, Über die App, Lizenzen | `:app` | erledigt, committet (9f8862a), Korrekturen committet (c1e5476) |
| 26 | Gesamtverdrahtung | `:app` (kleine Anpassungen in `:platform`) | erledigt, committet (9174b20, c1e5476), Korrekturen committet (a6fe684, 762c337) |
| 27 | Endkontrolle: Lint, Release-Build, Gerätetests, Galerie | alle (nur Korrekturen) | erledigt: Gesamtlauf `test` 2967 Tests grün, Debug-APK gebaut, Gerätetests und Design-Durchsicht erledigt (Abschnitt 1, Zeilen 13 und 14); Lint und Release-Build nicht gelaufen |

### Stufe 2: Arbeitspakete S2-0 bis S2-8 (09.12.2026)

Grundlage: `ANFORDERUNGEN.md` Abschnitt 18. Alle Pakete sind committet, jeweils mit unabhängiger Durchsicht und Korrekturen. Ergebnis der Emulator-Prüfung Stufe 2: Emulator-Prüfung auf `nck_api36` mit 54 Screenshots hell, 10 dunkel und 8 englisch in `emulator-shots/check6`. Eine unabhängige Design-Durchsicht fand die Kernbildschirme von Stufe 2 ruhig und nah am Dummy; Widgets und einige Einzelheiten brauchten Nacharbeit, behoben: Wochen-Widget als sieben Spalten mit Balken, Monats-Widget mit Punkten und Blättern im Widget, Widget-Texte je Sprache, Ortsvorschläge sichtbar, kein Geisterstreifen unter der Leiste, eine Beschriftungseinrückung und ein Stil für Hinweistexte, Teilnehmer-Chips mit Avatar, ein Suchfeld als Pille, Rechte-Chip mit Rahmen, Offline-Text mit Hinweis auf Heimnetz oder VPN, Titel "Neues Abonnement" statt "Abonnement hinzufügen" (passte nicht neben den Knopf). Instrumentierte Tests 11 von 11 grün in Deutsch und Englisch (12 h). Offen für ein Gerät: echte Darstellung der Widgets im Launcher (Glance), Zurücksetzen des Blätterns um Mitternacht, Sprachwahl pro App.

| Paket | Titel | Anforderungen | Stand |
|---|---|---|---|
| S2-0 | Server-Prüflauf `:servercheck` mit Testplan | - | erledigt, committet (632164f), Korrekturen committet (9f06f73); am 09.12.2026 abends gegen den Testserver gelaufen (24 OK, b15 übersprungen), Korrekturen nach dem Lauf siehe Abschnitt 1 Zeile 17 |
| S2-1 | Terminfarbe, Sichtbarkeit, Ortsvorschläge, Duplizieren, Teilen | TE-04, TE-05, TE-06, TE-09, TE-10 | erledigt, committet (43fc267), Korrekturen committet (daf6126) |
| S2-2 | Suche | SU-01, SU-02 | erledigt, committet (43fc267), Korrekturen committet (daf6126) |
| S2-3 | Kalender anlegen, umbenennen, löschen, Kalender-Einstellungen | KA-04, KA-05, KA-06, KA-08 | erledigt, committet (43fc267), Korrekturen committet (fdc542b) |
| S2-4 | Monats- und Wochen-Widget | WI-01 bis WI-04 | erledigt, committet (43fc267), Korrekturen committet (9c8d5a0) |
| S2-5 | Freigaben und Abonnements | FR-01, FR-02, FR-04, FR-05 | erledigt, committet (daf6126), Korrekturen committet (fdc542b) |
| S2-6 | Teilnehmer und Einladungen | TN-01 bis TN-04 | erledigt, committet (daf6126), Korrekturen committet (fdc542b) |
| S2-7 | Änderungsbenachrichtigungen | ER-08, ER-09 | erledigt, committet (daf6126), Korrekturen committet (fdc542b) |
| S2-8 | Englisch mit Sprachwahl pro App | DA-04 | erledigt, committet (fdc542b) |

Nicht gebaut: FR-03 (öffentlicher Link) und alle KANN-Punkte, beides bewusst außerhalb von Stufe 2.

**Nach der Server-Prüfung (09.12.2026 abends):** Die Korrekturen aus dem Lauf (ETag mit `Accept-Encoding: identity`, Activity-Parser, Namensanhang geteilter Kalender, Löschen ohne ETag, Servercheck-Korrekturen, Sanitizer) stehen als Commits `bcb47fc` bis `0ca224e` im Repository (Abschnitt 1, Zeile 17; `docs/architektur.md` 15.2).

## 10. Abbruch der Nachtsitzung am 09.12.2026 gegen 03:15 Uhr (Nutzungslimit erreicht) - historisch

**Dieser Abschnitt ist historisch.** Die Sitzung wurde um 03:15 vom Nutzungslimit beendet (nicht von einem Fehler) und am Vormittag fortgesetzt. Die unten unter "nicht committet" genannte Arbeit ist inzwischen fertiggestellt und committet (Commits 8fed9b8 bis 94384f4 vom Vormittag, siehe `git log`): AP-10b mit den Korrekturen zu AP-07 und AP-10a, die Korrekturen zu AP-08, AP-12 Teil 2 mit den Korrekturen zu AP-14, AP-17, AP-19a sowie die Korrekturen zu AP-06. Nicht committet im Arbeitsbaum ist nur die laufende Arbeit an AP-13a, AP-16, AP-18 und AP-19b (Abschnitt 9). Aktueller Stand: Abschnitt 9. Die Annahmen der Nacht stehen jetzt in Abschnitt 5. Stand um 03:15:

- **Committet und getestet** (Stand der Commits, `git log`): Gerüst (AP-01), iCalendar-Textbaum (AP-02), HTTP und Login Flow (AP-03), Datenbank (AP-04), Ansichtslogik (AP-05), UI-Grundgerüst (AP-06), Zeitzonen und Wiederholungen (AP-07), CalDAV-Client (AP-08), Gesten-Zustandsmaschinen (AP-09), Termine lesen (AP-10a), Kern-Grundlagen (AP-12 Teil 1), Konto (AP-14). Review-Korrekturen committet für AP-01 bis AP-05, AP-09 und AP-12 Teil 1.
- **Nicht committet, unfertig und ungeprüft im Arbeitsbaum** (angehaltene Agenten): `ical/` (AP-10b sowie Review-Korrekturen zu AP-07 und AP-10a), `remote/` (Review-Korrekturen zu AP-08), `core/` (AP-12 Teil 2, Review-Korrekturen zu AP-14, dabei Ergänzungen in `model/`), `platform/` (AP-17), `app/` (AP-19a, Anpassung von `SourceRulesTest`). Inzwischen erledigt, siehe oben.
- **Offene Review-Befunde ohne Korrektur:** AP-07 (u. a. Endlosschleife bei bösartigen Regeln, falscher Sommerzeit-Versatz bei unbekannter VTIMEZONE), AP-08 (Blocker: abgeschnittene Multistatus-Antwort wird als vollständig gelesen), AP-10a (Wochentagsregel bei abweichender Zone, abgesagte Einzeltermine), AP-14 (zwei Blocker: geschlossene Datenbank nach Abmelden, Abmelden nicht absturzfest). Die Reviews zu AP-06 (Code) liefen noch. Alle inzwischen korrigiert und committet.
- **Emulator:** Das AVD `nck_api36` wurde einmal gestartet (Start in 67 s), die Screenshot- und Designprüfung des UI-Grundgerüsts wurde aber abgebrochen. Die Oberfläche ist damit **noch nicht** im Emulator geprüft. Der Emulator läuft nicht mehr.
- **Nicht begonnen** (damals): Sync-Engine (AP-13a/b), Termin-Dienst und Import (AP-15), Erinnerungen und Update (AP-16), Hintergrund/Alarme/Benachrichtigungen (AP-18), alle Bildschirme ab AP-19b, Verdrahtung, Endkontrolle. Davon sind AP-13a, AP-16, AP-18 und AP-19b jetzt begonnen. Noch keine MUSS-Anforderung der Stufe 1 ist in der App benutzbar. Die Tabelle je MUSS-Anforderung steht jetzt in Abschnitt 11.
- **Offen am Werkzeug:** Härtung von `tools/gradle-locked.sh` (seltenes Überlappen zweier Läufe, `--stop` nie verwenden). Die im Netzwerkmodul zur Laufzeit zusammengesetzten XML-Namensräume sollen durch feste Konstanten ersetzt werden. Ein Commit (d251137) hat die Quelltext-Regel für DAV- und XmlPull-Bezeichner angepasst.
- **Weitere Annahmen dieser Nacht:** jetzt in Abschnitt 5 (abgesagte Termine, Neustart nach Abmelden, erneute Anmeldung, Widerruf des App-Passworts).

## 11. Stand der MUSS-Anforderungen (Stufe 1)

Stand: 09.12.2026, Ende der Sitzung (nach Commit 35effb8 plus Endkontrolle). Grundlage: `ANFORDERUNGEN.md` (Spalte "Prio" = MUSS, Stufe 1 nach Abschnitt 18; IDs und Einstufung unverändert übernommen). Die Tabelle hat 107 Zeilen, eine je MUSS-Anforderung.

**Bedeutung von "Stand":**

- **umgesetzt und getestet:** Die Funktion ist implementiert und mindestens ein automatischer Test (JVM-Test in `src/test`) prüft ihr Verhalten. Für die Gesten heißt das: Die Zustandsmaschine in `:viewlogic` und die Steuerung in `:app` sind getestet. Ob die echten Touch-Ereignisse auf dem Gerät dazu passen, prüfen die instrumentierten Tests (`src/androidTest`).
- **umgesetzt, Test nur mit Gerät/Server möglich:** Die Funktion ist implementiert, der Kern gegen Mocks oder Attrappen getestet, aber der entscheidende Teil lässt sich nur mit dem echten Nextcloud-Server, einem Gerät oder per Screenshot prüfen. Er ist **nicht** geprüft.
- **teilweise / offen:** wie ausgeschrieben.

Die JVM-Tests laufen ohne Server (Abschnitt 6). Die Bausteine dahinter hat am 09.12.2026 abends der Servercheck einmal gegen einen Nextcloud-Testserver geprüft (Abschnitt 1, Zeile 17); das ändert den Stand dieser Tabelle nicht (die Anforderungen bleiben "umgesetzt und getestet" bzw. "Test nur mit Gerät/Server möglich"); was der Servercheck bestätigt hat, steht in der Spalte "Grund" (Zeilen SY-01, TE-13, TE-14, KA-01). Ergebnis der Gerätetests: siehe Abschnitt 1, Zeile Gerätetests. Zurückgestellt nach dem freigegebenen Umfang (Abschnitt 6) ist kein Eintrag dieser Tabelle: AP-11 (Teilen und Activity) gehört zu Stufe 2 (FR-01, FR-02, ER-08, ER-09), diese Anforderungen sind SOLL und stehen deshalb hier nicht.

| ID | Kurztitel | Stand | Nachweis | Grund, falls offen |
|---|---|---|---|---|
| KO-01 | Ein Konto pro Installation | umgesetzt und getestet | `AccountRepository` / `AccountRepositoryTest` | - |
| KO-02 | Einrichtung mit Login Flow v2 | umgesetzt, Test nur mit Gerät/Server möglich | `SetupFlow`, `LoginFlowClient` / `SetupFlowTest`, `LoginFlowClientTest` (nur gegen Mock) | Ablauf gegen einen echten Nextcloud-Server (mit Zwei-Faktor) und Rückkehr aus dem Browser auf dem Gerät nicht geprüft (Server Nr. 2, Gerät Nr. 13) |
| KO-03 | App-Passwort im Keystore | umgesetzt, Test nur mit Gerät/Server möglich | `KeystoreCredentialStore`, `EncryptedFile` / `CredentialStoresTest`, `EncryptedFileTest`, `KeystoreDeviceTest` | Echter Android Keystore nur auf Gerät oder Emulator; Gerätetests siehe Abschnitt 1, Zeile Gerätetests |
| KO-04 | Ungültiges App-Passwort, erneute Anmeldung | umgesetzt und getestet | `AccountRepository`, `FailureClassifier` / `AccountServiceTest`, `FailureClassifierTest` | Der echte 401 nach Widerruf in Nextcloud ist nicht geprüft (Server Nr. 3) |
| KO-05 | Server nicht erreichbar bei Einrichtung | umgesetzt und getestet | `SetupFlow` / `SetupFlowTest`, `SetupTextsTest` | - |
| KO-06 | Abmelden löscht alle lokalen Daten | umgesetzt und getestet | `LogoutService`, `AccountTeardown` / `LogoutServiceTest`, `AccountTeardownTest`, `AndroidLocalDataWiperTest` | Widerruf des App-Passworts am echten Server nicht geprüft (Server Nr. 3); Neustart des Prozesses nur auf dem Gerät (`WiringDeviceTest`) |
| SY-01 | Abgleich aller Kalender, vollständige Kopie | umgesetzt, Test nur mit Gerät/Server möglich | `SyncEngine`, `CalendarDownloader` / `SyncEngineDownloadTest` (gegen `FakeDavServer`) | Am Testserver bestätigt (09.12.2026): `sync-collection` Erstabgleich und Delta mit Löschungen, ETags (mit `Accept-Encoding: identity`, der Proxy hängt sonst `-gzip` an). Offen: Dauer des ersten Abgleichs mit echten Daten, erfundene Token, Aufbewahrungsfrist (Server Nr. 5 und 6) |
| SY-02 | Alle Termine, auch vergangene | umgesetzt und getestet | `CalendarDownloader` / `SyncEngineDownloadTest` | - |
| SY-03 | Offline-first | umgesetzt und getestet | `EventQueries`, `LocalStore` / `EventQueriesTest`, `LocalStoreObjectsTest` | - |
| SY-04 | Warteschlange, übersteht Neustart | umgesetzt und getestet | `LocalStore`, `QueueUploader` / `LocalStoreQueueTest`, `SyncUploadTest`, `UploadEndToEndTest` | Neustart des Handys nur auf dem Gerät |
| SY-05 | Wann abgeglichen wird | umgesetzt und getestet | `SyncCoordinator`, `ForegroundSync` / `SyncCoordinatorTest`, `StartupSequenceTest` | - |
| SY-06 | Intervall des Hintergrund-Syncs | umgesetzt, Test nur mit Gerät/Server möglich | `WorkManagerSyncScheduler`, `SettingsService` / `SyncWorkTest`, `SettingsServiceTest`, `BackgroundDeviceTest` | Tatsächlicher Takt von WorkManager über Nacht nur auf dem Gerät (Gerät Nr. 4 und 10) |
| SY-07 | Nicht erreichbar ist der Normalfall | umgesetzt und getestet | `FailureClassifier`, `SyncCoordinator` / `FailureClassifierTest`, `SyncCoordinatorTest` | Echte Zeitüberschreitungen im Heimnetz und per VPN nicht geprüft (Server Nr. 2) |
| SY-08 | Konflikte, beide Fassungen zur Wahl | umgesetzt und getestet | `ConflictService`, `ConflictDialog` / `SyncUploadTest`, `ConflictFlowTest`, `ConflictModelTest` | - |
| SY-09 | Dezenter Sync-Hinweis | umgesetzt und getestet | `SyncHintBar`, `syncHint` / `SyncHintTest`, `SyncHintClockTest` | - |
| SY-10 | Sync-Details in den Einstellungen | umgesetzt und getestet | `SyncDetailsScreen` / `SyncDetailsModelTest` | - |
| AN-01 | Umschalter Arbeitswoche, Woche, Monat | umgesetzt, Test nur mit Gerät/Server möglich | `CalendarMode`, `Controls` / `CalendarModeTest` | Darstellung des Segmentbuttons nur per Screenshot und Gerätetest prüfbar |
| AN-02 | Arbeitswoche Montag bis Freitag | umgesetzt und getestet | `Periods` / `PeriodsTest` | - |
| AN-03 | Woche mit Wochenbeginn | umgesetzt und getestet | `Periods` / `PeriodsTest` | - |
| AN-04 | Monat mit Balken und "+N" | umgesetzt und getestet | `MonthWeekLayout` / `MonthWeekLayoutTest`, `MonthGridTest` | - |
| AN-05 | Tagesansicht als Terminliste | umgesetzt und getestet | `AgendaBuilder`, `BackDispatch` / `AgendaBuilderTest`, `AppScreensTest`, `BackDispatchTest` | - |
| AN-06 | Start in der zuletzt genutzten Ansicht | umgesetzt und getestet | `CalendarModel`, `CalendarMode` / `CalendarModelBrowseTest` | - |
| AN-07 | Zeitachse, Scroll auf aktuelle Uhrzeit | umgesetzt und getestet | `TimeAxis`, `TimeAxisState` / `TimeAxisTest`, `TimeAxisStateTest` | - |
| AN-08 | Zoom mit zwei Fingern | umgesetzt und getestet | `PinchZoom` / `PinchAndAutoScrollTest` | Zusammenspiel mit echten Touch-Ereignissen: Gerätetests (Abschnitt 1, Zeile Gerätetests) |
| AN-09 | Kalenderwochen | umgesetzt und getestet | `IsoWeeks`, `CalendarTitle` / `IsoWeeksTest`, `CalendarTitleTest` | - |
| AN-10 | Überlappende Termine nebeneinander | umgesetzt und getestet | `LaneLayout`, `AgendaBuilder` / `LaneLayoutTest`, `AgendaBuilderTest` | - |
| AN-11 | Querformat in allen Ansichten | umgesetzt, Test nur mit Gerät/Server möglich | `TimeAxisState`, `MonthGeometry` / `MonthGeometryTest` | Drehen des Geräts nur auf Gerät oder Emulator; Screenshots im Querformat vorhanden, Urteil läuft in der Design-Durchsicht |
| AN-12 | Ganztägige und mehrtägige Balken | umgesetzt und getestet | `AllDayPacking` / `AllDayPackingTest` | - |
| AN-13 | Jetzt-Linie und Jetzt-Markierung | umgesetzt und getestet | `TimeAxis`, `AgendaBuilder` / `TimeAxisTest`, `AgendaBuilderTest` | - |
| AN-14 | Wochenende hinterlegt | umgesetzt, Test nur mit Gerät/Server möglich | `GridLayers` (Zeichnung) | Reine Darstellung, kein Test; nur per Screenshot prüfbar |
| AN-15 | Vergangene Termine abgeschwächt | umgesetzt und getestet | `ColorMath`, `AgendaBuilder` / `ColorMathTest`, `AgendaBuilderTest` | - |
| AN-16 | Tab-Leiste Kalender, Suche, Einstellungen | umgesetzt, Test nur mit Gerät/Server möglich | `AppContent`, `AppRoute` / `AppRootTest` (nur Schichtung), `AppRouteTest` | Aussehen und Verhalten der Leiste nur per Screenshot und Gerätetest prüfbar |
| AN-17 | Kopfzeile der Hauptansicht | umgesetzt, Test nur mit Gerät/Server möglich | `CalendarTitle`, `Bars` / `CalendarTitleTest` | Titel getestet, Aufbau der Leiste nur per Screenshot prüfbar |
| AN-18 | Zurück-Reihenfolge | umgesetzt und getestet | `BackDispatch` / `BackDispatchTest` | - |
| AN-19 | Tagesansicht, Inhalt und Bedienung | umgesetzt und getestet | `AgendaBuilder`, `AgendaTexts` / `AgendaBuilderTest`, `AgendaTextsTest` | - |
| GE-01 | Tippen auf freie Zeit, keine Gesten in der Tagesansicht | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureTouchTest`, `WeekGestureSelectionTest` | Echte Touch-Ereignisse auf dem Emulator: `CalendarGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-02 | Neuer Termin per Entwurf | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureSelectionTest`, `WeekGestureTouchTest` | Der Hinweis "Tippen zum Anlegen" samt `draftHintDone` ist seit 09.12.2026 entfallen |
| GE-03 | Termin auswählen, verschieben, Dauer ändern | umgesetzt und getestet | `WeekGestureMachine`, `EventService` / `WeekGestureSelectionTest`, `EventServiceUndoTest` | Echte Touch-Ereignisse auf dem Emulator: `CalendarGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-04 | Tippen öffnet Detailansicht | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureTouchTest`, `WeekGestureReviewTest` | Echte Touch-Ereignisse auf dem Emulator: `CalendarGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-05 | Monat: Tag auswählen | umgesetzt und getestet | `MonthGestureMachine` / `MonthAndDayGestureTest` | Echte Touch-Ereignisse auf dem Emulator: `MonthDayGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-06 | Monat: erneutes Tippen öffnet Tag oder Formular | umgesetzt und getestet | `MonthGestureMachine` / `MonthAndDayGestureTest` | Echte Touch-Ereignisse auf dem Emulator: `MonthDayGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-07 | Monat: langes Drücken legt Termin an | umgesetzt und getestet | `MonthGestureMachine` / `MonthAndDayGestureTest` | Echte Touch-Ereignisse auf dem Emulator: `MonthDayGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-08 | Plus-Button | umgesetzt und getestet | `NewEventDefaults` / `NewEventDefaultsTest` | - |
| GE-09 | Ganztägige Balken verschieben | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureBarAndZoomTest` | - |
| GE-10 | Blättern per Wischen | umgesetzt und getestet | `DaySwipeMachine`, `CalendarPager` / `MonthAndDayGestureTest`, `CalendarPagerTest` | Echte Touch-Ereignisse auf dem Emulator: `MonthDayGesturesInstrumentedTest` (grün am 09.12.2026) |
| GE-11 | Button "Heute" | umgesetzt und getestet | `TodayState` / `TodayStateTest` | - |
| GE-12 | Anzahl der Tage ändern | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureBarAndZoomTest` | - |
| GE-13 | Automatisches Scrollen | umgesetzt und getestet | `AutoScroll` / `PinchAndAutoScrollTest` | - |
| GE-14 | Vibration | umgesetzt, Test nur mit Gerät/Server möglich | `WeekGestureMachine` (Rückmeldungs-Ereignisse) / `WeekGestureSelectionTest` | Das Ereignis ist getestet, die tatsächliche Vibration nur auf dem Gerät |
| GE-15 | Doppeltippen legt Termin an | umgesetzt und getestet | `WeekGestureMachine` / `WeekGestureTouchTest` | Echte Touch-Ereignisse auf dem Emulator: `CalendarGesturesInstrumentedTest` (grün am 09.12.2026) |
| TE-01 | Felder des Termins | umgesetzt und getestet | `EventService`, `NewEventBuilder` / `EventServiceTest`, `NewEventBuilderTest` | - |
| TE-02 | Beschreibung | umgesetzt und getestet | `EventEditor` / `EventEditorTest` | - |
| TE-03 | Ort mit Karten-Symbol | umgesetzt und getestet | `MapLinks` / `EventTextsTest`, `EventEditorTest` | Öffnen der Karten-App nur auf dem Gerät |
| TE-07 | Erinnerungen und Wiederholung im Formular | umgesetzt und getestet | `FormModel` / `FormModelTest` | - |
| TE-08 | Detailansicht mit Bearbeiten und Löschen | umgesetzt und getestet | `DetailModel` / `DetailModelTest`, `EventScreensTest` | - |
| TE-11 | Löschen mit Rückfrage und Serienauswahl | umgesetzt und getestet | `EventService`, `DetailModel` / `EventServiceTest`, `DetailModelTest` | - |
| TE-12 | Zeitzonen | umgesetzt und getestet | `TimeZoneResolver`, `EventReader` / `TimeZoneResolverTest`, `EventReaderTest` | Windows-Zeitzonen aus Outlook-Einladungen auf dem Gerät (`android.icu`, Gerät Nr. 12) und gegen echte Dateien (Server Nr. 15) nicht geprüft |
| TE-13 | Nichts geht verloren | umgesetzt und getestet | `EditEngine`, `IcsWriter` / `EventEditorTest`, `IcsRoundTripTest` | Am Testserver bestätigt: Serie mit Ausnahme und zwei VALARMs kommen verlustfrei zurück (b9, b10). Offen: Dateien aus Fremdprogrammen (Server Nr. 14, 15) |
| TE-14 | Nur lesbare Kalender | umgesetzt und getestet | `CalendarListSync`, `EventService` / `DavDiscoveryTest`, `EventServiceTest` | Am Testserver bestätigt: Rechte nur lesen und lesen/schreiben samt `oc:read-only` stimmen mit dem Parser überein; Darstellung auf dem Telefon offen |
| TE-15 | Vorausgewählter Kalender | umgesetzt und getestet | `DefaultCalendarChooser` / `DefaultCalendarChooserTest` | - |
| TE-16 | Kalenderauswahl über Chips | umgesetzt und getestet | `FormModel` / `FormModelTest`, `EventServiceTest` | - |
| IM-01 | .ics-Dateien öffnen | umgesetzt, Test nur mit Gerät/Server möglich | `ExternalEventActivity`, `ExternalIntents` / `ExternalIntentsTest`, `ImportFilesTest` | Welche Apps tatsächlich Dateien an die App geben, nur auf dem Gerät (Gerät Nr. 8); nur `content`-Adressen |
| IM-02 | Vorschau und Import | umgesetzt und getestet | `ImportService`, `ImportModel` / `ImportServiceTest`, `ImportModelTest` | - |
| IM-03 | "Zum Kalender hinzufügen" | umgesetzt, Test nur mit Gerät/Server möglich | `InsertIntentMapper` / `InsertIntentMapperTest`, `ExternalIntentsTest` | Aufruf durch andere Apps nur auf dem Gerät (Gerät Nr. 8) |
| IM-04 | Schon vorhanden, aktualisieren | umgesetzt und getestet | `IcsImportSplitter`, `ImportService` / `IcsImportSplitterTest`, `ImportServiceTest` | - |
| IM-05 | Import aus der Seitenleiste | umgesetzt, Test nur mit Gerät/Server möglich | `AppContent` (System-Dateiauswahl), `ImportService` / `ImportServiceTest` | Die Dateiauswahl von Android nur auf dem Gerät |
| WH-01 | Täglich, wöchentlich, monatlich, jährlich | umgesetzt und getestet | `RecurrenceCodec` / `RecurrenceCodecTest`, `NewEventBuilderTest` | - |
| WH-02 | Wochentage | umgesetzt und getestet | `RecurrenceCodec` / `RecurrenceCodecTest` | - |
| WH-03 | Monatlich nach Datum oder Wochentag | umgesetzt und getestet | `RecurrenceCodec` / `RecurrenceCodecTest` | - |
| WH-04 | Ende: nie, Datum, Anzahl | umgesetzt und getestet | `RecurrenceCodec` / `RecurrenceCodecTest`, `RecurrenceExpanderTest` | - |
| WH-05 | Ändern und Löschen einer Serie mit Auswahl | umgesetzt und getestet | `SeriesEditor`, `EventService` / `SeriesEditingTest`, `EventServiceTest` | - |
| WH-06 | Ausnahmen | umgesetzt und getestet | `EventEditor`, `OccurrenceMaterializer` / `RecurrenceOverrideTest`, `OccurrenceMaterializerTest` | Ausnahmen aus dem Nextcloud-Webkalender nicht gegen echte Dateien geprüft (Server Nr. 14) |
| WH-07 | Nicht abbildbare Regeln bleiben | umgesetzt und getestet | `EditEngine`, `RecurrenceCodec` / `EventEditorTest`, `RecurrenceCodecTest` | - |
| KA-01 | Eigene, geteilte, Gruppenkalender anzeigen | umgesetzt und getestet | `CalendarListSync`, `CalendarRepository` / `CalendarRepositoryTest`, `SyncEngineCalendarsTest` | Am Testserver bestätigt: Freigaben, Gruppenfreigabe (von Hand), Papierkorb-Kalender werden herausgefiltert, Namensanhang "(Besitzer)" wird entfernt; Geburtstags- und Deck-Kalender nicht geprüft |
| KA-02 | Kalender ein- und ausblenden | umgesetzt und getestet | `CalendarRepository` / `CalendarRepositoryTest`, `DrawerModelTest` | - |
| KA-03 | Kalenderfarbe ändern | umgesetzt und getestet | `CalendarRepository`, `CalendarAdminModel`, `ColorMath` / `CalendarRepositoryTest`, `CalendarAdminModelTest`, `ColorMathTest` | Seit 09.12.2026 immer die Serverfarbe, mit "Eigene Farbe" (Farbwähler); am Testserver bestätigt: PROPPATCH mit Farbe auf eigenen, geteilten (Nutzer und Gruppe, je Nutzer) und Abo-Kalendern (b2, b11 bis b14). Offen: ob Systemkalender `write-properties` verweigern (a4, Testkonto ohne Systemkalender); Bedienung auf dem Telefon (Handprüfung Nr. 26) |
| KA-07 | Seitenleiste mit den Kalendern | umgesetzt und getestet | `DrawerModel`, `DrawerContent` / `DrawerModelTest`, `DrawerRowInstrumentedTest` | Zeile [Farbpunkt][Name][Stift][Schalter] seit 09.12.2026; TalkBack-Verhalten nur auf dem Telefon (Handprüfung Nr. 25). Überschrift "Gruppen" entfällt im MVP (Abschnitt 5, Nr. 1) |
| ER-01 | Erinnerungen pro Termin | umgesetzt und getestet | `AlarmCodec`, `ReminderTexts` / `AlarmCodecTest`, `EventServiceTest`, `EventTextsTest` (benutzerdefinierte Erinnerungen mit Auslöser) | - |
| ER-02 | Standarderinnerungen | umgesetzt und getestet | `EventService`, `AlarmCodec` / `EventServiceTest`, `NewEventBuilderTest` | - |
| ER-03 | Erinnerungen als eigene Benachrichtigung, pünktlich | umgesetzt, Test nur mit Gerät/Server möglich | `ReminderService`, `AndroidAlarmScheduler` / `ReminderServiceTest`, `AlarmMethodTest`, `BackgroundDeviceTest` | Pünktlichkeit zur Minute und Verhalten unter Samsung-Akkuoptimierung nur auf einem echten Gerät (Gerät Nr. 1, 4) |
| ER-04 | Tippen öffnet die Detailansicht | umgesetzt, Test nur mit Gerät/Server möglich | `AndroidReminderNotifier`, `MainActivity` / `NotificationContractTest` | Tippen auf die echte Benachrichtigung nur auf dem Gerät |
| ER-05 | Neuplanung nach Neustart, Zeit-, Zonenwechsel, Update | umgesetzt, Test nur mit Gerät/Server möglich | `SystemEventsReceiver`, `ReminderRefresher` / `CorePlatformHooksTest`, `ReminderServiceTest` | Neustart des Handys, Zeitumstellung und App-Update nur auf dem Gerät (Gerät Nr. 3) |
| ER-06 | Keine Erinnerungen für ausgeblendete Kalender | umgesetzt und getestet | `ReminderPlanner` / `ReminderPlannerTest`, `CalendarRepositoryTest` | - |
| ER-07 | Hinweise auf Berechtigungen mit Buttons | umgesetzt, Test nur mit Gerät/Server möglich | `PermissionFlow`, `AndroidPermissionReader` / `PermissionsModelTest`, `SetupRouteTest` | Die Systemeinstellungen und die Abfrage `POST_NOTIFICATIONS` nur auf dem Gerät (Gerät Nr. 2, 5) |
| ER-10 | Erinnerungsart DISPLAY | umgesetzt und getestet | `AlarmCodec`, `NewEventBuilder` / `AlarmCodecTest`, `NewEventBuilderTest` | - |
| ER-11 | Erinnerungen immer mit dem Termin auf dem Server | umgesetzt, Test nur mit Gerät/Server möglich | `EventService`, `FormModel` / `EventServiceTest`, `FormModelTest` | Persönliche Erinnerungen pro Nutzer in geteilten Kalendern: Verhalten des Servers nicht geprüft (Server Nr. 9) |
| ER-12 | Erinnerungen in nur lesbaren Kalendern und Abonnements | umgesetzt, Test nur mit Gerät/Server möglich | `ReminderPlanner` / `ReminderPlannerTest` | Ob der Server dort Erinnerungen liefert, nicht geprüft (Server Nr. 9, 10) |
| DA-01 | Android-Gestaltung mit Transparenz | umgesetzt, Test nur mit Gerät/Server möglich | `BarSurface`, `AccentPalette` / `AccentPaletteTest`, `SystemPartsTest` | Unschärfe (Haze) auf dem Zielgerät, Akzentfarbe aus dem Hintergrundbild auf Samsung und Gesamteindruck nur per Screenshot und Gerät prüfbar (Gerät Nr. 6, 7); Design-Durchsicht läuft |
| DA-02 | Hell, Dunkel, System | umgesetzt und getestet | `ThemeSelection`, `NcPlatformAdapter` / `ThemeSelectionTest`, `AdapterMappingTest` | - |
| DA-03 | Texte in Sprachdateien | umgesetzt und getestet | `app/src/main/res/values/strings_*.xml` / `SourceRulesTest` (Regel: keine Textliterale in `Text(`, `contentDescription =`, `title =` u. ä. unter `ui/`), `SetupTextsTest`, `DetailTextsTest` | Die Regel prüft zeilenweise und kennt nur diese Aufrufformen; Lint steht aus |
| DA-05 | Sheets per Ziehen schließen | umgesetzt und getestet | `Overlays` / `DragRulesTest` | - |
| DA-06 | Termine voll gefärbt, Schriftfarbe automatisch | umgesetzt und getestet | `ColorMath` / `ColorMathTest` | - |
| ES-01 | Einstellungen mit Unterseiten | umgesetzt und getestet | `SettingsModel`, `SettingsScreens` / `SettingsModelTest`, `PrefsSettingsStoreTest` | - |
| ES-02 | Wochenbeginn | umgesetzt und getestet | `SettingsService`, `Periods` / `SettingsServiceTest`, `PeriodsTest` | - |
| ES-03 | Kalenderwochen an/aus | umgesetzt und getestet | `SettingsService` / `SettingsServiceTest`, `IsoWeeksTest` | - |
| ES-04 | Standarddauer | umgesetzt und getestet | `SettingsService`, `EventService` / `SettingsServiceTest`, `EventServiceTest` | - |
| ES-05 | Standarderinnerung mit Uhrzeit | umgesetzt und getestet | `AlarmCodec`, `EventService` / `AlarmCodecTest`, `EventServiceTest` | - |
| ES-06 | Standarderinnerung ganztägig | umgesetzt und getestet | `AlarmCodec`, `EventService` / `AlarmCodecTest`, `AppSettingsTest` | - |
| UP-01 | Update-Prüfung bei GitHub Releases | umgesetzt, Test nur mit Gerät/Server möglich | `UpdateService`, `GitHubReleasesApi` / `UpdateServiceTest`, `GitHubReleasesApiTest` | Es gibt noch kein öffentliches GitHub-Repository (Abschnitt 6), die Prüfung meldet "nicht eingerichtet"; Name des Repositories ist Entscheidung des Projektinhabers |
| UP-02 | Hinweis, Herunterladen, Installation | umgesetzt, Test nur mit Gerät/Server möglich | `ApkDownloader`, `PackageInstallerApkInstaller` / `UpdateServiceTest`, `GitHubApkDownloaderTest` | Installation einer signierten Release-APK über eine vorhandene Version nur auf dem Gerät; Release-Schlüssel wie bei KeyPass Mobile gibt es noch nicht (Abschnitt 6), Entwicklerverifizierung von Google offen (Gerät Nr. 9) |
| UP-03 | Erlaubnis "Unbekannte Apps installieren" | umgesetzt, Test nur mit Gerät/Server möglich | `ApkInstaller`, `UpdateModel` / `UpdateModelTest` | Die Systemeinstellung und die Abfrage nur auf dem Gerät (Gerät Nr. 9) |
| UP-04 | Nur fertige Releases | umgesetzt und getestet | `GitHubReleasesApi`, `AppVersion` / `GitHubReleasesApiTest`, `AppVersionTest` | - |
| UP-05 | Fehler bei Download oder Installation | umgesetzt, Test nur mit Gerät/Server möglich | `ApkPreCheck`, `InstallStatus` / `GitHubApkDownloaderTest`, `InstallStatusTest` | Download-Fehler getestet; ein echter Installationsfehler und "installierte Version bleibt" nur auf dem Gerät |
| SE-01 | Nur HTTPS mit gültigem Zertifikat | umgesetzt und getestet | `OkHttpFactory`, `ServerAddress`, `network_security_config.xml` / `TlsAndCancellationTest`, `ServerAddressTest` | - |
| SE-02 | Keine Zugangsdaten und Inhalte in Logs | umgesetzt und getestet | `SourceRulesTest` (kein Logging im Quelltext) | Inhalte in Absturzberichten des Systems nicht prüfbar |
| SE-03 | Netzzugriffe nur zu Nextcloud, GitHub, Abonnements | umgesetzt und getestet | `SourceRulesTest`, `SourceHardeningTest`, `GitHubDownloadApi` / `GitHubDownloadApiTest` | - |
| SE-04 | Keine Android-Datensicherung | umgesetzt, Test nur mit Gerät/Server möglich | `AndroidManifest.xml` (`allowBackup="false"`, `data_extraction_rules.xml`) | Kein automatischer Test; nur per Prüfung des gebauten Manifests oder auf dem Gerät (`bmgr`) feststellbar |

**Zählung:** 81 umgesetzt und getestet, 25 umgesetzt, Test nur mit Gerät/Server möglich, 1 teilweise.

**Nicht "umgesetzt und getestet" (Kurzgrund):**

- **teilweise:** keine.
- **offen:** keine.
- **Nur mit dem echten Server prüfbar:** KO-02, SY-01, ER-11, ER-12, UP-01 (dort zusätzlich kein GitHub-Repository). Seit 09.12.2026 abends ist SY-01 am Testserver zum Teil bestätigt (siehe Zeile SY-01); KO-02, KO-04, KO-06, ER-11 und ER-12 sind nicht geprüft.
- **Nur mit einem Gerät prüfbar:** KO-03, SY-06, AN-01, AN-11, AN-14, AN-16, AN-17, GE-14, IM-01, IM-03, IM-05, ER-03, ER-04, ER-05, ER-07, DA-01, UP-03, SE-04.
- **Nur mit Gerät und signierter Release-APK prüfbar:** UP-02, UP-05 (Installation, Fehlerfall; Release-Schlüssel gibt es noch nicht).

Weitere Einschränkungen bei Zeilen mit "umgesetzt und getestet" stehen in der Spalte "Grund" (z. B. echter 401 nach Widerruf, Rückschreiben gegen den Server).

### Was den echten Server oder ein Gerät braucht

Die vollständigen Listen mit Prüfanweisungen stehen in `docs/prototyp-ergebnisse.md` ("Was den echten Server braucht", 17 Punkte, und "Was ein Gerät braucht", 13 Punkte); sie werden hier nicht wiederholt. Für die MUSS-Anforderungen kommt diese Zuordnung dazu (Nummern = Punkte in jener Datei):

- **Server (Stand 09.12.2026 abends: CalDAV-Abgleich, Schreiben, Rechte und Serien-Rundlauf teilweise am Testserver bestätigt, Einzelheiten in `docs/architektur.md` 14.2; Login Flow, Widerruf, Einladungen, Erinnerungen in geteilten Kalendern und Fremddateien offen):** Login Flow v2 (Nr. 2) für KO-02, KO-04, KO-06, SE-01; CalDAV-Abgleich und Schreiben (Nr. 4 bis 8, 16) für SY-01, SY-04, SY-07, SY-08; Kalenderliste und Rechte (Nr. 5, 11) für KA-01, TE-14; Serien und Fremdprogramme (Nr. 14, 15) für TE-12, TE-13, WH-06; persönliche Erinnerungen in geteilten Kalendern (Nr. 9, 10) für ER-11, ER-12.
- **Gerät:** genaue Alarme, Neuplanung, Akku (Nr. 1 bis 5) für ER-03 bis ER-05, ER-07; Unschärfe und Akzentfarbe (Nr. 6, 7) für DA-01; .ics und "Zum Kalender hinzufügen" (Nr. 8) für IM-01, IM-03, IM-05; Update per PackageInstaller (Nr. 9) für UP-02, UP-03, UP-05; WorkManager-Takt (Nr. 10) für SY-06; Zeitzonennamen (Nr. 12) für TE-12; Rückkehr aus dem Browser (Nr. 13) für KO-02.
- **Zusätzlich, nicht in jener Datei:** Keystore auf dem Gerät (KO-03, `KeystoreDeviceTest`), Datensicherung abgeschaltet (SE-04, Manifest und `bmgr`), Gesten mit echten Touch-Ereignissen (AN-08, GE-01 bis GE-15, `*GesturesInstrumentedTest`; Wochen-, Monats- und Tagesgesten am 09.12.2026 auf dem Emulator grün, Rest siehe Zeilen oben), Querformat und Drehen (AN-11), Neustart nach Abmelden und Wipe im eigenen Prozess (KO-06, `WiringDeviceTest`).
- **Entscheidung des Projektinhabers nötig:** Name des öffentlichen GitHub-Repositories (UP-01), Release-Schlüssel und Signierung wie bei KeyPass Mobile (UP-02), Entwicklerverifizierung von Google (Abschnitt 5).

## 12. Stand der SOLL-Anforderungen (Stufe 2)

Stand: 09.12.2026 spätabends, nach der Server-Prüfung (Commits `bcb47fc` bis `0ca224e`; vorher nach Commit fdc542b, Stufe 2, gebaut gegen Mocks). Grundlage: `ANFORDERUNGEN.md` (Spalte "Prio" = SOLL). Eine Zeile je SOLL-Anforderung, 26 Zeilen. Bedeutung von "Stand" wie in Abschnitt 11. "Gegen Mocks getestet" heißt: mindestens ein JVM-Test prüft das Verhalten gegen Attrappen (`FakeDavServer`, `MockWebServer`); "Prüfung nur mit Server/Gerät" heißt: der entscheidende Teil ist nicht geprüft. "Am Testserver bestätigt" heißt: die Server-Seite hat `:servercheck` am 09.12.2026 gegen einen echten Nextcloud-Testserver bestätigt (Plan und Ergebnis: `docs/servertest-plan.md`); was noch ein Telefon braucht, steht in der letzten Spalte. "Teilweise bestätigt" wäre: Technik bestätigt, ein Teil des Ergebnisses nicht beobachtet (aktuell keine Zeile).

Nicht in dieser Tabelle: FR-03 (öffentlicher Link) und alle KANN-Punkte, beide außerhalb von Stufe 2.

**Zählung:** 10 umgesetzt und gegen Mocks getestet, 8 am Testserver bestätigt (KA-04, KA-05, FR-01, FR-02, FR-04, FR-05, ER-08, ER-09), 0 am Testserver teilweise bestätigt, 7 umgesetzt, Prüfung nur mit Server/Gerät (TE-06, TE-10, TN-01, TN-03, WI-01 bis WI-03), 1 teilweise (KA-08, ohne FR-03), 0 offen. Vor der Server-Prüfung: 14, 11, 1, 0; nach dem ersten Lauf: 10, 7 bestätigt, 1 teilweise bestätigt (FR-04), 7, 1, 0.

| ID | Kurztitel | Stand | Nachweis | Was der Server oder ein Gerät noch bestätigen muss |
|---|---|---|---|---|
| TE-04 | Ortsvorschläge | umgesetzt und gegen Mocks getestet | `LocationSuggestions`, `EventQueries` / `EventComfortCoreTest`, `EventComfortModelTest`, `FormComfortTest` | Nur Darstellung der Auswahlliste auf dem Gerät. |
| TE-05 | Eigene Farbe pro Termin | umgesetzt und gegen Mocks getestet | `EventColors`, `EditEngine`, `OccurrenceMaterializer` / `EventComfortCoreTest`, `MigrationEventColorTest`, `DetailComfortTest` | Dass Nextcloud und der Webkalender die geschriebenen CSS3-Farbnamen so anzeigen; Farben anderer Programme außerhalb der Palette. |
| TE-06 | Sichtbarkeit | umgesetzt, Prüfung nur mit Server/Gerät | `EventFields`, `FormModel`, `LocalStore` / `EventComfortCoreTest`, `FormComfortTest` | Dass Nextcloud die Klasse (`CLASS`) beim Empfänger eines geteilten Kalenders wirklich als belegt oder unsichtbar zeigt (Konto 2); vom Servercheck nicht abgedeckt, Handprüfung Nr. 22. |
| TE-09 | Duplizieren | umgesetzt und gegen Mocks getestet | `EventService`, `DetailModel` / `EventServiceTest`, `DetailComfortTest`, `SyncUploadTest` | Menü "Mehr" auf dem Gerät. |
| TE-10 | Termin teilen | umgesetzt, Prüfung nur mit Server/Gerät | `EventSharing` (`:ical`), `ShareSheet`, `ShareText` / `EventComfortTest`, `DetailComfortTest` | Android-Teilen-Menü, Dateiübergabe (`share_paths.xml`) und Annahme der .ics in einer anderen App nur auf dem Gerät. |
| TN-01 | Teilnehmer einladen | umgesetzt, Prüfung nur mit Server/Gerät | `AttendeeLines`, `EventService`, `ContactSearch`, `AttendeeSearch` / `AttendeeServiceTest`, `AttendeeEditingTest`, `ContactSearchTest`, `AttendeeSearchTest` | Dass der Server für ORGANIZER und ATTENDEE wie geschrieben Einladungen verschickt, bei Entfernen eines Teilnehmers CANCEL sendet, und die CardDAV-Kontaktsuche (Adressbuch) auf dem echten Server (Servercheck b15). Nutzersuche über Principals siehe FR-01 (am Testserver bestätigt). **Einladungen (b15) nicht geprüft** (Planung nicht erlaubt, Testkonten ohne Mailadresse). |
| TN-02 | Antworten sehen | umgesetzt und gegen Mocks getestet | `Attendees`, `AttendeeViews`, `DetailModel` / `AttendeeEditingTest`, `DetailInvitationTest` | Dass die Antworten anderer (PARTSTAT) nach einem Abgleich vom Server tatsächlich ankommen. |
| TN-03 | Auf Einladungen antworten | umgesetzt, Prüfung nur mit Server/Gerät | `EventService`, `AttendeeLines`, `DetailModel` / `AttendeeServiceTest`, `DetailInvitationTest` | Dass die Antwort (PARTSTAT) beim Organisator ankommt (Servercheck b15, **nicht gelaufen**, bleibt offen); Warteschlange offline ist gegen Mocks getestet. |
| TN-04 | Fremde Einladung nur lesbar | umgesetzt und gegen Mocks getestet | `Invitations`, `EventFields`, `EventService` / `AttendeeEditingTest`, `DetailInvitationTest` | - |
| KA-04 | Kalender anlegen und umbenennen | am Testserver bestätigt | `CalendarAdminService`, `CalendarSlug`, `DavClient` (MKCALENDAR, PROPPATCH) / `CalendarAdminServiceTest`, `DavCalendarAdminTest`, `CalendarAdminModelTest` | Bestätigt (b1, b2, b1b): MKCALENDAR 201, PROPPATCH 207 mit Name und Farbe; gleicher Name nach dem Löschen gibt 405, weil der Papierkorb die Adresse hält. Offen: Darstellung der Meldung bei vergebenem Namen auf dem Gerät. |
| KA-05 | Kalender löschen | am Testserver bestätigt | `CalendarAdminService`, `SyncGate`, `DavClient` (DELETE) / `CalendarAdminServiceTest`, `DavCalendarAdminTest`, `CalendarAdminModelTest` | Bestätigt (b17): Der gelöschte Kalender landet im Papierkorb und bleibt in der Home-Liste mit `nc:deleted-at` (die App filtert ihn). Endgültig löscht nur `X-NC-CalDAV-No-Trashbin: 1` (204), das die App nicht sendet. Offen: Dialog auf dem Gerät. |
| KA-06 | Verwaltung nur online | umgesetzt und gegen Mocks getestet | `OnlineActions`, `CalendarAdminService` / `CalendarAdminServiceTest`, `CalendarAdminModelTest`, `SubscriptionServiceTest` | - |
| KA-08 | Kalender-Einstellungen | teilweise | `CalendarAdminScreens`, `CalendarAdminModel` / `CalendarAdminModelTest` | Ohne den öffentlichen Link (FR-03, nicht gebaut); Darstellung auf dem Gerät noch in der Emulator-Prüfung. |
| FR-01 | Kalender teilen (Nutzer und Gruppen) | am Testserver bestätigt | `CalendarSharingService`, `SharePrincipals`, `DavRequests` (principal-property-search) / `CalendarSharingServiceTest`, `DavSharingTest`, `SharingModelTest` | Bestätigt (b11): Freigabe 200, `oc:invite` mit Principal und `common-name`; die Principal-Suche findet Nutzer und Gruppen (`calendar-user-type` GROUP, `email-address` leer); Gruppenfreigabe von Hand geprüft (nicht von der Suite): Mitglieder sehen sie nur lesend, direkte Freigabe plus Gruppe ergibt Lesen und Schreiben; eine Freigabe an einen unbekannten Nutzer gibt 200 und wird still übergangen. Offen: Escaping von `+` und `%20` in Principal-Adressen mit solchen Zeichen, Bedienung auf dem Gerät. |
| FR-02 | Berechtigung je Freigabe | am Testserver bestätigt | `CalendarSharingService`, `DavClient` (POST), `CalendarParsing` (`oc:invite`) / `CalendarSharingServiceTest`, `DavSharingTest`, `SharingModelTest` | Bestätigt (b12, b13): Empfänger mit Lesen: kein Schreiben, Binden, Entbinden, `oc:read-only` = 1; mit Lesen und Schreiben schreibt er wirklich (leeres `oc:read-only`, App liest `false`); Entfernen nimmt den Kalender weg. Der Empfänger sieht die Kopie als "<Name> (<Besitzer>)" mit der Adresse `<Slug>_shared_by_<Besitzer>`, die App entfernt den Anhang (Commit `08dd3d1`). |
| FR-04 | Abonnements anzeigen | am Testserver bestätigt | `SubscriptionPolicy`, `SubscriptionService`, `DavClient`, `CalendarListSync` / `SubscriptionServiceTest`, `SubscriptionSyncTest`, `DavSharingTest`, `SyncUploadTest` | Bestätigt (b14): Das Abo steht mit `cs:source` in der Liste; mit `X-NC-CalDAV-Webcal-Caching: On` füllt der Server den Zwischenspeicher (Probe: 57 Termine sofort; Endlauf: 58 Objekte aufgelistet, 58 Termine über den App-Weg gelesen). `sync-collection` taugt für Abonnements nicht (207 mit 0 Objekten und Token `http://sabre.io/ns/sync/1` bzw. `InvalidSyncToken`, weil Nextcloud kein Änderungsprotokoll führt); die App liest Abonnements deshalb über `calendar-query` (ETag-Liste) und `multiget` (50 je Stapel), ohne Sync-Token, ohne ctag-Abkürzung (Commit `c005168`); Schutz vor leerer Liste mit 10 Minuten Abstand (`0bcf45b`, `0ca224e`). Der Modus der Hintergrundjobs (AJAX oder Webcron) war nicht die Ursache. `SubscriptionPolicy.STRATEGY = SERVER_CACHE` bestätigt. Offen: Darstellung auf dem Gerät; Kosten: ein `calendar-query` je Abonnement und Abgleich. |
| FR-05 | Neues ICS-Abonnement | am Testserver bestätigt | `SubscriptionService`, `DavClient` / `SubscriptionServiceTest`, `DavSharingTest`, `SharingModelTest` | Bestätigt (b14): MKCOL mit `cs:subscribed` gibt 201, das Abo erscheint als Abo in der Liste; Die Termine kommen über den Zwischenspeicher des Servers (siehe FR-04). Der Server begrenzt auf etwa 10 neue Kalender oder Abos je Stunde (429). |
| ER-08 | Änderungsbenachrichtigungen | am Testserver bestätigt | `ChangeNotificationService`, `ChangeNotifications`, `ActivityEntry`, `AndroidChangeNotifier` / `ChangeNotificationTest`, `ChangeNotificationModelTest`, `DavActivityTest`, `MigrationNotifyChangesTest` | Bestätigt (b16): Die Felder der Activity-API sind anders als angenommen: `user` (Urheber), `subject_rich` mit nummerierten Parametern (`event1`, `calendar1`), `event` = {id = UID, name, link}; nicht vorhanden sind `affecteduser`, `subject_id`, `*_self` und die Kalenderadresse. Der Parser ist angepasst (Commit `6cc642b`, `25f8dcb`). Zusammengefasste Einträge kann der Server abschneiden (UIDs fehlen), clientseitig nicht behebbar, fail-open. Der Servertext "Sie haben hat den Kalender ... aktualisiert" ist ein Fehler von Nextcloud. Offen: die Benachrichtigung selbst auf dem Gerät. |
| ER-09 | Eigene Änderungen ohne Meldung | am Testserver bestätigt | `ChangeNotificationService`, `SyncEngine` (ETag-Echo), `DavClient` / `ChangeNotificationTest`, `DavActivityTest` | Bestätigt (b16): Eigene Änderungen werden nur über `user` gleich der eigenen Benutzer-ID erkannt (die App nimmt sie aus dem `current-user-principal`, nicht aus dem Login-Namen); beim Empfänger eines geteilten Kalenders erscheinen die Änderungen des Besitzers und umgekehrt. Offen: Verhalten auf dem Gerät. |
| SU-01 | Suche | umgesetzt und gegen Mocks getestet | `EventSearch`, `SearchLogic` / `EventSearchTest`, `SearchLogicTest`, `SearchModelTest` | Nur Handhabung der Tastatur auf dem Gerät. |
| SU-02 | Trefferliste | umgesetzt und gegen Mocks getestet | `SearchItems`, `SearchScreen` / `EventSearchTest`, `SearchModelTest` | - |
| WI-01 | Monats-Widget | umgesetzt, Prüfung nur mit Server/Gerät | `MonthWidget` (Glance), `WidgetBuilders` / `WidgetBuildersTest` | Layout nach DESIGN 6.13 überarbeitet (Emulator-Prüfung check6, Design-Durchsicht): Monat mit Punkten und Blättern im Widget, Woche als sieben Spalten mit Balken, Texte je Sprache. Das echte Zeichnen auf dem Startbildschirm (Glance), das Zurücksetzen des Blätterns um Mitternacht und der Nachtmodus nur auf dem Gerät; getestet ist das Datenmodell. |
| WI-02 | Wochen-Widget | umgesetzt, Prüfung nur mit Server/Gerät | `WeekWidget` (Glance), `WidgetBuilders` / `WidgetBuildersTest` | Wie WI-01; sieben Spalten mit Balken. |
| WI-03 | Widgets bleiben aktuell | umgesetzt, Prüfung nur mit Server/Gerät | `WidgetRefresher` (nur mit platziertem Widget), Mitternachtsalarm / `WidgetRefresherTest` | Aktualisierung nach Abgleich, nach eigener Änderung und um Mitternacht auf dem Gerät (Alarm, Energiesparen). |
| WI-04 | Tippen auf das Widget | umgesetzt und gegen Mocks getestet | `WidgetIntents`, `WidgetTargets`, `MainActivity` / `WidgetTargetsTest`, `AppScreensWidgetTest` | Der echte Tipp auf dem Startbildschirm; offenes Formular wartet (Annahme in Abschnitt 5). |
| DA-04 | Englisch | umgesetzt und gegen Mocks getestet | `AppLocale`, `generateLocaleConfig`, `strings*.xml` / `AppLocaleTest`, `TranslationCompletenessTest`, `ReminderTextFormatterEnglishTest` | Gilt auch für die Widgets (Texte je Sprache); 8 englische Screenshots geprüft. Sprachwahl pro App in den Android-Einstellungen und 12/24 Stunden in Englisch nur auf dem Gerät. |
