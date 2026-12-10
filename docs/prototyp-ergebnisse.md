# NC Kalender - Ergebnisse Stufe 0 (Schreibtischrecherche), Stand 09.12.2026

Zweck: Antworten auf die Risikofragen aus `ANFORDERUNGEN.md` Abschnitt 18, Stufe 0, soweit sie sich ohne Server und ohne Gerät klären lassen. Grundlage für den Architekturplan.

**Regel des Projektinhabers: kein Zugriff auf seinen Nextcloud-Server.** Alles stammt aus Dokumentation, öffentlichem Quelltext und (später) Tests gegen Mocks. Was den echten Server oder ein Gerät braucht, steht als "offen" da und ist nicht als geklärt zu behandeln.

**Methode und Grenzen.** Quelltext wurde als Text gelesen (nextcloud/server `apps/dav` und `core`, nextcloud/calendar, nextcloud-libraries/calendar-js und cdav-library, sabre-io/dav, Etar, DAVx5), Android-Doku von developer.android.com, Maven-Central-Metadaten. Es wurde nichts ausgeführt, kein Gradle, kein Emulator, kein Browser, keine Bibliothek installiert. **Nextcloud-Quelltext = Branch `master` am 09.12.2026.** Welche Nextcloud-Version auf dem Server läuft, ist nicht bekannt. Einige Funktionen sind laut Webkalender-Code an Versionen gebunden (Standard-Erinnerung je Kalender ab Nextcloud 34, "Erinnerungen stummschalten" ab 36). Deshalb steht die Servermajorversion in der Liste "Was den echten Server braucht".

**Legende Sicherheit**

| Stufe | Bedeutung |
|---|---|
| belegt | Aussage steht so in Doku oder Quelltext, den ich gelesen habe (Quelle genannt) |
| abgeleitet | folgt aus Quelltext oder Doku, steht aber nicht wörtlich dort, oder ist eine Empfehlung von mir |
| offen | nicht entscheidbar ohne echten Server oder Gerät, oder Quellen reichen nicht |

---

## 1. Login Flow v2

**Frage:** Endpunkte, Formate, Polling, Zeitfenster, Ergebnis, User-Agent, Timeouts, Widerruf, Verhalten bei ungültigem App-Passwort.

**Ergebnis**

- Ablauf (belegt, https://docs.nextcloud.com/server/latest/developer_manual/client_apis/LoginFlow/index.html, `core/Controller/ClientFlowLoginV2Controller.php`):
  1. `POST {server}/index.php/login/v2`, anonym, ohne Body. Antwort 200 JSON: `{"poll": {"token": "...", "endpoint": "https://.../login/v2/poll"}, "login": "https://.../login/v2/flow/<token>"}`.
  2. App öffnet `login` im Browser. Der Nutzer meldet sich an (auch mit Zwei-Faktor) und bestätigt "Zugriff gewähren".
  3. App fragt `POST <poll.endpoint>` mit Formularfeld `token=<poll.token>`. Antwort **404** (leeres JSON-Array) = noch nicht fertig. Antwort **200** = fertig, **nur einmal**.
  4. Inhalt der 200-Antwort (`core/Data/LoginFlowV2Credentials.php`): `{"server": "...", "loginName": "...", "appPassword": "..."}`.
- Zeitfenster (belegt, `core/Db/LoginFlowV2Mapper.php`): `lifetime = 1200` Sekunden (20 Minuten) für Poll-Token und Login-Token, gerechnet ab dem ersten `POST /login/v2`. Danach 404, die App muss neu starten. Die Doku nennt zusätzlich "Ephemeral Session 5 Minuten" nach dem Zustimmen, das betrifft die App nicht.
- Polling-Takt: Doku-Diagramm "jede Sekunde". Mein Vorschlag (abgeleitet): alle 2 Sekunden, solange die App sichtbar ist, bei Rückkehr in den Vordergrund sofort einmal. Netzfehler beim Pollen brechen den Ablauf nicht ab, sondern werden wiederholt, bis die 20 Minuten um sind.
- **Die 200-Antwort ist verbrauchbar** (belegt, `core/Service/LoginFlowV2Service.php`): Der Server löscht die Zeile aus der Datenbank, bevor er entschlüsselt. Geht die Antwort unterwegs verloren, ist der Flow weg. Folge: Zugangsdaten sofort und atomar im Keystore ablegen, bei verlorener Antwort neu starten.
- App-Passwort: 72 Zeichen, nur Buchstaben und Ziffern (belegt, `LoginFlowV2Service::flowDone`). `loginName` ist der Anmeldename der Sitzung, **nicht zwingend die interne Nutzer-ID** (z. B. bei Anmeldung mit E-Mail-Adresse). Die DAV-Pfade enthalten die Nutzer-ID. Die App muss sie über `current-user-principal` ermitteln, nicht aus `loginName` bauen (abgeleitet).
- `endpoint` und `login` erzeugt der Server absolut aus seiner eigenen Konfiguration (belegt). Steht der Server hinter einem Reverse Proxy, kann dort ein falsches Schema oder ein falscher Host stehen. Die App muss HTTPS erzwingen (SE-01) und darf nur Hosts der eingegebenen Adresse akzeptieren (abgeleitet).
- User-Agent und Gerätename (belegt, `ClientFlowLoginV2Controller::init`, `LoginFlowV2Service::createTokens`): Der **rohe `User-Agent`-Header** wird als Name des App-Passworts gespeichert und in den Sicherheitseinstellungen als "Gerät" angezeigt. Längere Namen als 128 Zeichen werden gekürzt (`PublicKeyTokenProvider`). Ein Admin kann per `core.login_flow_v2.allowed_user_agents` (Regex-Liste) bestimmte User-Agents ausschließen, Standard: alles erlaubt. Vorschlag: `NC Kalender/<Version> (Android <Version>; <Gerätemodell>)`, ohne Serverdaten (abgeleitet), damit der Nutzer sein Gerät in der Liste der App-Passwörter erkennt. Den Header an allen Anfragen gleich lassen.
- Widerruf beim Abmelden (belegt, Login-Flow-Doku, `core/Controller/AppPasswordController.php`): `DELETE {server}/ocs/v2.php/core/apppassword` mit Basic-Auth (Nutzer + App-Passwort) und Header `OCS-APIRequest: true`. Erfolg: 200. Geht nur mit einem App-Passwort (sonst `OCSForbiddenException`, 403). Doku: Kommt keine 200, soll der Client sein lokales Konto trotzdem entfernen. Das passt zu KO-06 (erst warnen, wenn Änderungen warten).
- Ungültiges oder widerrufenes App-Passwort (abgeleitet): sabre/dav antwortet bei falschen Zugangsdaten mit **401** und `WWW-Authenticate: Basic ...` (`sabre/dav lib/DAV/Auth/Backend/AbstractBasic.php`, `apps/dav/lib/Connector/Sabre/Auth.php`). Die Nextcloud-Doku beschreibt das für `/remote.php/dav` nicht ausdrücklich. Weitere Statuscodes (belegt im Quelltext): **429** bei Brute-Force-Drosselung (`TooManyRequests`, nach 10 Fehlversuchen in 30 Minuten je IP, https://docs.nextcloud.com/server/latest/admin_manual/configuration_server/bruteforce_configuration.html), 503 im Wartungsmodus bzw. bei internen Fehlern (`ServiceUnavailable`).
- Remote-Wipe (belegt, https://docs.nextcloud.com/server/latest/developer_manual/client_apis/RemoteWipe/index.html): Nach 401 oder 403 sollen Clients `POST {server}/index.php/core/wipe/check` mit `token` aufrufen. Antwortet der Server `{"wipe":true}`, sollen Caches und Konto gelöscht werden, dann `POST .../core/wipe/success`. Das widerspricht KO-04 ("lokale Daten bleiben") nur im Fall einer ausdrücklichen Wipe-Anforderung des Admins. Vorschlag (Annahme, Produktfrage nebenbei): auf 401 wie in KO-04 verfahren, den Wipe-Endpunkt aber abfragen und nur bei `true` löschen.
- Sinnvolle Timeouts (abgeleitet, Empfehlung, nicht belegt): Verbindungsaufbau 8 bis 10 s, Lesen 30 s, Gesamtdauer eines Aufrufs 60 s (Login und interaktive Aktionen). Hintergrund-Sync: Verbindungsaufbau 5 bis 8 s, Lesen 60 s (große REPORT-Antworten beim ersten Sync). Fehlerklassen: `UnknownHostException`, `ConnectException`, `SocketTimeoutException`, `NoRouteToHostException` = "Server nicht erreichbar" (KO-05, SY-07, im Hintergrund still). Zertifikatsfehler (`SSLHandshakeException`, `SSLPeerUnverifiedException`) = echter Fehler, nie umgehen (SE-01). 401 = Anmeldung ungültig. 403 = keine Berechtigung (oder `valid-sync-token`, siehe 2). 404 = Kalender oder Termin weg. 429 und 503 = später wiederholen.
- Anzeige im Browser: Custom Tab (androidx.browser) ist ein Vorschlag, die Sitzung des Standardbrowsers wird dabei mitgenutzt (abgeleitet).

**Sicherheit:** Ablauf, Zeitfenster, Antwortformat, Widerruf: belegt. 401 bei ungültigem Passwort: abgeleitet. Timeouts: Empfehlung.

**Offen**

- Server: Ablauf einmal im Heimnetz und einmal per VPN. Ob `endpoint` hinter dem AIO-Proxy mit `https` und dem richtigen Host kommt. Ob ein widerrufenes Passwort wirklich 401 liefert (nicht 403). Ob der Admin `allowed_user_agents` gesetzt hat.
- Gerät: Verhalten beim Wechsel zwischen Browser und App auf dem Zielgerät (Prozess wird im Hintergrund beendet?).

**Folge für die Architektur:** `:core` bekommt einen kleinen `LoginFlowClient` (reines Kotlin, testbar mit MockWebServer). Zustand des laufenden Flows (Poll-Token, Endpunkt, Startzeit) in einer eigenen Datei oder `SavedState`, damit ein beendeter App-Prozess den Flow fortsetzen kann. Zugangsdaten werden genau einmal geschrieben. Eine zentrale `HttpResult`-Klassifizierung (`Unreachable`, `AuthInvalid`, `Forbidden`, `NotFound`, `Throttled`, `ServerBusy`) speist SY-07, SY-09 und KO-04.

---

## 2. CalDAV-Abgleich gegen Nextcloud (sabre/dav)

**Frage:** Discovery, Kalenderliste, `sync-collection`, Token-Fehler, Grenzen, gelöschte Objekte, Multiget, ETag, getctag, Papierkorb, Rate-Limits.

**Ergebnis**

Quellen: https://sabre.io/dav/building-a-caldav-client/ (Ablauf), RFC 4791, RFC 6578, Nextcloud `apps/dav/lib/CalDAV/CalDavBackend.php`, `Calendar.php`, `CalendarHome.php`, sabre `lib/DAV/Sync/Plugin.php`, `lib/DAV/Server.php`.

**Discovery (belegt/abgeleitet)**

1. Basis `https://<Server>/remote.php/dav/` (`/.well-known/caldav` ist hier nicht nötig, weil Login Flow die Serveradresse liefert).
2. `PROPFIND` auf `/remote.php/dav/` mit `d:current-user-principal` liefert `/remote.php/dav/principals/users/<UID>/`.
3. `PROPFIND` darauf mit `c:calendar-home-set` liefert `/remote.php/dav/calendars/<UID>/`.
4. `PROPFIND` Depth 1 auf dem Kalender-Home listet die Kinder. Zu filtern ist nach `resourcetype` (siehe unten).

**Was im Kalender-Home liegt (belegt, `CalendarHome.php`, `CalDavBackend.php`)**

- Eigene Kalender, geteilte Kalender (URI `<uri>_shared_by_<Eigentümer>`, Anzeigename vom Server um ` (Anzeigename des Eigentümers)` ergänzt), `inbox`, `outbox`, `trashbin` (Papierkorb), Abonnements, App-erzeugte Kalender (z. B. Deck: `app-generated--...`), föderierte Kalender.
- **Gelöschte eigene Kalender stehen weiter im Home**, aber mit `resourcetype` `{DAV:}collection` plus `{http://nextcloud.com/ns}deleted-calendar` (ohne `caldav:calendar`). Und sie haben `nc:deleted-at`. Regel: Nur Kinder mit `caldav:calendar` im `resourcetype` und ohne `nc:deleted-calendar` sind Kalender.
- `inbox`, `outbox`, `trashbin` sind keine Kalender (anderer `resourcetype`).

**Kalender-Eigenschaften:** siehe Abschnitt 3.

**Änderungserkennung (belegt)**

- `cs:getctag` ist `http://sabre.io/ns/sync/<N>`, `d:sync-token` (Namensraum `http://sabredav.org/ns`) ist `<N>`. Beide folgen demselben Zähler `synctoken` des Kalenders. Ein `PROPFIND` Depth 1 auf dem Home mit `getctag` genügt also, um zu sehen, welche Kalender sich geändert haben (abgeleitet aus `CalDavBackend::getCalendarsForUser`).
- `sync-collection` REPORT (RFC 6578), Beispiel: Body mit `d:sync-token` (leer beim ersten Mal), `d:sync-level` 1, `d:prop` mit `d:getetag`. Antwort: Multistatus mit je einem `d:response` pro geänderter Ressource (mit `getetag`), gelöschte Ressourcen als `d:response` **mit Status 404 und ohne Eigenschaften**, am Ende das neue `d:sync-token` (belegt, sabre `Sync/Plugin.php`).
- Der Token ist eine Zahl, in der Antwort mit Präfix `http://sabre.io/ns/sync/`. Der Client speichert und sendet den Token **unverändert** (abgeleitet). Ein Token ohne dieses Präfix löst `InvalidSyncToken` aus (belegt).
- **Erster Abgleich:** leerer Token. Der Server liefert alle Termine, die nicht im Papierkorb sind (`getChangesForCalendar`, belegt). **Kein `d:limit` mitschicken:** Nextcloud antwortet bei leerem Token mit Limit mit **507** und `number-of-matches-within-limits` (`Calendar::getChanges` wirft `UnsupportedLimitOnInitialSyncException`, belegt).
- **Kein `limit` beim Abgleich mit Token** (Empfehlung, abgeleitet): `getChangesForCalendar` wendet ein Limit ohne Sortierung an und meldet keine Kürzung. Ein gekürzter Satz würde Änderungen verlieren, weil der neue Token trotzdem der aktuelle ist (laut Auswertung des Quelltexts; nicht gegen einen Server geprüft). Sabre würde bei gekürzten Antworten einen 507-Eintrag für die Sammlung anhängen (belegt, `Sync/Plugin.php`). Nextcloud setzt dieses Flag aber nicht (abgeleitet). Ohne Limit gibt es keine Kürzung.
- **Ungültiger Token:** sabre liefert **403** mit `DAV:valid-sync-token` (`InvalidSyncToken extends Forbidden`, belegt, auch in der sabre-Anleitung genannt). Dann Vollabgleich (leerer Token) und lokal abgleichen, was auf dem Server fehlt (lokal löschen, was nicht mehr gemeldet wird, außer wartende Änderungen).
- **Aber:** Nextcloud erkennt unbekannte oder abgelaufene Zahlen-Token **nicht** (belegt, `getChangesForCalendar`: nur nicht-numerische Token gelten als Erstabgleich, ein Zahlen-Token fragt nur `calendarchanges` ab). Ein täglicher Job (`PruneOutdatedSyncTokensJob`) löscht alte Einträge: behalten werden mindestens `totalNumberOfSyncTokensToKeep` (Standard 10000) Einträge, gelöscht wird, was älter ist als `syncTokensRetentionDays` (Standard 60, mindestens 7 Tage). Ein Gerät, das länger als diese Frist nicht abgeglichen hat, bekommt dann **stillschweigend unvollständige Löschungen**. Folge: Der Abgleich erzwingt einen Vollabgleich, wenn der letzte erfolgreiche Abgleich älter als etwa 30 Tage ist, und zusätzlich gelegentlich (z. B. alle paar Wochen) einen Vergleich der vollständigen ETag-Liste (abgeleitet, Sicherheitsnetz). Auch nach einer Wiederherstellung des Servers aus einer Sicherung können Token "aus der Zukunft" kommen: gleiche Maßnahme.
- Löschungen: Einträge mit Operation 3 in `calendarchanges` (belegt). Ein Objekt, das zwischen zwei Abgleichen angelegt und gelöscht wurde, kommt als "gelöscht" an, auch wenn die App es nie hatte: harmlos, ignorieren.
- **Kalender ohne `sync-token`:** App-erzeugte Kalender (Deck u. ä.) erben von sabre `ExternalCalendar` und haben im gelesenen Quelltext kein `getChanges` (abgeleitet, `AppCalendar.php`). Rückfall: `calendar-query` REPORT mit `d:getetag` und Vergleich. Generell nie annehmen, dass `sync-token` da ist.
- Private Termine (`CLASS:PRIVATE`) sind für Sharees unsichtbar: `Calendar::getChild` wirft 404. In der Änderungsliste (`calendarchanges`) stehen sie trotzdem (abgeleitet). Ein 404-`response` bei einem gemeldeten "neu oder geändert" ist deshalb als "für mich nicht sichtbar" zu behandeln, nicht als Fehler.
- `calendar-multiget` REPORT: `d:href`-Liste, `d:getetag` und `c:calendar-data` anfordern. Eine Obergrenze der Hrefs habe ich in sabre und im Nextcloud-Code nicht gefunden (abgeleitet). PHP-Zeit und -Speicher begrenzen praktisch. Vorschlag: Pakete zu 50 Hrefs (Annahme, am Server messen).
- Zuordnung Href zu UID: nie aus dem Dateinamen schließen (sabre-Anleitung, belegt). Beim Anlegen `<UUID>.ics` als Dateiname verwenden (Empfehlung).

**ETag und Schreiben (belegt, sabre `Server.php`, `CorePlugin.php`, `CalDAV/Plugin.php`, Nextcloud `CalDavBackend.php`)**

- ETag ist **stark** und hat die Form `"<md5 der gespeicherten Daten>"` (`getDenormalizedData`: `'etag' => md5($calendarData)`, ausgegeben mit Anführungszeichen). Kein `W/`.
- Sabre vergleicht `If-Match` **zeichenweise** (mit Anführungszeichen) mit dem gespeicherten ETag. Der Client muss den ETag also unverändert so zurücksenden, wie er ihn bekommen hat.
- `PUT` mit `If-Match: "<etag>"` auf geänderten Stand: **412**. Existiert die Ressource nicht mehr (auf dem Server gelöscht): ebenfalls **412** ("If-Match ... did not exist"). `PUT` mit `If-None-Match: *` auf vorhandener Adresse: **412**. `DELETE` mit `If-Match`: 412 bei Abweichung.
- Gleiche **UID** unter anderer Adresse im selben Kalender: **409** mit `DAV:no-uid-conflict` und der Adresse des vorhandenen Termins (`createCalendarObject`, `UidConflict`, belegt). Relevant für IM-04 (Import bestehender Termine): vorher UID lokal nachschlagen und auf die vorhandene Adresse mit `If-Match` schreiben.
- Antwort auf `PUT`: 201 (neu) oder 204 (geändert). Ein `ETag`-Header kommt **nur, wenn der Server die Daten nicht verändert hat** (sabre: bei `$modified` wird der ETag weggelassen). Verändert wird zum Beispiel, wenn der Validator "repariert" (`PROFILE_CALDAV` mit `REPAIR`, außer `Prefer: handling=strict`) oder wenn Nextcloud Scheduling (`CalDAV/Schedule/Plugin.php`) bei Terminen mit Teilnehmern Felder setzt. Regel: Header vorhanden und `PUT` war 2xx = übernehmen, sonst Termin neu laden (`GET` oder `PROPFIND getetag`) und den neuen Stand lokal speichern. **Beim Neuladen kann sich der Inhalt geändert haben** (Server hat repariert), also nicht nur den ETag übernehmen (abgeleitet aus belegten Teilen).
- Kommt ein Reverse Proxy mit Kompression dazwischen, kann er ETag-Header verändern (`-gzip`-Suffix o. ä.). Nur den ETag aus dem XML (`getetag` in PROPFIND, REPORT, Sync) gilt als maßgeblich, der Header der `PUT`-Antwort nur, wenn er mit dem erwarteten Muster `"[0-9a-f]{32}"` übereinstimmt (abgeleitet, Vorsichtsmaßnahme). Ob der AIO-Proxy das tut: offen.
- Konflikterkennung für SY-08: Upload mit `If-Match`. 412 heißt "geändert oder gelöscht", dann Server-Fassung holen: Antwort 200 = geändert (beide Fassungen zeigen), 404 = gelöscht ("Eigene Fassung behalten" oder "Löschung übernehmen"). Nach einem Konflikt nicht auf `sync-collection` allein verlassen: Der kollidierende Termin kann älter sein als der gespeicherte Token (DAVx5 erzwingt deshalb einen Vollabgleich, `SyncManager.kt`, Kommentar).
- Option für den Import (IM-02, abgeleitet aus `CalDAV/Schedule/Plugin.php`): Der Header `x-nc-scheduling: false` schaltet beim Schreiben die Scheduling-Mails und iTIP-Nachrichten des Servers ab. Sinnvoll beim Import fremder Einladungen, damit der Server nicht im Namen des Nutzers Antworten verschickt. Wirkung ist am Server zu prüfen.
- Größenlimit: sabre kündigt `max-resource-size` 10 MB an. Nicht erzwungen im gelesenen Code (belegt).

**Papierkorb (belegt, `RetentionService.php`, `Trashbin/Plugin.php`, Admin-Doku https://docs.nextcloud.com/server/latest/admin_manual/groupware/calendar.html)**

- Gelöschte Termine und Kalender liegen standardmäßig 30 Tage im Papierkorb (`calendarRetentionObligation`, Sekunden, `0` schaltet ihn ab). Aufräum-Job alle 6 Stunden.
- Für `sync-collection` ist ein gelöschter Termin "gelöscht" (Operation 3), er verschwindet aus der Auflistung. Der Papierkorb liegt unter `calendars/<UID>/trashbin/` (Unterordner `objects` und `deleted-calendars`, Eigenschaften `nc:deleted-at`, `nc:calendar-uri`, `nc:trash-bin-retention-duration`).
- Wird dieselbe UID im selben Kalender neu angelegt, löscht Nextcloud den Papierkorbeintrag selbst (`createCalendarObject`, belegt). Die App braucht keine Papierkorb-Oberfläche. "Löschen" in der App ist auf dem Server wiederherstellbar (Webkalender), das kann dem Nutzer als Hinweis dienen.

**Grenzen und Stolpersteine (belegt, `CalDAV/Security/RateLimitingPlugin.php`)**

- Neuer Kalender oder Abo: höchstens 10 pro Stunde je Nutzer (`rateLimitCalendarCreation`, `rateLimitPeriodCalendarCreation` 3600), insgesamt höchstens 30 Kalender plus Abos (`maximumCalendarsSubscriptions`, -1 = unbegrenzt). Überschritten: 429 bzw. 403.
- Freigaben: höchstens 10 `set`/`remove`-Elemente je Anfrage, mit Rate-Limit (siehe 7).
- Brute-Force-Schutz: 429 (siehe 1).
- Kalender-Objekt-Limit pro Kalender: nicht gefunden.

**Sicherheit:** Entdeckung, Kalenderliste, `sync-collection` (Form, 404 für Gelöschte, 403 bei ungültigem Token, 507 bei Limit im Erstabgleich), ETag-Form, 412/409: belegt. "Token-Pruning führt zu stillen Lücken": belegt im Code, Wirkung abgeleitet. "Kein ETag-Header, wenn Server Daten ändert": belegt für sabre, für Nextcloud abgeleitet. Multiget-Paketgröße: Annahme.

**Offen**

- Server: Dauer und Größe des ersten Abgleichs mit echten Daten. Antwort auf einen erfundenen Token (`http://sabre.io/ns/sync/999999`, `abc`, ohne Präfix). Ob `PUT` für Termine mit Teilnehmern einen ETag liefert. Wie sich Apps/Deck-Kalender verhalten. Ob der AIO-Proxy ETag-Header verändert. Nextcloud-Version (Verfügbarkeit von `PruneOutdatedSyncTokensJob`-Standardwerten).
- Gerät: nichts Besonderes.

**Folge für die Architektur:** Eigener schlanker CalDAV-Client in `:core` oder `:caldav` (OkHttp, XML mit `XmlPullParser` oder kxml, kein Android-Bezug). Pro Kalender: `syncToken`, `ctag`, Flag `supportsSync`, Zeitpunkt des letzten Vollabgleichs. Pro Objekt: `href`, `etag`, rohe ICS (siehe 8), "dirty"-Flag und Warteschlangeneintrag. Schreibpfad: immer `If-Match` bzw. `If-None-Match: *`, Ergebnis über sealed `WriteResult` (`Ok(etag?)`, `Conflict`, `UidConflict(href)`, `Forbidden`, `Unreachable`). Vollabgleich als eigener, billiger Pfad (nur `getetag`-Liste per `calendar-query`), für Sicherheitsnetz und Kalender ohne Sync. Schleife nach 403 auf Token genau einmal, danach Vollabgleich.

---

## 3. Kalender-Metadaten und Rechte

**Frage:** eigen/geteilt/Gruppe unterscheiden, nur lesen, Farbe und Reihenfolge, Komponenten, Abos, Standardkalender, Farbe der Sharees.

**Ergebnis**

Quellen: Nextcloud `CalDavBackend::getCalendarsForUser`, `Calendar.php` (`getACL`, `isShared`, `canWrite`), `DAV/CustomPropertiesBackend.php`, `Schedule/Plugin.php`, `CachedSubscription.php`; Webkalender `src/models/calendar.js`.

Anzufragende Eigenschaften (PROPFIND Depth 1 auf dem Home): `d:resourcetype`, `d:displayname`, `cs:getctag`, `d:sync-token`, `c:supported-calendar-component-set`, `ic:calendar-color` (`http://apple.com/ns/ical/`), `ic:calendar-order`, `c:calendar-description`, `c:schedule-calendar-transp`, `d:current-user-privilege-set`, `d:owner`, `oc:owner-principal`, `nc:owner-displayname`, `oc:read-only`, `oc:invite`, `oc:calendar-enabled`, `cs:source`, `nc:deleted-at`, optional `nc:default-alarm-part-day`, `nc:default-alarm-full-day`, `nc:disable-alarm-notifications` (Namensräume: `oc` = `http://owncloud.org/ns`, `nc` = `http://nextcloud.com/ns`, `cs` = `http://calendarserver.org/ns/`).

- **Eigen oder geteilt (belegt):** `oc:owner-principal` ist der Eigentümer. Ist er ungleich dem eigenen Principal (`principaluri`), ist der Kalender mit mir geteilt (`Calendar::isShared`, Webkalender: `isSharedWithMe = owner !== currentUserPrincipal.url`). Zusätzlich hat die URI das Muster `<uri>_shared_by_<Eigentümer-UID>`.
- **Nur lesen (belegt):**
  - Maßgeblich: `d:current-user-privilege-set`. Eine Freigabe "nur lesen" bekommt in `Calendar::getACL` nur `read` und `write-properties`, ein Lese-Schreib-Sharee zusätzlich `write` (das enthält `bind`, `unbind`, `write-content`). Der Webkalender leitet daraus ab: anlegen = `bind` oder `write`, ändern = `write-content` oder `write`, löschen = `unbind` oder `write`.
  - Zusätzlich liefern geteilte Kalender `oc:read-only` (nur bei geteilten gesetzt, Wert aus der Freigabe). Als Zweitquelle nutzbar, aber nicht als einzige (Darstellung des Wertes im XML nicht geprüft).
  - Eigene Kalender haben `write-acl` (nur der Eigentümer darf teilen). `oc:invite` zeigt beim Eigentümer die Freigaben, beim Sharee ist die Liste leer (`Calendar::getShares` gibt für Geteilte `[]` zurück).
  - Geburtstagskalender (`contact_birthdays`) und Abos sind für den Eigentümer nur lesbar (kein `write`). Die App behandelt "kein `bind`/`write-content`" einheitlich als nur lesbar (TE-14).
- **Gruppenfreigabe von Einzelfreigabe unterscheiden (abgeleitet): auf der Seite des Empfängers nicht möglich.** Der Empfänger bekommt dieselben Eigenschaften, egal ob direkt oder über eine Gruppe freigegeben. Die Gruppenkennzeichnung `oc:group-share` steht nur in der Eigentümersicht (`getShares`). Folge für `ANFORDERUNGEN.md` KA-07: Die Gliederung "Eigene Kalender / Geteilt / Gruppen" ist aus CalDAV allein nicht herstellbar. Vorschlag (Annahme, Produktfrage): Alle Freigaben erscheinen unter "Geteilt". Der Projektinhaber soll das bestätigen oder die Gruppe streichen.
- **Farbe und Reihenfolge:** `ic:calendar-color` als `#RRGGBB` oder `#RRGGBBAA` (Webkalender und Server verwenden diese Form, Alphakanal ignorieren), `ic:calendar-order` als Zahl. Fehlt die Farbe, eigene Standardfarbe vergeben (abgeleitet).
- **Farbänderung durch Sharees ist pro Nutzer (belegt):** Für geteilte Kalender gehen `displayname`, `calendar-description`, `calendar-timezone`, `calendar-order`, `calendar-color`, `schedule-calendar-transp` und `nc:disable-alarm-notifications` in die **nutzerbezogene** Eigenschaftentabelle (`Calendar::propPatch` ruft für Geteilte `parent::propPatch` nicht auf, `CustomPropertiesBackend` hält sie je Nutzer). Der Eigentümer sieht davon nichts. Gilt auch für `oc:calendar-enabled` (Sichtbarkeit im Webkalender je Nutzer). Entscheidung KA-02/KA-03 (nur auf diesem Gerät) ist damit verträglich. Farbe auf dem Server zu setzen ist ebenfalls unproblematisch (Annahme: Farbe soll auch im Webkalender wechseln, Produktfrage).
- **Komponenten:** `c:supported-calendar-component-set` mit `VEVENT`, `VTODO` (und bei per MKCALENDAR ohne Angabe erzeugten Kalendern auch `VJOURNAL`; der Webkalender zählt `VEVENT`/`VTODO`/`VJOURNAL`). Standard-Kalender "Personal" hat `VEVENT` und `VTODO`. Reine Aufgabenkalender (Nextcloud Tasks) haben nur `VTODO`. Regel für die App: Kalender mit `VEVENT` anzeigen. Die anderen werden mitgeführt (AU-01), aber nicht in der Ansicht gezeigt (abgeleitet). Ein Kalender mit leerer Liste gilt als "alles erlaubt" (RFC 4791, abgeleitet).
- **Abonnements (belegt):** Im Home als Kind mit `resourcetype` `{DAV:}collection` plus `{cs}subscribed`, mit `cs:source` (Adresse der ICS-Datei), `ic:refreshrate`, `cs:subscribed-strip-alarms|todos|attachments`. Die Termine sind für einen Client **nur sichtbar, wenn er den Header `X-NC-CalDAV-Webcal-Caching: On` sendet** (oder bestimmte User-Agents wie `Evolution`, `KIO`, `MSFT-WIN-3`, `WebcalCaching/Plugin.php`). Dann ist das Abo ein `CachedSubscription` (erbt von sabre `Calendar`, nur lesen: ACL nur `read` und `write-properties`, `put` und `delete` auf Objekten = 405). Ob es dann `caldav:calendar` im `resourcetype` trägt, ist abgeleitet, nicht geprüft. Weiteres in Abschnitt 9.
- **Standardkalender (belegt):** `c:schedule-default-calendar-URL` als Eigenschaft des **Principals** (`PROPFIND` auf `/remote.php/dav/principals/users/<UID>/`), Wert zeigt auf `<home>/<uri>/`, Vorgabe aus der Nutzereinstellung `dav/defaultCalendar`, sonst `personal`. Die Eigenschaft lässt sich per `PROPPATCH` setzen (`Schedule/Plugin.php`, `CustomPropertiesBackend`). Der Verweis kann auf einen nicht mehr vorhandenen Kalender zeigen (abgeleitet): prüfen, sonst erster eigener beschreibbarer Kalender (TE-15 stimmt).
- Weitere Eigenschaften, die der Server liefert und die für später nützlich sind (belegt): `nc:default-alarm-part-day` und `nc:default-alarm-full-day` (Standard-Erinnerung je Kalender in Sekunden, laut Webkalender-Code ab Nextcloud 34), `nc:disable-alarm-notifications` (ab 36).

**Sicherheit:** belegt, außer: Gruppenfreigabe nicht erkennbar (abgeleitet), `caldav:calendar` bei Abos (abgeleitet), `oc:read-only`-Darstellung (offen).

**Offen**

- Server: echte `PROPFIND`-Antwort speichern und gegen die obige Liste prüfen (Darstellung von `oc:read-only`, `current-user-privilege-set`, Abo, Papierkorb-Kalender, Geburtstagskalender, Deck-Kalender). Ob irgendeine Eigenschaft Gruppenfreigaben beim Sharee verrät. Welche Kalender-Eigenschaften je Nextcloud-Version vorhanden sind.
- Gerät: nichts.

**Folge für die Architektur:** Domänenmodell `Calendar(isOwn, ownerId, canCreate, canModify, canDelete, isSubscription, components, colorArgb, order, syncSupported, ...)`, abgeleitet aus dem Privilegien-Satz, nicht aus Namen. Der Parser für Kalenderlisten bekommt gespeicherte echte Antworten als Testdaten (nach dem ersten Servertest). Die Seitenleiste (KA-07) gruppiert nur "Eigene", "Geteilt", "Abonnements".

---

## 4. Persönliche Erinnerungen in geteilten Kalendern (ER-11, ER-12)

**Frage:** Hält Nextcloud VALARMs pro Nutzer, oder gehört der Alarm zum gemeinsamen Termin? Erinnerungen bei nur lesen und Abos? Servereinstellung?

**Ergebnis (belegt im Quelltext, Wirkung auf dem Server noch zu testen)**

Quellen: `apps/dav/lib/CalDAV/CalendarObject.php`, `Calendar.php`, `Reminder/ReminderService.php`, `Reminder/Backend.php`, `WebcalCaching/RefreshWebcalService.php`, `CachedSubscription*.php`, `DAV/CustomPropertiesBackend.php`, `Schedule/Plugin.php`; nextcloud/calendar `src/models/calendar.js`; Admin-Doku https://docs.nextcloud.com/server/latest/admin_manual/groupware/calendar.html.

1. **Ein VALARM gehört zum einen, gemeinsamen Termin.** Nextcloud speichert pro Termin genau eine ICS-Datei (`calendarobjects.calendardata`). Es gibt **keine Pro-Nutzer-Ablage von VALARMs**. Was ein Lese-Schreib-Sharee einträgt, steht im gemeinsamen Termin und gilt für alle, die den Termin sehen, auch für den Eigentümer. (belegt: es gibt keine Pro-Nutzer-Alarmstruktur im gelesenen Code, abgeleitet aus dem Fehlen.)
2. **Nur-lesen-Freigaben: Der Server entfernt die VALARMs beim Lesen** (`CalendarObject::get()`: "remove VAlarms if calendar is shared read-only", `removeVAlarms`). Ein Nur-lesen-Sharee sieht also nie Erinnerungen des Eigentümers, und er kann keine eintragen (kein `write-content`). Der ETag bleibt der des vollständigen Objekts.
3. **Abonnements:** Der Server entfernt beim Aktualisieren des Abos standardmäßig Alarme, Aufgaben und Anhänge (`RefreshWebcalService`, `subscribed-strip-alarms` Vorgabe 1) und das Abo ist für Nutzer nur lesbar (siehe 3). Termine in Abos haben also in der Regel **keine Erinnerungen** und lassen keine zu.
4. **Eingeladene Termine:** Beim Zustellen einer Einladung an einen anderen Nextcloud-Nutzer entfernt der Server die VALARMs des Organisators (`Schedule/Plugin::scheduleLocalDelivery`: "Strip VALARMs from incoming VEVENT"). Der Eingeladene hat in seiner Kopie also **eigene** Alarme (und stellt sie selbst ein). Das ist die einzige serverseitige Pro-Nutzer-Trennung, und sie betrifft Einladungen (Scheduling), nicht geteilte Kalender.
5. **Eigener Erinnerungsdienst von Nextcloud** (`ReminderService`): Er liest die Alarme aus dem Termin des **Kalenders des Eigentümers** und benachrichtigt den Eigentümer. Zusätzlich benachrichtigt er **alle Nutzer mit Schreibrecht** auf diesen Kalender (direkt oder über Gruppen), wenn die App-Einstellung `dav` / `sendEventRemindersToSharedUsers` auf `yes` steht (**Vorgabe `yes`**). Nur-lesen-Sharees bekommen nichts. Private Termine gehen nur an den Eigentümer. Die Einstellung steht **nicht in der Admin-Doku** (die Doku nennt `sendEventRemindersMode`, `sendEventReminders` nicht), nur im Code.
6. **Neu (laut Code, Version nicht klar):** Jeder Nutzer kann Erinnerungen eines Kalenders für sich stummschalten: `nc:disable-alarm-notifications` je Kalender, bei Sharees als persönliche Eigenschaft (`Reminder/Backend::isReminderMutedForPrincipal`). Der Webkalender zeigt das ab Version 36 (`isAfterVersion(36)`). Das betrifft nur **Nextcloud-eigene** Erinnerungen (Push/E-Mail), nicht unsere lokal angezeigten.
7. Nextcloud-eigene Erinnerungen laufen nur, wenn "Benachrichtigungen für Termine" (und "per Push") im Admin-Bereich Groupware an ist, und sie erscheinen in Nextcloud-Clients (Web, Desktop, Talk). Auf den Handys ist keine Nextcloud-App, daher kein Doppel-Alarm (wie in `ANFORDERUNGEN.md` 17 angenommen). Die Alarmart `DISPLAY` lässt den Server keine E-Mails schicken (`forceEventAlarmType` kann das für im Webkalender angelegte Termine ändern, Doku).

**Folge für ER-11 und ER-12 (Entscheidung nach Quelltext):**

- ER-11, Variante "Erinnerung gilt für alle": Das ist, was Nextcloud tut. Eine Erinnerung, die der Nutzer an einem Termin in einem **geteilten Lese-Schreib-** oder Gruppenkalender setzt, steht im gemeinsamen Termin. **Die App muss den Nutzer darauf hinweisen** (Satz im Formular bei geteilten Kalendern), und die Standarderinnerung (ES-05/ES-06) an neuen Terminen in solchen Kalendern wirkt für alle (wie in ER-11 vorgesehen).
- ER-12: In Nur-lesen-Freigaben und Abos liefert der Server **keine** Alarme und erlaubt keine. Dort gibt es also keine Erinnerungen. Die App baut keinen lokalen Umweg (wie von ER-12 vorgegeben). Der Projektinhaber sollte wissen: In Nur-lesen-Kalendern kommen **nie** Erinnerungen.
- Zusatz: Alle Alarme, die die App im ICS des Eigentümers sieht (bei Lese-Schreib-Freigaben), plant sie lokal ein. Ändert ein anderer Nutzer den Alarm, wirkt das nach dem nächsten Abgleich.

**Sicherheit:** belegt im Quelltext (VALARM-Entfernung bei nur lesen, Entfernung bei Einladungen, Abos, `sendEventRemindersToSharedUsers`). "Keine Pro-Nutzer-VALARMs": abgeleitet (Nichtvorhandensein).

**Offen**

- Server: Mit drei Nutzern prüfen (Eigentümer, Lese-Schreib-Sharee, Nur-lesen-Sharee): Alarm im Termin setzen, jeweils per `GET` ansehen. Ob Nextcloud-Version und Vorgabe `sendEventRemindersToSharedUsers` wie im Code sind (`occ config:app:get dav sendEventRemindersToSharedUsers`). Ob Abo-Termine nach dem Neuladen wirklich ohne Alarme ankommen (Einstellung `strip-alarms` des vorhandenen Abos).
- Gerät: nichts.

**Folge für die Architektur:** Alarme werden ausschließlich aus dem ICS gelesen und geschrieben, **kein lokaler Alarmspeicher** je Nutzer. Das Formular zeigt Erinnerungen nur, wo `canModify` gilt. Ein Hinweisbaustein "gilt für alle mit Schreibzugriff" an geteilten Kalendern mit Schreibrecht. Keine Alarme aus Abos oder Nur-lesen-Kalendern planen (es gibt dort ohnehin keine).

---

## 5. Genaue Alarme ab Android 13 (targetSdk 36)

**Frage:** `USE_EXACT_ALARM` oder `SCHEDULE_EXACT_ALARM`, AlarmManager-Aufruf, Neuplanung, Force-Stop, Benachrichtigungen, Samsung.

**Ergebnis**

Quellen: https://developer.android.com/develop/background-work/services/alarms/schedule, https://developer.android.com/about/versions/14/changes/schedule-exact-alarms, https://developer.android.com/reference/android/app/AlarmManager, https://developer.android.com/develop/background-work/background-tasks/broadcasts/broadcast-exceptions, https://developer.android.com/about/versions/15|16|17 (Verhaltensänderungen), https://developer.samsung.com/mobile/app-management.html.

- **Berechtigungen (belegt):**
  - `USE_EXACT_ALARM` (normal, ab API 33): wird **bei der Installation automatisch erteilt**, **kann vom Nutzer nicht widerrufen werden**, erlaubt genaue Alarme "ohne den Nutzer zu fragen". Gedacht für Kalender- und Wecker-Apps. Die Beschränkung auf bestimmte App-Arten ist eine **Google-Play-Richtlinie**, keine technische Prüfung der Plattform. Bei Verteilung über GitHub nicht relevant (so auch in `ANFORDERUNGEN.md` 17).
  - `SCHEDULE_EXACT_ALARM` (Sonderzugriff "Alarme und Erinnerungen"): bei Neuinstallationen mit targetSdk 33+ **ab Android 14 standardmäßig verweigert** (nicht vorab erteilt), der Nutzer muss zustimmen, Nutzer und System können widerrufen. Bei Widerruf wird die App **beendet** und alle genauen Alarme werden gelöscht. Auf Android 13 ist sie standardmäßig erteilt (Doku: "ab Android 14 verweigert"). Beim Wiedererteilen sendet das System `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` an die App (auch an im Manifest eingetragene Empfänger, als Vordergrund-Broadcast).
  - `canScheduleExactAlarms()` gilt ab targetSdk 31. Die API-Doku der Methode nennt `USE_EXACT_ALARM` nicht, die Berechtigungsdoku sagt "genau wie `SCHEDULE_EXACT_ALARM`". Daher: `canScheduleExactAlarms()` immer vor dem Planen prüfen (abgeleitet, defensiv).
  - Für Android 15, 16 und 17: In den Verhaltensänderungs-Seiten (Alle-Apps und targetSdk) habe ich **keine** Änderung an genauen Alarmen gefunden (belegt durch Durchsicht der Seiten, Suche nach "alarm"/"exact"; Android-17-Seite nur "Alle Apps" und "Ziel 37" geprüft, dort nur eine Erwähnung bei Vordergrunddiensten).
- **Welche Berechtigung (Entscheidung):** `USE_EXACT_ALARM`. Begründung: Kein Nutzerdialog, nicht widerrufbar, kein Absturz der App durch Entzug, passt zu einer Kalender-App. **Folge für ER-07:** Die Anforderung "Button zur Systemeinstellung für genaue Alarme" entfällt dann für diese Berechtigung, weil es keine Einstellung zum Ein-/Ausschalten gibt. Ersatz: Der Berechtigungsbildschirm zeigt den Zustand von `canScheduleExactAlarms()` (erwartet immer "ja") und bietet stattdessen den Button zu den Akku-Einstellungen für Samsung (siehe unten) sowie den für Benachrichtigungen. Nur falls `canScheduleExactAlarms()` einmal `false` liefert (unerwartetes Gerät), erscheint der Button `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`. Das ist eine Änderung an ER-07 und dem damaligen Klickdummy (Berechtigungs-Bildschirm, entfernt am 10.12.2026): **Produktfrage, die der Projektinhaber bestätigen muss**, Annahme: ER-07 wird so ausgelegt. Alternative: beide Berechtigungen deklarieren. Ob das System dann den Schalter in "Alarme und Erinnerungen" zeigt und wie er wirkt, ist nicht dokumentiert: **offen, Gerät.**
- **Welcher Aufruf (belegt/abgeleitet):** `setExactAndAllowWhileIdle(RTC_WAKEUP, ...)` mit `PendingIntent` auf einen Broadcast-Empfänger. Die AlarmManager-Doku nennt als Beispiel für diesen Aufruf ausdrücklich "a calendar notification that should make a sound". `setAlarmClock()` ist für Wecker gedacht (zeigt das Wecker-Symbol in der Statusleiste und den "nächsten Wecker" auf dem Sperrbildschirm), für Kalender nicht passend (abgeleitet). Grenze laut Doku: "nicht öfter als etwa jede Minute", im Ruhezustand "bis etwa 15 Minuten" zwischen solchen Alarmen. Zwei Erinnerungen in derselben Minute werden zusammen zugestellt, ER-03 "pünktlich zur Minute" ist im Doze-Fall eventuell nicht garantierbar (**offen, Gerät**).
- **Planungsstrategie (abgeleitet, Empfehlung):** Nur den **nächsten** fälligen Alarm beim AlarmManager eintragen (ein einziger `PendingIntent` mit fester Request-Id, `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT`). Die Liste kommender Erinnerungen liegt in der eigenen Datenbank (Tabelle `reminder_instance` mit Zeitpunkt). Beim Auslösen: Benachrichtigung zeigen, nächsten Alarm eintragen. Das ist idempotent, überlebt Mehrfachaufrufe und vermeidet die in AOSP bekannte Obergrenze gleichzeitiger Alarme je App (500, aus dem Gedächtnis, hier nicht nachgeprüft).
- **Neuplanung (belegt/abgeleitet):** Alarme sind nach Neustart weg (AlarmManager-Doku: "cleared if turned off and rebooted"). Empfänger im Manifest für:
  - `BOOT_COMPLETED` (Berechtigung `RECEIVE_BOOT_COMPLETED`; `LOCKED_BOOT_COMPLETED` nicht nötig, weil die Datenbank erst nach Entsperren lesbar ist),
  - `ACTION_TIME_CHANGED` (`android.intent.action.TIME_SET`) und `ACTION_TIMEZONE_CHANGED`: beide sind laut Broadcast-Ausnahmeliste weiter an Manifest-Empfänger zustellbar,
  - `ACTION_MY_PACKAGE_REPLACED` für App-Updates,
  - bei `SCHEDULE_EXACT_ALARM`: `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`.
  Bei Zeitzonenwechsel müssen die lokalen Termine (ganztägig und "floating") neu in Zeitpunkte umgerechnet werden (abgeleitet). Ob Alarme ein App-Update überstehen, ist nicht dokumentiert (**offen, Gerät**), die Neuplanung ist billig und stört nicht.
  - Nach dem App-Start immer einmal neu planen (zusätzliche Sicherheit).
- **Zwangsstopp (belegt aus Doku und Foren, offiziell nicht ausdrücklich beschrieben):** "Beenden erzwingen" in den App-Infos entfernt die Alarme der App und hält sie im "Gestoppt"-Zustand, bis der Nutzer sie startet (`ApplicationInfo.FLAG_STOPPED`; Entwicklerforen). Kein Empfänger läuft in der Zwischenzeit, auch nicht `BOOT_COMPLETED`. Das ist von der App nicht zu beheben. Die Einstellungsseite sollte es nicht verschweigen (Hinweistext), und die App plant bei jedem Start neu.
- **Benachrichtigungen:** `POST_NOTIFICATIONS` ist ab Android 13 eine Laufzeitberechtigung (Schutzstufe dangerous). Ohne sie kann die App keine Erinnerung zeigen. Eigener Kanal mit hoher Wichtigkeit und Kategorie `CATEGORY_EVENT` (abgeleitet). Ablehnen heißt: keine Erinnerungen, der Berechtigungsbildschirm (ER-07) muss das klar zeigen.
- **Samsung One UI (belegt):** https://developer.samsung.com/mobile/app-management.html: "Schlafende Apps" (nicht benutzt seit etwa 3 Tagen): "Job, Alarm und Vordergrunddienst" sind eingeschränkt. "Tief schlafende Apps" (derzeit 16 Tage ungenutzt, kann sich ändern): laufen nur, wenn der Nutzer sie öffnet, "Inaktive Apps können nichts tun, auch keine Benachrichtigungen". Ausnahme: Einstellungen, Gerätewartung, Akku, "Hintergrund-Nutzungsbeschränkungen", Liste "Nie schlafende Apps". Die Seite sagt nicht, ob genaue Alarme davon ausgenommen sind. Eine Alltags-Kalender-App wird täglich geöffnet und kommt kaum in den Zustand, ob das reicht, ist am Gerät zu prüfen (**offen**). Die Erinnerungen sollten trotzdem einen Hinweis und eine Verknüpfung auf "Nie schlafende Apps" anbieten.

**Sicherheit:** Berechtigungen, `canScheduleExactAlarms`, Broadcasts, Samsung-Text: belegt. Wahl `setExactAndAllowWhileIdle`: belegt (Doku-Beispiel). Zwangsstopp-Folge: Forenwissen, in der Doku nicht ausdrücklich. Überleben von App-Updates: offen. Minutengenauigkeit im Doze: offen.

**Offen**

- Server: nichts.
- Gerät: Zeitgenauigkeit nach einer Nacht im Ruhezustand. Verhalten nach Neustart, Zeitänderung, Zeitzonenwechsel und `adb install -r`. Ob die App in "Alarme und Erinnerungen" auftaucht. Samsung-Schlafmodus nach mehreren Tagen Nichtbenutzung. Ablauf der Benachrichtigungsfrage auf dem Zielgerät.

**Folge für die Architektur:** Ein `ReminderScheduler` in `:platform` mit reiner Berechnung ("nächste Erinnerung nach t") in `:core`, die per JVM-Test prüfbar ist. Empfänger für die oben genannten Broadcasts rufen denselben `reschedule()`. Berechtigungsstatus in einem `PermissionState`-Modell für ER-07. Manifest: `USE_EXACT_ALARM`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`.

---

## 6. Hintergrund-Unschärfe in Compose (Haze)

**Frage:** Version, Lizenz, Koordinaten, API, Mindest-Android, Leistung, Rückfall, was ohne Gerät offen bleibt.

**Ergebnis**

Quellen: https://github.com/chrisbanes/haze (README, `docs/blur/platforms.md`, `docs/blur/usage.md`, `docs/performance.md`, `docs/migrating-2.0.md`, `CHANGELOG.md`), Maven Central `dev/chrisbanes/haze`.

- **Version (belegt):** 2.2.0, veröffentlicht 02.12.2026 (Maven-Central-Metadaten und GitHub-Release). Davor 2.1.0 (02.11.), 2.0.1 (29.09.), 2.0.0 (22.09.2026). **Die 2.x-Linie ist jung und ändert sich schnell** (vier Veröffentlichungen in zehn Wochen, Haze 2 ist laut `docs/adr` ein "absichtlicher Quellbruch" gegenüber 1.x).
- **Lizenz (belegt):** Apache-2.0 (GitHub-Lizenzangabe). Mit GPLv3 vereinbar (Apache-2.0 darf in GPLv3-Projekte eingebunden werden).
- **Koordinaten (belegt):** `dev.chrisbanes.haze:haze:2.2.0` (Kern, Quelle-Erfassung), `dev.chrisbanes.haze:haze-blur:2.2.0` (Unschärfe), optional `haze-blur-materials` (fertige Stile), `haze-blur-material3`, `haze-glass`. **Alle Haze-Artefakte auf dieselbe Version.** Für uns: `haze` + `haze-blur` (+ `haze-blur-materials`).
- **Abhängigkeiten (belegt, POM `haze-blur-android-2.2.0`):** `androidx.compose.ui:ui-android` 1.12.2, `animation-core-android` 1.12.2, `androidx.core:core-ktx` 1.19.1, `collection-jvm` 1.7.0, `kotlin-stdlib` 2.4.21. Das passt zu Kotlin 2.4.21 aus der Referenz (`docs/referenz-keypass-mobile.md`). Die Compose-BOM muss mindestens Compose UI 1.12.2 liefern, sonst zieht Gradle die höhere Version nach (Architekt prüft beim Aufsetzen). Größe der AARs (nicht minimiert): `haze-android` etwa 409 KB, `haze-blur-android` etwa 218 KB (aus den Maven-Dateigrößen).
- **Ausblick (belegt, `CHANGELOG.md` "Unreleased" und `docs/blur/platforms.md` auf `main`):** Die nächste Version verlangt Android-Projekte mit **compileSdk 37.1** und Compose Multiplatform 1.13.0. Die Referenz-App nutzt compileSdk 36 (oder 37). Nicht automatisch auf die nächste Haze-Version heben (Version fest pinnen, siehe `tool/pin_check` der Referenz).
- **API 2.x (belegt, README, `docs/migrating-2.0.md`):**
  - Quelle markieren: `Modifier.hazeSource(hazeState)` auf dem Inhalt, `val hazeState = rememberHazeState()`.
  - Unschärfe über der Quelle: `Modifier.hazeBlur(input = HazeInput.Backdrop(hazeState) /* oder HazeInput.Sources(hazeState) */, style = HazeBlurStyle { blurRadius(20.dp); ... })`. `Backdrop` ist laut Doku für die meisten Fälle gedacht ("was vorher im selben Fenster gezeichnet wurde"), `Sources` wenn man gezielt wählen will.
  - Stile: `HazeBlurStyle { blurRadius, noiseFactor, colorEffects(tint ...), fallbackColorEffect, blurEnabled }`, `.then { ... }` leitet Varianten ab, Stile `remember`n oder hochziehen (Vergleich per Identität). Material-Voreinstellungen `HazeMaterials.ultraThin()`, `thin()`, `regular()`, `thick()`, `ultraThick()`.
  - Leistung: `HazePerformanceMode.Default` (= `Balanced`) für eingebaute Effekte, messen vor dem Ändern.
  - Die alte 1.x-API `hazeEffect {}` ist ersetzt (nicht verwenden).
- **Mindest-Android für echte Unschärfe (belegt, `docs/blur/platforms.md`):** Haze unterstützt Android 7.0 (API 24) und neuer. Unter API 30 und darunter ist die Unschärfe **aus** und es wird ein durchscheinender Schleier gezeichnet (RenderScript-Unschärfe ist "experimentell"). Ab API 31 Unschärfe an, **ab API 33 "alle Funktionen voll unterstützt"**. Das Projekt hat minSdk 33, es gibt also keinen Rückfall auf alten Geräten.
- **Rückfall ohne Unschärfe (belegt):** `blurEnabled(false)` bzw. `fallbackColorEffect(HazeColorEffect.tint(...))`, dann zeichnet Haze statt der Unschärfe die Farbe. Das entspricht dem deckenden Rückfall in `docs/DESIGN.md` 2.4. Zusätzlich kann die App die Unschärfe in einer Einstellung oder per Leistungsmessung abschalten (Entscheidung des Architekten).
- **Dokumentierte Leistungsgrenzen (belegt, `docs/performance.md`, `docs/blur/platforms.md`):** Kosten hängen von Fläche, Anzahl der Effekte und bewegtem Inhalt dahinter ab. "Ein stabiler Quellinhalt kann wiederverwendet werden, scrollende oder animierte Hintergründe brauchen frische Eingabe, also immer mit Scrollen testen." Hinweise der Doku in dieser Reihenfolge: Fläche verkleinern, unnötige Effekte entfernen, niedrigere Qualitätsstufe (`Performance`), einfacheren Stil (gleichmäßige statt progressiver Unschärfe), bewegte Animationen aus dem `hazeSource`-Teilbaum nehmen. Auf Android 12/12L zeichnet Haze häufiger neu (für uns nicht relevant). `inputSharing` (experimentell) spart bei mehreren Effekten über derselben Quelle, kostet aber Speicher (laut Doku auf einem Pixel 8a etwa 25 bis 33 MiB GPU-Spitze je vollflächiger Quelle) und beschneidet die Quelle auf ihre Layout-Grenzen. Für uns: **zwei Flächen** (obere Leiste, Navigationsleiste) und Sheets über einer gescrollten und gezoomten Zeitachse: das ist genau der Fall "scrollender Hintergrund".
- **Ohne Gerät beurteilbar? Nein, nur teilweise.** Beurteilbar: Lizenz, API, Mindestversion, Rückfallverhalten, Dokumentation. **Nicht beurteilbar:** Bildrate beim Scrollen, Zoomen und Ziehen auf dem Zielgerät (Samsung A55 laut `docs/referenz-keypass-mobile.md`), Akkuverbrauch, Aussehen (Kontrast, Rauschen), Zusammenspiel mit der Gestenverarbeitung.

**Sicherheit:** Fakten zu Version, Lizenz, Koordinaten, API, Mindest-Android: belegt. Leistung auf dem Gerät: offen.

**Offen**

- Server: nichts.
- Gerät: Bildraten-Messung (`adb shell dumpsys gfxinfo`, oder Macrobenchmark) mit Zeitachse (Woche), Scrollen, Pinch-Zoom und Ziehen mit zwei Leisten plus Sheet. Vergleich mit und ohne Unschärfe, mit `Balanced` und `Performance`. Aussehen im Vergleich zu `docs/DESIGN.md` (der frühere Klickdummy ist am 10.12.2026 entfernt).

**Folge für die Architektur:** Haze nur in `:app` (UI), hinter einer eigenen kleinen Komponente `BarSurface` (obere Leiste, Navigationsleiste, Sheet), die intern Haze oder eine deckende Fläche zeichnet. So ist der Rückfall (DA-01, Entwurf 3.4) ein Schalter und ein späterer Haze-Wechsel ein Ein-Datei-Eingriff. Version fest pinnen. Der Zeitachsen-Inhalt trägt `hazeSource`, die Leisten tragen `hazeBlur`. Nichts Animiertes (z. B. Jetzt-Linie) in den Quellteilbaum, wo es vermeidbar ist.

---

## 7. Teilen (Stufe 2, als Risikofrage)

**Frage:** CalDAV-Freigabe-Erweiterung (Format, lesen/schreiben, `oc:invite`), Suche nach Nutzern und Gruppen: OCS-Sharees oder `principal-property-search`.

**Ergebnis**

Quellen: Nextcloud `apps/dav/lib/DAV/Sharing/Plugin.php`, `Backend.php`, `Xml/ShareRequest.php`, `Xml/ShareRequestElement.php`, `Xml/Invite.php`, `Connector/Sabre/Principal.php`, `DAV/GroupPrincipalBackend.php`, `apps/files_sharing/lib/Controller/ShareesAPIController.php`; nextcloud-libraries/cdav-library `src/models/davCollectionShareable.js`, `src/index.js`; nextcloud/calendar `SharingSearch.vue`.

- **Freigabe setzen oder entfernen (belegt):** `POST` auf die Kalender-URL (`/remote.php/dav/calendars/<UID>/<kalender>/`), `Content-Type: application/xml; charset=utf-8`:

  ```
  <o:share xmlns:d="DAV:" xmlns:o="http://owncloud.org/ns">
    <o:set>
      <d:href>principal:principals/users/<UID></d:href>
      <o:summary>optional</o:summary>
      <o:read-write/>          <!-- nur bei Lesen und Schreiben, ohne dieses Element = nur lesen -->
    </o:set>
    <o:remove>
      <d:href>principal:principals/users/<UID></d:href>
    </o:remove>
  </o:share>
  ```

  - Der Wert `href` ist `principal:` plus der Principal-Pfad: `principals/users/<UID>`, `principals/groups/<Gruppen-ID>`, `principals/circles/<ID>` (Teams), `principals/remote-users/...`. Fehlendes `read-write` bedeutet nur lesen (`readOnly = !array_key_exists(read-write)`).
  - Rechte ändern = erneut `set` für denselben Principal. Entfernen = `remove`.
  - Antwort 200 (`X-Sabre-Status: everything-went-well`). **Unbekannte Nutzer/Gruppen werden stillschweigend übersprungen, die Antwort ist trotzdem 200** (`Backend::updateShares`: `continue`). Die App muss danach über `oc:invite` prüfen, ob die Freigabe wirklich da ist. Nicht erlaubte Freigaben (Freigaben abgeschaltet, Gruppenfreigaben abgeschaltet, "nur Gruppenmitglieder") führen zu 403.
  - Höchstens 10 `set`/`remove` je Anfrage, mit Rate-Limit (`Sharing\Plugin`). Berechtigung: `write-acl` auf dem Kalender, also nur der Eigentümer (Geteilte werfen `Forbidden`).
  - Zeichen in Gruppen-IDs (Leerzeichen u. ä.) müssen im Principal-Pfad URL-codiert sein, der Server decodiert (`urldecode`). Gleiches für Nutzer-IDs (abgeleitet).
- **Lesen der Freigaben (belegt):** `PROPFIND` mit `oc:invite` auf dem Kalender des Eigentümers. Antwort (aus `Invite::xmlSerialize`): je Freigabe

  ```
  <oc:user>
    <d:href>principal:principals/users/<UID></d:href>
    <oc:common-name>Anzeigename</oc:common-name>
    <oc:invite-accepted/>
    <oc:access><oc:read/> oder <oc:read-write/></oc:access>
    <oc:summary>...</oc:summary>
  </oc:user>
  ```

  Gruppen erkennt man am `href`-Präfix `principal:principals/groups/` (die Eigenschaft `oc:group-share` wird intern gesetzt, im gelesenen XML-Serialisierer aber nicht ausgegeben). Der Sharee bekommt eine leere Liste.
- **Suche nach Nutzern und Gruppen (belegt):**
  - Der Nextcloud-Webkalender (`SharingSearch.vue`) nutzt **`principal-property-search` (CalDAV/WebDAV-ACL) für Nutzer und Gruppen**: `REPORT` auf `/remote.php/dav/`, Depth 0, Body `d:principal-property-search test="anyof"` mit `d:property-search` über `d:displayname` und `{http://sabredav.org/ns}email-address`, Suchbegriff in `d:match`, plus `d:apply-to-principal-collection-set`, angefragte Eigenschaften u. a. `calendar-user-type`, `d:displayname`, `email-address` (cdav-library `principalPropertySearchByDisplaynameOrEmail`). Die Ergebnisse enthalten `calendar-user-type` `INDIVIDUAL`, `GROUP`, `ROOM`, `RESOURCE`. Gruppen = `GROUP`. **Der Webkalender sucht Teams (Circles) und Remote-Nutzer zusätzlich über OCS**, `GET /ocs/v2.php/apps/files_sharing/api/v1/sharees?search=...&itemType=principals`.
  - Nutzer-Principals suchen nach Anzeigename oder E-Mail (`searchUserPrincipals`), Gruppen-Principals nach `displayname` (`GroupPrincipalBackend::searchPrincipals`, nur wenn Gruppenfreigabe erlaubt ist, mit denselben Regeln wie die OCS-Suche "GroupPlugin": Beschränkung auf eigene Gruppen, `hideFromCollaboration`, Enumeration). Die Gruppensuche über Principals ist im aktuellen `master` vorhanden. **Bei älteren Nextcloud-Versionen ist das nicht gesichert** (der Code trägt einen Kommentar zu angeglichenen Regeln, das deutet auf eine jüngere Änderung): **offen für die installierte Version**.
  - **OCS-Sharees-API (belegt):** `GET /ocs/v2.php/apps/files_sharing/api/v1/sharees?search=<Text>&itemType=<pflicht>&shareType[]=0&shareType[]=1&page=1&perPage=200` mit `OCS-APIRequest: true`, `format=json`. `itemType` ist Pflicht ("Missing itemType" = 400). Für `itemType=calendar` kommen Nutzer (0), Gruppen (1, wenn Gruppenfreigabe erlaubt), E-Mail (4), Teams (7, wenn die Teams-App aktiv ist) und Remote-Nutzer (6). Die Antwort enthält `value.shareWith` (die ID) und `label`. Für Principals muss die App `principal:principals/users/<shareWith>` bzw. `.../groups/<shareWith>` selbst bauen. Servereinstellungen wirken hier (`sharing.minSearchStringLength`, `sharing.maxAutocompleteResults`, Aufzählung nur für eigene Gruppen u. a.).
- **Welcher Weg findet Gruppen zuverlässiger? (Empfehlung, abgeleitet):** Beide finden Gruppen, wenn Gruppenfreigabe erlaubt ist und der Nutzer sie sehen darf. Der Webkalender verwendet den DAV-Weg, also ist er der am besten erprobte, und er braucht keinen weiteren Aufruf. Vorschlag: `principal-property-search` als Hauptweg (gleiche Rechte wie die Freigabe selbst), OCS-Sharees als Zweitweg und Rückfall (liefert IDs, die genau dem Schema der Freigabe-Optionen entsprechen). Das ist nicht gegen den Server geprüft.
- **Kontaktsuche (TN-01):** nicht Teil dieser Frage, siehe Abschnitt 9 (Teilnehmer).

**Sicherheit:** Anfrage- und Antwortformat der Freigabe, Principal-Pfade, Suchmethode des Webkalenders: belegt. Gruppen in `principal-property-search` je Version und die Empfehlung: abgeleitet.

**Offen**

- Server: Freigabe für Nutzer, Gruppe (auch mit Leerzeichen im Namen) und beide Rechte ausprobieren, Antwort von `oc:invite` sichern. Prüfen, ob `principal-property-search` die Gruppen des Testservers findet, und die OCS-Suche gegenprüfen. Ob die installierte Version den Gruppen-Principal-Code schon hat. Ob Freigabe an "alle Nutzer" erlaubt ist.
- Gerät: nichts.

**Folge für die Architektur:** Modul `:caldav` bekommt `SharingApi` (`share(calendar, principalHref, readWrite)`, `unshare(...)`, `invites(calendar)`) und `PrincipalSearch` mit zwei austauschbaren Quellen. Nach jeder Änderung wird `oc:invite` erneut gelesen, nicht auf die 200-Antwort vertraut. Alles Stufe 2 und nur mit Verbindung (KA-06).

---

## 8. iCalendar-Bibliothek

**Frage:** ical4j 4.x, dmfs lib-recur (+ eigener Parser) oder biweekly: Lizenz, Abhängigkeiten, Android, Größe, RRULE-Vollständigkeit, VTIMEZONE und Windows-Zeitzonen, verlustfreier Rundlauf, "dieser und alle folgenden".

**Ergebnis**

Quellen: Maven-Central-Dateien (POM, `.module`, Größen) von `org.mnode.ical4j:ical4j:4.5.0`, `net.sf.biweekly:biweekly:0.6.8`, `org.dmfs:lib-recur:0.17.1`, `org.dmfs:rfc5545-datetime:0.3`; GitHub: ical4j/ical4j (`README.md`, GitHub-Releases 4.4.0 und 4.5.0, `openspec/` Änderungsbeschreibungen), dmfs/lib-recur (`README.md`), nextcloud-libraries/calendar-js (`src/components/root/abstractRecurringComponent.js`, `src/values/recurValue.js`), https://developer.android.com/reference/android/icu/util/TimeZone. **Ich habe keine der Bibliotheken ausgeführt oder gemessen.** Aussagen zur Rundlauf-Treue sind aus den Bibliotheksmodellen abgeleitet, nicht getestet. (Stand 09.12.2026: Der gewählte eigene Textbaum und die lib-recur-Aufteilung sind inzwischen mit JVM-Tests belegt, siehe "Code-Prototypen" unten; die Aussagen zu ical4j und biweekly bleiben ungetestet.)

| | ical4j 4.5.0 | dmfs lib-recur 0.17.1 | biweekly 0.6.8 |
|---|---|---|---|
| Stand | 27.11.2026, aktiv gepflegt | 07.04.2024, seitdem ruhig | 07.01.2024, seitdem ruhig |
| Lizenz | BSD-3-Clause (belegt, `LICENSE.txt`) | Apache-2.0 | FreeBSD (BSD-2) |
| GPLv3-vereinbar | ja | ja | ja |
| Pflichtabhängigkeiten | `slf4j-api` 2.0.12 (MIT), `commons-codec` 1.17.0 (Apache-2.0), `commons-lang3` 3.18.0 (Apache-2.0), `threeten-extra` 1.8.0 (BSD-3). Optional zur Laufzeit: `caffeine`, `jparsec`, `groovy` | `rfc5545-datetime` 0.3 (Apache-2.0), `jems2` 2.23.1 (laut Projekt Apache-2.0, nicht geprüft) | `commons-codec` 1.10, `vinnie` 2.0.2 (vermutlich BSD, nicht geprüft), `jackson-core` 2.16.1 (Apache-2.0); `jackson-databind` optional |
| JAR-Größe (Maven, unminimiert) | 1,70 MB plus Abhängigkeiten (nicht gemessen) | 165 KB + 33 KB (rfc5545-datetime) + jems2 (nicht gemessen) | 639 KB plus Abhängigkeiten (nicht gemessen) |
| Java-Stand | Java 11 (Modulmetadaten), minSdk 33 hat Java 11 und `java.time` | Java 8, eigener DateTime-Typ (nicht `java.time`) | Java 8, `java.util.Date`/`Calendar` |
| RRULE-Umfang | vollständig laut Projekt, **viele Korrekturen in den letzten zwei Veröffentlichungen** (4.4.0 und 4.5.0: fehlende jährliche Wiederholungen bei UTC-Beginn, `COUNT` bei wiederholten Selektoren, `ComponentGroup` mit verschobenen `RECURRENCE-ID`, Ränder, Sommerzeit-Überlappung) | RRULE alle Teile inkl. `BYSETPOS`, `BYDAY` mit Ordnungszahlen, `COUNT`/`UNTIL`, `RSCALE`; `RecurrenceSet` mit RDATE und EXDATE ab 0.16.0; von dmfs für Android-Apps entwickelt (Projektumfeld, Verbreitung nicht geprüft) | Iterator vorhanden, `BYSETPOS` laut meinem Wissen ja (nicht geprüft); `java.util`-basiert |
| Überschreibungen (`RECURRENCE-ID`) | im Modell, aber jung fehlerbehaftet | nicht Aufgabe der Bibliothek (selbst bauen, wenig Code) | nicht Aufgabe der Bibliothek |
| VTIMEZONE | Modell und `ZoneRules`-Ableitung; **Android: der Standard-Zeitzonen-Registrierer scheiterte an versteckten APIs** (ical4j-Issue 900), **behoben in 4.4.0** durch Rückfall auf Plattformzonen (benutzerdefinierte VTIMEZONE-Regeln werden dann *nicht* angewendet). Nextcloud und DAVx5 haben laut Projekt bisher eigene Registrierer geschrieben | keine VTIMEZONE-Behandlung | `TimezoneInfo`, keine Windows-Namen |
| Windows-Zeitzonennamen | Tabelle `msTimezones` enthalten (Spezifikation `ms-timezone-mapping`) | nein | nein |
| Verlustfreier Rundlauf | Objektmodell: unbekannte Eigenschaften werden als `XProperty`/generische Eigenschaft gehalten, aber beim Schreiben werden **alle Eigenschaften neu serialisiert** (Faltung bei 73 Zeichen, Parameterbehandlung, Normalisierung, ggf. Validierung beim Schreiben). Treue nicht belegt | nur Regeln | Modell mit Rohwert-Eigenschaften für Unbekanntes (aus dem Gedächtnis, nicht geprüft), Neu-Serialisierung wie ical4j |

**Windows-Zeitzonen (belegt):** Android liefert `android.icu.util.TimeZone.getIDForWindowsID(winid, region)` (API 24+, in der Plattform-Doku). Für JVM-Tests und zur Absicherung braucht man eine eigene Tabelle (CLDR `windowsZones.xml`, Gebiet `001`, Unicode-Lizenz). ical4j enthält eine solche Tabelle.

**"Dieser und alle folgenden" im Nextcloud-Webkalender (belegt, calendar-js `abstractRecurringComponent.js`, `createRecurrenceException(thisAndAllFuture)` und `removeThisOccurrence(thisAndAllFuture)`):** Der Webkalender nutzt **nicht** `RECURRENCE-ID;RANGE=THISANDFUTURE` ("the overall support ... is really bad", Kommentar im Code). Er **teilt die Serie in zwei Objekte**:

1. **Alte Serie** (wird behalten und angepasst), mit `recurrenceId` = Beginn der gewählten Instanz:
   - `RRULE`: `UNTIL = recurrenceId in UTC minus 1 Sekunde` (wie macOS). Der `UNTIL`-Setter entfernt `COUNT` (`recurValue.js`).
   - Alle `RDATE` mit Datum >= `recurrenceId` werden entfernt, ebenso alle `EXDATE` >= `recurrenceId`, und alle Überschreibungen (`RECURRENCE-ID`-Komponenten) >= `recurrenceId` werden gelöscht.
2. **Neue Serie** (ein **neues Objekt**, eigene ICS-Datei, neue Adresse):
   - **Neue `UID`** (Zufalls-UUID), `CREATED`, `DTSTAMP`, `LAST-MODIFIED` = jetzt, `SEQUENCE` = 0.
   - `DTSTART` (und `DTEND`) = die gewählte Instanz (plus die vom Nutzer gemachten Änderungen). `RRULE` bleibt, mit **angepasstem `COUNT`** (`rrule.count -= Anzahl der bisherigen Instanzen vor der gewählten`, mindestens 1, `forkItem`).
   - Entfernt: `RECURRENCE-ID`, `RDATE`, `EXDATE` (und damit alle Überschreibungen).
   - **Beide Serien tragen `RELATED-TO;RELTYPE=SIBLING:<UID der jeweils anderen>`** (gegenseitig).
   - Teilnehmer der neuen Serie bekommen `RSVP=TRUE` (damit Einladungen an das neue Objekt gehen).
   - Ist die gewählte Instanz bereits der Beginn der Hauptserie, wird die Serie nicht geteilt, sondern direkt geändert (`_overridePrimaryItem`).
   - Gilt auch für Aufgaben (VTODO) und Journal.
- Zusätzlich muss die App **fremde Serien mit `RECURRENCE-ID;RANGE=THISANDFUTURE`** anzeigen können (calendar-js kann das lesen, `hasRangeRecurrenceExceptionForId`), schreiben soll sie es nicht (WH-05/WH-06).
- **Offen/Annahme für ganztägige Serien:** Der Code setzt `UNTIL` als UTC-Zeitpunkt minus 1 Sekunde. Für `DTSTART;VALUE=DATE` verlangt RFC 5545 ein `UNTIL` vom Typ DATE. Vorschlag: Für ganztägige Serien `UNTIL` = Tag vor der gewählten Instanz als `VALUE=DATE`. Wie der Webkalender das heute schreibt, ist aus dem gelesenen Code nicht klar (**offen, Server**).

**Empfehlung (Entscheidung):**

1. **Eigener, verlustfreier ICS-Textbaum** in einem reinen Kotlin-Modul `:ical` (Entfalten der Zeilen, Komponentenbaum, Eigenschaften als Zeilenobjekte mit Name, Parametern, Wert und **Originaltext**), plus **dmfs lib-recur 0.17.1** nur für die RRULE-Entfaltung (hinter einer eigenen Schnittstelle `RecurrenceExpander`) und `java.time` (mit `android.icu` auf dem Gerät und eigener Tabelle in Tests) für Zeitzonen. Überschreibungen, RDATE/EXDATE-Verknüpfung und der Serienteiler (siehe oben) schreibt das Projekt selbst, rund 300 bis 600 Zeilen mit Tests.
2. Begründung:
   - **TE-13 ist die härteste Anforderung.** Ein eigener Textbaum erlaubt "ändern, was der Nutzer geändert hat, alles andere Byte für Byte lassen" (Zeilen austauschen, einfügen, löschen, nur geänderte Zeilen neu falten). Bibliotheken mit Objektmodell serialisieren alles neu und müssten die Treue erst beweisen.
   - Kleine Größe und keine Abhängigkeiten außer lib-recur (Apache-2.0, 165 KB). Kein Risiko mit versteckten Android-APIs (ical4j-Issue 900 zeigt genau das: erst 4.4.0 behebt es).
   - ical4j hat zwar den größten Funktionsumfang und eine aktive Pflege, aber die Änderungslisten von 4.4.0 und 4.5.0 zeigen, dass die Wiederholungs- und Zeitzonenlogik noch regelmäßig korrigiert wird, und ein Objektmodell hilft für TE-13 gerade nicht.
   - biweekly: seit Januar 2024 keine Veröffentlichung, `java.util.Date`-basiert, keine Windows-Zeitzonen, keine Vorteile gegenüber der Kombination oben.
3. **Risiken und Rückfall:** lib-recur ist 0.x ("Schnittstelle nicht endgültig", laut README) und seit April 2024 ruhig. Gegenmaßnahme: Quellcode ist Apache-2.0 und kann in `:ical` übernommen (vendored) werden. Wenn der eigene Parser teurer wird als gedacht oder lib-recur an einem Testfall scheitert, ist ical4j 4.5.0 (mit eigenem `TimeZoneRegistry` oder dem 4.4.0-Rückfall) der Ersatz für die **Entfaltung und das Lesen**, nicht für das Schreiben (Rundlauf bleibt am Textbaum).
4. **Zeitzonen:** TZID auflösen in dieser Reihenfolge: IANA-Name (`ZoneId.of`), Windows-Name (ICU-Tabelle/CLDR), VTIMEZONE im Objekt (nur wenn keiner der beiden passt: Abgleich der Offsets/Regeln mit Plattformzonen, sonst feste Offsets der gültigen Beobachtung). Beim Ändern die ursprüngliche TZID und die VTIMEZONE unverändert lassen (TE-12). Ganztägige Termine und "floating" (ohne TZID) unverändert, nur anzeigen.

**Sicherheit:** Lizenzen, Abhängigkeiten, Größen, Versionen, Android-Fehler und Behebung in ical4j, Serienteilung im Webkalender: belegt. Rundlauf-Treue der drei Bibliotheken und Vollständigkeit der RRULE-Entfaltung im Detail: abgeleitet, nicht getestet. Empfehlung: begründete Entscheidung, die der erste JVM-Test bestätigen muss.

**Offen**

- Server: Eine echte Sammlung ICS-Dateien (Webkalender, Outlook-Einladung mit Windows-Zeitzone, Serie mit Ausnahmen und Aufteilung) holen und als Testdaten sichern (ohne private Inhalte, siehe Regel Repo). Wie der Webkalender ganztägige Serien beim Teilen schreibt. Ob die Zeitzonendaten des Servers (VTIMEZONE im ICS) von Plattformzonen abweichen.
- Gerät: Prüfen, dass `android.icu.util.TimeZone.getIDForWindowsID` für die in Outlook-Einladungen vorkommenden Namen etwas liefert.

**Folge für die Architektur:** Modul `:ical` (rein Kotlin) mit `IcsDocument`/`IcsComponent`/`IcsLine`, `EventEditor` (setzt nur geänderte Felder), `RecurrenceExpander`, `TimeZoneResolver`, `SeriesSplitter` (nach obiger Beschreibung). Die Datenbank speichert pro Objekt den **ICS-Rohtext** und zusätzlich abgeleitete Spalten (Beginn, Ende, UID, Serienhinweis, Titel, Ort) für Abfragen. Die Instanzen einer Serie werden für das sichtbare Zeitfenster berechnet und zwischengespeichert, nicht dauerhaft für alle Zeiten.

---

## 9. Übrige Stufe-0-Punkte (kurz)

### 9.1 .ics-Import und "Zum Kalender hinzufügen"

- **Dateien (belegt/abgeleitet):** Intent-Filter für `ACTION_VIEW` mit Schemata `content` und `file` und Datentypen `text/calendar`, `text/x-vcalendar`, `application/ics` (so macht es die quelloffene Kalender-App Etar, `AndroidManifest.xml`, `ImportActivity`). Zusätzlich `ACTION_SEND` mit `text/calendar` für "Teilen". Dateien mit falschem Typ (`application/octet-stream`) wählen manche Apps trotzdem: `pathPattern`/`.ics`-Endung ist ein Vorschlag (abgeleitet).
- **"Zum Kalender hinzufügen" (belegt, https://developer.android.com/identity/providers/calendar-provider):** Andere Apps senden `ACTION_INSERT` (manche `ACTION_EDIT`) mit `data = CalendarContract.Events.CONTENT_URI` und den Extras `title`, `beginTime`, `endTime`, `allDay`, `eventLocation`, `description`, `rrule`, `android.intent.extra.EMAIL`, `accessLevel`, `availability`. **Eine App braucht dafür keinen Kalenderspeicher**: Es genügt ein Intent-Filter mit `ACTION_INSERT` (und `ACTION_EDIT`) für die Typen `vnd.android.cursor.dir/event` und `vnd.android.cursor.item/event` (Etar macht es so in einem `activity-alias`). Offen ist, ob die Auflösung auf dem Gerät klappt: Android bestimmt den Typ der Daten-URI über den Kalenderspeicher des Systems. Samsung hat ihn auch ohne Samsung-Kalender-App. **Offen, Gerät.**
- Auswahl: Sind Samsung-Kalender und NC Kalender beide da, fragt Android. Der Projektinhaber legt dann einmal fest. Hinweis in der Einrichtung (abgeleitet).
- **Folge:** Eine Activity `ImportActivity` (ohne eigene Oberfläche bis die Vorschau da ist) und eine Activity für das Formular mit den vier Intent-Filtern. Parser `:ical`.

### 9.2 App-Update per PackageInstaller

- **Technik (belegt):** `REQUEST_INSTALL_PACKAGES` im Manifest, `PackageInstaller.Session` mit `SessionParams.setRequireUserAction(...)`. Ohne Erlaubnis "Unbekannte Apps installieren" öffnet die App die Systemeinstellung (`ACTION_MANAGE_UNKNOWN_APP_SOURCES`), wie in UP-03 beschrieben. Das Android-Muster ist in der Dokumentation für `PackageInstaller.SessionParams` (`USER_ACTION_NOT_REQUIRED` ist möglich, wenn die App der Installer ist und das System es zulässt: abgeleitet, Voraussetzungen nicht geprüft). Die neue APK muss mit demselben Schlüssel signiert sein (UP, Abschnitt 17).
- **Neuer Risikopunkt (belegt, https://developer.android.com/developer-verification):** **Googles Entwicklerverifizierung.** Ab 30.09.2026 gilt sie für Installationen aus "teilnehmenden Stores" in Brasilien, Indonesien, Singapur und Thailand, **ab 2027 weltweit** auf zertifizierten Geräten. Ohne Registrierung bleibt das Installieren möglich über ADB oder den neuen "erweiterten Ablauf" (Neustart und Wartezeit von 24 Stunden, laut Presse), für Entwickler außerhalb des Play Store gibt es "Limited distribution accounts" für Hobbyentwickler: bis zu 50 Geräte, ohne Gebühr und ohne amtlichen Ausweis, sowie ein Register für quelloffene Apps (Seiten der Entwicklerkonsole, `developer-verification/guides/limited-distribution`, `open-source-app-registration`). Die Einzelheiten und die deutsche Einführung habe ich nicht geprüft. **Folge:** Vor der ersten Veröffentlichung klären, ob der Projektinhaber den Paketnamen `de.lulurobb.nckalender` registriert (eine Angelegenheit für ihn, eine Produktfrage am Rand). Das beeinflusst die GitHub-Verteilung ab 2027, nicht die Architektur.
- Gerät: Installation einer Test-APK über die vorhandene, Nutzerfrage, Neustart der App nach Update (siehe 5).

### 9.3 Systemakzentfarben (Android 12+, Samsung)

- **Android (belegt):** Ab Android 12 stellt das System Farbtonpaletten bereit (`android.R.color.system_accent1_0` bis `_1000`, Gruppen `accent1` bis `accent3`, `neutral1/2`). In Compose liefern `dynamicLightColorScheme(context)` und `dynamicDarkColorScheme(context)` daraus ein Farbschema. Für DA-01 (nur der Akzent aus dem System, Flächen bleiben neutral) liest man nur `system_accent1_600` (hell) und `system_accent1_200` (dunkel) o. ä. aus (Auswahl der Stufen: Gestaltung, nicht Recherche).
- **Samsung One UI (offen):** Es gibt keine Samsung-Entwicklerdoku, die das für Dritt-Apps zusagt. Ein Samsung-Community-Beitrag (anekdotisch) beschreibt, die "Farbpalette" wirke nur auf Samsung-Apps und einige Dritt-Apps. **Ob die Systemfarben auf dem Zielgerät bei der App ankommen, ist nur am Gerät zu prüfen.** Rückfall ist bereits Blau (DA-01).

### 9.4 WorkManager-Mindestintervall

- **Belegt (https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work):** Das kleinste Wiederholungsintervall einer `PeriodicWorkRequest` ist **15 Minuten** (wie `JobScheduler`), Flex-Intervall ebenfalls ab 15 Minuten. Die Ausführung ist nicht pünktlich (Standby-Buckets, Doze, bei Samsung zusätzlich "Schlafende Apps"). SY-06 passt. Wirkliche Auslösezeiten am Gerät beobachten (**offen, Gerät**).

### 9.5 Nextcloud-Activity-API ("wer hat was geändert", ER-08, ER-09)

- **Belegt (https://github.com/nextcloud/activity `docs/endpoint-v2.md`, Nextcloud `apps/dav/lib/CalDAV/Activity/Backend.php`, `Setting/Event.php`):** `GET /ocs/v2.php/apps/activity/api/v2/activity/calendar?since=<ID>&limit=<n>&sort=asc` (Filter `calendar` bzw. `calendar_event`, Parameter `since`, `limit`, `sort`, `from`, `to`, `actor`, `object_type=calendar&object_id=<Kalender-ID>`; Antworten 200, 204, 304, 400, 403, 404; Seitenwechsel über den `Link`-Header, `X-Activity-Last-Given`). Der Server erzeugt für jede Änderung eines Termins in einem Kalender **eigene Einträge** mit Urheber: Typ `calendar_event`, Betreff `object_add_event`, `object_update_event`, `object_delete_event` (für den Urheber selbst mit `_self`-Endung), Parameter `actor` (Nutzer-ID), `calendar` (`id`, `uri`, `name`), `object` (`id` = **UID des Termins**, `name` = Titel, bei vertraulichen "Busy"). Private Termine nur für den Eigentümer. Die Einstellung "Ein Kalendertermin wurde geändert" ist standardmäßig **für den Stream an**, für E-Mail aus.
- **Folge für ER-09:** Es genügt, Einträge mit `actor` = eigene Nutzer-ID oder Betreff `*_self` zu überspringen. Eigene Änderungen aus dem Web oder von einem anderen Gerät sind damit erkennbar, **sofern die Activity-App aktiv ist** (in Nextcloud AIO Standard, nicht geprüft) und der Nutzer die Einstellung nicht abgeschaltet hat (abgeleitet). Zuordnung zum Termin über UID und Kalender-URI.
- **Offen, Server:** Ist die Activity-App auf dem Server an? Wie viel Verzug und welche Vollständigkeit (z. B. bei Serienänderungen, Verschieben)? Test: Termin im Webkalender ändern, `GET .../activity/calendar` ansehen.

### 9.6 Widgets: Glance oder RemoteViews

- **Belegt:** Jetpack Glance 1.2.0 ist stabil (Google Maven, `glance-appwidget`), 1.3.0-alpha02 vorhanden. Glance baut auf RemoteViews auf, es zeichnet mit Glance-Bausteinen (Box, Row, Column, Lazy-Listen, Bild), **nicht** mit beliebigem Compose und ohne Canvas (abgeleitet aus bekannter Glance-Dokumentation, hier nicht neu geprüft). Android 17 begrenzt den Bitmap-Speicher von Widgets: Budget **6 x Breite x Höhe der Anzeige in Byte**, Bitmaps im `RemoteViews` zählen mit (belegt, https://developer.android.com/about/versions/17/behavior-changes-all, Abschnitt "Manage AppWidget updates and bitmap memory").
- **Abgeleitet:** Wochen-Widget mit Zeitachse und Balken: als Glance-Boxen mit Hintergrundfarbe machbar, aber aufwendig und größenabhängig. Monatsraster mit Balken: entweder als Raster aus Glance-Zeilen mit farbigen Boxen oder als vorgezeichnete **Bitmap** (`ImageProvider(bitmap)`, mit Speicherbudget). **Offen, Gerät:** Machbarkeit, Größe, Aktualisierungsverhalten auf One UI.
- **Folge:** Stufe 2. Nichts im MVP-Gerüst vorbereiten außer: Abfragen für "Termine im Zeitraum" liegen in einer Schicht, die auch ein Widget aufrufen kann (ohne ViewModel).

### 9.7 Abonnements (liefert der Server die Termine per CalDAV?)

- **Ja, aber nur mit Header (belegt, Nextcloud `WebcalCaching/Plugin.php`, `CalendarHome.php`, `CachedSubscription.php`):** Der Server lädt die ICS-Adresse selbst (Job `RefreshWebcalJob`, Standardrate "ein Tag" laut `calendarSubscriptionRefreshRate` oder der Rate des Abos, Doku), legt die Termine in der Datenbank ab und liefert sie über CalDAV **nur, wenn die Anfrage den Header `X-NC-CalDAV-Webcal-Caching: On` trägt** (oder bestimmte User-Agents). Ohne den Header sieht der Client nur ein "leeres" Abo mit `cs:source`. Mit dem Header ist es nur lesbar, `sync-collection` ist unterstützt (`CachedSubscription::getChanges`).
- **Anlegen (belegt, cdav-library `createSubscribedCollection`):** `MKCOL` auf `/remote.php/dav/calendars/<UID>/<name>/` mit `resourcetype` (`d:collection`, `cs:subscribed`), `d:displayname`, `ic:calendar-color`, `oc:calendar-enabled` und `cs:source` (`d:href` mit der Adresse), optional `ic:calendar-order`, `cs:subscribed-strip-*`. Rate-Limit und Obergrenze: siehe 2.
- **Folge für SE-03 und FR-04/FR-05 (Stufe 2):** Die App muss fremde Adressen **nicht** selbst laden, wenn der Header gesendet wird. SE-03 bleibt unberührt. Die Nutzung der Header ist ein Vorschlag, der am Server zu prüfen ist (**offen, Server**: Antwort mit und ohne Header, Verhalten von `getctag`/`sync-token` bei Abos, Aktualisierungsrate).

### 9.8 Einladungen und Kontaktsuche (kurz, Stufe 2)

- Aus dem gelesenen Code (abgeleitet): Beim Schreiben eines Termins mit Teilnehmern erzeugt der Server die iTIP-Nachrichten und Mails selbst. Dafür muss der Nutzer als `ORGANIZER` im Termin stehen, und der Server setzt `SCHEDULE-STATUS` (deshalb kein ETag-Header, siehe 2). Mit `x-nc-scheduling: false` lässt sich das beim Import unterdrücken. Nicht weiter untersucht, ist Stufe 2.

---

## Code-Prototypen (JVM-Tests gegen Mocks)

Stand 09.12.2026, nach den Arbeitspaketen AP-01 bis AP-05, AP-07 bis AP-09 und AP-12 Teil 1. Alle Tests laufen auf der JVM ohne Server und ohne Gerät, gegen synthetische Dateien und einen lokalen Mock-Webserver. **Was hier steht, belegt nur das Verhalten des eigenen Codes gegen die Annahmen, die in den Tests stecken.** Ob der echte Server und das Zielgerät sich genauso verhalten, zeigen erst die Listen "Was den echten Server braucht" und "Was ein Gerät braucht" weiter unten. Die Zahlen sind die Testanzahlen der jeweiligen Module nach den Durchsichten.

### Frage 8 und TE-13: iCalendar lesen und unverändert zurückschreiben (Modul `:ical`, 222 Tests)

**Was die Tests belegen**

- Eigener, verlustfreier Textbaum (Komponenten, Eigenschaften, ein dritter Knotentyp für Zeilen, die keine Eigenschaft sind). 20 synthetische Testdateien erfüllen alle `write(parse(x)) == x` byte-genau mit CRLF:
  - Herkunft: Nextcloud-Webkalender, Outlook mit Windows-Zeitzone, Apple.
  - Serien: `EXDATE`, Überschreibungen, `RDATE`/`PERIOD`, `BYSETPOS`, `RANGE=THISANDFUTURE`.
  - Alarme jeder Art, Teilnehmer, Anhänge, `X-`-Eigenschaften, unbekannte Komponenten, `VTODO`/`VJOURNAL`/`VFREEBUSY`.
  - Zeichen und Aufbau: gefaltetes UTF-8, Tab-Faltung, Maskierungen, Müllzeilen, Text vor und nach dem Kalender, zwei Kalender in einer Datei, keine Zeilenschaltung am Ende.
- Eine geänderte Eigenschaft schreibt nur die Zeilen dieser Eigenschaft neu, alles andere bleibt byte-gleich.
- Dokumentierte Normalisierungen (Inhalt bleibt erhalten): Zeilenenden werden CRLF, ein BOM entfällt, ein fehlendes `END` wird ergänzt, eine geänderte Eigenschaft wird neu gefaltet.
- **Befund der Durchsicht, behoben:** Das Entfalten geschieht jetzt auf Bytes, weil andere Erzeuger mitten in einem mehrbytigen UTF-8-Zeichen falten können. Dekodiert wird je logischer Zeile (strenges UTF-8, Rückfall windows-1252), nur eine betroffene Eigenschaft wird neu gefaltet. **Folge für die Architektur:** Das Netzwerkmodul liefert Rohbytes (`FetchedObject.ics` ist `ByteArray`).
- Schutz vor feindlicher Eingabe: Schachtelungstiefe höchstens 32, lineare Laufzeit bei 100.000 verschachtelten `BEGIN` oder 60.000 losen `END`, Zeilen bis 1 MB.
- Mehrere `VCALENDAR` je Datei (`parseAll`) für den Import. RFC 6868 (Parameterkodierung) ist umgesetzt.

**Was sie nicht belegen:** Das Verhalten mit echten Dateien aus dem Webkalender, aus Outlook und von Apple. Die 20 Dateien sind nach Beschreibung und Kenntnis der Formate nachgebaut, keine echten Exporte. Echte, anonymisierte Dateien bleiben unter "Was den echten Server braucht" (Punkt 14 und 15).

### Fragen TE-12 und WH-01 bis WH-07: Zeitzonen und Wiederholungen (Modul `:ical`)

**Was die Tests belegen**

- Aufteilung: dmfs lib-recur 0.17.1 iteriert nur **eine** `RRULE` als Ortszeiten. `UNTIL`, `EXDATE`, `RDATE`, mehrere Regeln, Überschreibungen (`RECURRENCE-ID`, auch `RANGE=THISANDFUTURE`), Sommerzeit-Lücken und -Überlappungen sind eigener Code auf `java.time`. Die erwarteten Werte der Tests wurden unabhängig berechnet.
- Korrekt für: täglich und wöchentlich mit `INTERVAL` und `COUNT`; wöchentlich `BYDAY` mit `WKST`; monatlich `BYDAY` mit Ordnungszahlen (erster, letzter); negatives `BYMONTHDAY`; jährlich `BYMONTH`; `BYSETPOS` (letzter Arbeitstag); Freitag der 13.; `BYWEEKNO`; `HOURLY`; Schalttag und der 31.; `UNTIL` als Datum, schwebend und UTC. Das Entfalten in einem Fenster gleicht dem Ausschnitt aus der vollständigen Entfaltung. Grenze von 5.000 Vorkommen mit Merker.
- Grenzen von lib-recur: Es wirft bei Regeln, die nie zutreffen; unbekanntes oder fehlendes `FREQ` wird abgewiesen (die App meldet "ungültige Regel", der Master wird trotzdem gezeigt); `RSCALE` ist ungetestet; ein `DTSTART`, das nicht zur Regel passt, behandelt eigener Code. **Es war weder nötig, die Bibliothek zu übernehmen (vendoring), noch auf ical4j zurückzufallen.**
- Sommerzeit: Serien mit Zone behalten die Uhrzeit über beide Umstellungen; eine Zeit in der Lücke rückt vor; in der Überlappung gilt der frühere Versatz; `P1D` ist ein Kalendertag, `PT24H` genau 24 Stunden.
- Windows-Zonennamen: die Zuordnung über ICU (ICU4J in den Tests, auf dem Gerät `android.icu` hinter einer Schnittstelle) stimmt für die 19 getesteten Namen. `VTIMEZONE` wird über den Vergleich der Versatzwechsel des Terminjahres mit den Plattformzonen zugeordnet. Nicht auflösbare Zonen ergeben einen festen Versatz oder die Gerätezone und sind als "nicht exakt" markiert.
- Erzeugung von `VTIMEZONE` für 19 Zonen, auch unregelmäßige, stimmt genau mit den Erwartungen überein.

**Was sie nicht belegen**

- Gerät: Ob `android.icu` dieselben Zonen-IDs wie ICU4J liefert; echte Outlook-Dateien mit langen Anzeigenamen als `TZID`.
- Server: Wie der Webkalender `UNTIL` bei ganztägigen Serien schreibt (Abschnitt 8, weiterhin offen).

### Fragen KO-02 bis KO-05: Login Flow v2 (Modul `:remote`, nur gegen lokalen Mock-Webserver)

**Was die Tests belegen**

- Form der Anfragen für Start und Abfrage (Formularpost mit Token); Abfragefolge 404, 404, 200, 404 wird richtig behandelt; Abfrage alle 2 s; Ablauf genau 20 Minuten nach dem Start (aus einem gespeicherten Start fortsetzbar).
- Die Abfrage geht immer an die geprüfte Basisadresse. Eine Anmeldeadresse mit anderem Host oder Port wird auf die Basis umgeschrieben. `http` wird überall abgelehnt, bevor eine Verbindung geöffnet wird.
- `status.php`: Weiterleitungen nur von `https` nach `https` (höchstens 5), Sprung für Sprung vom eigenen Code gefolgt. Basic-Auth geht nur an den Ursprung des Kontos, fremde Ursprünge werden verweigert.
- Widerruf des App-Passworts und Wipe-Abfrage (Anfrageform); GitHub-Release-Abfrage (nur endgültige Versionen, genau eine APK, Positivliste der Hosts, gekürzter User-Agent nur mit App-Name und Version).
- **Korrekturen aus der Durchsicht:** Ein TLS-Fehler gilt nur dann als Zertifikatsproblem, wenn wirklich ein Zertifikat abgelehnt wurde; eine während des Handshakes abgebrochene Verbindung ist "nicht erreichbar". Die einmalige Zustellung der 200-Abfrageantwort ist gegen Abbruch geschützt, ein verlorener Antwortkörper beendet den Ablauf mit einem klaren Fehler. `Retry-After` und Backoff werden beachtet.
- **Konkreter Befund:** OkHttp probiert alle Adressen eines Hosts und meldet nur den letzten Fehler. Ein Zertifikatsfehler kann sich daher hinter "Verbindung abgelehnt" verstecken (z. B. IPv6 zuerst, dann IPv4). Der Klassifizierer prüft deshalb die unterdrückten Ausnahmen mit.
- Die Tests erzeugen ein Wegwerf-TLS-Zertifikat im Speicher (Bibliothek `okhttp-tls`, nur Test). Es gibt keinen Schlüssel, nichts wird auf die Platte geschrieben.

**Was sie nicht belegen und noch den echten Server braucht:** den ganzen Ablauf Ende zu Ende im Heimnetz und per VPN; die Adressen hinter dem AIO-Proxy; den Statuscode bei widerrufenem App-Passwort; die Antwort der Wipe-Abfrage; den Gerätenamen in den Sicherheitseinstellungen.

### Fragen SY-01 bis SY-08: CalDAV `sync-collection` und ETags (Modul `:remote`, nur gegen Mock)

**Was die Tests belegen**

- Entdeckung (Principal, Home, Standardkalender, Nutzeradressen). Kalenderliste mit Rechten aus dem Privilegien-Satz (Nur-lesen-Freigabe hat keine, Lese-Schreib-Freigabe alle). Filter für Inbox, Outbox, Papierkorb, gelöschte Kalender und Abonnements; Kalender ohne `sync-token` werden markiert.
- `sync-collection` ohne Limit; Erstabgleich mit leerem Token; Löschungen als 404-Einträge; ein 507-Eintrag wird als gekürzt gemeldet und nie angewendet; 403 mit `valid-sync-token` ist ein ungültiger Token; ein nicht unterstützter REPORT wird erkannt.
- Vollständige ETag-Liste und `calendar-multiget` in Paketen zu 50 (ein fehlender Eintrag wird nie als Löschung gelesen). Der Objektinhalt kommt als Rohbytes.
- `PUT` mit `If-None-Match: *` oder `If-Match`; 412 als Vorbedingung verfehlt; 409 `no-uid-conflict` mit der vorhandenen Adresse; ein ETag aus der `PUT`-Antwort wird nur übernommen, wenn er stark ist, in Anführungszeichen steht und kein Proxy-Suffix trägt (sonst lädt der Aufrufer neu); Ergebnisse von `DELETE`. Adressen werden normalisiert. Kein Fehlertext enthält einen Antwortkörper oder Termininhalt.

**Was sie nicht belegen und noch den echten Server braucht:** echte `PROPFIND`-Antworten je Kalenderart; das Verhalten bei erfundenen Token; Dauer und Größe des ersten Abgleichs; ob `PUT` bei Terminen mit Teilnehmern einen ETag liefert; ob der Proxy ETags verändert; Obergrenzen bei `multiget`; der XML-Parser der Plattform auf Android (die Tests nutzen `kxml2`).

### Fragen GE-01 bis GE-15: Gestenlogik (Modul `:viewlogic`, reine Zustandsmaschinen, 252 Tests im Modul)

**Was die Tests belegen (in der Logik gelöst)**

- Die erste Bewegung über die Berührungsschwelle entscheidet zwischen waagerechtem Blättern und senkrechtem Scrollen; langes Drücken feuert nur, wenn keins von beiden eintrat.
- Bei einer Auswahl blättert eine seitliche Bewegung nie, senkrechtes Scrollen und Pinch gehen weiter. Pinch wird nur während eines Ziehens ignoriert.
- Ein Druck auf den ausgewählten Block oder einen Ziehpunkt zieht sofort. Doppeltippen wird von allem dazwischen abgebrochen.
- Ein Zieh-Zustand deckt Anlegen, Verschieben, Größe ändern und Balken verschieben ab, mit 15-Minuten-Raster, Mindestdauer, Grenze der sichtbaren Tage und Vibrationsimpulsen. Das automatische Scrollen folgt dem gehaltenen Finger.

**Was nur ein Gerät zeigt:** ob Compose-Zeigerverarbeitung plus senkrechtes Scrollen die Maschine ohne Ruck übernehmen lässt; die Zuverlässigkeit des zweiten Fingers; das Gefühl von Auto-Scroll-Geschwindigkeit und Vibration; das Aussehen des Blocks in voller Spaltenbreite beim Ziehen; die Ziehpunkte in schmalen Spuren.

### Datenbank (Modul `:store`) und Werkzeugkette

- SQLDelight 2.4.1 mit dem SQLite-3.30-Dialekt baut mit Gradle 9.9.1, AGP 9.5.3 und Kotlin 2.4.21 auf JDK 17. Die DAO-Tests laufen auf der JVM gegen echtes SQLite über sqlite-jdbc unter Windows (90 Tests).
- **Nicht lokal belegbar:** die SQLite-3.32-Laufzeit von Android 13 (dafür braucht es ein Gerät oder ein API-33-Abbild).
- Das Projekt baut ohne das Gradle Plugin Portal. Die Debug-APK hat den Paketnamen `de.lulurobb.nckalender`, minSdk 33, targetSdk 36.

### Nicht als Code prototypisiert (bleibt wie recherchiert)

Genaue Alarme, Haze, Teilen und Activity-API (Stufe 2, Arbeitspaket AP-11 zurückgestellt), Widgets, Installation von Updates.

---

## Was den echten Server braucht

Stand nach den Code-Prototypen: Die Mock-Tests haben Parser, Ablauflogik und Fehlerklassen geprüft, aber **keinen** der folgenden Punkte geklärt. Alles, was ein Verhalten des echten Servers betrifft, bleibt offen.

Jeder Punkt mit einer Prüfanweisung für den Projektinhaber (später, nicht jetzt). Zum Prüfen genügt `curl` im Heimnetz oder per VPN. Keine Zugangsdaten in Dateien im Repo ablegen. Antworten ohne private Inhalte als Testdaten sichern.

1. **Nextcloud-Version** feststellen: Admin-Bereich oder `curl -s https://<Server>/status.php`. Wichtig für Standard-Erinnerung je Kalender (ab 34) und "Erinnerungen stummschalten" (ab 36).
2. **Login Flow v2 end to end:** `curl -s -X POST -A "NC Kalender/test" https://<Server>/index.php/login/v2`, den `login`-Link im Browser öffnen, zustimmen, dann `curl -s -X POST -d "token=<Poll-Token>" <endpoint>`: erst 404, danach 200 mit `server`, `loginName`, `appPassword`. Prüfen: `endpoint` beginnt mit `https` und dem richtigen Host. In den Sicherheitseinstellungen steht das Gerät mit dem User-Agent als Namen.
3. **Ungültiges App-Passwort:** App-Passwort in den Sicherheitseinstellungen widerrufen, danach `curl -i -u <Nutzer>:<altes Passwort> -X PROPFIND -H "Depth: 0" https://<Server>/remote.php/dav/`. Erwartet **401** (nicht 403). Widerruf per `curl -i -u ... -X DELETE -H "OCS-APIRequest: true" https://<Server>/ocs/v2.php/core/apppassword` gibt 200.
4. **Entdeckung:** `PROPFIND /remote.php/dav/` mit `current-user-principal` und `calendar-home-set`. Prüfen, ob die Nutzer-ID von `loginName` abweicht.
5. **Kalenderliste:** `PROPFIND` Depth 1 auf dem Home mit der Eigenschaftenliste aus Abschnitt 3 (eigener, geteilter nur lesen, geteilter lesen und schreiben, Gruppenfreigabe, Geburtstag, Abo, Papierkorb, ein Deck-Kalender falls vorhanden). Prüfen: `current-user-privilege-set`, Darstellung von `oc:read-only`, `resourcetype`, `_shared_by_`, Unterscheidung Gruppe/Einzel, Standardkalender (`schedule-default-calendar-URL` am Principal).
6. **`sync-collection`:** Erstabgleich ohne `limit` (und mit `limit` für die Probe: erwartet 507). Änderung im Webkalender, Abgleich mit Token: erwartet nur die Änderung. Termin löschen: erwartet 404-`response`. Erfundener Token `http://sabre.io/ns/sync/999999`, `abc` und ohne Präfix: Antwort notieren (erwartet 403 nur ohne Präfix). Dauer und Größe des ersten Abgleichs mit den echten Terminen messen.
7. **Schreiben:** `PUT` mit `If-Match` (richtig, veraltet, nach Löschung), `If-None-Match: *` auf vorhandener Adresse, gleiche UID unter neuer Adresse (409). Prüfen: ETag-Header vorhanden? Bei einem Termin mit Teilnehmern? ETag gleich `md5` des Rohtexts?
8. **Aufbewahrung der Sync-Token:** Admin: `occ config:app:get dav syncTokensRetentionDays` und `... totalNumberOfSyncTokensToKeep` (Vorgabe 60 Tage / 10000), Wirkung auf Geräte, die lange nicht abgeglichen haben.
9. **Erinnerungen in geteilten Kalendern:** drei Nutzer (Eigentümer, Lese-Schreib-Sharee, Nur-lesen-Sharee), Termin mit VALARM im geteilten Kalender: bei jedem Nutzer `GET` auf den Termin (Alarm vorhanden? Nur-lesen erwartet: nein). Als Lese-Schreib-Sharee einen Alarm hinzufügen, beim Eigentümer prüfen (erwartet: sichtbar). `occ config:app:get dav sendEventRemindersToSharedUsers`.
10. **Abonnements:** ICS-Abo im Webkalender anlegen, `PROPFIND` auf dem Home mit und ohne Header `X-NC-CalDAV-Webcal-Caching: On`, Termine mit `calendar-query` abfragen, Alarme im Abo prüfen.
11. **Freigabe:** Kalender per `POST` (Abschnitt 7) an Nutzer und an eine Gruppe (auch Gruppenname mit Leerzeichen), lesen und lesen/schreiben, danach `oc:invite` prüfen. Falsche Nutzer-ID testen (stilles 200).
12. **Suche:** `REPORT principal-property-search` (Abschnitt 7) mit einem Gruppennamen und einem Nutzernamen, dazu `GET /ocs/v2.php/apps/files_sharing/api/v1/sharees?search=...&itemType=calendar&format=json`. Welche findet die Gruppen?
13. **Activity-API:** Termin im Webkalender anlegen, ändern, löschen, danach `GET /ocs/v2.php/apps/activity/api/v2/activity/calendar?limit=10` (mit `OCS-APIRequest: true`). Urheber, `_self`, Termin-UID vorhanden?
14. **Serien im Webkalender:** Serie anlegen, eine Instanz mit "dieser und alle folgenden" ändern, beide ICS-Dateien sichern (Abschnitt 8): `UNTIL`, `COUNT`, `RELATED-TO`, ganztägige Serie ausprobieren.
15. **Outlook-Einladung** (nur eine Testdatei, keine echte Einladung): `.ics` mit Windows-Zeitzone per `PUT` in einen Testkalender, danach im Webkalender prüfen und zurücklesen (VTIMEZONE bleibt?).
16. **Proxy und ETag:** Antwortkopf von `GET` auf einen Termin ansehen (`curl -i --compressed`), ob `ETag` mit dem in `getetag` übereinstimmt.
17. **Einladungsmails (Stufe 2):** Test-Einladung an eine externe Adresse, kommt die Mail an (AIO-Mailversand eingerichtet)?

## Was ein Gerät braucht

Zielgerät mit Samsung One UI, Test-APK oder `adb`.

1. **Genaue Alarme, Pünktlichkeit:** Termin mit Erinnerung in 5 Minuten bei ausgeschaltetem Bildschirm, außerdem Erinnerungen über Nacht für den nächsten Morgen (zwei Termine im Abstand von 5 Minuten). Soll: pünktlich zur Minute. Mit `adb shell dumpsys alarm | grep nckalender` die eingetragenen Alarme ansehen.
2. **Berechtigung:** Neuinstallation, `AlarmManager.canScheduleExactAlarms()` ablesen (erwartet `true` mit `USE_EXACT_ALARM`), Einstellungen > Apps > Spezialzugriff > "Alarme und Erinnerungen": steht die App dort, und wirkt der Schalter?
3. **Neuplanung:** Handy neu starten, Uhrzeit um eine Stunde ändern, Zeitzone wechseln, App per `adb install -r` aktualisieren: kommen die Erinnerungen weiter? "Beenden erzwingen": erwartet Verlust bis zum nächsten Start.
4. **Samsung Akku:** App einige Tage nicht öffnen (oder in "Schlafende Apps" setzen), Erinnerungen und Hintergrund-Sync beobachten. Dann "Nie schlafende Apps" einstellen und wiederholen.
5. **Benachrichtigungsfrage:** Erste Erinnerung auf einem frisch installierten Gerät: wird `POST_NOTIFICATIONS` abgefragt, verhält sich die Ablehnung wie im Bildschirm beschrieben?
6. **Unschärfe (Haze):** Wochenansicht mit Scrollen, Zoomen, Ziehen, zwei Leisten und Sheet, `adb shell dumpsys gfxinfo de.lulurobb.nckalender` (Anteil verpasster Frames), mit und ohne Unschärfe, mit `Balanced` und `Performance`. Aussehen mit `docs/DESIGN.md` vergleichen (der frühere Klickdummy ist am 10.12.2026 entfernt).
7. **Akzentfarbe:** Farbpalette der Samsung-Einstellungen wechseln, prüft, ob `dynamicLightColorScheme` die Farbe der Palette liefert oder immer dieselbe.
8. **.ics und "Zum Kalender hinzufügen":** Anhang in Samsung E-Mail und Gmail öffnen, `.ics` aus dem Browser/Dateimanager, "Teilen" einer `.ics`. Für ACTION_INSERT: `adb shell am start -a android.intent.action.INSERT -d content://com.android.calendar/events --es title "Test" --el beginTime <Millis> --el endTime <Millis>`: erscheint NC Kalender in der Auswahl?
9. **Update per PackageInstaller:** Test-APK, Erlaubnis "Unbekannte Apps installieren", Installation über eine vorhandene Version. Verhalten bei Android-Entwicklerverifizierung beachten (9.2).
10. **WorkManager-Takt:** 15-Minuten-Sync über Nacht beobachten (Protokoll der Abgleichzeitpunkte), mit und ohne "Nie schlafende Apps".
11. **Widgets (Stufe 2):** ein Glance-Wochen-Widget und ein Monats-Widget (Raster oder Bitmap) auf One UI, Größen und Aktualisierung.
12. **Zeitzonennamen aus Outlook:** `android.icu.util.TimeZone.getIDForWindowsID` mit einigen Namen aus echten Einladungen (Prüfung der Namenstabelle). Auf der JVM ist die Zuordnung mit ICU4J für 19 Namen belegt (Code-Prototypen); offen bleibt, ob `android.icu` auf dem Gerät dieselben IDs liefert und wie echte Dateien mit langen Anzeigenamen als `TZID` aussehen.
13. **Login-Wechsel Browser und App:** Wird der App-Prozess beim Anmelden im Browser beendet, setzt sich der Ablauf mit gespeichertem Poll-Token fort?
