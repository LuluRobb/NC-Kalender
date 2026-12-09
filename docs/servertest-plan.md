# Servertest-Plan (Nextcloud-Testserver)

Prüft die App gegen einen echten Nextcloud-Testserver mit zwei Testkonten. Der automatische Teil ist die Suite `:servercheck`, der Rest sind Handprüfungen auf dem Telefon.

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
- `allowScheduling=true` schaltet zusätzlich die Einladungsprüfung (b15) frei, weil der Server dabei echte Mails senden kann. Gilt nur zusammen mit `allowWrite=true`.
- `subscriptionUrl`: öffentliche ICS-Adresse für die Abo-Prüfung, ohne sie wird die übersprungen. Die Adresse wird in Ausgaben und Aufzeichnungen zu `https://subscription.invalid/source` maskiert.
- Beide Konten sollten eine Mailadresse im Profil haben, sonst wird die Einladungsprüfung übersprungen. Fehlt die Datei, werden alle Prüfungen mit Hinweis übersprungen.
- Host, Nutzerkennungen und Passwörter erscheinen nie im Klartext in Ausgaben und Aufzeichnungen (Host wird zu `server.invalid`, Konten zu `user1`/`user2`).

## 2. Suite starten

```
NCK_PACKAGE=S2-0 bash tools/gradle-locked.sh :servercheck:serverCheck --console=plain
```

`gradlew test` startet die Suite nie (die Live-Prüfungen tragen das JUnit-Tag `live` und sind dort ausgeschlossen); dort laufen nur Offline-Tests zu Konfiguration, Maskierung und Überspringen ohne Datei. Jede Prüfung druckt eine Ergebniszeile `[a1] OK - ...`, `FEHLER` oder `UEBERSPRUNGEN`. Rohantworten (bereinigt) landen in `servercheck/recorded/` (git-ignoriert, erst nach Durchsicht ins Repo).

## 3. Was die Suite automatisch prüft

Lesen (immer, ändert nichts, gibt keinen Termininhalt aus):

- [ ] a1 `status.php`: Version, Wartungsmodus
- [ ] a2 Capabilities (OCS): dav, activity, Teilen vorhanden
- [ ] a3 current-user-principal und calendar-home-set beider Konten, Mailadressen, Standardkalender
- [ ] a4 Kalenderliste mit dem Parser der App: Namen, Farben, Rechte, Arten (eigen, geteilt, Abo, Papierkorb, Posteingang)
- [ ] a5 sync-collection Erstabgleich je Kalender (nur Anzahl)
- [ ] a6 calendar-multiget einiger Termine, Lesen mit `EventReader` (nur Anzahl und Fehlerklasse)

Schreiben (nur mit `allowWrite=true`, nur im selbst angelegten Kalender `nck-check-<Zeitstempel>`, der am Ende auch bei Fehlern gelöscht wird):

- [ ] b1 MKCALENDAR, b2 PROPPATCH Name und Farbe
- [ ] b3 PUT neu (`If-None-Match: *`), zweites Anlegen wird abgelehnt
- [ ] b4 GET und ETag, b5 PUT mit `If-Match`, b6 falscher `If-Match` gibt 412
- [ ] b7 sync-collection Delta, b8 DELETE und Löschung im Delta
- [ ] b9 Serie mit Ausnahme über `EventEditor`: nach dem Server unverändert (verlustfrei)
- [ ] b10 Erinnerungen (VALARM) nach dem Server unverändert
- [ ] b11 Teilen an user2 nur lesen, b12 lesen und schreiben (user2 schreibt wirklich), b13 Freigabe entfernen; jeweils `oc:invite` und Rechte aus Sicht von user2
- [ ] b14 Abo anlegen und auflisten (nur mit `subscriptionUrl`)
- [ ] b15 Einladung an user2 (Posteingang oder Standardkalender), Antwort `PARTSTAT=ACCEPTED` kommt bei user1 an (nur mit `allowScheduling=true`)
- [ ] b16 Activity-API: Urheber der letzten Änderungen (user1, user2)
- [ ] b17 Testkalender löschen (landet im Papierkorb von Nextcloud)
- [ ] b1b gleicher Kalendername nach dem Löschen: Statuscode wird festgehalten (405/409 heißt, der Papierkorb hält den Namen), danach Aufräumen und Papierkorb-Eintrag des Testkalenders löschen; das Ergebnis steht ehrlich in der Ausgabe

Hinweise: Am Ende steht genau eine Zeile `[cleanup]`: `OK`, oder `WARNUNG` mit der Liste dessen, was von Hand im Webkalender zu prüfen ist (Kalender, Abo, Einladungs-UID bei user2, Papierkorb-Eintrag). Nach einem Abbruch bleibt höchstens `nck-check-...` (und `nck-check-sub-...`) übrig, dann im Webkalender löschen. Schlägt eine Prüfung fehl, laufen die übrigen weiter, abhängige werden übersprungen.

## 4. Handprüfung auf dem Telefon

Alle Punkte mit Testkonto 1. Erwartung jeweils kursiv.

- [ ] Anmeldung mit Login Flow v2: Serveradresse eingeben, Browser öffnet, zustimmen. *Konto ist angemeldet, in Nextcloud unter Sicherheit steht ein neues Gerät.*
- [ ] Anmeldung mit Zwei-Faktor (TOTP) am Testkonto. *Anmeldung klappt nach dem zweiten Faktor, kein Passwort-Dialog in der App.*
- [ ] Erster Abgleich. *Alle Kalender und Termine erscheinen, Farben und Namen wie im Web, Dauer plausibel, kein Fehlerhinweis.*
- [ ] Termin in der App anlegen. *Erscheint im Webkalender mit gleicher Zeit und Titel.*
- [ ] Termin in der App ändern. *Änderung im Web sichtbar.*
- [ ] Termin in der App löschen. *Im Web weg.*
- [ ] Termin im Web anlegen, ändern, löschen. *App zeigt alles nach dem nächsten Abgleich (Pull-to-Refresh oder Intervall).*
- [ ] Erinnerung: Termin in ca. 10 Minuten mit Erinnerung 5 Minuten vorher. *Benachrichtigung kommt auf die Minute genau, auch bei gesperrtem Bildschirm.*
- [ ] Offline ändern: Flugmodus, Termin ändern, Flugmodus aus. *Änderung wird danach hochgeladen und steht im Web.*
- [ ] Konflikt: Termin in der App offline ändern, denselben im Webkalender anders ändern, Netz an. *App meldet den Konflikt, keine Änderung geht still verloren.*
- [ ] Serie: Einzelnen Termin einer Serie in der App ändern. *Im Web nur dieser Termin geändert, Rest unverändert.*
- [ ] Geteilter Kalender (von Testkonto 2 nur lesen geteilt). *In der App sichtbar, Bearbeiten gesperrt.*
- [ ] Update-Prüfung ausschalten (Einstellungen). *Es gehen keine Anfragen an GitHub, App meldet kein Update.*
- [ ] Abmelden. *App-Passwort ist in Nextcloud widerrufen, lokale Daten weg.*

## 5. Nach dem Lauf

- Ergebniszeilen und Fehlschläge an den Orchestrator geben.
- `servercheck/recorded/` durchsehen: Kein Klarname, keine Adresse, kein fremder Termininhalt. Erst dann daraus Regressionstests bauen und committen.
- App-Passwörter der Testkonten in Nextcloud widerrufen, wenn der Test vorbei ist.
