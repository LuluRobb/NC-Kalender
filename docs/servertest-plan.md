# Servertest-Plan (Nextcloud-Testserver)

Prüft die App gegen einen echten Nextcloud-Testserver mit zwei Testkonten. Der automatische Teil ist die Suite `:servercheck`, der Rest sind Handprüfungen auf dem Telefon.

**Stand 09.12.2026 (abends):** Die Suite ist einmal gegen den Testserver gelaufen (Nextcloud 35.0.3 hinter einem Reverse-Proxy). Endlauf: 24 Prüfungen OK, b15 übersprungen, Aufräumen OK, keine Reste. Was damit beantwortet ist, was offen bleibt und was neu gefunden wurde, steht in Abschnitt 6. Die Handprüfungen (Abschnitt 4) sind noch nicht gelaufen; sie sind um das ergänzt, was der Servercheck schon abdeckt.

## 1. Zugangsdaten bereitstellen (außerhalb des Repos)

1. In Nextcloud je Testkonto: Einstellungen > Sicherheit > Geräte & Sitzungen > App-Passwort erstellen (Name z. B. "nck-servercheck"). Das normale Passwort nie verwenden.
2. Datei `%USERPROFILE%\.nck\server-check.properties` anlegen (Ordner `.nck` ggf. neu):

```
server=https://cloud.example.org
user1=<Anmeldename Konto 1>
password1=<App-Passwort Konto 1>
user2=<Anmeldename Konto 2>
password2=<App-Passwort Konto 2>
# optional
allowWrite=true
allowScheduling=true
subscriptionUrl=https://example.org/kalender.ics
```

- `server`: Basisadresse, nur `https`, mit Unterpfad falls der Server unter einem läuft.
- `allowWrite=true` schaltet die Schreibprüfungen frei. Ohne die Zeile laufen nur die Leseprüfungen.
- `allowScheduling=true` schaltet zusätzlich die Einladungsprüfung (b15) frei, weil der Server dabei echte Mails senden kann. Gilt nur zusammen mit `allowWrite=true`. Beim ersten Lauf stand die Zeile auf `false`.
- `subscriptionUrl`: öffentliche ICS-Adresse für die Abo-Prüfung, ohne sie wird die übersprungen. Die Adresse wird in Ausgaben und Aufzeichnungen zu `https://subscription.invalid/source` maskiert.
- Beide Konten sollten eine Mailadresse im Profil haben, sonst wird die Einladungsprüfung übersprungen (die Testkonten des ersten Laufs hatten keine, auch deshalb wurde b15 übersprungen). Fehlt die Datei, werden alle Prüfungen sauber mit einem Hinweis übersprungen (so geprüft).
- Die Suite kennt genau zwei Konten (`user1`, `user2`) und die Abo-Adresse. Eine Gruppenfreigabe kann sie nicht prüfen; sie wurde von Hand geprüft (Abschnitt 6).
- Host, Nutzerkennungen und Passwörter erscheinen nie im Klartext in Ausgaben und Aufzeichnungen (Host wird zu `server.invalid`, Konten zu `user1`/`user2`).
- Der Servercheck lief am 09.12.2026 abends und noch einmal nach den Korrekturen aus den Durchsichten (nach `361b19e` und zuletzt nach `0bcf45b`: 24 OK, b15 übersprungen, Aufräumen OK, kein 429, Aufzeichnungen sauber; b14: 58 Objekte aufgelistet, 58 Termine gelesen). Vor der nächsten serverrelevanten Änderung erneut laufen lassen.
- **Höchstens ein bis zwei Läufe pro Stunde:** Der Testserver antwortet nach etwa 10 angelegten Kalendern oder Abos je Stunde mit 429. Ein Lauf legt mehrere an.
- Auf einem neuen Rechner: In `local.properties` muss `sdk.dir` mit Schrägstrichen stehen (`C:/Users/<Name>/AppData/Local/Android/Sdk`); die Schreibweise mit maskierten Rückwärtsstrichen ließ Gradle scheitern.

## 2. Suite starten

```
NCK_PACKAGE=S2-0 bash tools/gradle-locked.sh :servercheck:serverCheck --console=plain
```

`gradlew test` startet die Suite nie (die Live-Prüfungen tragen das JUnit-Tag `live` und sind dort ausgeschlossen); dort laufen nur Offline-Tests zu Konfiguration, Maskierung und Überspringen ohne Datei, Auswertung der Themenfarbe a2b; 31 Tests, Stand 14.12.2026). Jede Prüfung druckt eine Ergebniszeile `[a1] OK - ...`, `FEHLER` oder `UEBERSPRUNGEN`. Rohantworten (bereinigt) landen in `servercheck/recorded/` (git-ignoriert, erst nach Durchsicht ins Repo). Der Sanitizer maskiert auch base64- und prozentkodierte Formen von Login, Host und Abo-Adresse, entfernt den Capabilities-Block "theming" und die link-Felder und schreibt einen Text mit verbliebenem Treffer gar nicht; die Aufzeichnungen des ersten Laufs sind durchgesehen und frei von Host, Konten, Abo-Adresse, Theming-Name und Instanz-ID.

## 3. Was die Suite automatisch prüft

Haken = im Lauf vom 09.12.2026 bestanden. Die Ergebnisse im Einzelnen: Abschnitt 6.

Lesen (immer, ändert nichts, gibt keinen Termininhalt aus):

- [x] a1 `status.php`: Version, Wartungsmodus
- [x] a2 Capabilities (OCS): dav, activity, Teilen vorhanden
- [ ] a2b Capabilities (OCS), Themenfarbe (Akzentfarbe aus Nextcloud, DA-01, DA-07; gebaut und übersetzt, Auswertung offline getestet mit `ThemeSummaryTest`, der Lauf gegen den echten Server steht aus und braucht die Freigabe des Projektinhabers): liest nur `theming.color` mit dem Client und Parser der App (`RemoteApiFactory.serverThemingApi`, `GET /ocs/v2.php/cloud/capabilities`) und gibt nur eine Zeile `ERGEBNIS Akzentfarbe a2b` mit "Farbe vorhanden/gueltig", "keine verwendbare Farbe" oder "kein Themenblock" aus, nie den Farbwert, nie Name, Slogan oder Adressen des Themenblocks. Läuft mit dem Anmeldedaten-Konto wie a2, ändert nichts
- [x] a3 current-user-principal und calendar-home-set beider Konten, Mailadressen, Standardkalender
- [x] a4 Kalenderliste mit dem Parser der App: Namen, Farben, Rechte, Arten (eigen, geteilt, Abo, Papierkorb, Posteingang)
  - [x] Farbe: Anzahl eigener Kalender ohne Schreibrechte und ob sie `write-properties` haben (eine Zeile `ERGEBNIS Farbe a4`, ohne Namen)
- [x] a5 sync-collection Erstabgleich je Kalender (nur Anzahl)
- [x] a6 calendar-multiget einiger Termine, Lesen mit `EventReader` (nur Anzahl und Fehlerklasse)

Schreiben (nur mit `allowWrite=true`, nur im selbst angelegten Kalender `nck-check-<Zeitstempel>`, der am Ende auch bei Fehlern gelöscht wird):

- [x] b1 MKCALENDAR, b2 PROPPATCH Name und Farbe
- [x] b3 PUT neu (`If-None-Match: *`), zweites Anlegen wird abgelehnt
- [x] b4 GET und ETag (jetzt mit `Accept-Encoding: identity`, sonst trägt der ETag-Header einen Kompressions-Suffix des Proxys), b5 PUT mit `If-Match`, b6 falscher `If-Match` gibt 412
- [x] b7 sync-collection Delta, b8 DELETE und Löschung im Delta
- [x] b9 Serie mit Ausnahme über `EventEditor`: nach dem Server unverändert (verlustfrei)
- [x] b10 Erinnerungen (VALARM) nach dem Server unverändert
- [x] b11 Teilen an user2 nur lesen, b12 lesen und schreiben (user2 schreibt wirklich), b13 Freigabe entfernen; jeweils `oc:invite` und Rechte aus Sicht von user2
  - [x] Farbe b11 (nur lesen) und b12 (lesen und schreiben): user2 setzt mit `updateCalendar` die Farbe der geteilten Kopie, liest sie mit dem App-Parser zurück, die Farbe des Besitzers bleibt `#FF8800`
  - [x] Farbe b13: user2 entfernt die Farbe der Kopie mit rohem PROPPATCH `remove` (Best Effort, nur Ergebnis festhalten)
  - [x] Farbe b13, Gruppenfreigabe (nur lesen): die Gruppe wird mit der Principal-Suche gefunden (Name oder Kennung aus dem optionalen Schlüssel `shareGroup`: eine Gruppe, in der beide Testkonten Mitglied sind; genau ein Treffer mit gleichem Namen oder gleicher Kennung, sonst wird die Prüfung übersprungen; ohne den Schlüssel auch), user2 als Mitglied setzt die Farbe der Kopie, liest sie zurück, die Farbe des Besitzers bleibt, danach `remove` (Best Effort) und Freigabe entfernen
- [x] b14 Abo anlegen und auflisten (nur mit `subscriptionUrl`). Bestätigt: Anlegen, Auflisten, Termine aus dem Server-Zwischenspeicher (nach `0bcf45b`: 58 Objekte über `calendar-query` aufgelistet, 58 Termine über `multiget` gelesen). `sync-collection` taugt für Abonnements nicht (0 Objekte, `InvalidSyncToken`) und ist als Befund festgehalten, die App liest sie über `calendar-query` und `multiget`
  - [x] Farbe b14: Abo-Farbe mit `updateCalendar` ohne Caching-Header setzen und in `listing.subscriptions` zurücklesen
- [ ] b15 Einladung an user2 (Posteingang oder Standardkalender), Antwort `PARTSTAT=ACCEPTED` kommt bei user1 an (nur mit `allowScheduling=true`). **Nicht gelaufen** (Planung nicht erlaubt, Testkonten ohne Mailadresse), bleibt offen
- [x] b16 Activity-API: Urheber der letzten Änderungen (user1, user2), mit den echten Feldern und dem Parser der App
- [x] b17 Testkalender löschen (landet im Papierkorb von Nextcloud)
- [x] b1b gleicher Kalendername nach dem Löschen: Statuscode wird festgehalten (405/409 heißt, der Papierkorb hält den Namen; am Testserver 405), danach Aufräumen und endgültiges Löschen des Papierkorb-Eintrags mit dem Header `X-NC-CalDAV-No-Trashbin: 1`; das Ergebnis steht ehrlich in der Ausgabe

Hinweise: Am Ende steht genau eine Zeile `[cleanup]`: `OK`, oder `WARNUNG` mit der Liste dessen, was von Hand im Webkalender zu prüfen ist (Kalender, Abo, Einladungs-UID bei user2, Papierkorb-Eintrag). Das Aufräumen prüft über die Home-Liste (gelöschte Kalender bleiben dort mit `nc:deleted-at` stehen). Eigene Einträge werden nur am Namensteil (Slug) des aktuellen Laufs erkannt, nicht an älteren Läufen. Nach einem Abbruch bleibt höchstens `nck-check-...` (und `nck-check-sub-...`) übrig, dann im Webkalender löschen. Schlägt eine Prüfung fehl, laufen die übrigen weiter, abhängige werden übersprungen. Einzelne Lesefehler des Servers (z. B. 502) sind ein Befund statt eines Abbruchs.

## 4. Handprüfung auf dem Telefon

Alle Punkte mit Testkonto 1, wenn nichts anderes steht. Erwartung jeweils kursiv. Vom Servercheck sind die Server-Seiten schon bestätigt (Hinweis "Server:" je Punkt); auf dem Telefon bleibt, ob die App sie auf dem Gerät auch so zeigt und bedient. Punkt 15 und die Stufe-2-Punkte ab 16 sind neu; die Punkte 35 bis 46 (Stufe 3, mehrere Konten) sind ebenfalls neu und brauchen beide Testkonten; Punkt 24 bis 27 stammen aus der Rückmeldung zur App vom 09.12.2026, Punkt 28 bis 34 aus der Karte im Formular (TE-03, 10.12.2026).

Stufe 1:

- [ ] 1. Anmeldung mit Login Flow v2: Serveradresse eingeben, Browser öffnet, zustimmen. *Konto ist angemeldet, in Nextcloud unter Sicherheit steht ein neues Gerät.* (Server: Der Servercheck nutzt App-Passwörter und prüft Login Flow nicht; die Antwort hinter dem Proxy ist offen.)
- [ ] 2. Anmeldung mit Zwei-Faktor (TOTP) am Testkonto. *Anmeldung klappt nach dem zweiten Faktor, kein Passwort-Dialog in der App.*
- [ ] 3. Erster Abgleich. *Alle Kalender und Termine erscheinen, Farben und Namen wie im Web, Dauer plausibel, kein Fehlerhinweis. Gelöschte Kalender aus dem Papierkorb erscheinen nicht.* (Server: Kalenderliste und sync-collection bestätigt.)
- [ ] 4. Termin in der App anlegen. *Erscheint im Webkalender mit gleicher Zeit und Titel.* (Server: PUT mit `If-None-Match: *` bestätigt.)
- [ ] 5. Termin in der App ändern. *Änderung im Web sichtbar.* (Server: PUT mit `If-Match` bestätigt.)
- [ ] 6. Termin in der App löschen. *Im Web weg.*
- [ ] 7. Termin im Web anlegen, ändern, löschen. *App zeigt alles nach dem nächsten Abgleich (Pull-to-Refresh oder Intervall).* (Server: Delta mit Löschungen bestätigt.)
- [ ] 8. Erinnerung: Termin in ca. 10 Minuten mit Erinnerung 5 Minuten vorher. *Benachrichtigung kommt auf die Minute genau, auch bei gesperrtem Bildschirm.*
- [ ] 9. Offline ändern: Flugmodus, Termin ändern, Flugmodus aus. *Änderung wird danach hochgeladen und steht im Web.*
- [ ] 10. Konflikt: Termin in der App offline ändern, denselben im Webkalender anders ändern, Netz an. *App meldet den Konflikt, keine Änderung geht still verloren.* (Server: Ein falscher `If-Match` gibt 412, das ist die Grundlage.)
- [ ] 11. Serie: Einzelnen Termin einer Serie in der App ändern. *Im Web nur dieser Termin geändert, Rest unverändert.* (Server: Serie mit Ausnahme und zwei Erinnerungen kommt verlustfrei zurück.)
- [ ] 12. Geteilter Kalender (von Testkonto 2 nur lesen geteilt). *In der App sichtbar mit dem Namen ohne Anhang "(Besitzer)" und mit "Geteilt von ...", Bearbeiten gesperrt.* (Server: Rechte `oc:read-only`, kein Schreiben, Binden, Entbinden bestätigt.)
- [ ] 13. Update-Prüfung ausschalten (Einstellungen). *Es gehen keine Anfragen an GitHub, App meldet kein Update.*
- [ ] 14. Abmelden. *App-Passwort ist in Nextcloud widerrufen, lokale Daten weg.*
- [ ] 15. Neu: App-Passwort in Nextcloud widerrufen, während die App angemeldet ist (KO-04). *Nach dem nächsten Abgleich meldet die App "Anmeldung abgelehnt" und bietet die erneute Anmeldung an; lokale Daten bleiben bis dahin erhalten.* (Der Servercheck prüft den echten 401 nach Widerruf nicht.)

Stufe 2 (neu):

- [ ] 16. Kalender anlegen, umbenennen, löschen in der App (KA-04 bis KA-06). *Im Webkalender erscheint, wechselt und verschwindet er; er liegt danach im Papierkorb. Ein Kalender mit dem Namen eines gerade gelöschten gibt eine verständliche Meldung (der Server antwortet 405, weil der Papierkorb den Namen hält).* (Server: MKCALENDAR 201, PROPPATCH 207, DELETE bestätigt.)
- [ ] 17. Kalender freigeben an Testkonto 2 (FR-01, FR-02): erst nur lesen, dann lesen und schreiben, dann entfernen; außerdem Gruppe suchen und freigeben. *Testkonto 2 sieht den Kalender mit den passenden Rechten; Entfernen nimmt ihn wieder weg; Nutzer und Gruppen erscheinen in der Suche.* (Server: Freigabe, Rechte, Entfernen und Principal-Suche bestätigt, Gruppenfreigabe von Hand.)
- [ ] 18. Abonnement hinzufügen (FR-04, FR-05) mit einem öffentlichen Feiertags-Feed. *Es erscheint als Abo, schreibgeschützt; die Feiertage erscheinen nach dem Abgleich (nicht mehr von einem Cron-Job abhängig); Abonnements melden keine Änderungen.* (Server: Anlegen, Lesen und Termine bestätigt, 58 Termine.)
- [ ] 19. Termin mit Teilnehmern, Einladung und Antwort (TN-01 bis TN-03) mit zwei Konten mit Mailadresse und freigeschalteter Planung. *Einladung kommt beim Empfänger an, die Antwort beim Organisator, Entfernen sendet eine Absage.* (Server: nicht geprüft, b15 offen.)
- [ ] 20. Änderungsbenachrichtigung (ER-08, ER-09): Schalter "Bei Änderungen durch andere benachrichtigen" in den Kalender-Einstellungen eines mit Testkonto 1 geteilten Kalenders einschalten (die Glocke in der Seitenleiste gibt es nicht mehr), Testkonto 2 ändert, legt an, löscht einen Termin. *Meldung auf dem Telefon mit Kalender und Termin; eigene Änderungen melden nichts; mehr als 5 Änderungen werden eine Sammelmeldung.* (Server: Activity-Felder bestätigt; abgeschnittene Sammeleinträge des Servers sind clientseitig nicht behebbar.)
- [ ] 21. Widgets (WI-01 bis WI-04): Monats- und Wochen-Widget platzieren, Termin ändern, Mitternacht abwarten, Widget antippen. *Widget aktualisiert sich, Blättern setzt sich um Mitternacht zurück, Tippen öffnet Tag oder Termin.*
- [ ] 22. Termin teilen, duplizieren, Farbe und Sichtbarkeit (TE-05, TE-06, TE-09, TE-10), Suche (SU-01). *Android-Teilen gibt eine gültige .ics, die Kopie landet im Standardkalender, die Terminfarbe erscheint im Webkalender, ein als privat markierter Termin ist für Testkonto 2 im geteilten Kalender nicht lesbar.*
- [ ] 23. Sprache (DA-04): Systemsprache oder Sprache für diese App auf Englisch stellen. *Alle Texte, Widgets und Erinnerungen englisch, 12/24 Stunden folgt dem Gerät.*
- [ ] 24. Ripple (Rückmeldung beim Drücken): Plus-Symbol "Termin anlegen" in der oberen Leiste (ein Icon-Button, kein schwebender Button), gefüllte Knöpfe, Chips, Icon-Buttons, Farbkreise (auch der Kreis "Eigene Farbe"), Griffe der Regler im Farbwähler, Wochentagskreise, Schalter, Zähler-Knöpfe in Hell und Dunkel antippen und halten. *Auf allen anklickbaren Elementen erscheint ein Material-Ripple, auf Icon-Buttons, Farbkreisen, Wochentagskreisen, Schalter-Knopf und Zähler-Knöpfen rund und ungebunden, auf gefüllten Flächen etwas kräftiger; das Ripple fühlt sich nicht zu schwach oder zu stark an.* (Im Emulator nicht aufnehmbar; Punkt 4 in `docs/DESIGN.md` 1.)
- [ ] 25. Zeile der Seitenleiste (KA-07, KA-02): Auf eine Zeile tippen, auf den Stift tippen, auf den Farbpunkt tippen, die Zeile eines geteilten und eines nur lesbaren Kalenders probieren, mit TalkBack durchgehen. *Tippen auf die Zeile blendet den Kalender ein oder aus; der Stift öffnet die Kalender-Einstellungen (auch bei geteilten, nur lesbaren und Abo-Kalendern); der Farbpunkt ist nur Anzeige und öffnet nichts (helle Farben haben eine dünne Kontur); keine Glocke; TalkBack liest "<Name> anzeigen, <Hinweis>" als einen Schalter und den Stift getrennt.*
- [ ] 26. Kalenderfarbe (KA-03, immer die Serverfarbe): In den Kalender-Einstellungen eines eigenen Kalenders eine Palettenfarbe wählen; dann "Eigene Farbe" öffnen (Vorschau, Regler Farbton, Sättigung, Helligkeit mit TalkBack, Hex-Feld mit ungültigem Wert und mit einem eingefügten #RRGGBBAA, "Abbrechen", "OK"); danach im Flugmodus eine Farbe wählen; dann die Farbe eines mit Testkonto 2 geteilten Kalenders (nur lesend) und eines Abonnements ändern; zuletzt die Einstellungen eines Systemkalenders (z. B. Geburtstage) öffnen. *Die gewählte Farbe steht auch im Webkalender; "Eigene Farbe" ist danach gewählt, die Schrift auf Terminen bleibt lesbar; im Flugmodus erscheint der Dialog "Keine Verbindung" und die Farbe bleibt unverändert; bei einem geteilten Kalender ändert sich die Farbe nur für Testkonto 1, nicht für den Besitzer; ein Abonnement kann seine Farbe ändern; ein Systemkalender zeigt keinen Abschnitt "Farbe"; ein kleiner Drehkreis am Titel zeigt das Speichern ohne Sprung im Layout; es gibt keinen Schalter "Farbe auch auf dem Server ändern" und kein "Zurücksetzen" mehr.* (Server: PROPPATCH mit Farbe auf eigenen, geteilten (Nutzer und Gruppe) und Abo-Kalendern bestätigt, b2, b11 bis b14.)
- [ ] 27. Navigation: Seitenleiste öffnen, Kontokopf (Profil) antippen, Zurück. Danach Tab Einstellungen > Konten (vorher "Konto"), Zurück. *Aus der Seitenleiste führt Zurück direkt in den Kalender; über den Tab Einstellungen bleibt Zurück bei der Einstellungs-Wurzel (AN-18).*
- [ ] 28. Karte aus dem Formular öffnen (TE-03): Termin anlegen, im Feld "Ort" einen Text eintragen (z. B. eine bekannte Adresse), rechts im Feld auf das Karten-Symbol tippen ("Ort auf der Karte wählen"). *Der Bildschirm "Ort wählen" öffnet, die Karte springt nach der automatischen Suche zum ersten Treffer (Text wie eine Adresse; ein Meeting-Link oder eine E-Mail-Adresse im Ort wird beim Öffnen nicht gesucht), die Nadel steht in der Mitte, unten steht die Adresse; unten links ist der Herkunftshinweis "© OpenFreeMap © OpenMapTiles © OpenStreetMap-Mitwirkende" zu lesen. Mit leerem Feld öffnet die Karte über Deutschland, die Position des Geräts wird beim Öffnen nicht gelesen. Antippen der Quellenangabe unten links öffnet die OSM-Seite (Urheberrecht) im Browser. Die Karte öffnet nie von selbst, auch nicht beim Tippen im Feld.* (Nicht geprüft: der echte Kartenclient der App mit Host-Liste und User-Agent, bisher nur auf dem Emulator mit vorübergehender Verdrahtung.)
- [ ] 29. Suche und Auswahl: im Suchfeld einen Ort eingeben und mit der Such-Taste absenden, Treffer antippen, die Karte verschieben und zoomen, "Übernehmen" antippen. *Gesucht wird erst beim Absenden, nie beim Tippen; bis zu 5 Treffer mit Name und Detail; unter Zoom 15 steht "Zum Auswählen näher heranzoomen." und "Übernehmen" ist gesperrt; nach Stillstand der Karte steht die Adresse an der Nadel; "Übernehmen" schließt die Karte und ERSETZT den Text im Feld "Ort" durch eine kurze Adresse (z. B. "Musterstraße 12, 12345 Musterstadt"); alle anderen Eingaben des Formulars bleiben.*
- [ ] 30. Zurück auf der Karte: den Ort im Formular belassen, Karte öffnen, etwas verschieben, Zurück (Pfeil und Systemgeste). *Der Text im Feld "Ort" bleibt unverändert.*
- [ ] 31. "Mein Standort" (echter Standort): (a) Berechtigung verweigern, (b) beim nächsten Mal verweigern und "Nicht mehr fragen" wählen, dann "Einstellungen" im Hinweis antippen, (c) nur "ungefähr" erlauben, (d) genau erlauben, (e) den Standort des Geräts ausschalten und "Einstellungen" antippen. *(a) und (b) Hinweis "Ohne Standortfreigabe ...", bei (b) mit "Einstellungen" (öffnet die App-Einstellungen); (c) Karte zentriert mit Zoom 13 und dem Hinweis "Nur ungefährer Standort."; (d) Zoom 17 und die Adresse am Standort; (e) "Der Standort ist ausgeschaltet." mit "Einstellungen" (öffnet die Standort-Einstellungen). Die App fragt den Standort nur auf Tippen und nie im Hintergrund.* (Nicht geprüft: echtes GPS und der Berechtigungsdialog.)
- [ ] 32. Karte ohne Internet: Flugmodus an, Formular öffnen, Karte öffnen, suchen, verschieben; danach Flugmodus aus, "Erneut versuchen" antippen, falls "Karte konnte nicht geladen werden." erscheint. *Der Hinweis "Offline. ..." erscheint, das Formular bleibt voll nutzbar, kein eingegebener Text geht verloren; schon geladene Kartenbereiche bleiben sichtbar; nach dem Flugmodus lädt die Karte wieder. Bekannt: Schlägt das Laden des Stils offline fehl, steht "Karte konnte nicht geladen werden." (mit "Erneut versuchen").*
- [ ] 33. Datenschutz der Karte: Während Punkt 28 bis 31 `adb logcat` mitlesen, nach dem Abmelden in der Dateiliste der App nachsehen. *Im Log stehen keine Adressen, Koordinaten oder Suchtexte. Nach "Abmelden" (KO-06) gibt es im App-Ordner (`files/`) keine `mbgl-offline.db` (auch nicht `-journal`, `-wal`, `-shm`). Die App fragt Karten- und Suchdienste nur, solange die Karte offen ist.*
- [ ] 34. Detailansicht und Abschluss: einen Termin mit Ort öffnen. *Die Detailansicht zeigt den Ort ohne Karten-Symbol; es öffnet sich keine externe Karten-App.*

Stufe 3 (mehrere Konten, KO-01, KO-06 bis KO-11; neu, braucht Testkonto 1 und Testkonto 2 auf demselben Server, Entwurf `docs/architektur.md` 16). Die Anmeldung im Browser (Login Flow v2) macht der Projektinhaber von Hand, Agenten geben dort keine Passwörter ein:

- [ ] 35. Update von der Version mit einem Konto (KO-11): Vorher in der alten Version bis 0 wartende Änderungen abgleichen (Einstellungen > Synchronisation), dann die neue APK darüber installieren. Die neue Version gleicht vor der Bereinigung nicht ab: was vorher nicht gesendet wurde, ist verloren. *Die App startet bei "Mit Nextcloud verbinden", die alten lokalen Daten sind weg, die Geräte-Einstellungen (Design, Wochenbeginn, Intervall) sind erhalten. In Nextcloud ist das alte Gerät unter Sicherheit weg (Widerruf im Hintergrund); wenn der Server nicht erreichbar war, erscheint einmal ein Hinweis.*
- [ ] 36. Konto 1 anmelden (KO-02): Einrichtung wie Punkt 1. *Kalender erscheinen, Einstellungen > Konten zeigt "Aktives Konto" mit Server und Benutzer und keine weiteren Konten, darunter "Konto hinzufügen".*
- [ ] 37. Konto 2 hinzufügen (KO-08): Vorher im Browser vom Webkonto abmelden (die Custom Tabs teilen die Browser-Sitzung; der Hinweis steht unter dem Feld "Serveradresse"). Einstellungen > Konten > "Konto hinzufügen", anmelden mit Testkonto 2. *Kurzer App-Neustart, Einrichtung im Hinzufügen-Modus mit "Zurück zu <Name>", danach Kalender von Konto 2, in Nextcloud ein zweites Gerät, in der Liste Konto 2 aktiv und Konto 1 unter "Weitere Konten". Ohne Berechtigungsschritt, wenn die Berechtigungen schon erteilt sind.*
- [ ] 38. Wechseln in beide Richtungen (KO-07, KO-09): In Einstellungen > Konten auf Konto 1 tippen, dann auf Konto 2. *Overlay "Wechsle zu <Name> ...", kurzer Neustart, danach nur die Termine des jeweiligen Kontos. Eine Erinnerung (Punkt 8) kommt nur für das aktive Konto, das Widget (Punkt 21) zeigt nach dem Wechsel die Termine des aktiven Kontos, Benachrichtigungen des anderen Kontos sind weg. Nach dem Wechsel läuft ein Abgleich.*
- [ ] 39. Konto doppelt hinzufügen (KO-08): "Konto hinzufügen" und mit Testkonto 1 anmelden, obwohl es schon in der Liste steht. *Meldung "Konto bereits vorhanden", kein neues Konto in der Liste, in Nextcloud kein übrig gebliebenes Gerät (Kandidat wurde widerrufen).*
- [ ] 40. Hinzufügen abbrechen (KO-08): "Konto hinzufügen", im Browser nicht anmelden, Zurück bzw. "Zurück zu <Name>". Zweite Variante: bis zur Zustimmung im Browser gehen, dann in der App abbrechen. *Neustart ins vorige Konto, keine Spuren in der Liste; in Nextcloud kein zusätzliches Gerät (bei der zweiten Variante widerrufen).*
- [ ] 41. Inaktives Konto abmelden mit Warnung (KO-10): Eine nicht hochgeladene Änderung in Konto 2 erzeugen (auf Konto 2 wechseln, Flugmodus an, Termin ändern, auf Konto 1 wechseln, den Flugmodus erst danach ausschalten). Menü der Zeile von Konto 2 > "Abmelden". *Dialog nennt die Anzahl nicht hochgeladener Änderungen von Konto 2; nach "Abmelden" verschwindet Konto 2 ohne Neustart aus der Liste, Konto 1 bleibt unverändert, in Nextcloud ist das Gerät von Konto 2 widerrufen (oder es erscheint einmal ein Hinweis, wenn der Server nicht erreichbar war).*
- [ ] 42. Aktives Konto abmelden (KO-06): Bei zwei Konten das aktive abmelden. *Neustart, das andere Konto kommt hoch (das zuletzt benutzte), nur wenn keines übrig ist, "Mit Nextcloud verbinden".*
- [ ] 43. App-Passwort eines inaktiven Kontos widerrufen (KO-04, KO-09): In Nextcloud das Gerät von Konto 2 widerrufen, während Konto 1 aktiv ist. *Die Liste zeigt Konto 2 weiter normal (kein Prüfen im Hintergrund). Nach dem Wechsel auf Konto 2: Hinweis "Anmeldung abgelehnt" mit "Erneut anmelden", lokale Daten und wartende Änderungen sind noch da.*
- [ ] 44. Remote-Wipe eines inaktiven Kontos (KO-09): In Nextcloud für das Gerät von Konto 2 "Gerät löschen" auslösen, Konto 1 ist aktiv. Dann auf Konto 2 wechseln. *Nach dem Wechsel wird der Wipe bemerkt: Konto 2 ist gelöscht, das andere Konto (Konto 1) kommt hoch, einmalig erscheint der Hinweis "Die Daten eines Kontos wurden auf Anweisung des Servers vom Gerät gelöscht." Konto 1 ist unverändert.*
- [ ] 45. Geräte-Einstellungen sind global (D3): Wochenbeginn und Design ändern, Konto wechseln. *Beide Konten zeigen dieselben Werte.*
- [ ] 46. Neustart des Handys mit zwei Konten. *Das zuletzt aktive Konto kommt hoch, Erinnerungen nur für dieses (ER-05), die andere Konto-Zeile bleibt erhalten.*

Akzentfarbe aus Nextcloud (DA-01, DA-07; neu, Testkonto 1; für Nr. 50 braucht der Projektinhaber Administratorrechte auf dem Testserver, Agenten ändern dort nichts). Erwartung jeweils kursiv:

- [ ] 47. Eigene Farbe ändern (DA-01): In Nextcloud unter den persönlichen Einstellungen (Erscheinungsbild) die eigene Primärfarbe auf eine deutliche Farbe setzen, z. B. Orange. In der App "Jetzt synchronisieren" (Einstellungen > Synchronisation). *Nach dem Lauf wechselt der Akzent (Heute-Kreis, Buttons, Schalter, Links, Widgets) auf diesen Farbton, in Hell und Dunkel lesbar (die Helligkeit ist angepasst), Flächen bleiben neutral, Jetzt-Linie und "Löschen" bleiben rot, Kalender- und Terminfarben unverändert.*
- [ ] 48. Jeder Wert der Einstellung (DA-07): Einstellungen > Darstellung > "Akzentfarbe": Nextcloud, Hintergrundbild, Standard, jeweils auch bei Hell und Dunkel. *Nextcloud = Farbe aus Nr. 47. Hintergrundbild = Systemakzent (Android 12 und neuer), ohne lesbare Systemfarbe Standardblau. Standard = festes Blau. Der Wechsel färbt App und Widgets sofort um, die Einstellung bleibt nach einem Neustart.*
- [ ] 49. Start ohne Netz (DA-07, Abschnitt 17 der Anforderungen): Nach Nr. 47 Flugmodus an, App beenden (aus der Übersicht wischen), App starten. *Schon das erste Bild zeigt den Akzent aus Nextcloud, kein Aufblitzen in Blau; "Jetzt synchronisieren" meldet offline, die Farbe bleibt.*
- [ ] 50. Benutzeranpassung abgeschaltet (DA-01): Der Administrator schaltet in Nextcloud die Anpassung des Erscheinungsbilds durch Nutzer ab (oder setzt eine eigene Administratorfarbe). Danach "Jetzt synchronisieren". *Der Akzent folgt der Farbe des Administrators statt der eigenen.*
- [ ] 51. Neutrale und extreme Farben (DA-01, D2): Eigene Farbe auf Schwarz, Weiß oder ein Grau setzen, danach auf ein sehr helles Gelb und ein sehr dunkles Blau, jeweils synchronisieren. *Neutrale Farben ergeben Standardblau. Gelb und Marineblau ergeben einen erkennbaren, lesbaren Akzent (Text im Akzent mindestens 4,5:1, in Hell und Dunkel).*
- [ ] 52. Konten und Farbe (nur mit Stufe 3, KO-07, DA-07): Testkonto 2 hat eine andere eigene Farbe. Auf Konto 2 wechseln, dann zurück. *Nach dem Wechsel gilt sofort beim Start die Farbe des gerade aktiven Kontos, die Einstellung "Akzentfarbe" bleibt für beide gleich (D3).*

## 5. Nach dem Lauf

- Ergebniszeilen und Fehlschläge an den Orchestrator geben.
- `servercheck/recorded/` durchsehen: Kein Klarname, keine Adresse, kein fremder Termininhalt. Erst dann daraus Regressionstests bauen und committen.
- App-Passwörter der Testkonten in Nextcloud widerrufen, wenn der Test vorbei ist.

## 6. Ergebnis des ersten Laufs (09.12.2026)

Lauf ohne Konfigurationsdatei: alle Prüfungen sauber übersprungen, Hinweis gedruckt. Lauf mit Konfiguration (zwei Testkonten, `allowWrite=true`, `allowScheduling=false`, öffentlicher Feiertags-Feed als Abo): 24 OK, b15 übersprungen, `[cleanup]` OK, keine Reste auf dem Server. Server: Nextcloud 35.0.3 hinter einem Reverse-Proxy (openresty).

**Beantwortet (Server, `docs/architektur.md` 14.2):**

- **Kalender anlegen, ändern, löschen:** MKCALENDAR 201, PROPPATCH 207. Ein Kalender mit dem Namen eines gelöschten gibt 405, weil der Papierkorb die Adresse hält; gelöschte Kalender stehen weiter in der Home-Liste mit `nc:deleted-at` (die App filtert sie in `CalendarParsing`). Endgültig löscht `DELETE` mit dem Header `X-NC-CalDAV-No-Trashbin: 1` (204).
- **PUT und Bedingungen:** `If-None-Match: *` gibt 201 mit sauberem ETag-Header, ein zweites Anlegen 412. Ein falscher `If-Match` gibt 412, `If-Match: ""` ebenfalls 412. **Ein leerer `If-Match`-Header wird vom Server ignoriert (Überschreiben ohne Prüfung!)**; die App sendet ihn nie (Wächter `sendable()`).
- **ETag hinter dem Proxy:** Der Proxy komprimiert GET-Antworten und hängt `-gzip` oder `-zstd` an den ETag-Header; solche ETags lehnt `EtagRules` ab, und als `If-Match` geben sie 412. Abhilfe: GET mit `Accept-Encoding: identity` (b4 jetzt OK). Die ETags in PROPFIND (`getetag`), `sync-collection` und `calendar-multiget` sind immer sauber. Die App entpackt gzip selbst (auch `x-gzip`) und lehnt andere Kodierungen ab.
- **sync-collection:** Erstabgleich und Delta mit Löschungen funktionieren. Serie mit Ausnahme und zwei VALARMs kommen verlustfrei zurück (TE-13).
- **Freigaben:** POST der Freigabe 200; `oc:invite` nennt Principal, `common-name` und `oc:read` oder `oc:read-write`. Empfänger mit Lesen: kein Schreiben, Binden, Entbinden, `oc:read-only` = 1. Empfänger mit Lesen und Schreiben: Schreiben, Binden, Entbinden, ein leeres `oc:read-only`-Element (die App liest es als `false`). Der Empfänger sieht die geteilte Kopie als Anzeigename "<Name> (<Anzeigename des Besitzers>)" mit der Adresse `<Slug>_shared_by_<Besitzer>`; die App entfernt den Anhang bei fremden Kalendern (die Oberfläche zeigt "Geteilt von ..."). Entscheidung des Projektinhabers: Gleiche Namen eigener und geteilter Kalender bleiben in Benachrichtigungen und Konfliktliste mehrdeutig (akzeptiert). Freigabe entfernen funktioniert; eine Freigabe an einen unbekannten Nutzer gibt 200 und wird still übergangen. Gruppenfreigabe (`principal:principals/groups/<Gruppe>`) funktioniert (von Hand mit einer Gruppe der Testkonten geprüft, nicht von der Suite): erscheint in `oc:invite` mit `common-name`, Mitglieder sehen sie nur lesend; direkt Lesen und Schreiben plus Gruppenfreigabe ergibt Lesen und Schreiben. Die Principal-Suche findet Nutzer und Gruppen (`calendar-user-type` GROUP), das Feld `email-address` ist leer. `nc:owner-displayname` im Namensraum der Nextcloud stimmt.
- **Activity-API** (OCS v2, Filter `calendar`): Felder `activity_id`, `app`, `type` (`calendar` oder `calendar_event`), `user` (Urheber), `subject`, `subject_rich`, `message(_rich)`, `object_type`, `object_id`, `objects`, `link`, `icon`, `datetime`. **Nicht vorhanden:** `affecteduser`, `subject_id`, `*_self`, Kalenderadresse. Rich-Parameter `event` und `calendar`, in zusammengefassten Einträgen nummeriert (`event1`, `calendar1` ...); `event` = {id = UID, name, link}, `calendar` = {id numerisch, name = Name des Besitzers}. Eigene Änderungen nur über `user` gleich der eigenen Benutzer-ID (die App nimmt sie aus dem `current-user-principal`, nicht aus dem Login-Namen). Beim Empfänger erscheinen die Änderungen des Besitzers und umgekehrt. Zusammengefasste Einträge kann der Server abschneiden (UIDs hinter der Grenze fehlen): clientseitig nicht behebbar, die App meldet dann im Zweifel (fail-open). Der Servertext "Sie haben hat den Kalender ... aktualisiert" ist ein Fehler von Nextcloud, nicht der App.
- **Abonnements:** MKCOL mit `cs:subscribed` gibt 201, das Abo steht mit `cs:source` in der Liste. Mit `X-NC-CalDAV-Webcal-Caching: On` füllt der Server den Zwischenspeicher (Probe: 57 Termine sofort; Endlauf: 58 Objekte aufgelistet, 58 Termine über den App-Weg gelesen); `PROPFIND` Tiefe 1 und `calendar-query` listen alle Objekte mit normalen ETags. **`sync-collection` taugt für Abonnements nicht** (207 mit 0 Objekten und dem Token `http://sabre.io/ns/sync/1` in einer Probe, `InvalidSyncToken` im Servercheck-Lauf), weil Nextcloud für Abonnements kein Änderungsprotokoll führt. Das war die Ursache der früheren "0 Termine". Der Modus der Hintergrundjobs des Testservers (AJAX oder Webcron, `cron.php` antwortet mit success) war nicht die Ursache. Entscheidung: `SubscriptionPolicy.STRATEGY = SERVER_CACHE` bestätigt, `LIST_ONLY` nicht nötig; die App liest Abonnements über `calendar-query` und `multiget` (Commit `c005168`).
- **Ratenbegrenzung:** Der Server antwortet nach etwa 10 angelegten Kalendern oder Abos je Stunde mit 429. Der Servercheck sollte höchstens ein- bis zweimal je Stunde laufen.

**Farbe von Teilnehmern und Abonnements (Lauf vom 09.12.2026, a4, b11 bis b14):**

- Geteilter Kalender, nur lesen und lesen und schreiben: user2 setzt mit `updateCalendar` die Farbe seiner Kopie (PROPPATCH ok), der App-Parser liest sie zurück (`#33AA77`, `#7733AA`), die Farbe des Besitzers bleibt `#FF8800`. Die Farbe gilt also je Nutzer.
- Rohes PROPPATCH `remove` auf `calendar-color` der Kopie: 207 mit Status 204, danach liefert die Liste wieder die Farbe des Besitzers (`#FF8800`).
- Gruppenfreigabe (nur lesen, Lauf 2 am 09.12.2026): user2 als Mitglied setzt `#55AACC` auf der Kopie (PROPPATCH ok), die Liste gibt `#55AACC` zurück, die Farbe des Besitzers bleibt `#FF8800`, rohes `remove` gibt 207 und danach wieder die Farbe des Besitzers, die Freigabe lässt sich entfernen. Die Farbe gilt also auch für Gruppenfreigaben je Nutzer. Die App speichert für geteilte Kalender immer `ShareKind.UNKNOWN` (Benutzer- und Gruppenfreigabe sind für sie nicht unterscheidbar), deshalb gilt die Farbänderung für jede geteilte Kalenderart; beide Fälle sind damit geprüft. Andere Freigabearten (zum Beispiel Teams) sind nicht geprüft.
- Abonnement: `updateCalendar` ohne Caching-Header setzt die Farbe, die Liste (`listing.subscriptions`) gibt `#2266BB` zurück.
- a4: Das Testkonto hat keine eigenen Kalender ohne Schreibrechte (0), die Aussage zu `write-properties` bei Systemkalendern bleibt offen.

**Offen (nach dem Lauf):**

- **Einladungen und Planung (b15):** nicht geprüft (keine Mails erlaubt, Testkonten ohne Mailadresse). Betrifft TN-01, TN-03 und ER-09 für Einladungen.
- **Widerruf des App-Passworts (KO-03, KO-04, KO-06, "Server Nr. 3"):** nicht Teil des Servercheck; deckt die Handprüfung Nr. 14 und Nr. 15 ab.
- Login Flow v2 hinter dem Proxy, Zwei-Faktor, Pünktlichkeit, alles auf dem Gerät: Handprüfungen Abschnitt 4.
- Erinnerungen pro Nutzer in geteilten Kalendern mit drei Nutzern (ER-11, ER-12), `x-nc-scheduling: false` beim Import (Server Nr. 9, 10 in 14.2): nicht geprüft.
- Anonymisierte echte ICS-Dateien aus anderen Programmen (Outlook mit Windows-Zone): nicht geprüft.
