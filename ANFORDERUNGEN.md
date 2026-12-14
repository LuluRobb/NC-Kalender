# NC Kalender - Anforderungen (Stand 10.12.2026, mit dem Projektinhaber abgestimmt, Gestaltung inzwischen in `docs/DESIGN.md`)

Eigenständige Android-App, die den Samsung-Kalender vollständig ersetzt und Termine direkt mit dem eigenen Nextcloud-Server abgleicht.
Schwerpunkte:

1. Ein vollwertiger **Alltagskalender** mit Arbeitswoche, Woche, Monat und Tagesansicht, bedienbar mit Gesten.
2. **Eigener Abgleich** (CalDAV) mit eigener Datenbank auf dem Handy. Alles funktioniert auch **offline**, Änderungen werden nachgereicht, sobald der Server wieder erreichbar ist.
3. **Nextcloud-Funktionen** direkt in der App: geteilte Kalender und Gruppenkalender, Einladungen, Freigaben, Abonnements.

Prioritäten: **MUSS** = MVP, **SOLL** = zweite und dritte Ausbaustufe, **KANN** = später / optional.
Die Zuordnung zu den Ausbaustufen hat der Projektinhaber am 08.12.2026 bestätigt (Abschnitt 18). Einträge mit **(Annahme)** enthalten einen Punkt, der in den Gesprächen nicht ausdrücklich entschieden wurde. Alle Annahmen stehen gesammelt in Abschnitt 20.2.

Stand: 08.12.2026. Grundlage sind die Antworten des Projektinhabers aus der gemeinsamen Anforderungsrunde und seine Antworten auf die offenen Fragen der ersten Entwürfe (ebenfalls 08.12.2026). Eingearbeitet ist außerdem seine zweite Rückmeldung zum damaligen HTML-Prototyp (Klickdummy, am 10.12.2026 entfernt) vom 08.12.2026: Tagesansicht als Terminliste (AN-05, AN-19), Doppeltippen in den Wochenansichten (GE-15) und ausgewählter Tag im Monat (GE-05). Die Umsetzung (Tagesliste als Vollbild-Liste mit neutralen Zeilen und Farbbalken, getönter Kreis im Monat) hat er am 08.12.2026 bestätigt.

Festgelegte Rahmenbedingungen:

- App-Name **"NC Kalender"**. Die App ist **inoffiziell**: "Nextcloud" ist eine Marke der Nextcloud GmbH, deshalb sagt die Beschreibung (Repo, Releases) ausdrücklich, dass es ein inoffizieller Kalender für Nextcloud ist, und die App verwendet kein Nextcloud-Logo. Der Ordner- und Projektname "NextCloud Kalender" bleibt unverändert.
- Nur Android, **ab Android 13**. Alle Zielgeräte erfüllen das.
- Die App arbeitet nur mit dem **eigenen Nextcloud-Server** (Nextcloud AIO, aktuelle Version, installiert am 07.12.2026, mehrere Nutzer und Gruppen, gültiges TLS-Zertifikat).
- Der Server ist **nur im Heimnetz oder per VPN** erreichbar. Die App ist deshalb "offline-first": Sie zeigt immer die lokale Datenbank und gleicht ab, wenn der Server erreichbar ist.
- **Eigener CalDAV-Abgleich und eigene lokale Datenbank.** Kein DAVx5, kein Android-Kalenderspeicher (CalendarContract). Andere Apps sehen die Termine deshalb nicht (Abschnitt 19). Termine von außen kommen über .ics-Dateien und "Zum Kalender hinzufügen" in die App (IM-01 bis IM-04).
- **Mehrere Nextcloud-Konten** pro Installation, aber **genau eines davon ist aktiv** (KO-01, ab Stufe 3). Nur das aktive Konto wird abgeglichen und löst Erinnerungen, Benachrichtigungen und Widgets aus (KO-09). Bis Stufe 2 genügt ein Konto.
- Anmeldung über **Nextcloud Login Flow v2** im Browser (auch mit Zwei-Faktor-Anmeldung), die App erhält ein eigenes App-Passwort.
- Sprachen **Deutsch und Englisch**, je nach Gerätesprache.
- Verteilung als APK über ein **öffentliches GitHub-Repository** und GitHub Releases, mit Update-Prüfung in der App. Lizenz **GPLv3**.
- Spätere Ausbaustufen (nicht im MVP, aber ohne Umbau möglich): **Aufgaben** (VTODO, Nextcloud Tasks), **Anhänge** an Terminen, **optimierte Tablet- und Querformat-Layouts**. Querformat muss von Anfang an funktionieren, aber nicht optimiert sein.
- Gestaltung: klare Android-Gestaltung mit leicht durchscheinenden Leisten, Seitenleiste und Sheets (DA-01). Einzige Gestaltungsvorgabe ist `docs/DESIGN.md`. Die App zeigt alle Funktionen aller Stufen wie normale App-Funktionen. Welche Stufe etwas hat, regeln nur diese Anforderungen (Abschnitt 18), sie bestimmen die Reihenfolge der Umsetzung.
- Bewusst **nicht** gewünscht: Zeitzone pro Termin, Feld "frei/belegt", App-Sperre (PIN, Fingerabdruck), eingebaute Feiertagskalender.

---

## 1. Konto und Anmeldung

| ID | Anforderung | Prio |
|----|-------------|------|
| KO-01 | **Mehrere Nextcloud-Konten** pro Installation, **genau eines davon ist aktiv**. Jedes Konto hat seine eigene lokale Datenbank, sein eigenes App-Passwort und seine eigene Warteschlange. Die Ansichten, die Suche und die Einstellungen zum Konto zeigen immer nur das aktive Konto. Alle Geräte-Einstellungen (Design, Wochenbeginn, Standarddauer, Standarderinnerungen, Sync-Intervall) gelten für alle Konten gemeinsam. Bis Stufe 2 ist ein einzelnes Konto ausreichend, mehrere Konten gehören zu Stufe 3 (Abschnitt 18). Der Entwurf steht in `docs/architektur.md` Abschnitt 16. | SOLL |
| KO-02 | **Einrichtung:** Man gibt die Serveradresse ein. Die App prüft die Adresse und startet Nextcloud Login Flow v2 im Browser. Dort meldet man sich wie gewohnt an, auch mit Zwei-Faktor-Anmeldung. Danach erhält die App ein eigenes App-Passwort. Das normale Passwort des Nutzers sieht die App nie. | MUSS |
| KO-03 | Das App-Passwort liegt verschlüsselt im Android Keystore, nie im Klartext. Es steht in Nextcloud unter den Sicherheitseinstellungen als eigenes Gerät und lässt sich dort widerrufen. | MUSS |
| KO-04 | Wird das App-Passwort ungültig (z. B. in Nextcloud widerrufen), meldet die App das und bietet die erneute Anmeldung an. Lokale Termine und noch nicht hochgeladene Änderungen bleiben dabei erhalten. | MUSS |
| KO-05 | Die Einrichtung braucht einmal eine Verbindung zum Server. Ist er nicht erreichbar, sagt die App das verständlich, z. B. "Server nicht erreichbar. Bist du im Heimnetz oder per VPN verbunden?" | MUSS |
| KO-06 | **Abmelden** in den Einstellungen (Einstellungen > Konten, KO-07), für das aktive wie für jedes andere Konto (KO-10). Abmelden löscht alle lokalen Daten **dieses Kontos** (Termine, Warteschlange, Einstellungen zum Konto, App-Passwort), nicht die Daten der anderen Konten und nicht die Geräte-Einstellungen. Danach kommt die App im zuletzt benutzten anderen Konto hoch, und nur wenn keines übrig ist, beginnt die Einrichtung neu. Gibt es noch nicht hochgeladene Änderungen, warnt die App vorher und nennt ihre Anzahl (Annahme). Ist der Server erreichbar, widerruft die App beim Abmelden ihr App-Passwort in Nextcloud (Annahme). | MUSS |
| KO-07 | **Konten-Liste und Kontowechsel:** Einstellungen > Konten zeigt das aktive Konto (Server, Benutzer, "Abmelden") und darunter die weiteren Konten mit Name und Server. Tippen auf ein weiteres Konto macht es zum aktiven Konto. Die App startet dafür kurz neu (Entscheidung des Projektinhabers: kein Umschalten im laufenden Betrieb) und zeigt währenddessen "Wechsle zu <Name> ...". Danach stehen Termine, Kalender und Einstellungen zum Konto des gewählten Kontos zur Verfügung, ein Abgleich startet. Ist bei einem Konto die Anmeldung abgelaufen (KO-04), steht das in der Liste, nach dem Wechsel erscheint der Hinweis zur erneuten Anmeldung. Aufbau: `docs/DESIGN.md` 6.13. | SOLL |
| KO-08 | **Konto hinzufügen:** In Einstellungen > Konten startet "Konto hinzufügen" die normale Einrichtung (KO-02, Login Flow v2) für ein weiteres Konto, ebenfalls mit kurzem Neustart. Die Einrichtung weist darauf hin, dass man im Browser unter Umständen noch mit einem anderen Konto angemeldet ist und sich dort zuerst abmelden soll (Custom Tabs teilen die Browser-Sitzung). **Doppelte Konten** (gleicher Server und gleicher Benutzer) lehnt die App ab ("Konto bereits vorhanden"), das neue App-Passwort wird wieder widerrufen. Ein **Abbruch** (Zurück, "Zurück zu <Name>") führt ins vorige Konto zurück, ohne Spuren und ohne übrig gebliebenes Gerät in Nextcloud (Widerruf des Kandidaten-App-Passworts, Annahme). Solange man hinzufügt, gibt es kein aktives Konto und deshalb keine Erinnerungen. | SOLL |
| KO-09 | **Nur das aktive Konto läuft:** Abgleich, Erinnerungen (Abschnitt 10), Änderungsbenachrichtigungen (ER-08) und Widgets (Abschnitt 11) gibt es nur für das aktive Konto, die anderen Konten ruhen und bleiben unverändert auf dem Gerät. Ein widerrufenes App-Passwort (KO-04) oder eine vom Server angeordnete Löschung des Geräts (Remote-Wipe) eines inaktiven Kontos fällt erst beim Wechsel auf. Wurde ein Konto auf Anweisung des Servers gelöscht, erscheint einmalig der Hinweis "Die Daten eines Kontos wurden auf Anweisung des Servers vom Gerät gelöscht.", und das nächste Konto kommt hoch. Die Konten-Seite weist darauf hin: "Erinnerungen, Benachrichtigungen und Widgets gelten nur für das aktive Konto." | SOLL |
| KO-10 | **Abmelden pro Konto:** Jedes Konto (aktiv oder nicht aktiv) lässt sich einzeln abmelden, bei weiteren Konten über das Menü in der Zeile. Es gilt KO-06 mit der Warnung vor noch nicht hochgeladenen Änderungen dieses Kontos. Das Abmelden eines nicht aktiven Kontos löscht nur dessen Daten und braucht keinen Neustart. | SOLL |
| KO-11 | **Update von der Version mit einem Konto:** Beim ersten Start nach dem Update löscht die App einmalig alle lokalen Daten der alten Einzelkonto-Installation (Datenbank, App-Passwort, Warteschlange). Die Daten werden nicht übernommen, man meldet sich neu an (Entscheidung des Projektinhabers). Die neue Version gleicht vor der Bereinigung **nicht** ab: noch nicht gesendete lokale Änderungen der alten Version gehen verloren (vom Projektinhaber akzeptiert). Empfehlung an den Nutzer: vor der Installation des Updates in der alten Version abgleichen, bis keine Änderung mehr wartet (Einstellungen > Synchronisation). Die Geräte-Einstellungen bleiben. Das alte App-Passwort widerruft die App im Hintergrund, soweit der Server erreichbar ist (Annahme). Lässt es sich nicht lesen oder nicht widerrufen (Server nicht erreichbar, Prozess endet vor Ablauf der 5 Sekunden), zeigt die App einmal den Hinweis, das Geräte-Passwort in den Sicherheitseinstellungen von Nextcloud selbst zu entfernen. | SOLL |

## 2. Synchronisation und Offline-Betrieb

| ID | Anforderung | Prio |
|----|-------------|------|
| SY-01 | Die App gleicht alle Kalender des Kontos über CalDAV direkt mit Nextcloud ab und hält eine **vollständige Kopie** in ihrer eigenen Datenbank auf dem Handy. | MUSS |
| SY-02 | Vollständig heißt: alle Termine, auch vergangene, ohne Zeitfenster. Grund: Die Suche umfasst auch vergangene Termine (SU-01), und offline soll alles verfügbar sein. (Annahme) | MUSS |
| SY-03 | **Offline-first:** Ansichten, Detailansicht und Formulare zeigen immer sofort den lokalen Stand, die App wartet nie auf den Server. Ansehen, Anlegen, Ändern, Verschieben und Löschen von Terminen funktionieren auch ohne Verbindung. | MUSS |
| SY-04 | **Warteschlange:** Änderungen ohne Verbindung werden gespeichert und in der richtigen Reihenfolge hochgeladen, sobald der Server erreichbar ist. Sie überstehen einen Neustart von App und Handy. | MUSS |
| SY-05 | **Wann abgeglichen wird:** beim Start der App, direkt nach jeder eigenen Änderung, im Hintergrund im eingestellten Intervall (SY-06) und auf Knopfdruck mit "Jetzt synchronisieren". | MUSS |
| SY-06 | **Intervall für den Hintergrund-Sync** in den Einstellungen: 15 Minuten, 1 Stunde oder nur manuell. Standard 1 Stunde (Annahme). 15 Minuten ist das kleinste Intervall, das Android für regelmäßige Hintergrundarbeit zulässt. | MUSS |
| SY-07 | **Server nicht erreichbar** ist unterwegs der Normalfall: kurzes Verbindungs-Timeout, keine Fehlermeldung bei jedem Versuch, nichts blockiert. Echte Fehler (Anmeldung abgelehnt, keine Berechtigung, Kalender gelöscht) unterscheidet die App davon und zeigt sie an. | MUSS |
| SY-08 | **Konflikt:** Wurde ein Termin auf dem Server geändert, während eine eigene Änderung desselben Termins noch wartet, überschreibt die App nichts. Sie zeigt beide Fassungen (Server und eigene Änderung), der Nutzer wählt eine. Bis dahin bleibt die eigene Änderung in der Warteschlange und der Termin ist als Konflikt erkennbar. Wurde der Termin auf dem Server gelöscht, wählt man zwischen "Eigene Fassung behalten" und "Löschung übernehmen" (Annahme). | MUSS |
| SY-09 | **Dezenter Sync-Hinweis in der Hauptansicht:** Er zeigt nur, was gerade zählt, z. B. "Offline", die Anzahl der Änderungen, die noch auf den Upload warten, und Fehler nur dann, wenn der Nutzer etwas tun muss (SY-07, KO-04). Läuft alles normal, ist nichts zu sehen. | MUSS |
| SY-10 | **Sync-Details in den Einstellungen:** Zeitpunkt des letzten erfolgreichen Syncs, wartende Änderungen und die Art eines Fehlers, falls einer besteht. Dort steht auch "Jetzt synchronisieren" (SY-05). | MUSS |

## 3. Ansichten

| ID | Anforderung | Prio |
|----|-------------|------|
| AN-01 | **Umschalter** oben, immer sichtbar, als Segmentbutton in der oberen Leiste (DA-01), mit drei Ansichten: Arbeitswoche, Woche, Monat. | MUSS |
| AN-02 | **Arbeitswoche:** fest Montag bis Freitag, unabhängig vom eingestellten Wochenbeginn. | MUSS |
| AN-03 | **Woche:** sieben Tage, beginnend mit dem eingestellten Wochenbeginn (ES-02). | MUSS |
| AN-04 | **Monat:** Alle Termine erscheinen gleich, als voll gefärbte Balken mit Titel in der Tageszelle (DA-06), ob mit Uhrzeit, ganztägig oder mehrtägig. Passen nicht alle in die Zelle, steht dort "+N" für die übrigen. | MUSS |
| AN-05 | **Tagesansicht:** ein Tag als Liste seiner Termine, ohne Zeitachse (Inhalt und Bedienung: AN-19). Sie steht **nicht** im Umschalter. Erreichbar ist sie aus der Monatsansicht (GE-06), aus dem Widget (WI-04) und aus der Änderungsbenachrichtigung "Termin gelöscht" (ER-08). Im Kopf der Liste steht der Zurück-Button (Pfeil) ganz am linken Rand, danach das Datum. Er wirkt wie die Zurück-Geste: Beide führen zurück zur Monatsansicht, und zwar zu dem Monat, in dem der gerade gezeigte Tag liegt (auch nach dem Wischen zu einem anderen Tag), mit diesem Tag ausgewählt. Wischen nach links oder rechts wechselt zum Nachbartag (GE-10). Der Umschalter bleibt sichtbar (kein Segment markiert), und Tippen auf ein Segment verlässt die Tagesansicht und öffnet die gewählte Ansicht mit dem Zeitraum, in dem der gezeigte Tag liegt (Annahme). | MUSS |
| AN-06 | Beim Start zeigt die App die **zuletzt genutzte Ansicht**. War das die Tagesansicht, startet die App in der Monatsansicht. | MUSS |
| AN-07 | **Zeitachse** in Arbeitswoche und Woche: 0 bis 24 Uhr, senkrecht scrollbar. Beim Öffnen ist so gescrollt, dass die aktuelle Uhrzeit etwas oberhalb der senkrechten Mitte steht. | MUSS |
| AN-08 | **Zoom mit zwei Fingern** (Pinch) ändert in Arbeitswoche und Woche die Höhe einer Stunde, sodass mehr oder weniger Zeit auf den Bildschirm passt. | MUSS |
| AN-09 | **Kalenderwochen (KW)** stehen im Titel von Arbeitswoche und Woche und in einer eigenen KW-Spalte der Monatsansicht, wenn in den Einstellungen eingeschaltet (ES-03). | MUSS |
| AN-10 | Überlappende Termine stehen in den Zeitachsen-Ansichten (Arbeitswoche, Woche) nebeneinander, keiner verdeckt einen anderen (Annahme). In der Tagesansicht stehen sie als aufeinanderfolgende Zeilen der Liste (AN-19). | MUSS |
| AN-11 | **Querformat** funktioniert in allen Ansichten und Formularen, ist aber nicht eigens gestaltet (TA-01). | MUSS |
| AN-12 | **Ganztägige und mehrtägige Termine** erscheinen in Arbeitswoche und Woche als Balken in einer Leiste über der Zeitachse, nicht in der Zeitachse selbst. Ein mehrtägiger Termin ist ein durchgehender Balken über alle seine sichtbaren Tage. In der Tagesansicht stehen sie am Anfang der Liste (AN-19). | MUSS |
| AN-13 | **Jetzt-Linie:** In den Zeitachsen-Ansichten markiert eine Linie die aktuelle Uhrzeit. Die aktuelle Uhrzeit steht zusätzlich in der Stundenspalte neben dieser Linie. In der Tagesansicht gibt es die Jetzt-Markierung der Liste (nur an heute): die aktuelle Uhrzeit und eine Linie mit Punkt, vor dem ersten Termin mit Uhrzeit, der nach jetzt beginnt, bzw. nach dem letzten, wenn keiner mehr folgt. Ohne Termine mit Uhrzeit gibt es sie nicht. Linie und Markierung sind immer rot, unabhängig von der Akzentfarbe (DA-01). | MUSS |
| AN-14 | **Wochenende:** In der Woche (sieben Tage) sind Samstag und Sonntag leicht hinterlegt. | MUSS |
| AN-15 | **Vergangene Termine** erscheinen leicht abgeschwächt. | MUSS |
| AN-16 | **Tab-Leiste:** angedockte Navigationsleiste unten über die volle Breite (leicht durchscheinend) mit den Tabs Kalender, Suche und Einstellungen. Sie ist auf diesen Tabs und auf den Einstellungs-Unterseiten sichtbar. Detailansicht, Formular, Wiederholung, Import, Anmeldung und Berechtigungen liegen darüber, ohne Tab-Leiste, mit Zurück-Pfeil bzw. Schließen-x in der oberen Leiste. Der Tab "Suche" ist im MVP sichtbar, reagiert aber noch nicht. Die Suche selbst kommt mit Stufe 2 (SU-01, SU-02). Hinweis: Ein Tab ohne Reaktion kann wie ein Fehler wirken, das ist bewusst so entschieden. | MUSS |
| AN-17 | **Kopfzeile der Hauptansicht:** links ein Menü-Symbol, das die Seitenleiste mit den Kalendern öffnet (KA-07). In der Mitte der Titel, in Arbeitswoche und Woche "Dezember 2026 · KW 50" (KW nur bei eingeschalteter Einstellung, ES-03), im Monat und in der Tagesansicht "Dezember 2026". Rechts "Heute" als Textbutton (GE-11) und dahinter der Plus-Button "+" für einen neuen Termin (GE-08), ein Symbol-Button mit mindestens 48 dp Trefferfläche. Der Plus-Button schwebt nicht mehr über dem Inhalt rechts unten, sondern sitzt in dieser Leiste (Entscheidung des Projektinhabers vom 10.12.2026). Der Titel bleibt einzeilig; bei Platzmangel (z. B. "Dezember 2026 · KW 50" auf 360 dp Breite) wird er verkleinert und erst zuletzt mit Auslassungspunkten gekürzt, er überlappt nie die Symbole. Darunter der Umschalter (AN-01). Es gibt kein Drei-Punkte-Menü. Maße und Aufbau: `docs/DESIGN.md`, Abschnitt 6.2. | MUSS |
| AN-18 | **Zurück** (Geste oder Taste) schließt der Reihe nach: Dialog, Sheet, Seitenleiste, Auswahl eines Termins (GE-03), Unterbildschirm, Tagesansicht (zurück zum Monat), Konto-Bildschirm, der aus der Seitenleiste geöffnet wurde (zurück direkt zum Kalender), Einstellungs-Unterseite. Im Tab "Einstellungen" wechselt Zurück zum Tab "Kalender", im Tab "Kalender" geht die App in den Hintergrund. | MUSS |
| AN-19 | **Tagesansicht, Inhalt und Bedienung:** Die Tagesansicht ist eine Terminliste (Agenda) des Tages, wie im Samsung-Kalender, ohne Zeitachse, Stundenspalte und Raster. Obere Leiste (mit dem Plus-Button, AN-17), Umschalter und Navigationsleiste bleiben wie in den anderen Ansichten. Reihenfolge: zuerst ganztägige und mehrtägige Termine (längere zuerst, dann nach Beginn) mit "Ganztägig" in der Zeitspalte, danach, durch eine Trennlinie abgesetzt, die Termine mit Uhrzeit nach Beginn, Ende und Titel. Mehrtägige Termine mit Uhrzeiten zeigen am ersten Tag die Beginnzeit über "Beginn", an den Tagen dazwischen "Ganztägig" und am letzten Tag die Endzeit über "Ende". Bei Terminen mit Uhrzeit stehen links Beginn über Ende. Jede Zeile ist neutral (keine Füllung in der Kalenderfarbe) und hat links vom Titel einen Farbbalken in der Kalenderfarbe, wie die Suchtreffer (SU-02). Unter dem Titel steht der Ort, bei mehrtägigen Terminen zuerst der Zeitraum und dann der Ort. Überlappende Termine sind aufeinanderfolgende Zeilen, ohne Spuren. Vergangene Termine sind abgeschwächt (AN-15), bei einem Konflikt steht ein Warnsymbol vor dem Titel. Die Jetzt-Markierung steht in AN-13. Ohne Termine steht dort "Keine Termine an diesem Tag." Tippen auf eine Zeile öffnet die Detailansicht (GE-04), Zurück führt zur Liste an derselben Scrollposition. Die Tagesansicht hat keine Termin-Gesten: kein langes Drücken, kein Verschieben, keine Dauer-Änderung, kein Zoom. Neue Termine entstehen nur über den Plus-Button (GE-08). Die Liste füllt als eigene Ansicht den Bildschirm (kein Popup über dem Monat), die Zeilen sind neutral mit Farbbalken (keine gefüllten Kacheln): vom Projektinhaber am 08.12.2026 so entschieden. (Annahme: Kein Kennzeichen für nur lesbare Kalender in der Liste.) | MUSS |

## 4. Bedienung in den Ansichten

| ID | Anforderung | Prio |
|----|-------------|------|
| GE-01 | **Zeitachsen-Ansichten** (Arbeitswoche, Woche): Tippen auf freie Zeit tut nichts, außer es besteht eine Auswahl (GE-02, GE-03, GE-09): Dann beendet es die Auswahl (Entwurf verwerfen bzw. Änderung speichern). Zweimaliges Tippen auf freie Zeit legt einen Termin an (GE-15). Tippen auf den Tageskopf (z. B. "Di 9.") tut nichts. Die **Tagesansicht** hat keine Termin-Gesten: Ein neuer Termin entsteht dort nur über den Plus-Button (GE-08), ein Termin öffnet sich mit Tippen (GE-04). | MUSS |
| GE-02 | **Neuer Termin per Entwurf (wie im Samsung-Kalender):** Langes Drücken auf freie Zeit legt einen Entwurf an: Beginn an der gedrückten Stelle, auf 15 Minuten abgerundet, Dauer gleich der Standarddauer (ES-04), Farbe des vorausgewählten Kalenders (TE-15). Zieht man ohne abzusetzen weiter, legt das den Zeitraum fest. Nach dem Loslassen bleibt der Entwurf markiert und hat zwei runde Ziehpunkte, oben mittig und unten mittig, mit denen sich Beginn und Ende anpassen lassen. Ziehen am Entwurf verschiebt ihn. Alles rastet in 15-Minuten-Schritten ein. **Tippen auf den Entwurf öffnet das Formular** mit diesem Zeitraum. Tippen daneben, Zurück oder ein Wechsel der Ansicht verwerfen ihn ohne Rückfrage. Ein Hinweistext auf dem Entwurf (früher "Tippen zum Anlegen") wird nicht mehr gezeigt (entfallen am 09.12.2026 nach der Rückmeldung zur App). | MUSS |
| GE-03 | **Termin auswählen, verschieben und Dauer ändern** (Arbeitswoche und Woche): Langes Drücken auf einen Termin wählt ihn aus: Er wird angehoben und bekommt zwei runde Ziehpunkte, oben mittig und unten mittig. Ziehen am Termin verschiebt ihn, auch auf einen anderen Tag, nicht nur auf eine andere Uhrzeit. Der obere Punkt ändert den Beginn, der untere das Ende (mindestens 15 Minuten). Man kann mehrmals nachjustieren. Verschoben wird nur innerhalb der sichtbaren Tage, die Ansicht blättert beim Ziehen nicht weiter. **Gespeichert wird beim Beenden der Auswahl** (Tippen daneben, Zurück, Tippen auf einen anderen Termin, App geht in den Hintergrund). Bei Serienterminen fragt die App dann einmal, was geändert wird (WH-05). "Abbrechen" setzt den Termin auf den alten Stand zurück. Nach dem Speichern erscheint die Meldung "Termin geändert" mit "Rückgängig". Ohne Änderung wird nichts gespeichert. In nur lesbaren Kalendern bewirkt langes Drücken nichts (TE-14). Ablauf im Einzelnen: `docs/DESIGN.md`, Abschnitt 7. | MUSS |
| GE-04 | **Tippen auf einen Termin** öffnet die Detailansicht (TE-08). Besteht eine Auswahl, beendet Tippen auf einen anderen Termin nur die Auswahl. Tippen auf den ausgewählten Termin öffnet seine Detailansicht. | MUSS |
| GE-05 | **Monat, Tippen auf eine Zelle** wählt nur diesen Tag aus, sonst passiert nichts. Der ausgewählte Tag trägt keine Umrandung, keinen Ring, keinen Schatten, keine getönte Zelle und keine fette Zahl: Seine Tageszahl steht in einem getönten Kreis (Akzent blass hinterlegt, Zahl in kräftigerer Akzentfarbe und fett, Kontrast mindestens 4,5:1, gleiche Größe wie der Kreis von heute). Heute behält den gefüllten Kreis, auch wenn heute ausgewählt ist (`docs/DESIGN.md` 6.5). Einzelne Termine in der Monatsansicht sind nicht antippbar. | MUSS |
| GE-06 | **Monat, erneutes Tippen auf den ausgewählten Tag:** Hat der Tag Termine, öffnet sich die Tagesansicht dieses Tages. Hat er keine, öffnet sich das Formular für einen neuen Termin an diesem Tag. | MUSS |
| GE-07 | **Monat, langes Drücken auf einen Tag** legt einen Termin an diesem Tag an. Hält man den Finger und zieht über mehrere Tage, entsteht ein mehrtägiger Termin über diese Tage. Ein mehrtägiger Termin ist dabei ganztägig, ein Termin an einem Tag beginnt wie beim Plus-Button (GE-08) (Annahme). | MUSS |
| GE-08 | **Plus-Button** in allen Ansichten, als Symbol "+" in der oberen Leiste der Hauptansicht rechts neben "Heute" (AN-17; kein schwebender Button mehr, Entscheidung des Projektinhabers vom 10.12.2026): neuer Termin am ausgewählten Tag, sonst heute, Beginn zur nächsten vollen Stunde, Dauer gleich der Standarddauer (ES-04). Ausgewählt ist der in der Monatsansicht gewählte Tag bzw. der Tag der Tagesansicht (dort ist der Plus-Button der einzige Weg, einen Termin anzulegen). In den Wochenansichten gilt heute, wenn heute sichtbar ist, sonst der erste sichtbare Tag. | MUSS |
| GE-09 | **Ganztägige und mehrtägige Balken verschieben:** In Arbeitswoche und Woche wählt langes Drücken einen Balken in der Leiste (AN-12) aus. Er bekommt runde Ziehpunkte an der linken und rechten Kante. Ziehen am Balken verschiebt den Termin um ganze Tage, Dauer und Uhrzeiten bleiben gleich. Speichern, Serienfrage, "Rückgängig", nur lesbare Kalender und nur sichtbare Tage wie bei GE-03. Die Tagesansicht hat keine Termin-Gesten (GE-01). | MUSS |
| GE-10 | **Blättern:** Wischen nach links oder rechts wechselt zum nächsten oder vorigen Zeitraum: Arbeitswoche, Woche, Monat bzw. in der Tagesansicht zum Nachbartag. Es gibt keine Pfeil-Buttons. Solange eine Auswahl besteht (GE-02, GE-03, GE-09), blättert Wischen nicht. Bewegt sich der Finger vor dem Auslösen des langen Drückens waagerecht, ist es Blättern, senkrecht ist es Scrollen. | MUSS |
| GE-11 | **Button "Heute":** springt in der aktuellen Ansicht zu dem Zeitraum, der heute enthält (in der Tagesansicht zu heute, und ist heute gezeigt, scrollt die Liste zur Jetzt-Markierung, AN-19). Es gibt keinen anderen Datumssprung, auch keine Datumsauswahl über den Titel. Der Button ist nur dann in der Akzentfarbe hervorgehoben, wenn heute nicht sichtbar ist. Ist heute sichtbar, bleibt er blass antippbar und scrollt die Zeitachse zur aktuellen Uhrzeit (`docs/DESIGN.md` 6.2). | MUSS |
| GE-12 | **Anzahl der Tage ändern:** Ziehen an einem Ziehpunkt eines ausgewählten Balkens (GE-09) ändert den Beginn- bzw. Endtag, mindestens ein Tag. Uhrzeiten bleiben gleich. So lässt sich auch ein eintägiger ganztägiger Termin auf mehrere Tage ziehen. Speichern wie GE-03. Nur in Arbeitswoche und Woche. | MUSS |
| GE-13 | **Automatisches Scrollen:** Kommt der Finger beim Ziehen nahe an den oberen oder unteren Rand der Zeitachse, scrollt sie mit, je näher am Rand, desto schneller. | MUSS |
| GE-14 | **Spürbare Rückmeldung (Vibration):** beim Auslösen des langen Drückens, bei jedem 15-Minuten-Schritt und beim Wechsel auf einen anderen Tag. | MUSS |
| GE-15 | **Doppeltippen in den Wochenansichten:** In Arbeitswoche und Woche öffnet zweimaliges kurzes Tippen (am PC Doppelklick) auf eine freie Stelle der Zeitachse direkt das Formular für einen neuen Termin: an diesem Tag, Beginn an der getippten Stelle auf 15 Minuten abgerundet (wie beim Entwurf, GE-02), Dauer gleich der Standarddauer (ES-04), ohne Entwurf. Die beiden Tipps liegen höchstens 300 ms und 24 px auseinander. Es gilt nicht, wenn ein Entwurf oder eine Auswahl besteht (dann beendet der Tipp nur diese, GE-01), und nicht bei einem Tipp auf einen Termin, einen Balken, einen Ziehpunkt oder den Tageskopf. Die Ganztags-Leiste reagiert nicht (dort legt auch langes Drücken nichts an). Langes Drücken und Ziehen zum Anlegen (GE-02) bleibt unverändert. Nicht in der Tagesansicht und nicht im Monat (dort GE-06). Wunsch des Projektinhabers vom 08.12.2026. Die Einstufung MUSS hat Claude gesetzt, der Projektinhaber hat sie nicht beanstandet. | MUSS |

## 5. Termine

| ID | Anforderung | Prio |
|----|-------------|------|
| TE-01 | Felder: Titel, Beginn, Ende, ganztägig, Kalender. | MUSS |
| TE-02 | Beschreibung als freier Text. | MUSS |
| TE-03 | **Ort** als freies Textfeld. Rechts im Feld ein Karten-Symbol, nur im Formular (Anlegen und Bearbeiten). Es öffnet eine Karte in der App: Suche nach Adresse oder Ort (erst beim Absenden, nicht beim Tippen), Knopf "Mein Standort" und eine Nadel in der Kartenmitte. "Übernehmen" schreibt die Adresse an der Nadel als kurze, lesbare Adresse (z. B. "Musterstraße 12, 12345 Musterstadt") in das Feld "Ort" und ersetzt den bisherigen Text; Zurück lässt den Ort unverändert. Steht schon ein Ort im Feld, springt die Karte beim Öffnen dorthin: Eine automatische Suche läuft nur für Text, der wie eine Adresse aussieht (3 bis 200 Zeichen, mindestens ein Buchstabe, nicht überwiegend Ziffern, keine Links, keine E-Mail-Adressen, kein "/", "@", "?" oder "=", keine Wörter, die wie ein Domainname aussehen; ein Meeting-Link im Ort wird nicht gesucht). Sonst zeigt die Karte eine Übersicht von Deutschland. Beim Start liest die App nie die Position des Geräts: Sie wird nur nach Tipp auf "Mein Standort" gelesen. "Übernehmen" ist gesperrt, solange die Adresse unbekannt ist oder die Karte bewegt wird, und wirkt nur einmal. Die Quellenangabe der Karte ist antippbar und öffnet https://www.openstreetmap.org/copyright im Browser. Die Karte öffnet sich nie von selbst. Die Detailansicht zeigt den Ort ohne Karten-Symbol. Ohne Internet bleibt das Formular voll nutzbar; die Karte meldet das (nach der Internetverbindung des Geräts, nicht nach dem Sync-Zustand: Der Nextcloud-Server ist vielleicht nur im Heimnetz oder per VPN erreichbar, die Karte geht trotzdem überall), kein eingegebener Text geht verloren. Entscheidung des Projektinhabers vom 10.12.2026. | MUSS |
| TE-04 | **Ortsvorschläge:** Beim Tippen erscheint eine Auswahlliste mit passenden, früher verwendeten Orten. | SOLL |
| TE-05 | **Eigene Farbe pro Termin**, zusätzlich zur Kalenderfarbe. Ohne eigene Farbe gilt die Kalenderfarbe. | SOLL |
| TE-06 | **Sichtbarkeit** wie in Nextcloud: öffentlich, nur als belegt anzeigen, privat. Standard öffentlich. Wirkt bei geteilten Kalendern: Andere sehen je nach Einstellung nur "belegt" oder nichts. | SOLL |
| TE-07 | **Erinnerungen** pro Termin (ER-01) und **Wiederholung** (Abschnitt 6) im selben Formular. | MUSS |
| TE-08 | **Detailansicht:** zeigt alle Angaben des Termins und bietet Bearbeiten und Löschen an. Löschen ist ein rot umrandeter Button "Termin löschen" unten in der Detailansicht (nicht bei nur lesbaren Kalendern, TE-14). | MUSS |
| TE-09 | Detailansicht zusätzlich mit **Duplizieren** (öffnet das Formular mit einer Kopie, gespeichert wird erst dort (Annahme)) und **Teilen** (TE-10), erreichbar über einen Button "Mehr" in der Kopfzeile der Detailansicht, der erst mit Stufe 2 dazukommt. | SOLL |
| TE-10 | **Termin teilen** über das Android-Teilen-Menü, wahlweise als .ics-Datei oder als Text. | SOLL |
| TE-11 | **Löschen** mit Rückfrage (Annahme). Bei Serienterminen mit Auswahl, was gelöscht wird (WH-05). | MUSS |
| TE-12 | **Zeitzonen:** Alles wird in der Zeitzone des Geräts angezeigt und angelegt, es gibt keine Zeitzonen-Auswahl pro Termin. Termine vom Server in anderen Zeitzonen werden korrekt umgerechnet. Ändert man einen solchen Termin, behält er seine Zeitzone (Vorschlag, Abschnitt 17). | MUSS |
| TE-13 | **Nichts geht verloren:** Beim Ändern eines Termins bleiben alle Angaben erhalten, die die App nicht anzeigt oder noch nicht bearbeiten kann (z. B. Teilnehmer im MVP, Anhänge, Angaben aus anderen Programmen). | MUSS |
| TE-14 | **Nur lesbare Kalender** (Freigabe "nur lesen", Abonnements): Termine lassen sich ansehen, aber nicht anlegen, ändern, verschieben oder löschen. Die App bietet diese Aktionen dort gar nicht erst an. | MUSS |
| TE-15 | **Vorausgewählter Kalender** für neue Termine ist der zuletzt verwendete. Beim ersten Mal, oder wenn dieser nicht mehr beschreibbar, ausgeblendet oder gelöscht ist, gilt der Standardkalender aus Nextcloud, sonst der erste eigene Kalender (Annahme). | MUSS |
| TE-16 | **Kalenderauswahl im Formular** über Chips direkt im Formular (Name mit Kalenderfarbe), nicht über einen eigenen Dialog. Angeboten werden nur beschreibbare Kalender (TE-14). | MUSS |

**Termine von außen übernehmen (.ics-Import).** Weil die App den Android-Kalenderspeicher nicht nutzt, nimmt sie Termine anderer Apps selbst entgegen.

| ID | Anforderung | Prio |
|----|-------------|------|
| IM-01 | **.ics-Dateien öffnen:** Die App lässt sich für .ics-Dateien auswählen ("Öffnen mit" bzw. Teilen), z. B. für Einladungen als E-Mail-Anhang, Tickets und heruntergeladene Termine. | MUSS |
| IM-02 | **Vorschau und Import:** Die App zeigt die enthaltenen Termine (auch mehrere, z. B. Hin- und Rückfahrt) auf einem eigenen Bildschirm "Termine importieren" (kein Sheet), mit Kalenderauswahl als Chips (vorausgewählt nach TE-15), und importiert sie mit "Importieren". Der Import geht auch offline (Warteschlange, SY-04). Nur beschreibbare Kalender stehen zur Auswahl. | MUSS |
| IM-03 | **"Zum Kalender hinzufügen" aus anderen Apps:** Rufen andere Apps den Android-Standardweg zum Anlegen eines Termins auf, öffnet sich das Formular mit den übergebenen Angaben (Titel, Zeit, Ort, Beschreibung). | MUSS |
| IM-04 | **Schon vorhanden:** Enthält die Datei einen Termin, den es im Kalender schon gibt (gleiche Termin-Kennung, z. B. eine aktualisierte Einladung), kennzeichnet die Vorschau ihn mit "Schon vorhanden - wird aktualisiert". Beim Importieren wird er aktualisiert statt doppelt angelegt. | MUSS |
| IM-05 | **Import aus der Seitenleiste:** Ein Eintrag zum Importieren einer .ics-Datei in der Seitenleiste (KA-07) öffnet die Dateiauswahl von Android. Die gewählte Datei läuft weiter wie bei IM-01 und IM-02. | MUSS |

## 6. Wiederholungen

Ziel: so vollständig wie im Nextcloud-Webkalender.

| ID | Anforderung | Prio |
|----|-------------|------|
| WH-01 | Täglich, wöchentlich, monatlich, jährlich, jeweils mit Intervall (z. B. alle 2 Wochen). | MUSS |
| WH-02 | Wöchentlich an bestimmten Wochentagen (z. B. Montag und Donnerstag). | MUSS |
| WH-03 | Monatlich nach Datum (z. B. am 15.) oder nach n-tem Wochentag (z. B. am 2. Dienstag, am letzten Freitag). | MUSS |
| WH-04 | Ende: kein Ende, an einem Datum oder nach einer Anzahl von Terminen. | MUSS |
| WH-05 | **Ändern und Löschen einer Serie** mit Auswahl: nur dieser Termin, dieser und alle folgenden, alle Termine. Gilt auch für Verschieben und Dauer ändern per Geste (GE-03). | MUSS |
| WH-06 | **Ausnahmen:** Einzelne Termine einer Serie lassen sich löschen oder abweichend ändern. Ausnahmen vom Server werden korrekt angezeigt und bleiben erhalten. | MUSS |
| WH-07 | Serien vom Server, deren Regel das Formular nicht abbilden kann (z. B. aus anderen Programmen), werden korrekt angezeigt. Die App ändert solche Regeln nur, wenn der Nutzer die Wiederholung bewusst neu festlegt (Annahme). | MUSS |

## 7. Teilnehmer und Einladungen

| ID | Anforderung | Prio |
|----|-------------|------|
| TN-01 | **Teilnehmer einladen:** Personen zu einem Termin hinzufügen: Nextcloud-Nutzer, Kontakte aus dem Nextcloud-Adressbuch (Suche per Name) und beliebige, frei eingetippte E-Mail-Adressen. Nextcloud verschickt die Einladungen per E-Mail, ebenso Änderungen und Absagen. Die Suche nach Nutzern und Kontakten braucht eine Serververbindung, ohne Verbindung lassen sich E-Mail-Adressen eintippen (Annahme). Achtung: Externe Teilnehmer können nicht über die Links in der Einladungs-E-Mail antworten, weil der Server nur im Heimnetz oder per VPN erreichbar ist (Abschnitt 17). | SOLL |
| TN-02 | **Antworten sehen:** Die Detailansicht zeigt pro Teilnehmer, ob er zugesagt, abgesagt, mit "vielleicht" geantwortet oder noch nicht geantwortet hat. | SOLL |
| TN-03 | **Auf Einladungen antworten:** Annehmen, Ablehnen oder Vielleicht direkt in der Detailansicht. Der Organisator sieht die Antwort. Geht auch offline (Warteschlange, SY-04). | SOLL |
| TN-04 | Bei Terminen, zu denen man eingeladen wurde, bestimmt der Organisator Zeit und Inhalt. Man kann dort nur antworten, weder ändern noch löschen. Die Detailansicht zeigt dort weder Bearbeiten noch "Termin löschen". | SOLL |

## 8. Kalender

| ID | Anforderung | Prio |
|----|-------------|------|
| KA-01 | Die App zeigt eigene Kalender, mit dem Nutzer geteilte Kalender und Gruppenkalender. | MUSS |
| KA-02 | **Ein- und ausblenden** pro Kalender. Ausgeblendete Kalender werden weiter abgeglichen, damit sie beim Einblenden sofort da sind (Annahme). Die Einstellung gilt nur auf diesem Gerät (Annahme). | MUSS |
| KA-03 | **Farbe ändern** pro Kalender, in den Kalender-Einstellungen (KA-08). Die Kalenderfarbe ist immer die Serverfarbe (Entscheidung vom 09.12.2026): Es gibt keine reine Geräte-Farbe, jede Wahl geht an den Server (PROPPATCH); ist er nicht erreichbar, bleibt die Farbe unverändert und der Dialog aus KA-06 erscheint. Wo der Server die Farbe nicht ändern lässt (Systemkalender wie Geburtstage, also eigene Kalender ohne Schreibrechte), wird der Abschnitt "Farbe" nicht gezeigt. Geteilte Kalender (Nutzer- und Gruppenfreigaben, auch nur lesend) und Abonnements können die Farbe ändern; bei Freigaben gilt sie je Nutzer, wie im Webkalender von Nextcloud. Neben den 8 Palettenfarben gibt es den Kreis "Eigene Farbe" (Dialog mit Vorschau, Reglern für Farbton, Sättigung, Helligkeit und Hex-Feld #RRGGBB), auch beim Anlegen eines Kalenders und eines Abonnements. Die Schriftfarbe auf Terminen erreicht für jede Farbe mindestens 4,5 zu 1. Geräte-Farben aus älteren Ständen werden ignoriert. Ein Farbblatt in der Seitenleiste gibt es nicht. | MUSS |
| KA-04 | **Eigene Kalender anlegen und umbenennen.** | SOLL |
| KA-05 | **Eigene Kalender löschen**, mit Bestätigung. Die Rückfrage sagt deutlich, dass alle Termine des Kalenders auch für alle Nutzer gelöscht werden, mit denen er geteilt ist. | SOLL |
| KA-06 | Anlegen, Umbenennen, Löschen, Teilen und Abonnements (KA-04, KA-05, Abschnitt 9) brauchen eine Verbindung zum Server. Ohne Verbindung sagt die App das, statt die Aktion vorzumerken (Annahme). Das gilt auch für die Kalenderfarbe (KA-03). | SOLL |
| KA-07 | **Seitenleiste mit den Kalendern:** öffnet sich von links, nur über das Menü-Symbol der Kopfzeile (AN-17), nicht durch Wischen vom Bildschirmrand (dort blättert Wischen bzw. liegt die Zurück-Geste von Android). Inhalt als Android-Liste: Kontokopf (Name, Server des aktiven Kontos, Tippen öffnet Einstellungen > Konten, kein Wechsel in der Seitenleiste: Kontowechsel in Einstellungen > Konten, KO-07), Kalender gruppiert nach "Eigene Kalender", "Geteilt", "Gruppen" und, ab Stufe 2, "Abonnements" (FR-04), je Zeile [Farbpunkt][Name][Stift][Schalter] mit Hinweis "nur lesen" bzw. "Abonnement"; Tippen auf die Zeile blendet den Kalender ein oder aus (KA-02), der Stift öffnet die Kalender-Einstellungen (KA-08), auch bei nur lesbaren, geteilten und Abo-Kalendern, der Farbpunkt ist nur Anzeige (die Farbe ändert man in den Kalender-Einstellungen, KA-03). Darunter die Einträge ".ics-Datei importieren" (IM-05) sowie ab Stufe 2 "Neuer Kalender" (KA-04) und "Abonnement hinzufügen" (FR-05). Die Abdunklung beim Öffnen deckt auch die Tab-Leiste ab. Schließen durch Tippen auf die Abdunklung, Zurück oder Wischen der Leiste nach links. Die Glocke für Änderungsbenachrichtigungen (ER-08) steht nicht mehr in der Seitenleiste, sondern in den Kalender-Einstellungen (KA-08). Bedienhilfe: ein Schalter-Knoten "<Name> anzeigen, <Hinweis>" und getrennt der Stift. Aufbau: `docs/DESIGN.md` 6.6. | MUSS |
| KA-08 | **Kalender-Einstellungen** als eigener Bildschirm pro Kalender, geöffnet über den Stift in der Zeile des Kalenders in der Seitenleiste: Farbe (KA-03, immer die Serverfarbe, mit "Eigene Farbe"; ohne Schalter und ohne "Zurücksetzen"; bei Systemkalendern ohne Farbabschnitt), Umbenennen und Löschen (KA-04, KA-05), Änderungsbenachrichtigungen (ER-08), Freigaben und öffentlicher Link (FR-01 bis FR-03), soweit für diesen Kalender erlaubt. Aufbau: `docs/DESIGN.md` 6.14. | SOLL |

## 9. Kalender teilen und Abonnements

| ID | Anforderung | Prio |
|----|-------------|------|
| FR-01 | **Kalender teilen** mit Nextcloud-Nutzern und -Gruppen. Man sucht sie per Name. | SOLL |
| FR-02 | Pro Freigabe **nur lesen** oder **lesen und schreiben**. Die Berechtigung lässt sich später ändern, die Freigabe lässt sich entfernen. | SOLL |
| FR-03 | **Öffentlicher Link** (nur lesen) für einen eigenen Kalender: erstellen, über das Android-Teilen-Menü weitergeben, wieder entfernen. Achtung: Der Link funktioniert nur für Leute, die den Server erreichen (Heimnetz oder VPN). Bleibt trotzdem gewünscht, für später. | KANN |
| FR-04 | **Abonnements anzeigen**, die in Nextcloud bestehen (z. B. ein ICS-Abo mit Schulferien). Sie sind nur lesbar (TE-14). | SOLL |
| FR-05 | **Neues ICS-Abonnement** in der App hinzufügen (Adresse, Name, Farbe). Es wird in Nextcloud angelegt und ist damit auch im Webkalender da. | SOLL |

## 10. Erinnerungen und Benachrichtigungen

| ID | Anforderung | Prio |
|----|-------------|------|
| ER-01 | **Erinnerungen pro Termin:** keine, eine oder mehrere, jeweils eine Zeit vor Beginn. Bei ganztägigen Terminen ein Tag und eine Uhrzeit, z. B. am Vortag um 18 Uhr (Annahme). | MUSS |
| ER-02 | **Standarderinnerung** für neue Termine aus den Einstellungen: für Termine mit Uhrzeit ES-05, für ganztägige Termine ES-06. | MUSS |
| ER-03 | **Die App zeigt Erinnerungen selbst** als Benachrichtigung an, pünktlich zur Minute und auch ohne Verbindung zum Server. | MUSS |
| ER-04 | Tippen auf die Benachrichtigung öffnet die Detailansicht des Termins (bei Serien den betreffenden Termin). Wegwischen verwirft sie. Keine Schlummern-Funktion, keine Navigations-Aktion. | MUSS |
| ER-05 | Erinnerungen werden nach einem Neustart des Handys, nach Änderung von Uhrzeit oder Zeitzone und nach einem App-Update neu eingeplant. | MUSS |
| ER-06 | Für ausgeblendete Kalender (KA-02) erscheinen keine Erinnerungen (Annahme). | MUSS |
| ER-07 | Die Einrichtung weist auf die nötigen Berechtigungen hin (Benachrichtigungen, genaue Alarme), mit je einem Button zur passenden Systemeinstellung. Beides ist später auch aus den Einstellungen erreichbar, in der eigenen Unterseite "Berechtigungen" (Einstellungen > Berechtigungen, ES-01). Fehlt eine Berechtigung, weist die Seite Erinnerungen darauf hin und führt mit "Berechtigungen" dorthin. Einrichtung und Einstellungen zeigen die Zeilen gleich (10.12.2026). | MUSS |
| ER-08 | **Änderungsbenachrichtigungen:** Legt jemand anders in einem geteilten Kalender einen Termin an, ändert oder löscht ihn, zeigt die App eine Benachrichtigung. Pro Kalender ein- und ausschaltbar, Standard aus (Annahme). Die Benachrichtigung erscheint erst nach dem nächsten Sync (Abschnitt 17). | SOLL |
| ER-09 | Eigene Änderungen, auch im Webkalender oder auf einem anderen Gerät, lösen keine Änderungsbenachrichtigung aus. Ob das sicher geht, klärt der Prototyp (Abschnitt 17). | SOLL |
| ER-10 | **Art der Erinnerung:** Die App legt Erinnerungen immer als Hinweis-Erinnerung an (in iCalendar `DISPLAY`), nie als E-Mail-Erinnerung. | MUSS |
| ER-11 | **Erinnerungen in Gruppen- und geteilten Kalendern:** Erinnerungen werden immer mit dem Termin auf dem Server gespeichert, **nie nur lokal** auf dem Handy. Persönliche Erinnerungen (jeder Nutzer stellt eigene ein, andere werden dadurch nicht erinnert) gibt es nur, wenn Nextcloud sie auf dem Server unterstützt (im Prototyp prüfen, Abschnitt 17). Unterstützt Nextcloud das nicht, gehört die Erinnerung zum Termin und gilt für alle, die Zugriff auf den Kalender haben. Folge: Die Standarderinnerung (ES-05, ES-06) an einem neuen Termin in einem geteilten oder Gruppenkalender erinnert dann alle Nutzer dieses Kalenders. Die Standarderinnerung wird nur an Termine gesetzt, die man selbst anlegt. | MUSS |
| ER-12 | **Nur lesbare Kalender und Abonnements:** Erinnerungen gibt es dort nur so weit, wie der Server sie unterstützt (im Prototyp prüfen). Die App baut dafür keinen Umweg mit nur lokal gespeicherten Erinnerungen. | MUSS |

## 11. Suche und Widgets

| ID | Anforderung | Prio |
|----|-------------|------|
| SU-01 | **Suche** über alle Termine aller Kalender in Titel, Ort und Beschreibung, auch vergangene, auch offline. | SOLL |
| SU-02 | Treffer erscheinen als Liste nach Datum, Tippen öffnet die Detailansicht (Annahme). | SOLL |
| WI-01 | **Monats-Widget** für den Startbildschirm. | SOLL |
| WI-02 | **Wochen-Widget** für den Startbildschirm. | SOLL |
| WI-03 | Widgets zeigen nach jedem Sync, nach jeder eigenen Änderung und nach Mitternacht den aktuellen Stand (Annahme). | SOLL |
| WI-04 | **Tippen auf das Widget** öffnet die App an der getippten Stelle: Tippen auf einen Termin öffnet seine Detailansicht, Tippen auf einen Tag öffnet die Tagesansicht dieses Tages (Annahme zur Ansicht). | SOLL |

## 12. Darstellung, Sprache und Einstellungen

| ID | Anforderung | Prio |
|----|-------------|------|
| DA-01 | **Klare Android-Gestaltung mit Transparenz:** Die App folgt den Android-Konventionen (obere Leiste, angedockte Navigationsleiste unten, Segmentbutton, Plus-Button, Navigationsschublade, Dialoge, Bottom Sheets, Snackbar), nach dem Vorbild der Vorlage-App, ohne Apple-Anmutung: keine schwebenden Kapseln, keine runden Glas-Buttons, Leisten reichen von Rand zu Rand. Leicht durchscheinend mit Unschärfe, alle im selben Material, sind nur: obere Leiste (mit Umschalter), untere Navigationsleiste, Seitenleiste und Bottom Sheets. Deckend sind Dialoge, Menüs, Vorschlagslisten und die eingeblendete Benachrichtigung. Kalenderraster und Inhalt sind flach und deckend, Raster und Flächen neutral, Termine tragen ihre Farbe (DA-06). "Heute" und Snackbar sind deckend, der Plus-Button ist ein Symbol der oberen Leiste (AN-17). Nur die Akzentfarbe ist getönt, und sie kommt standardmäßig aus Nextcloud: Die App übernimmt die Themenfarbe des Servers, bevorzugt die eigene Primärfarbe des Nutzers (persönliche Einstellungen in Nextcloud), sonst die des Administrators. Damit sie in der App gut aussieht und lesbar bleibt, wird nur die Helligkeit begrenzt (L* im Farbraum CIELAB, Farbton und Sättigung bleiben): im hellen Design auf 30 bis 50, im dunklen auf 65 bis 80. Der Kontrast von 4,5:1 für Text bleibt in jedem Fall gewahrt (WCAG AA). Neutrale Farben (Buntheit unter 10, z. B. Schwarz, Weiß, Grau), eine fehlende oder ungültige Farbangabe und ein Server ohne Themenangaben ergeben das Standardblau (hell `#0878BA`, dunkel `#29AEF7`). Wählbar ist die Quelle in den Einstellungen (DA-07): Nextcloud (Standard), Hintergrundbild (Akzentfarben des Android-Systems ab Android 12) oder Standard (Blau). Flächen bleiben neutral. Auch die Widgets (WI-01, WI-02) nehmen dieselbe Akzentfarbe. Die Jetzt-Linie bleibt immer rot (AN-13), ebenso zerstörende Aktionen wie "Termin löschen" (TE-08). Kalender- und Terminfarben bleiben davon unberührt. Kein volles Material You (Flächen werden weder in den Farben des Hintergrundbilds noch in der Nextcloud-Farbe getönt). Einzelheiten: `docs/DESIGN.md`. | MUSS |
| DA-02 | **Hell/Dunkel** folgt dem System und lässt sich in den Einstellungen übersteuern: System, Hell, Dunkel. | MUSS |
| DA-03 | Alle Texte auf **Deutsch**. Alle Texte liegen von Anfang an in Sprachdateien, damit weitere Sprachen ohne Umbau dazukommen. | MUSS |
| DA-04 | **Englisch**, wenn die Gerätesprache (oder die Sprache für diese App in Android) Englisch ist. Sonst Deutsch. | SOLL |
| DA-05 | **Sheets** (von unten eingeblendete Fenster) lassen sich durch Ziehen am Griff nach unten schließen. | MUSS |
| DA-06 | **Termine voll gefärbt:** In allen Ansichten außer der Tagesansicht sind Termine vollständig in der Kalenderfarbe gefüllt (bzw. in der eigenen Terminfarbe, TE-05). Die Schriftfarbe wählt die App automatisch, weiß oder dunkel, je nachdem, was auf der Farbe besser lesbar ist. Ausnahme Tagesansicht (AN-19): neutrale Zeile mit Farbbalken in der Kalenderfarbe, wie bei den Suchtreffern (SU-02). | MUSS |
| DA-07 | **Akzentfarbe (Einstellung):** Einstellungen > Darstellung hat die Auswahlzeile "Akzentfarbe" mit drei Werten: **Nextcloud** (Standard), **Hintergrundbild** und **Standard (Blau)** (festes Blau). Nextcloud nimmt die Farbe des Servers nach DA-01 (eigene Farbe des Nutzers vor der des Administrators, Helligkeit begrenzt). Ist sie nicht verwendbar (keine Themenangaben, ungültig, neutral) oder noch nie gelesen, gilt Standardblau (Entscheidung D2 des Auftraggebers, empfohlen). Hintergrundbild nimmt die Systemakzentfarbe (Android 12 und neuer) und fällt ohne lesbare Systemfarbe auf Standardblau zurück. Standard ist immer das feste Blau. Die Einstellung gilt für alle Konten gemeinsam (KO-01, Entscheidung D3). Ein Wechsel wirkt sofort in der App und in den Widgets. Die Farbe des Servers liest die App nach jedem abgeschlossenen Abgleich (Ergebnis erfolgreich oder teilweise erfolgreich), wenn ein Konto neu erscheint (Anmeldung) und einmal bei jedem Start der App (Abschnitt 17); ohne Verbindung oder bei einem Fehler gilt die zuletzt gespeicherte. Nach einer gespeicherten Antwort fragt die App denselben Server höchstens alle 10 Minuten erneut (je Prozess), mehrere Auslöser kurz nacheinander kosten also eine Anfrage. | SOLL |
| ES-01 | **Einstellungen** (Tab, AN-16) enthalten: Konten (aktives Konto mit Server, Benutzer und "Abmelden", weitere Konten, "Konto hinzufügen", KO-06 bis KO-10), Sync-Details, Sync-Intervall und "Jetzt synchronisieren" (SY-05, SY-06, SY-10), Wochenbeginn, Kalenderwochen, Standarddauer, beide Standarderinnerungen, Hell/Dunkel, Akzentfarbe (DA-07), Berechtigungen (ER-07), Update-Prüfung (UP-01). Gegliedert in Unterseiten: oben die Konto-Karte (öffnet "Konten"), dann "Allgemein" mit Darstellung, Kalender, Erinnerungen, dann "Synchronisation", dann eine eigene Gruppe "Berechtigungen" (öffnet die Unterseite "Berechtigungen", ER-07), dann "App" mit Updates und Über die App (Version, Lizenz, Hinweis auf die inoffizielle App). Alle diese Geräte-Einstellungen gelten für alle Konten gemeinsam (KO-01). Auswahlwerte (Design, Akzentfarbe, Wochenbeginn, Standarddauer, Standarderinnerungen, Sync-Intervall) sind normale Zeilen mit Titel, aktuellem Wert als zweiter Zeile und Pfeil nach unten und öffnen ein Auswahlmenü an der Zeile, keine Chips (Entscheidung des Eigentümers vom 10.12.2026). Schalter bleiben Schalter. Pfeil nach rechts öffnet eine Seite, Pfeil nach unten wählt direkt hier. Bei mehr als etwa 8 Optionen oder Optionen mit erklärenden Unterzeilen nimmt der Entwurf stattdessen ein Bottom Sheet mit Radio-Zeilen. Chips bleiben im Terminformular und beim Teilen (außerhalb der Einstellungen, z. B. TE-16). Aufbau: `docs/DESIGN.md` 6.13. | MUSS |
| ES-02 | **Wochenbeginn:** Montag, Samstag oder Sonntag. Standard Montag (Annahme). | MUSS |
| ES-03 | **Kalenderwochen anzeigen:** an/aus. Standard an (Annahme). | MUSS |
| ES-04 | **Standarddauer** neuer Termine: 15, 30, 45, 60, 90 oder 120 Minuten. Standard 60 Minuten (Annahme). | MUSS |
| ES-05 | **Standarderinnerung für Termine mit Uhrzeit:** keine, zu Beginn, 5, 10, 15 oder 30 Minuten, 1 Stunde oder 1 Tag vorher. Standard 15 Minuten vorher (Annahme). | MUSS |
| ES-06 | **Standarderinnerung für ganztägige Termine**, eigene Einstellung: keine, am selben Tag um 9 Uhr, am Vortag um 9 Uhr, am Vortag um 18 Uhr. Standard am Vortag um 18 Uhr (Annahme zu Auswahl und Standard). | MUSS |

## 13. App-Updates

| ID | Anforderung | Prio |
|----|-------------|------|
| UP-01 | Die App prüft selbst bei den GitHub Releases des Projekts, ob es eine neuere Version gibt: beim Start höchstens einmal am Tag (Annahme) und auf Knopfdruck in den Einstellungen. | MUSS |
| UP-02 | Gibt es eine neue Version, zeigt die App einen Hinweis mit der Versionsnummer. Der Button "Aktualisieren" lädt die APK herunter und startet die Installation. Android fragt vor der Installation nach Bestätigung. | MUSS |
| UP-03 | Beim ersten Update braucht die App die Android-Erlaubnis "Unbekannte Apps installieren". Die App erklärt das und öffnet die passende Systemeinstellung. | MUSS |
| UP-04 | Angeboten werden nur fertige Releases, keine Test- oder Vorabversionen (Annahme). | MUSS |
| UP-05 | Schlagen Download oder Installation fehl, meldet die App das. Die installierte Version bleibt unverändert. | MUSS |

## 14. Sicherheit und Datenschutz

| ID | Anforderung | Prio |
|----|-------------|------|
| SE-01 | Verbindung zum Server nur per HTTPS mit gültigem Zertifikat. Es gibt keine Möglichkeit, ungültige Zertifikate zu akzeptieren. | MUSS |
| SE-02 | Keine Zugangsdaten und keine Termininhalte in Logs, Absturzberichten oder Fehlermeldungen. | MUSS |
| SE-03 | Netzwerkzugriffe nur zum eigenen Nextcloud-Server, zu GitHub (Update-Prüfung, UP-01) und, falls nötig, zu den Adressen von Abonnements (Abschnitt 17) und, nur solange die Karte im Formular offen ist (TE-03), zu OpenFreeMap (`tiles.openfreemap.org`, Kartenkacheln) und zu Nominatim von OpenStreetMap (`nominatim.openstreetmap.org`, Ortssuche und Adresse zur Kartenposition), genau diese beiden Hosts, nur Port 443. `www.openstreetmap.org/copyright` öffnet die App nur im Browser und nur auf Tipp auf die Quellenangabe. Nach einer Abweisung durch Nominatim pausiert die App die Anfragen; die Pause wird gespeichert, verdoppelt sich von 10 Minuten bis höchstens 24 Stunden und fällt nach einem Erfolg zurück. An Nominatim gehen nur der Suchtext (beim Öffnen der vorhandene Ort) und die Kartenposition, keine anderen Termindaten und keine Zugangsdaten. Keine Telemetrie, kein Tracking (Annahme). | MUSS |
| SE-04 | **Keine Android-Datensicherung:** Lokale Termine, Warteschlange und App-Passwort werden nicht in die Datensicherung von Android (Google, Samsung Cloud) aufgenommen. Der Server ist die Quelle, nach einer Neuinstallation meldet man sich neu an (Annahme). | MUSS |

Hinweis: Eine App-Sperre ist ausdrücklich nicht gewünscht. Die Termine liegen in der App-Datenbank, die Android vor anderen Apps schützt. Wer das entsperrte Handy hat, sieht die Termine.

## 15. Spätere Ausbaustufen (im Aufbau vorzusehen)

Diese Punkte kommen nicht ins MVP. Die Architektur muss sie aber ohne Umbau erlauben (Abschnitt 16).

| ID | Anforderung | Prio |
|----|-------------|------|
| AU-01 | **Aufgaben** (VTODO), kompatibel mit Nextcloud Tasks. Umfang wird später festgelegt. | KANN |
| AH-01 | **Anhänge** an Terminen. Umfang wird später festgelegt. | KANN |
| TA-01 | **Optimierte Layouts** für Tablets und Querformat. | KANN |

## 16. Nicht-funktionale Anforderungen

- Plattform: **nur Android**, ab Android 13 (minSdk 33). Smartphones im Hoch- und Querformat.
- Technik: voraussichtlich wie KeyPass Mobile (Kotlin, Jetpack Compose), siehe `docs/referenz-keypass-mobile.md`. Wird in der Architekturplanung festgelegt.
- **Erweiterbar ohne Umbau:** Abgleich und lokale Datenbank dürfen nicht auf Termine (VEVENT) beschränkt sein, damit Aufgaben (AU-01) und Anhänge (AH-01) später dazukommen. Die Oberfläche muss sich später an breite Bildschirme anpassen lassen (TA-01).
- **Leistung:** Ansichten wechseln und blättern ohne spürbare Wartezeit, weil alles aus der lokalen Datenbank kommt. Scrollen, Zoomen und Ziehen laufen auf den Zielgeräten ruckelfrei. Konkrete Zielwerte nach dem Prototyp festlegen (Abschnitt 18, Stufe 0).
- **Akku:** Hintergrundarbeit nur im eingestellten Sync-Intervall und für Erinnerungen.
- **Verteilung:** signierte Release-APK als GitHub Release in einem öffentlichen Repository. Den Signaturschlüssel sicher und außerhalb des Repos aufbewahren. Updates lassen sich nur mit demselben Schlüssel installieren. Neue Schlüssel, nicht die von KeyPass Mobile.
- **Paketname (applicationId):** `de.lulurobb.nckalender`, vom Projektinhaber am 08.12.2026 festgelegt (Schema wie KeyPass Mobile, `de.lulurobb.<appname>`).
- **Öffentliches Repository:** Keine Serveradresse, keine Zugangsdaten und keine echten Termine im Repo, auch nicht in Testdaten oder Screenshots.
- **Lizenz:** GPLv3, mit `LICENSE`-Datei im Repo. Die Lizenzen aller verwendeten Bibliotheken müssen mit GPLv3 vereinbar sein.
- Kein eigener Cloud-Dienst, kein Konto außer dem Nextcloud-Konto, kein Abo.

## 17. Technische Hinweise

Kurz und nur dort, wo es für Entscheidungen oder die Architekturplanung zählt. "Im Prototyp prüfen" heißt: nicht gesichert, vor der Planung klären.

- **Anmeldung (KO-02):** Login Flow v2 liefert Serveradresse, Anmeldename und App-Passwort. Die App öffnet die Anmeldeseite im Browser und fragt im Hintergrund nach, bis die Anmeldung abgeschlossen ist (das Zeitfenster ist begrenzt, laut Nextcloud-Doku etwa 20 Minuten).
- **Mehrere Konten (KO-01, KO-07 bis KO-11):** Jedes Konto bekommt einen eigenen Speicherplatz (Datenbank, Objektordner, App-Passwort im Keystore, Sync-Stand), ein kleines Konten-Verzeichnis nennt das aktive Konto. Wechseln und Hinzufügen laufen über einen kurzen Neustart des App-Prozesses, im Prozess gilt immer genau ein Konto. Einzelheiten: `docs/architektur.md` Abschnitt 16.
- **Abgleich (SY-01 bis SY-04):** Nextcloud unterstützt den CalDAV-Abgleich per `sync-collection` (nur geänderte Termine seit dem letzten Stand) und ETags. Beim Hochladen schickt die App den ETag mit, den sie kennt. Hat sich der Termin auf dem Server inzwischen geändert, lehnt der Server ab, daran erkennt die App den Konflikt (SY-08). Dauer des ersten vollständigen Syncs mit echten Datenmengen im Prototyp messen.
- **Originaldaten aufbewahren (TE-13, AU-01, AH-01):** Vorschlag für die Planung: Die App speichert jeden Termin zusätzlich im Original (iCalendar) und ändert beim Zurückschreiben nur die Felder, die sie bearbeitet. So gehen Teilnehmer, Anhänge und fremde Angaben nicht verloren, und Aufgaben lassen sich später auf demselben Weg abgleichen.
- **iCalendar und Wiederholungen (Abschnitt 6, TE-12):** Kandidaten sind ical4j oder lib-recur (Lizenz, Größe und Vollständigkeit im Prototyp prüfen). "Dieser und alle folgenden" bildet der Nextcloud-Webkalender durch Aufteilen der Serie in zwei Serien ab. Die App sollte es genauso machen, damit beide Seiten dasselbe zeigen (im Prototyp prüfen). Einladungen aus Outlook nutzen oft Windows-Zeitzonennamen, die eine Zuordnung brauchen (im Prototyp prüfen). Beim Ändern eines Termins aus einer anderen Zeitzone die ursprüngliche Zeitzone zu behalten verhindert, dass sich Serien über die Sommerzeitumstellung verschieben.
- **Rechte (TE-14):** Ob ein Kalender nur lesbar ist, liefert der Server pro Kalender mit (CalDAV-Berechtigungen bzw. eine Nextcloud-eigene Eigenschaft, im Prototyp prüfen).
- **Teilen (FR-01, FR-02):** Nextcloud bietet dafür eine CalDAV-Erweiterung für Freigaben (aus ownCloud bzw. Apple Calendar Server). Die Suche nach Nutzern und Gruppen läuft über die OCS-Sharees-API oder die Principal-Suche von CalDAV (im Prototyp prüfen, welcher Weg zuverlässig Gruppen findet).
- **Öffentlicher Link (FR-03):** Nextcloud veröffentlicht Kalender über eine CalDAV-Erweiterung von Apple Calendar Server (im Prototyp prüfen). Der Link zeigt auf den eigenen Server und ist damit nur im Heimnetz oder per VPN nutzbar.
- **Abonnements (FR-04, FR-05):** Nextcloud speichert Abonnements im Kalenderbereich des Nutzers und kann sie inzwischen auch selbst auf dem Server aktualisieren. Ob die App die Termine vom Nextcloud-Server bekommt oder die ICS-Adresse selbst laden muss, im Prototyp prüfen. Im zweiten Fall greift die App direkt auf fremde Adressen zu (SE-03).
- **Einladungen (Abschnitt 7):** Läuft über CalDAV Scheduling (RFC 6638), die Arbeit macht der Server: Er verschickt die E-Mails, stellt Einladungen an Nextcloud-Nutzer direkt in deren Kalender und meldet Antworten an den Organisator. Voraussetzungen: In Nextcloud AIO muss der E-Mail-Versand eingerichtet sein (prüfen). Die Zusage-/Absage-Links in den Einladungs-E-Mails zeigen auf den eigenen Server und funktionieren für Empfänger außerhalb von Heimnetz und VPN nicht. Antworten Externe per E-Mail, landet die Antwort im Postfach des Organisators, nicht automatisch in Nextcloud (im Prototyp prüfen). Einladungen, die von außen per E-Mail kommen, landen nicht automatisch im Kalender, dafür gibt es den .ics-Import (IM-01). Die Suche nach Kontakten (TN-01) geht über das Nextcloud-Adressbuch per CardDAV oder eine Nextcloud-Suchschnittstelle (im Prototyp prüfen). Die App liest dabei nur, sie verwaltet keine Kontakte.
- **.ics-Import (IM-01 bis IM-04):** .ics-Dateien kommen als Dateityp `text/calendar` an. "Zum Kalender hinzufügen" anderer Apps ist ein Android-Aufruf zum Anlegen eines Termins (Termin-Datentyp des Kalenderspeichers), den eine App ohne den Kalenderspeicher selbst entgegennehmen kann. Welche Apps auf den Zielgeräten welchen Weg nutzen (Samsung E-Mail, Gmail, Bahn- und Ticket-Apps), im Prototyp prüfen. Wird eine importierte E-Mail-Einladung eines externen Organisators gespeichert, kann Nextcloud beim späteren Antworten (TN-03) eine Antwort-E-Mail an den Organisator schicken (im Prototyp prüfen).
- **Änderungsbenachrichtigungen (ER-08, ER-09):** CalDAV sagt nur, **dass** sich ein Termin geändert hat, nicht **wer** ihn geändert hat. Zwei Wege: (1) Die Nextcloud-Activity-API liefert Ereignisse mit Urheber (die Activity-App muss auf dem Server aktiv sein, im Prototyp prüfen). (2) Vergleich beim Sync ohne Urheber: Dann meldet die App auch eigene Änderungen aus dem Web oder vom PC, ER-09 wäre nicht erfüllbar. Weil der Server nicht von außen erreichbar ist, kommen die Benachrichtigungen erst, wenn das Handy wieder im Heimnetz oder VPN ist.
- **Erinnerungen (ER-03 bis ER-05):** Pünktlich zur Minute geht nur mit genauen Alarmen. Für Kalender-Apps gibt es ab Android 13 die Berechtigung `USE_EXACT_ALARM`, die ohne Nachfrage gilt (im Play Store nur mit Begründung erlaubt, bei Verteilung über GitHub unproblematisch). Alternative ist `SCHEDULE_EXACT_ALARM`, die der Nutzer ab Android 14 selbst erlauben muss. Beides auf den Zielgeräten im Prototyp prüfen, auch unter der Akku-Optimierung von Samsung (One UI kann Apps in den "Tiefschlaf" schicken). Benachrichtigungen brauchen ab Android 13 die Erlaubnis des Nutzers.
- **Erinnerungen vom Server (ER-10):** Nextcloud kann Erinnerungen selbst als E-Mail oder als Benachrichtigung an Nextcloud-Clients schicken (Einstellung des Servers). Auf den Handys ist keine Nextcloud-App installiert, dort kommt also nichts doppelt. Weil die App nur Hinweis-Erinnerungen (`DISPLAY`) anlegt, verschickt der Server dafür keine E-Mails. Hinweise im Webbrowser oder im Desktop-Client sind je nach Servereinstellung möglich.
- **Erinnerungen in geteilten Kalendern (ER-11, ER-12):** In iCalendar steht eine Erinnerung im Termin selbst und gilt damit grundsätzlich für alle, die den Kalender sehen. Ob Nextcloud Erinnerungen in geteilten und Gruppenkalendern pro Nutzer trennt (z. B. Erinnerungen der Mitnutzer getrennt speichert oder für sie entfernt) und ob man an Terminen in nur lesbaren Kalendern und Abonnements eigene Erinnerungen setzen kann, ist nicht gesichert (im Prototyp prüfen). Entscheidung des Projektinhabers: Erinnerungen liegen immer auf dem Server, nie nur lokal. Trennt Nextcloud sie pro Nutzer, nutzt die App das. Sonst gilt eine Erinnerung für alle mit Zugriff auf den Kalender, auch die Standarderinnerung an neuen Terminen. In nur lesbaren Kalendern und Abonnements gibt es dann nur die Erinnerungen, die der Server liefert.
- **Hintergrund-Sync (SY-06):** Über WorkManager. Android und One UI können den Job verzögern, vor allem bei Akku-Optimierung.
- **Widgets (WI-01, WI-02):** Widgets sind in Android technisch eingeschränkt (Jetpack Glance bzw. RemoteViews). Farbige Balken im Monatsraster und eine Wochenansicht mit Zeitachse sind dort aufwendig, eventuell als vorgezeichnetes Bild (im Prototyp prüfen).
- **Update (UP-01 bis UP-05):** Die App fragt die GitHub-API nach der neuesten Release und installiert die APK über den Android-PackageInstaller. Dafür braucht sie die Berechtigung `REQUEST_INSTALL_PACKAGES` und einmalig die Freigabe "Unbekannte Apps installieren" durch den Nutzer. Die neue APK muss mit demselben Schlüssel signiert sein.
- **Akzentfarbe aus Nextcloud (DA-01, DA-07):** Die App fragt `GET /ocs/v2.php/cloud/capabilities` (Header `OCS-APIRequest: true`, Anmeldung mit dem App-Passwort) und liest nur das Farbfeld des Themenblocks (`theming.color`: eigene Farbe des Nutzers, sonst die des Administrators, wenn der Administrator die Anpassung durch Nutzer abgeschaltet hat). Name, Slogan und Adressen des Themenblocks liest die App nie. Akzeptiert werden nur `#rgb` und `#rrggbb`. Der Aufruf läuft nach jedem abgeschlossenen Abgleich (auch teilweise erfolgreich), wenn ein Konto neu erscheint (Einrichtung, erneute Anmeldung) und einmal bei jedem Start der App, solange das Konto vorhanden ist. Nach einer gespeicherten Antwort (auch "keine Farbe") folgt höchstens alle 10 Minuten eine neue Anfrage an denselben Server (Zeitpunkt nur im Arbeitsspeicher, also je Prozessstart eine Anfrage); ein Fehler startet diese Frist nicht. Der Aufruf bricht nach 60 Sekunden insgesamt ab (ein Server, der nur tröpfelt, hält ihn nicht auf). Eine Antwort 401 behandelt dieser Aufruf nicht selbst (das macht der Abgleich, KO-04), die gespeicherte Farbe bleibt. Eine Weiterleitung auf einen fremden Server und eine Antwort über 2 MB gelten als Fehler (die gespeicherte Farbe bleibt). Die Farbe wird pro Konto im Konten-Verzeichnis gespeichert (KO-01) und beim Start synchron gelesen, damit das erste Bild schon die richtige Farbe hat. Ohne Verbindung oder bei einem Fehler bleibt die gespeicherte Farbe. Fehlt der Themenblock, wird die Farbe gelöscht (Standardblau). Die Helligkeitsbegrenzung ist reine Rechnung (CIELAB) und auf der JVM getestet.
- **Transparenz und Akzentfarbe (DA-01):** In Jetpack Compose macht `Modifier.blur` nur den eigenen Inhalt unscharf, nicht den Hintergrund. Hintergrund-Unschärfe unter Leisten und Overlays geht ab Android 12, praktisch über eine Bibliothek wie Haze (Apache 2.0, mit GPLv3 vereinbar). Leistung beim Scrollen und Zoomen der Zeitachse im Prototyp prüfen. Das Designkonzept sieht eine deckende Rückfallebene ohne Unschärfe vor (`docs/DESIGN.md`, Abschnitt 2.4). Die Akzentfarben des Systems (nur bei der Quelle Hintergrundbild, DA-07) stellt Android ab Android 12 bereit. Benachrichtigungen im Android-System (z. B. Erinnerungen, ER-03) zeichnet Android selbst.
- **Karten (TE-03):** Die Karte ist in die App eingebaut (Entscheidung des Projektinhabers vom 10.12.2026: OpenStreetMap-Umfeld). Darstellung mit MapLibre Native (BSD-2) und den Kacheln von OpenFreeMap (`tiles.openfreemap.org`, Stil "liberty"). Suche und Adresse zur Kartenposition über den öffentlichen Nominatim-Dienst von OpenStreetMap (`nominatim.openstreetmap.org`), bewusst nach dessen Nutzungsbedingungen: höchstens eine Anfrage pro Sekunde (die App hält mindestens 1,1 s Abstand, app-weit), eigener User-Agent (`NC Kalender/<Version> (+https://github.com/LuluRobb/NC-Kalender)`), keine Suche während des Tippens, Zwischenspeicher für Treffer, Herkunftshinweis "© OpenFreeMap © OpenMapTiles © OpenStreetMap-Mitwirkende" immer sichtbar, bei Sperre durch den Dienst (403, 429) Pause statt weiterer Anfragen. Die App erlaubt für Karte und Suche nur diese beiden Hosts, nur über https. Den Standort liest die App nur auf Tipp auf "Mein Standort" und nur mit Erlaubnis (ungefähr oder genau), ohne Google-Dienste. Es gibt keinen iCalendar-Eintrag `GEO`: Die App speichert nur den Text des Ortes. Die Karte ist ein großer Posten der App-Größe (Release-APK rund 18 MB statt 6,5 MB, nur für arm64-v8a).
- **Sprache (DA-04):** Android 13 erlaubt pro App eine eigene Sprache. Die App muss dafür ihre Sprachen angeben.

## 18. Ausbaustufen

Die App (Gestaltung: `docs/DESIGN.md`) zeigt alle Funktionen aller Stufen wie normale App-Funktionen. Die Stufen hier regeln nur die Reihenfolge der Umsetzung.

0. **Prototyp (vor allem anderen)**, Test-App mit rein zweckmäßiger Oberfläche, gegen den echten Server und auf einem Zielgerät. Risikofragen:
   - Login Flow v2 und App-Passwort gegen Nextcloud AIO, im Heimnetz und per VPN. Verhalten, wenn der Server nicht erreichbar ist (Timeouts).
   - Abgleich per `sync-collection` und ETag, Konflikterkennung beim Hochladen, Dauer des ersten vollständigen Syncs mit echten Daten.
   - iCalendar lesen und unverändert zurückschreiben: Termine aus dem Nextcloud-Webkalender, Einladungen aus Outlook (Windows-Zeitzonen), Serien mit Ausnahmen, "dieser und alle folgenden". Bibliothek wählen (Lizenz mit GPLv3 vereinbar, APK-Größe).
   - Genaue Erinnerungen auf dem Zielgerät unter Samsung-Akku-Optimierung, nach Neustart und nach längerem Liegen.
   - Erinnerungen in geteilten und Gruppenkalendern (ER-11, ER-12): Unterstützt Nextcloud persönliche Erinnerungen pro Nutzer auf dem Server? Lassen sich an Terminen in nur lesbaren Kalendern und Abonnements Erinnerungen setzen? Davon hängt ab, ob Erinnerungen dort persönlich sind oder für alle gelten (nur lokale Erinnerungen sind ausgeschlossen).
   - Gesten in der Wochenansicht: senkrechtes Scrollen, seitliches Wischen zum Blättern, Pinch-Zoom und Auswahl mit Ziehpunkten (auch auf andere Tage, mit automatischem Scrollen und Vibration) gleichzeitig, ohne dass sich die Gesten in die Quere kommen, flüssig auf dem Zielgerät. Ziehpunkte auch bei kurzen Terminen und schmalen Spalten greifbar?
   - .ics-Import: Welche Apps auf den Zielgeräten liefern .ics-Dateien, welche nutzen "Zum Kalender hinzufügen"?
   - Nextcloud-Funktionen: Kalender teilen und Nutzer/Gruppen suchen, Kontakte aus dem Adressbuch suchen, öffentlicher Link, Abonnements lesen und anlegen, Einladungen inkl. E-Mail-Versand aus AIO.
   - "Wer hat was geändert" über die Activity-API (ER-08, ER-09).
   - Widgets: Monatsraster mit Balken und Wochenansicht in einem Widget machbar?
   - Update: APK von GitHub laden und über eine installierte Version installieren.
   - Transparenz (DA-01): Hintergrund-Unschärfe (z. B. Haze) in oberer Leiste und Navigationsleiste über der scrollenden und zoomenden Zeitachse flüssig auf dem Zielgerät? Akzentfarbe aus dem Hintergrundbild auf Samsung (One UI).
1. **MVP (alle MUSS-Anforderungen):** ein brauchbarer Alltagskalender.
   - Anmeldung mit Login Flow v2, ein Konto (Abschnitt 1, mehrere Konten ab Stufe 3)
   - Abgleich lesen und schreiben, vollständig offline nutzbar, Warteschlange, Konfliktauswahl (Abschnitt 2)
   - Abmelden, Sync-Hinweis und Sync-Details (KO-06, SY-09, SY-10)
   - Tab-Leiste (Suche noch ohne Funktion), Kopfzeile und Seitenleiste mit den Kalendern (AN-16 bis AN-18, KA-07)
   - Arbeitswoche und Woche mit allen beschriebenen Gesten (Entwurf und Auswahl mit Ziehpunkten, Doppeltippen), Monat, Tagesansicht als Terminliste, Blättern per Wischen, "Heute" und Plus-Button (Abschnitte 3 und 4)
   - Termine anlegen, ändern, löschen mit Titel, Zeit, ganztägig, Kalender, Beschreibung, Ort mit Kartenauswahl im Formular, Erinnerungen und vollständigen Wiederholungen (Abschnitte 5 und 6)
   - .ics-Dateien, Import aus der Seitenleiste und "Zum Kalender hinzufügen" aus anderen Apps (IM-01 bis IM-05)
   - Eigene, geteilte und Gruppenkalender anzeigen, ein-/ausblenden, Farbe ändern (KA-01 bis KA-03)
   - Erinnerungen als eigene Benachrichtigungen (ER-01 bis ER-07, ER-10 bis ER-12)
   - Einstellungen, Android-Gestaltung mit durchscheinenden Leisten und Akzent (MVP: aus dem Hintergrundbild, später aus Nextcloud, DA-01), Hell/Dunkel, Deutsch (Abschnitt 12 ohne DA-04)
   - Update-Prüfung und Installation aus der App (Abschnitt 13)
2. **Stufe 2 (alle SOLL-Anforderungen):** Einladungen, Kalender verwalten und teilen, Abonnements, Änderungsbenachrichtigungen, Suche, Widgets, Englisch, Ortsvorschläge, Terminfarbe, Sichtbarkeit, Duplizieren und Teilen von Terminen, Akzentfarbe aus Nextcloud mit Einstellung "Akzentfarbe" (DA-01, DA-07).
3. **Stufe 3 (Mehrere Konten, Priorität SOLL):** mehrere Nextcloud-Konten mit genau einem aktiven Konto, Kontowechsel und Konto hinzufügen mit kurzem Neustart, Abmelden pro Konto, einmaliges Löschen der Daten der alten Einzelkonto-Installation (KO-01, KO-06 bis KO-11). Abschnitt 1, Entwurf in `docs/architektur.md` Abschnitt 16.
4. **Später (KANN):** öffentlicher Link, Aufgaben, Anhänge, optimierte Tablet- und Querformat-Layouts.

**Begründung der Einordnung** (vom Projektinhaber am 08.12.2026 bestätigt, ergänzt um den .ics-Import im MVP):

| Funktion | Stufe | Begründung |
|----------|-------|------------|
| Update-Prüfung (UP) | MVP | Die App geht von Anfang an an mehrere Nutzer. Ohne Update-Prüfung erreichen Fehlerbehebungen nach dem MVP sie nicht zuverlässig. |
| Geteilte und Gruppenkalender anzeigen (KA-01) | MVP | Gehört zum Alltag im Haushalt, und der Abgleich behandelt sie wie eigene Kalender. |
| Kalender anlegen, umbenennen, löschen (KA-04, KA-05) | Stufe 2 | Selten nötig, bis dahin im Nextcloud-Webkalender möglich. |
| Kalender teilen (FR-01, FR-02) | Stufe 2 | Selten nötig, bis dahin im Web möglich. Geteilte Kalender sind im MVP schon nutzbar. |
| Öffentlicher Link (FR-03) | Später | Der Server ist nur im Heimnetz oder per VPN erreichbar, der Link nützt deshalb kaum jemandem. |
| Einladungen (Abschnitt 7) | Stufe 2 | Braucht Scheduling und E-Mail-Versand des Servers und ist kein täglicher Bedarf. Das MVP erhält Teilnehmerdaten unverändert (TE-13). Per .ics importierte Einladungen (IM-01) stehen im MVP schon im Kalender, die Antwort an den Organisator geht im MVP über das E-Mail-Programm, in der App erst mit TN-03 (vom Projektinhaber bestätigt). |
| Abonnements (FR-04, FR-05) | Stufe 2 | Technisch ein eigener Weg, der erst im Prototyp geklärt wird. Derzeit werden keine Abos genutzt. |
| .ics-Import (IM-01 bis IM-04) | MVP | Ohne Android-Kalenderspeicher kämen Einladungen, Tickets und "Zum Kalender hinzufügen" sonst nirgends an. Entscheidung des Projektinhabers. |
| Änderungsbenachrichtigungen (ER-08, ER-09) | Stufe 2 | "Wer hat geändert" steht nicht in CalDAV, der Weg ist erst nach dem Prototyp entscheidbar. |
| Widgets (WI) | Stufe 2 | Eigene, eingeschränkte Technik. Erst wenn die App im Alltag stabil läuft. |
| Suche (SU) | Stufe 2 | In den ersten Wochen kein Alltagsbedarf, aber wenig Aufwand, weil alles lokal liegt. Guter Kandidat zum Vorziehen. |
| Englisch (DA-04) | Stufe 2 | Die Texte liegen von Anfang an in Sprachdateien, die Übersetzung lässt sich ohne Umbau nachreichen. Vorziehen, falls ein Nutzer Englisch als Gerätesprache hat. |
| Mehrere Konten (KO-01, KO-07 bis KO-11) | Stufe 3 | Wunsch des Projektinhabers nach dem MVP. Berührt Speicher, Start und Einstellungen und kommt deshalb nach der Stabilisierung der Stufen 1 und 2. Es läuft immer nur ein Konto, das erspart parallelen Abgleich, parallele Erinnerungen und Widgets pro Konto. |
| Ortsvorschläge, Terminfarbe, Sichtbarkeit, Duplizieren, Teilen (TE-04, TE-05, TE-06, TE-09, TE-10) | Stufe 2 | Komfort, für einen funktionierenden Alltagskalender nicht nötig. Die Felder bleiben im MVP erhalten (TE-13). |

## 19. Nicht im Umfang

- iOS, Desktop, Veröffentlichung im Play Store oder anderen App-Stores
- Andere Server als den eigenen Nextcloud-Server (Google, iCloud, beliebige CalDAV-Server). Mehrere Nextcloud-Konten sind ab Stufe 3 vorgesehen (KO-01), aber nicht gleichzeitig aktiv
- DAVx5 und der Android-Kalenderspeicher. Folge: Andere Apps sehen die Termine nicht (z. B. Sperrbildschirm, Always-on-Display, Sprachassistent). Eintragen können andere Apps nur über .ics-Dateien und "Zum Kalender hinzufügen" (IM-01 bis IM-04)
- Übernahme von Terminen aus dem Samsung-Kalender (nicht nötig)
- Pfeil-Buttons zum Blättern, Datumsauswahl über den Titel oder einen anderen Datumssprung außer "Heute" (GE-10, GE-11)
- Zeitzone pro Termin, Feld "frei/belegt", Verfügbarkeitsprüfung der Teilnehmer
- App-Sperre (PIN, Fingerabdruck)
- Eingebaute Feiertagskalender (Feiertage nur über Abonnements, FR-04)
- Schlummern und Navigation in Erinnerungen
- Listen-Widget
- Weitere Ansichten im Umschalter (z. B. 3 Tage, Agenda über mehrere Tage). Die Tagesansicht als Liste eines Tages steht nicht im Umschalter und ist vorgesehen (AN-05, AN-19)
- Termin-Gesten in der Tagesansicht (langes Drücken, Auswählen, Verschieben, Dauer ändern, Zoom, Anlegen per Doppeltippen). Neue Termine dort nur über den Plus-Button
- Seitenleiste per Wischen vom Bildschirmrand
- Anmeldung per QR-Code oder manuell eingegebenem App-Passwort (nur Login Flow v2, KO-02)
- Sprachauswahl in der App, z. B. eine Sprachflagge bei der Anmeldung (die Sprache folgt dem Gerät, DA-04)
- Ganztägiger Entwurf per langem Drücken in der Ganztags-Leiste (vom Projektinhaber abgelehnt)
- Volles Material You (in den Farben des Hintergrundbilds getönte Flächen, DA-01)
- Unverschlüsselte Verbindungen (HTTP) und ungültige oder selbst signierte Zertifikate
- Gleichzeitiger Abgleich oder gleichzeitige Anzeige mehrerer Konten (Erinnerungen, Benachrichtigungen und Widgets nur für das aktive Konto, KO-09), Übernahme der Daten einer alten Einzelkonto-Installation (KO-11), Kontowechsel ohne Neustart
- Sofortige Benachrichtigung durch den Server (Push). Die App erfährt Änderungen nur beim Sync.
- Kontakte verwalten (CardDAV). Die App sucht im Nextcloud-Adressbuch nur nach Teilnehmern (TN-01)
- E-Mail-Erinnerungen (ER-10)
- Erinnerungen, die nur lokal auf dem Handy gespeichert sind (ER-11, ER-12)

## 20. Offene Fragen

Die Fragen des ersten und zweiten Entwurfs hat der Projektinhaber am 08.12.2026 beantwortet. Die Antworten stehen in den Anforderungen oben (u. a. AN-05, AN-06, AN-12, GE-03, GE-08 bis GE-12, TE-15, IM-01 bis IM-04, TN-01, KO-06, SY-09, SY-10, ES-06, ER-10 bis ER-12, WI-04, SE-04 und Abschnitt 18).

### 20.1 Zu entscheiden

Derzeit keine offenen Entscheidungen. Offen ist nur, was der Prototyp klärt (Abschnitt 18, Stufe 0), vor allem ob Nextcloud persönliche Erinnerungen in geteilten Kalendern unterstützt (ER-11, ER-12). Das Ergebnis bestimmt nur, welche der beiden festgelegten Varianten gilt.

### 20.2 Annahmen zum Bestätigen

- SY-02: Alle Termine ohne Zeitfenster lokal speichern.
- SY-06: Sync-Intervalle 15 Minuten, 1 Stunde, nur manuell; Standard 1 Stunde.
- SY-08: Bei auf dem Server gelöschten Terminen Auswahl "Eigene Fassung behalten" oder "Löschung übernehmen".
- KO-06: Warnung mit Anzahl vor dem Abmelden, wenn Änderungen noch nicht hochgeladen sind. App-Passwort wird beim Abmelden in Nextcloud widerrufen, wenn der Server erreichbar ist.
- KO-07, KO-08: Wechseln und Hinzufügen eines Kontos per kurzem App-Neustart (Entscheidung D1 des Auftraggebers, empfohlen). Beim Abbruch von "Konto hinzufügen" wird das App-Passwort des Kandidaten in Nextcloud widerrufen, soweit der Server erreichbar ist.
- KO-09: Ein widerrufenes App-Passwort oder ein Remote-Wipe eines nicht aktiven Kontos wird erst beim Wechsel bemerkt. Die Liste zeigt nur den zuletzt bekannten Zustand.
- KO-10: Beim Abmelden eines nicht aktiven Kontos wird dessen App-Passwort widerrufen, soweit der Server erreichbar ist. Schlägt das fehl, erscheint ein einmaliger Hinweis.
- KO-01, ES-01: Geräte-Einstellungen gelten für alle Konten gemeinsam (Entscheidung D3 des Auftraggebers, empfohlen).
- KO-11: Die Daten der alten Einzelkonto-Installation gehen beim Update verloren, auch noch nicht gesendete lokale Änderungen: die App gleicht vor der Bereinigung nicht ab (vom Projektinhaber akzeptiert; der Nutzer sollte vor dem Update in der alten Version abgleichen). Das alte App-Passwort wird im Hintergrund widerrufen, soweit der Server erreichbar ist; sonst gibt es einmal einen Hinweis.
- DA-01, DA-07: Fehlt eine verwendbare Nextcloud-Farbe (kein Themenblock, ungültig, Buntheit unter 10), gilt das Standardblau (Entscheidung D2 des Auftraggebers, empfohlen). Die Einstellung "Akzentfarbe" gilt für alle Konten gemeinsam (D3). Die Helligkeitsgrenzen L* 30 bis 50 (hell) und 65 bis 80 (dunkel) sind Annahmen, die auf dem Gerät mit echten Farben zu prüfen sind.
- AN-05: Der Umschalter bleibt in der Tagesansicht sichtbar, Tippen auf ein Segment verlässt sie.
- AN-10: Überlappende Termine nebeneinander.
- AN-19: Die Tagesliste kennzeichnet nur lesbare Kalender nicht. Offen, ob ein Kennzeichen gewünscht ist.
- GE-07: In der Monatsansicht ist ein über mehrere Tage gezogener Termin ganztägig, ein eintägiger beginnt wie beim Plus-Button.
- TE-09: Duplizieren öffnet das Formular, gespeichert wird erst dort.
- TE-11: Löschen mit Rückfrage.
- WH-07: Serienregeln, die das Formular nicht abbilden kann, ändert die App nur auf ausdrücklichen Wunsch.
- TE-15: Beim ersten Mal oder wenn der zuletzt verwendete Kalender nicht mehr geht, gilt der Standardkalender aus Nextcloud, sonst der erste eigene Kalender.
- TN-01: Suche nach Nutzern und Kontakten nur mit Serververbindung, E-Mail-Adressen gehen auch offline.
- KA-02: Ausgeblendete Kalender werden weiter abgeglichen, die Einstellung gilt nur auf diesem Gerät.
- KA-06: Kalenderverwaltung, Teilen und Abos nur mit Serververbindung.
- ER-01: Erinnerungen an ganztägigen Terminen als Tag und Uhrzeit.
- ER-06: Keine Erinnerungen für ausgeblendete Kalender.
- ER-08: Änderungsbenachrichtigungen standardmäßig aus.
- SU-02: Suchtreffer als Liste nach Datum.
- WI-03: Widgets aktualisieren nach Sync, eigener Änderung und Mitternacht.
- WI-04: Tippen auf einen Tag im Widget öffnet die Tagesansicht.
- ES-02 bis ES-05: Standardwerte Montag, KW an, 60 Minuten, 15 Minuten vorher.
- ES-06: Auswahl für ganztägige Termine (keine, am selben Tag 9 Uhr, am Vortag 9 Uhr, am Vortag 18 Uhr), Standard am Vortag um 18 Uhr.
- UP-01, UP-04: Update-Prüfung höchstens einmal am Tag beim Start, nur fertige Releases.
- SE-03: Keine Telemetrie, kein Tracking.
- SE-04: Keine Android-Datensicherung der lokalen Daten.
