# NC Kalender - Architekturplan (Stand 10.12.2026)

Verbindliche Grundlage für die Umsetzung des MVP (Stufe 1 = alle MUSS-Anforderungen) durch mehrere Umsetzungs-Agenten, nacheinander und teilweise parallel. Das Dokument legt Module, Schnittstellen, Datenbankschema, Algorithmen, Versionen und die Reihenfolge der Arbeitspakete fest.

Fassung 2 (09.12.2026): überarbeitet nach einer unabhängigen Durchsicht. Verweise wie "(M7)" oder "(m10)" im Text nennen den Befund, der die Stelle geändert hat (B = blockierend, M = wesentlich, m = klein); die Entscheidungen des Orchestrators zu Ablauf und Produktannahmen sind eingearbeitet (2.8, 13.1, 14.1 Nr. 1 bis 9).

Stand nach Umsetzung der Pakete AP-01 bis AP-12 Teil 1, 09.12.2026: Korrekturen dort, wo die Umsetzung nach den unabhängigen Durchsichten vom Plan abweicht. Betroffen sind 2.7, 2.8, 2.9, 4.2, 5.2, 5.4, 6.2, 6.5, 6.11, 7.2, 7.4, 7.6, 7.8, 8.2, 9.6 bis 9.8, 11, 13.1, 13.2, 14.1 und 14.4 (mit "Stand der Umsetzung" gekennzeichnet). Wo ein Text noch den alten Entwurf zeigt, gilt die Korrektur.

Stand nach Stufe 2, 09.12.2026: Die Umsetzung der SOLL-Anforderungen steht in Abschnitt 15 (am Ende), der Stand je Anforderung in `PROJEKTSTAND.md` Abschnitt 12. Stand nach der Server-Prüfung, 09.12.2026 abends: Stufe 2 ist einmal gegen einen echten Nextcloud-Testserver geprüft (`docs/servertest-plan.md` Abschnitt 6). Die Befunde und die daraus folgenden Änderungen stehen in 15.1 und 15.2, der Stand der Fragen aus 14.2 in 14.2 selbst.

Stand 10.12.2026: Zwei Entscheidungen des Projektinhabers sind umgesetzt. Der Plus-Button sitzt als Symbol-Button in der oberen Leiste der Hauptansicht (9.4, 9.7, Nachtrag in 9.11) und die Orts-Karte ist in die App eingebaut (TE-03, neuer Abschnitt 9.11: OpenStreetMap-Umfeld mit MapLibre, OpenFreeMap und Nominatim). Wo ältere Stellen noch den `geo:`-Aufruf oder den Karten-Button der Detailansicht nennen, gilt 9.11.

Stand 14.12.2026: Mehrere Konten mit genau einem aktiven Konto (Stufe 3, KO-01, KO-06 bis KO-11) sind in Abschnitt 16 entworfen, die Pakete AP-28 bis AP-34 in 13.2 und 13.3. Betroffen sind 1, 5.1, 5.2, 5.7, 7.2, 7.11, 9.10a, 10.2 und 12 (jeweils mit Verweis auf 16). Entscheidungen des Projektinhabers: nur das aktive Konto läuft, alte lokale Daten der Einzelkonto-Version dürfen beim Update verloren gehen, Wechseln und Hinzufügen per kurzem App-Neustart (D1), Geräte-Einstellungen gelten für alle Konten (D3).

Grundlagen: `PROJEKTSTAND.md` (Abschnitte 6 und 7), `ANFORDERUNGEN.md`, `docs/referenz-keypass-mobile.md`, `docs/prototyp-ergebnisse.md`, `docs/DESIGN.md` (einzige Designvorgabe, beschreibt die App, wie sie gebaut ist) sowie der Quelltext von KeyPass Mobile (nur gelesen). Versionen und Lizenzen wurden am 09.12.2026 an Maven Central und Google Maven geprüft (Metadaten, POM- und Moduldateien, AAR-Metadaten), siehe Abschnitt 4.

Hinweis vom 10.12.2026: Der HTML-Klickdummy (`klickdummy/`, mit Designkonzept und Harness) ist entfernt und liegt nur noch in der Git-Historie. Erwähnungen von "Dummy" und "Klickdummy" in diesem Plan beschreiben die Entwurfsphase, in der er Wortlaute, Maße und Abläufe lieferte. Maßgeblich ist jetzt `docs/DESIGN.md`. Verweise der Form "`DESIGN.md` x.y" sind auf die Abschnitte dieses Dokuments umgestellt, ebenso die Verweise "DESIGN x.y" in Quelltextkommentaren. `IconResourcesTest` prüft die Icons nicht mehr gegen den Dummy, sondern strukturell (über `res/drawable/nc_ic_*.xml`: mindestens 39 Dateien, Fläche 24 x 24, runde Enden und Ecken, Strichstärke 1,75 mit Ausnahmen Mehr 3, Kalender 1,9, Häkchen fett 2,4, keine Füllung; jedes Icon aus `NcIcons` existiert, jede Datei wird von `NcIcons` benutzt).

**Lesart**

| Kennzeichen | Bedeutung |
|---|---|
| Entscheidung | Technisch festgelegt, mit Grund. Wer davon abweicht, begründet es im Bericht seines Arbeitspakets. |
| Annahme (Produktfrage) | Produkt- oder UX-Punkt, den der Projektinhaber noch bestätigen muss. Umgesetzt wird die Annahme. Gesammelt in 14.1. |
| Offen (Server), Offen (Gerät) | Ohne echten Server bzw. ohne Zielgerät nicht prüfbar. Gesammelt in 14.2 und 14.3. Nicht raten, nicht als geklärt ausgeben. |

**Regeln, die jedes Arbeitspaket einhält**

- Abhängigkeiten nur von Maven Central und Google Maven. Kein Gradle Plugin Portal, keine weiteren Repositories (Abschnitt 2.3).
- Kein Zugriff auf den echten Nextcloud-Server. Alles läuft gegen Fakes, OkHttp `MockWebServer` und synthetische Testdateien.
- Keine Serveradresse, keine Zugangsdaten, keine echten Termine in Code, Tests, Testdaten, Screenshots oder Dokumenten. Beispieladressen nur aus den reservierten Bereichen (`nextcloud.example.org`, `*.invalid`).
- Nur Debug-Signatur, es werden keine Schlüssel erzeugt. Kein GitHub-Repository, kein Push.
- Arbeitsspeicher ist knapp: Gradle und Emulator nie gleichzeitig (Abschnitt 2.8).
- Code, Bezeichner und Code-Kommentare auf Englisch, nur ASCII (Umlaute erlaubt), Bindestrich statt Gedankenstrich. Die Anforderungs-ID steht im KDoc (z. B. `(SY-08)`). Alle sichtbaren Texte in `strings.xml` (DA-03).

---

## 1. Entscheidungen auf einen Blick

| Thema | Entscheidung | Grund |
|---|---|---|
| Build-Basis | Gradle 9.9.1, AGP 9.5.3, Kotlin 2.4.21, compileSdk 37, targetSdk 36, minSdk 33, Compose BOM 2026.09.00 | Haze 2.x braucht Compose 1.12.1 oder neuer, Compose 1.12 verlangt compileSdk 37.0 (AAR-Metadaten geprüft). Compose 1.13 (BOM ab 2026.11.01) verlangt compileSdk 37.1, das ist nicht installiert. Entspricht der nächsten Versionslinie von KeyPass (`KeyPass Mobile-deps`). Gradle 9.9.1 liegt schon im Benutzerprofil. |
| JDK | Das installierte JDK 17, keine Toolchain, kein foojay-Plugin | AGP 9.5 verlangt mindestens JDK 17 (Release Notes geprüft), Gradle 9 läuft auf 17. Damit gibt es **keine** Ausnahme von der Repository-Regel. |
| Repositories | Google Maven (gefiltert auf `com.android.*`, `com.google.*`, `androidx.*`) und Maven Central, auch für Plugins | Regel des Projektinhabers. Alle benötigten Plugin-Marker liegen dort (geprüft: AGP bei Google, Kotlin, Compose-Compiler und SQLDelight bei Maven Central). |
| Ablauf der Pakete | Ein Arbeitsbaum, keine Worktrees. Jeder Gradle-Aufruf über `tools/gradle-locked.sh` (eine Sperre, ein Daemon). Ein Paket prüft nur seine eigenen Module; der volle Lauf `./gradlew test :app:assembleDebug` kommt einmal je Welle vom Orchestrator. Parallel nur Pakete, deren Module nicht im Übersetzungspfad des anderen liegen | Entscheidung des Orchestrators (B1). Zwei Agenten dürfen nie Module übersetzen, die der andere gerade ändert. Abschnitte 2.8 und 13.1. |
| Module | 8 Module: `:model`, `:ical`, `:remote`, `:store`, `:core`, `:viewlogic` (rein Kotlin), `:platform` (Android-Bibliothek), `:app` | KeyPass-Prinzip "Schnittstelle im reinen Modul, Android-Umsetzung in `:platform`". Sync, iCalendar, CalDAV, Datenbankabfragen und die Logik der Kalenderansichten laufen als JVM-Tests. |
| Gemeinsame Typen | Alles, was zwischen `:core` und `:app` fließt (auch Ergebnisse, Sync-Überblick, Einrichtungs- und Update-Zustand), liegt mit vollständigen Feldern in `:model` (3.5). `AppPlatform` in `:app` benutzt nur `:model`-Typen | `:app` kann früh gegen ein Fake gebaut werden, die echte Anbindung kommt später, ohne Typen nachzuziehen (M2). |
| Datenbank | SQLite über **SQLDelight 2.4.1** im reinen Kotlin-Modul `:store`, Dialekt SQLite 3.30 | Abfragen und Schema laufen auf der JVM gegen echtes SQLite (JDBC-Treiber), ohne Emulator und ohne Robolectric. Room bräuchte ein Android-Modul und für JVM-Tests Robolectric oder ein Gerät. Android 13 hat SQLite 3.32, der Dialekt 3.30 verhindert neuere Syntax schon beim Übersetzen. |
| Speicherform | Pro Kalenderobjekt der **unveränderte iCalendar-Text** plus abgeleitete Spalten, Hrefs normalisiert | TE-13 (nichts geht verloren), AU-01 (Aufgaben später über denselben Weg). |
| Vorkommen | **Vorberechnete Vorkommen** in einer Tabelle für ein gleitendes Fenster (12 Monate zurück, 24 Monate voraus, bei Bedarf erweitert) | Woche und Monat sind dann je eine Indexabfrage, "nächste Erinnerung" ebenso. Abschnitt 5.3. |
| iCalendar | **Eigener verlustfreier Textbaum** in `:ical` plus **dmfs lib-recur 0.17.1** für RRULE, nicht ical4j | TE-13 wird durch zeilengenaues Ändern erfüllt statt durch Neu-Serialisieren, kleine Abhängigkeit, keine Android-Sonderfälle. Abschnitt 6.1. |
| Zeitzonen | `java.time`, Windows-Zonennamen über ICU (Port): auf dem Gerät `android.icu`, in JVM-Tests ICU4J 79.1 (gleiche API, nur Test). Nicht auflösbare Zonen werden beim Ändern der Zeit in die Gerätezone umgeschrieben | TE-12. Keine fremden Daten in der App, Tests mit derselben Zuordnung wie das Gerät. |
| HTTP | **OkHttp 5.5.1**, eigener schlanker CalDAV-Client in `:remote`; getrennte Clients für Nextcloud (mit Anmeldung) und GitHub (ohne); XML mit `XmlPullParser` (Android-Plattform, in Tests kxml2); JSON mit `kotlinx-serialization-json` ohne Compiler-Plugin | Bewährt, JVM-testbar mit `MockWebServer`. Kein zusätzliches Gradle-Plugin. |
| Sync | Erst hochladen, dann herunterladen. `sync-collection` mit Rückfall auf ETag-Liste, `If-Match`/`If-None-Match` bei jedem Schreiben, eine Warteschlangen-Zeile pro Objekt, Grabsteine statt sofortigem Löschen, Fehler je Objekt blockieren den Rest nicht, Konflikte überschreiben nie, inhaltsgleiche Fassungen sind kein Konflikt | SY-01 bis SY-08, belegte Serververhalten aus `prototyp-ergebnisse.md` 2, Befunde M4 bis M7. |
| Zugangsdaten | Eigener Keystore-Speicher (AES-GCM, Schlüssel ohne Nutzer-Authentisierung), kein `EncryptedSharedPreferences` | KO-03, Hintergrund-Sync braucht das Passwort ohne Nutzer. Muster `SmbPasswordStore` aus KeyPass. |
| Hintergrund | WorkManager 2.12.0: periodisch (SY-06) und einmalig nach eigener Änderung, keine Wiederholschleifen außerhalb des Intervalls | SY-05, SY-06, Akku-Vorgabe aus Abschnitt 16. |
| Erinnerungen | Nur aus den VALARMs des Termins (kein lokaler Speicher), `USE_EXACT_ALARM`, `setExactAndAllowWhileIdle`, immer nur der nächste Alarm beim System; jeder Planungsweg stellt zuerst verpasste Erinnerungen zu | ER-03, ER-05, ER-11, ER-12. Ändert ER-07 (Annahme 14.1 Nr. 2). |
| UI-Muster | Wie KeyPass: Model/Route/Screen, ein `ViewModel`, Route aus dem Zustand abgeleitet, eigener Zurück-Ablauf als reine Funktion, ein Snackbar-Platz, Debug-Galerie. Keine Navigations- und keine DI-Bibliothek | Vorbild, JVM-testbar, wenig Abhängigkeiten. |
| Blättern | Eigene Wischerkennung plus `AnimatedContent` (24 % seitlich und Einblenden, 300 ms), kein `HorizontalPager` | `docs/DESIGN.md` 4.5 und 7, und eine einzige Gesten-Zustandsmaschine entscheidet zwischen Blättern, Scrollen, langem Drücken und Pinch (GE-10). |
| Gesten | Reine Zustandsmaschine in `:viewlogic`, dünner Compose-Adapter in `:app` | GE-01 bis GE-15 sind auf der JVM testbar. Was nur das Gerät zeigt (Flüssigkeit, Greifbarkeit), bleibt offen. |
| Unschärfe | **Haze 2.2.0** hinter einer eigenen Komponente `BarSurface` mit deckendem Rückfall. Sheets und Seitenleiste im selben Fenster (kein `ModalBottomSheet`-Fenster) | DA-01, `docs/DESIGN.md` 2.4. Haze macht nur Inhalt desselben Fensters unscharf. |
| Hell/Dunkel | App-lokal: Das Theme bekommt `dark` aus der Einstellung (System = `isSystemInDarkTheme()`), Fensterhintergrund und Symbolfarben der Systemleisten setzt die Activity vor `setContent`. Kein `UiModeManager.setApplicationNightMode` | DA-02. Die Doku beschreibt `MODE_NIGHT_AUTO` als Umschalten nach Ort und Sensoren, nicht als "dem System folgen"; ein sicheres Zurücksetzen der Übersteuerung ist nicht dokumentiert. |
| Lizenzseite | Eigene Liste in `assets` plus Gradle-Prüfaufgabe, **kein AboutLibraries** | Das AboutLibraries-Gradle-Plugin liegt nur im Plugin Portal (geprüft). |
| Update | GitHub-API `releases/latest`, Repository über eine Gradle-Eigenschaft einstellbar, leer = Update-Prüfung aus | UP-01 bis UP-05. Das Repository `LuluRobb/NC-Kalender` ist angelegt (öffentlich, noch leer); die Release-Workflows setzen `NCK_UPDATE_REPO`, der dev-Build hat keine Update-Prüfung (2.7, 2.9). |
| Einstellungen | Geräte-Einstellungen in `SharedPreferences` (`:platform`), kontobezogene lokale Werte in der Datenbank | Abmelden (KO-06) löscht die Datenbank als Ganzes. Geräte-Einstellungen gelten für alle Konten (D3, 16.13). |
| Mehrere Konten | Ein Speicherplatz (Slot) je Konto mit eigener Datenbank, eigenen Zugangsdaten und eigenem Sync-Stand, ein Konten-Verzeichnis in `SharedPreferences` nennt das aktive Konto. Ein Prozess bedient genau einen Slot, der beim Bau von `NcPlatform` feststeht. Wechseln und Hinzufügen per kurzem Prozess-Neustart (D1). Kein Übernehmen alter Daten, einmalige Bereinigung beim Update | KO-01, KO-06 bis KO-11. Kein paralleler Sync, keine Erinnerungen oder Widgets für inaktive Konten, keine Umschaltlogik im laufenden Prozess. Abschnitt 16. |
| Logging | Keins. Eine Regelprüfung als JVM-Test verbietet `android.util.Log` und `println` in Hauptquellen | SE-02. |
| Quellordner | Überall `src/main/kotlin`, `src/test/kotlin` | Offene Frage 4 der KeyPass-Referenz, einheitlich ist einfacher. |
| Statische Analyse | Nur Android Lint (in AGP enthalten) vor Meilensteinen, kein detekt/ktlint | Kein zusätzliches Plugin, Speicher. |
| Umfang im MVP | Abonnements werden nicht angezeigt (Stufe 2, FR-04). Reine Aufgabenkalender werden nicht abgeglichen, Aufgaben in gemischten Kalendern werden gespeichert, aber nicht angezeigt. Einladungen, bei denen man Teilnehmer und nicht Organisator ist, sind nur lesbar (Annahme 14.1 Nr. 7). Teilen/Activity (AP-11) ist zurückgestellt | Stufenplan. Schema und Sync sind komponentenneutral (AU-01). |

---

## 2. Build und Versionen

### 2.1 Werkzeuge

| Werkzeug | Version | Herkunft und Prüfung |
|---|---|---|
| Gradle (Wrapper) | 9.9.1, `distributionSha256Sum=d8a18a7a841dd5df825d35a685fad6f2d7f12ac0c280e57b67c27b4a520ba228`, `validateDistributionUrl=true` | Liegt im Benutzerprofil (`~/.gradle/wrapper/dists/gradle-9.9.1-bin`). Prüfsumme gegen services.gradle.org geprüft. Neueste ist 9.9.3, kein Grund für einen Download. |
| Android Gradle Plugin | 9.5.3 | Google Maven. AGP 9.5: höchstes API-Level 37, Gradle mindestens 9.6.0, Build-Tools 36.0.0 (installiert), JDK mindestens 17 (Release Notes geprüft). 9.5.3 ist der neueste Patch der KeyPass-Linie (9.5.0/9.5.1) und enthält die Korrekturen von 9.5.2. |
| Kotlin | 2.4.21 (AGP 9 mit eingebautem Kotlin, im `:app`- und `:platform`-Modul kein `kotlin-android`-Plugin) | Wie KeyPass. Kotlin 2.5.0 ist seit 02.12.2026 da, Haze 2.2.0 ist mit 2.4.21 gebaut, kein Grund zum Wechsel. |
| Compose-Compiler-Plugin | `org.jetbrains.kotlin.plugin.compose` 2.4.21 | Maven Central (Marker geprüft). |
| SQLDelight-Plugin | `app.cash.sqldelight` 2.4.1 | Maven Central (Marker geprüft). Unterstützt laut Changelog AGP 9 und Isolated Projects, braucht Gradle 8.2.1 oder neuer. Die IntelliJ-Teile sind im Artefakt `compiler-env` enthalten (Maven Central). |
| KSP | nicht verwendet | SQLDelight erzeugt Code ohne KSP. |
| compileSdk / targetSdk / minSdk | 37 / 36 / 33 | Plattform `android-37.0` ist installiert. targetSdk bleibt 36 wie KeyPass, Verhaltensänderungen von Android 17 werden nicht vorgezogen. |
| Build-Tools | 36.0.0 | installiert, Vorgabe von AGP 9.5. |
| Java-Ziel | `JavaVersion.VERSION_17`, in reinen Modulen `jvmTarget = JVM_17` | Wie KeyPass. |

### 2.2 JDK

- Gebaut wird mit dem installierten JDK 17 (`JAVA_HOME`). Keine `org.gradle.java.home`, keine Toolchain-Konfiguration, kein foojay-Resolver.
- Sollte ein Werkzeug später doch ein neueres JDK verlangen, wäre der foojay-Resolver die einzige erlaubte Ausnahme vom Plugin Portal (Vorgabe des Projektinhabers). Derzeit nicht nötig.

### 2.3 Repositories (`settings.gradle.kts`)

```kotlin
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // No gradlePluginPortal(): owner rule, every plugin used is on Google Maven or Maven Central.
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "nc-kalender"

// :app       - Android app: Compose screens, state holders, theme, activities, debug gallery
// :platform  - Android library: database driver, keystore, settings, WorkManager, alarms, notifications, installer
// :core      - pure Kotlin: sync engine, local store access, occurrences, reminders planning, event service, account
// :store     - pure Kotlin: SQLDelight schema and queries
// :ical      - pure Kotlin: lossless iCalendar text tree, recurrence, time zones, event editing
// :remote    - pure Kotlin: OkHttp clients for Nextcloud (CalDAV, Login Flow v2, OCS) and GitHub releases
// :viewlogic - pure Kotlin: periods, layout of the calendar views, gesture state machine
// :model     - pure Kotlin: shared data types, no logic, no dependencies
include(":app", ":platform", ":core", ":store", ":ical", ":remote", ":viewlogic", ":model")
```

Root-`build.gradle.kts` deklariert alle Plugins einmal mit `apply false` (wie KeyPass): `android.application`, `android.library`, `kotlin.jvm`, `kotlin.compose`, `sqldelight`.

### 2.4 Versionskatalog (`gradle/libs.versions.toml`)

Aufbau wie KeyPass: `[versions]` camelCase, `[libraries]` kebab-case mit Gruppenpräfix, `[plugins]`, englische Kommentare für jede Besonderheit, modulbezogene Einträge unter einem Kommentar mit dem Modulnamen.

```toml
[versions]
agp = "9.5.3"
kotlin = "2.4.21"
# Compose 1.12.x needs compileSdk 37.0 and AGP 9.1+ (aar-metadata). BOM 2026.11.01 and later
# bring Compose 1.13, which needs compileSdk 37.1 (not installed). Do not raise without that platform.
composeBom = "2026.09.00"
activityCompose = "1.13.0"
# Haze 2.2.0 needs Compose UI 1.12.1+ (via org.jetbrains.compose 1.12.2). The next Haze needs
# compileSdk 37.1: keep pinned.
haze = "2.2.0"
browser = "1.10.0"
work = "2.12.0"
kotlinxCoroutines = "1.11.0"
# Only the JsonElement API is used, so no serialization compiler plugin is needed. Built with Kotlin 2.4.10.
kotlinxSerialization = "1.13.0"
okhttp = "5.5.1"
sqldelight = "2.4.1"
# 0.x API, quiet since 04/2024, Apache-2.0: may be vendored into :ical if it ever blocks (see architektur.md 6.1).
libRecur = "0.17.1"
junit = "6.1.3"
# Test-only XmlPullParser implementation for the JVM; Android provides the parser at runtime.
kxml2 = "2.3.0"
# Test-only: same getIDForWindowsID API as android.icu on the device (Windows time zone names, TE-12).
icu4j = "79.1"
androidxTestRunner = "1.7.0"
androidxTestExtJunit = "1.3.0"
junit4 = "4.13.2"

[libraries]
# :app
androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }
androidx-compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
androidx-compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
androidx-compose-ui-test-junit4 = { group = "androidx.compose.ui", name = "ui-test-junit4" }
androidx-compose-ui-test-manifest = { group = "androidx.compose.ui", name = "ui-test-manifest" }
androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }
androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }
haze = { group = "dev.chrisbanes.haze", name = "haze", version.ref = "haze" }
haze-blur = { group = "dev.chrisbanes.haze", name = "haze-blur", version.ref = "haze" }
# :platform
androidx-browser = { group = "androidx.browser", name = "browser", version.ref = "browser" }
androidx-work-runtime = { group = "androidx.work", name = "work-runtime", version.ref = "work" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "kotlinxCoroutines" }
sqldelight-android-driver = { group = "app.cash.sqldelight", name = "android-driver", version.ref = "sqldelight" }
# :core, :store, :remote, :ical
kotlinx-coroutines-core = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-core", version.ref = "kotlinxCoroutines" }
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "kotlinxSerialization" }
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
sqldelight-runtime = { group = "app.cash.sqldelight", name = "runtime", version.ref = "sqldelight" }
sqldelight-coroutines = { group = "app.cash.sqldelight", name = "coroutines-extensions", version.ref = "sqldelight" }
sqldelight-dialect-sqlite330 = { group = "app.cash.sqldelight", name = "sqlite-3-30-dialect", version.ref = "sqldelight" }
lib-recur = { group = "org.dmfs", name = "lib-recur", version.ref = "libRecur" }
# Tests (JUnit Jupiter in all JVM test source sets)
junit-bom = { group = "org.junit", name = "junit-bom", version.ref = "junit" }
junit-jupiter = { group = "org.junit.jupiter", name = "junit-jupiter" }
junit-platform-launcher = { group = "org.junit.platform", name = "junit-platform-launcher" }
kotlin-test = { group = "org.jetbrains.kotlin", name = "kotlin-test", version.ref = "kotlin" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "kotlinxCoroutines" }
okhttp-mockwebserver = { group = "com.squareup.okhttp3", name = "mockwebserver3", version.ref = "okhttp" }
sqldelight-sqlite-driver = { group = "app.cash.sqldelight", name = "sqlite-driver", version.ref = "sqldelight" }
kxml2 = { group = "net.sf.kxml", name = "kxml2", version.ref = "kxml2" }
icu4j = { group = "com.ibm.icu", name = "icu4j", version.ref = "icu4j" }
# Instrumented tests (local only, own AVD)
androidx-test-runner = { group = "androidx.test", name = "runner", version.ref = "androidxTestRunner" }
androidx-test-ext-junit = { group = "androidx.test.ext", name = "junit", version.ref = "androidxTestExtJunit" }
junit4 = { group = "junit", name = "junit", version.ref = "junit4" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
android-library = { id = "com.android.library", version.ref = "agp" }
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
sqldelight = { id = "app.cash.sqldelight", version.ref = "sqldelight" }
```

`mockwebserver3` wird ohne die JUnit-5-Erweiterung benutzt (Start und Stopp in `@BeforeEach`/`@AfterEach`), weil die Erweiterung gegen JUnit 5 gebaut ist und JUnit 6 verwendet wird.

### 2.5 `gradle.properties`

```properties
# Gradle settings for NC Kalender. Do not set org.gradle.java.home; JDK 17 comes from JAVA_HOME.
# Memory is scarce on the build machine: one daemon, Kotlin compiles inside it, two workers.
org.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8
org.gradle.parallel=false
org.gradle.workers.max=2
org.gradle.daemon.idletimeout=900000
kotlin.compiler.execution.strategy=in-process

android.useAndroidX=true

kotlin.code.style=official
```

Abweichung von KeyPass (`-Xmx4g`, `parallel=true`): bewusst, wegen des knappen Arbeitsspeichers (oft nur etwa 4 GB frei, `PROJEKTSTAND.md` 7). Reicht der Speicher für den Release-Build mit R8 nicht, darf `-Xmx` für diesen einen Lauf per Kommandozeile erhöht werden.

### 2.6 Build-Dateien der Module

Reines Kotlin-Modul (Vorlage für `:ical`, `:viewlogic`, `:core`), wie `core/build.gradle.kts` von KeyPass, ergänzt um Testspeicher. `:model` nimmt dieselbe Vorlage **ohne** `api(project(":model"))` (keine Abhängigkeiten), `:remote` und `:store` ebenfalls ohne Projektabhängigkeit (3.2):

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":model"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
}
```

`:store` (zusätzlich SQLDelight):

```kotlin
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.sqldelight)
}

sqldelight {
    databases {
        create("NcDatabase") {
            packageName.set("de.lulurobb.nckalender.store.db")
            // Android 13 ships SQLite 3.32; the 3.30 dialect rejects newer syntax at compile time.
            dialect(libs.sqldelight.dialect.sqlite330)
            schemaOutputDirectory.set(file("src/main/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}

dependencies {
    api(libs.sqldelight.runtime)
    api(libs.sqldelight.coroutines)
    testImplementation(libs.sqldelight.sqlite.driver)
    // JUnit block as above
}
```

`:remote`: `implementation(libs.okhttp)`, `implementation(libs.kotlinx.serialization.json)`, `api(libs.kotlinx.coroutines.core)`, **`compileOnly(libs.kxml2)`** und `testImplementation(libs.kxml2)`, `testImplementation(libs.okhttp.mockwebserver)`. kxml2 darf nie auf den Laufzeit-Klassenpfad der App, weil Android `org.xmlpull.v1` selbst mitbringt.

`:ical`: `api(project(":model"))`, `implementation(libs.lib.recur)`, `testImplementation(libs.icu4j)`.

`:core`: `api(project(":model"))`, `api(libs.kotlinx.coroutines.core)`, `implementation(project(":ical"))`, `implementation(project(":remote"))`, `implementation(project(":store"))`; Tests zusätzlich `libs.sqldelight.sqlite.driver`, `libs.okhttp.mockwebserver`, `libs.kxml2`, `libs.kotlinx.coroutines.test`.

`:viewlogic`: nur `api(project(":model"))`.

`:platform` (Android-Bibliothek, Muster `platform/build.gradle.kts` von KeyPass): `namespace = "de.lulurobb.nckalender.platform"`, `compileSdk = 37`, `minSdk = 33`, `consumerProguardFiles("consumer-rules.pro")`; `api(project(":core"))`, `implementation(project(":remote"))`, `implementation(project(":store"))`, `implementation(project(":ical"))`, `api(libs.kotlinx.coroutines.android)`, `implementation(libs.androidx.work.runtime)`, `implementation(libs.sqldelight.android.driver)`, `implementation(libs.androidx.browser)`.

### 2.7 App-Build (`app/build.gradle.kts`)

Übernommen aus KeyPass, umbenannt (Präfix `NCK_` statt `KPM_`):

- Plugins: `android.application`, `kotlin.compose`. Kein AboutLibraries-Plugin.
- `namespace` und `applicationId` = `de.lulurobb.nckalender`, `compileSdk = 37`, `minSdk = 33`, `targetSdk = 36`.
- Versionierung: `val baseVersion = "0.2.0"` (exakt diese Zeilenform, Stand 14.12.2026; Regeln zum Hochzählen in `CLAUDE.md`), `versionCode` aus `NCK_BUILD_NUMBER`, lokal 1; `versionName` lokal `<base>-dev`.
- `BuildConfig`-Felder: `COMMIT` (`GITHUB_SHA`), `BUILD_TIME` (`NCK_BUILD_TIME`), beide lokal leer wie KeyPass; neu **`UPDATE_REPO`** aus der Gradle-Eigenschaft `nck.updateRepo` oder der Umgebungsvariable `NCK_UPDATE_REPO`, Form `owner/repo`, Vorgabe leer (UP-01, Abschnitt 10.3).
- Signierung: Block für `release` aus `NCK_KEYSTORE_FILE`, `NCK_KEYSTORE_PASSWORD`, `NCK_KEY_ALIAS`, `NCK_KEY_PASSWORD` bzw. den Schlüsseln `storeFile`, `storePassword`, `keyAlias`, `keyPassword` der Datei `keystore.properties` (Projektwurzel, nicht im Repository). Ohne Werte bleibt die Release-APK unsigniert, unvollständige Werte sind ein Fehler. **Es werden keine Schlüssel erzeugt.** Die Datei ist eine Java-Properties-Datei: Pfade (`storeFile`, `devStoreFile`) **mit Schrägstrich** schreiben (`C:/schluessel/release.jks`), ein Rückwärtsschrägstrich beginnt dort eine Escape-Folge. Relative Pfade gelten ab der Projektwurzel.
- Build-Typ `dev` (Stand 09.12.2026, gebaut): `initWith(release)`, also dieselbe R8-Einstellung und dieselben Keep-Regeln, mit `applicationIdSuffix = ".dev"` (Paket `de.lulurobb.nckalender.dev`, läuft neben der normalen App), Name "NC Kalender Dev" und grünem Launcher-Icon (`app/src/dev/res`), `matchingFallbacks = release` für die Bibliotheken, ohne Unit-Tests (laufen schon für debug und release) und **ohne Update-Prüfung** (`UPDATE_REPO` leer: anderes Paket und anderer Schlüssel als die Releases, ein Update würde an `WRONG_PACKAGE` scheitern). `versionName` ist `<Basis>-dev.N` (`N` = `NCK_BUILD_NUMBER`), lokal `<Basis>-dev`. Signatur aus `NCK_DEV_KEYSTORE_FILE`, `NCK_DEV_KEYSTORE_PASSWORD`, `NCK_DEV_KEY_ALIAS`, `NCK_DEV_KEY_PASSWORD` bzw. `devStoreFile`, `devStorePassword`, `devKeyAlias`, `devKeyPassword` aus `keystore.properties`; nie Rückgriff auf die Release-Werte. Ohne Werte lokal mit dem Debug-Schlüssel, mit `NCK_REQUIRE_DEV_SIGNING=true` (setzt der Dev-Workflow) sind fehlende Werte ein Fehler. Die CI-Workflows stehen in 2.9.
- `release`: `isMinifyEnabled = true`, `isShrinkResources = true`, `proguard-rules.pro` mit `-dontobfuscate`. Keep-Regeln liegen beim Modul, das sie braucht.
- `androidResources { generateLocaleConfig = true }` mit `res/resources.properties` (`unqualifiedResLocale=de-DE`), damit Android 13 die Sprachen der App kennt (Vorbereitung DA-04).
- Aufgabe `verifyThirdPartyNotices` (Abschnitt 10.5), hängt an `check` und `assembleRelease`.
- Abhängigkeiten: `implementation(project(":platform"))`, `implementation(project(":viewlogic"))`, `implementation(project(":model"))`, Compose (BOM, ui, ui-tooling-preview, material3), activity-compose, haze, haze-blur; `debugImplementation` ui-tooling und ui-test-manifest; Tests wie KeyPass (JUnit Jupiter, kotlin-test, coroutines-test); `androidTestImplementation` JUnit 4, Compose-UI-Test, androidx.test.

### 2.8 Speicher und Ablauf beim Bauen

Entscheidung des Orchestrators (B1): ein Arbeitsbaum, keine Worktrees, ein Gradle-Lauf zur Zeit.

**Stand der Umsetzung:** Pakete laufen im selben Arbeitsbaum teilweise parallel (UI und Logik), jedes Paket wird nach grünen eigenen Tests committet und danach unabhängig durchgesehen; die Korrekturen kommen als Folge-Commit (13.1). Gradle-Aufrufe bleiben über das Sperrskript serialisiert.

- **Jeder** Gradle-Aufruf eines Agenten und des Orchestrators geht über `tools/gradle-locked.sh` (legt AP-01 in Phase 2 an), z. B. `bash tools/gradle-locked.sh :ical:test`. Nie `./gradlew` direkt.
- Verhalten des Skripts:
  1. Sperre ist das Verzeichnis `.gradle-lock/` im Projektordner (in `.gitignore`). `mkdir` ist atomar: gelingt es, gehört die Sperre dem Aufrufer; er schreibt `.gradle-lock/owner` (PID, Startzeit in Sekunden, Paketname aus `NCK_PACKAGE`) und setzt `trap` auf `EXIT`, `INT`, `TERM`, das die Sperre wieder entfernt.
  2. Gelingt `mkdir` nicht: Ist der Besitzer-Prozess nicht mehr vorhanden (`kill -0` scheitert) oder die Sperre älter als 45 Minuten, gilt sie als verwaist und wird entfernt, dann neuer Versuch. Sonst alle 5 s erneut versuchen, jede Minute eine Wartezeile ausgeben; nach 60 Minuten mit Code 75 aufgeben (der Agent meldet das, statt Gradle anders aufzurufen).
  3. Dann `./gradlew "$@"` mit dem vorhandenen Daemon (kein `--no-daemon`; gleiche `gradle.properties`, damit der eine Daemon wiederverwendet wird), Exit-Code von Gradle zurückgeben.
- Ein Paket prüft **nur seine eigenen Module** (13.1): `:<modul>:test` bei reinen Modulen, `:platform:testDebugUnitTest` bzw. `:app:testDebugUnitTest` plus `:app:assembleDebug` bei Android-Modulen. Der volle Lauf `./gradlew test :app:assembleDebug` läuft einmal je Welle beim Orchestrator vor dem Commit.
- Vor schweren Läufen freien Speicher prüfen. Der Emulator nie zusammen mit Gradle.
- **Stand der Umsetzung (ersetzt "Am Ende jeder Sitzung `--stop`"):** Das Skript wird **nie** mit `--stop` aufgerufen. Es würde jeden Gradle-Daemon dieser Version auf dem Rechner beenden, auch die anderer Projekte. Der Daemon endet durch seine Leerlaufzeit.
- Git Bash im Projektordner. **Stand der Umsetzung:** In PowerShell löst `bash` auf den WSL-Starter auf. Deshalb Git Bash verwenden (`C:\Program Files\Git\bin\bash.exe tools/gradle-locked.sh ...` oder aus einer Git-Bash-Sitzung). Offen: Das Skript ist noch gegen eine Race-Bedingung bei einer verwaisten Sperre zu härten.

### 2.9 CI und Veröffentlichung (GitHub Actions)

Stand 09.12.2026: gebaut und lokal geprüft (YAML, Shell-Syntax, die Gradle-Aufrufe), aber noch nie auf GitHub gelaufen, weil das Repository `LuluRobb/NC-Kalender` (öffentlich) noch leer ist. Vorlage sind die Workflows von KeyPass Mobile; Dateien unter `.github/`.

| Datei | Auslöser | Inhalt |
|---|---|---|
| `workflows/ci.yml` ("CI") | Pull Request, Push auf `development` und `main`, von Hand | Drei parallele Jobs: **Test** (`./gradlew test`, Berichte bei Fehler), **Lint** (`:app:lintDebug :platform:lintDebug`, blockierend, Bericht bei Fehler), **Assemble** (`:app:assembleDebug`, beide `assembleDebugAndroidTest`, `:app:assembleRelease` unsigniert; das prüft R8 und `verifyThirdPartyNotices`). Gleichzeitigkeit je Workflow und Ref, ältere Läufe werden abgebrochen. Keine Geheimnisse, keine Emulator-Tests |
| `workflows/dev.yml` ("Dev") | Push auf `development` | Test und Build (Umgebung `dev`) parallel, dann Veröffentlichung. Build: signierte dev-APK, Prüfung mit `apksigner` gegen den festgelegten Fingerabdruck, mit `aapt2` auf Paket `de.lulurobb.nckalender.dev`, `versionCode` = Laufnummer, nicht debugfähig. Datei `NC-Kalender-0-1-0-dev-N.apk`. Veröffentlichung: **ein** rollendes Pre-Release mit dem Tag `dev` (nie "Latest"), mit Schutz gegen veraltete Läufe, Ersatz der Datei, Tag zuletzt verschoben |
| `workflows/release.yml` ("Release") | Push auf `main` | `version` (Skript `scripts/check-release-version.sh`: Basisversion muss neu und höher sein), Test, Build (Umgebung `release`, signierte APK, Prüfung gegen den Fingerabdruck, Paket, Version), Veröffentlichung (Tag `v<x.y.z>`, Titel "NC Kalender x.y.z", Notizen automatisch), Abhängigkeitsmeldung (`:app`, `releaseRuntimeClasspath`) an GitHub. Ein erneuter Lauf aktualisiert ein vorhandenes Release an Ort und Stelle (Entwürfe mit demselben Tag aus einem früheren fehlgeschlagenen Lauf löscht der Schritt vorher; das Hochladen ersetzt die APK nicht atomar, ein fehlgeschlagener Upload hinterlässt das Release bis zum erneuten Lauf ohne APK, der Schritt schlägt sichtbar fehl); "Latest" bekommt nur die höchste Version, denn die Update-Prüfung der App liest `/releases/latest` |
| `workflows/pr-source.yml` ("PR source") | Pull Request nach `main` | Schlägt fehl, wenn der Quell-Branch nicht `development` dieses Repositories ist. Ohne Rechte, ohne Checkout |
| `actions/setup-android-sdk` | von den Build-Jobs | Nimmt die SDK-Lizenzen an, installiert Plattform und Build-Tools von `compileSdk`, falls das Runner-Image sie noch nicht hat, und gibt das Verzeichnis der Build-Tools aus (`apksigner`, `aapt2`) |
| `dependabot.yml` | wöchentlich | Aktualisierungen der GitHub Actions (alle sind mit der Commit-Prüfsumme festgelegt, die Version steht im Kommentar) |

- **Umgebungen und Geheimnisse:** `dev` mit `NCK_DEV_KEYSTORE_BASE64` und `NCK_DEV_KEYSTORE_PASSWORD` (Alias `nc-kalender-dev`); `release` mit `NCK_KEYSTORE_BASE64` und `NCK_KEYSTORE_PASSWORD` (Alias `nc-kalender`). PKCS12: Schlüsselpasswort = Speicherpasswort. Der Schlüssel liegt nur während des Gradle-Laufs in `$RUNNER_TEMP` (Rechte 0600) und wird danach gelöscht. Nur der Build-Job hat Zugriff auf die Geheimnisse. Keine Repository-Variablen.
- **Umgebungsvariablen des Builds:** `NCK_BUILD_NUMBER` (Laufnummer, wird `versionCode`), `NCK_BUILD_TIME`, `GITHUB_SHA`, `NCK_UPDATE_REPO` (`LuluRobb/NC-Kalender`, nur im Release-Build), `NCK_DEV_*` und `NCK_REQUIRE_DEV_SIGNING` (nur Dev), `NCK_KEYSTORE_*` (nur Release).
- **Festgelegte Fingerabdrücke:** `DEV_CERT_SHA256` oben in `dev.yml` und `RELEASE_CERT_SHA256` oben in `release.yml` (SHA-256 des öffentlichen Zertifikats, 32 Hexpaare mit Doppelpunkt). Beide sind seit 09.12.2026 **festgelegt** (dev: `79:78:A7:FB:...:3E:B5`, release: `47:3E:4B:5E:...:75:FF`). Der erste Schritt des Build-Jobs bricht ab, solange der Wert fehlt oder kein gültiger Fingerabdruck ist; danach muss die APK genau dieses Zertifikat tragen, ein Debug-Schlüssel wird abgelehnt. Die Schlüssel liegen außerhalb des Repositories in `%USERPROFILE%\.nck-signing\` (mit `README.txt`); `release.jks` samt Passwort muss offline gesichert werden, ohne sie sind keine Updates mehr möglich.
- **`serverCheck` läuft nie in der CI.** Es braucht einen echten Server; im Repository und in den Workflows stehen weder Adresse noch Zugangsdaten. `./gradlew test` enthält von `:servercheck` nur die Offline-Tests.
- **`versionCode`** ist die Laufnummer des jeweiligen Workflows. Die Dateien `dev.yml` und `release.yml` dürfen deshalb nie umbenannt, gelöscht und neu angelegt werden, sonst beginnt die Zählung wieder bei 1 und Android lehnt die Installation über eine höhere Nummer ab.
- **Dev-App:** Paket `.dev`, keine Update-Prüfung (siehe 2.7). Die Testversionen kommen von der Seite des Pre-Release `dev`.
- **Lint:** ohne Konfiguration und ohne Baseline; Meldungen werden behoben oder eng unterdrückt (`MissingPermission` in `AndroidConnectivityMonitor`, weil `ACCESS_NETWORK_STATE` im App-Manifest steht). Lokal meldet `:app:lintDebug` zusätzlich `PropertyEscape` für `local.properties` (Windows-Pfad), das gibt es in der CI nicht.
- **Rest auf GitHub** (Umgebungen, Regeln, Einstellungen): `PROJEKTSTAND.md`, Zeile 20.

---

## 3. Module

### 3.1 Übersicht

| Modul | Typ | Paket | Zweck | Abhängigkeiten |
|---|---|---|---|---|
| `:model` | Kotlin-JVM | `de.lulurobb.nckalender.model` | Gemeinsame Datentypen (Kalender, Vorkommen, Terminfelder, Erinnerungen, Wiederholung, Sync-Status, Einstellungswerte). Keine Logik, keine Abhängigkeiten | keine |
| `:ical` | Kotlin-JVM | `...ical` | Verlustfreier iCalendar-Textbaum, Werte, Zeitzonen, Wiederholungen (lib-recur), Termine lesen und minimal ändern, Serien teilen, VALARM, Import-Aufteilung | `api(:model)`, lib-recur |
| `:remote` | Kotlin-JVM | `...remote` | HTTP zu Nextcloud (CalDAV, Login Flow v2, `status.php`, OCS App-Passwort, Remote-Wipe), zu GitHub (Releases) und, nur für die Karte im Formular (TE-03), zu OpenStreetMap-Diensten: Nominatim-Client (`PlaceApi`) und `Call.Factory` für die Kartenkacheln (nur die Hosts `tiles.openfreemap.org` und `nominatim.openstreetmap.org`). XML- und JSON-Auswertung, Fehlerklassen. Schnittstelle `DavClient` plus OkHttp-Umsetzung | OkHttp, kotlinx-serialization-json, coroutines; kxml2 nur `compileOnly` |
| `:store` | Kotlin-JVM | `...store` | SQLDelight-Schema (`.sq`), Migrationen, erzeugte Abfragen, Fabrik `NcDatabase(driver)` | SQLDelight runtime und coroutines |
| `:core` | Kotlin-JVM | `...core` | Fachlogik ohne Android: Sync-Engine und Warteschlange, Konflikte, lokaler Speicherzugriff, Vorkommen, Erinnerungsplanung, Termin-Dienst, Import, Konto (Einrichtung, erneute Anmeldung, Abmelden), Update-Prüfung, Einstellungsmodell. Definiert die Ports, die `:platform` umsetzt | `api(:model)`, `implementation(:ical, :remote, :store)` |
| `:viewlogic` | Kotlin-JVM | `...viewlogic` | Logik der Kalenderansichten ohne Compose: Zeiträume, KW, Geometrie der Zeitachse, Spuren (AN-10), Ganztagsbalken, Monatszeilen, Tagesliste (AN-19), Farbkontrast (DA-06), Gesten-Zustandsmaschinen (GE-01 bis GE-15) | `api(:model)` |
| `:platform` | Android-Bibliothek | `...platform` | Android-Klebstoff: SQLDelight-Android-Treiber, Keystore-Zugangsdaten, `SharedPreferences`, Netzwerkstatus, WorkManager-Worker, AlarmManager, Empfänger, Benachrichtigungen, PackageInstaller, Systemakzent, Custom Tabs, Fassade `NcPlatform`; für die Karte (TE-03) `MapSupport` (MapLibre einrichten, erst beim ersten Öffnen der Karte) und `DeviceLocation` (Standort über den `LocationManager`, ohne Play-Dienste) | `api(:core)`, `implementation(:remote, :store, :ical)`, WorkManager, browser, sqldelight-android-driver, MapLibre |
| `:app` | Android-App | `de.lulurobb.nckalender` | Alle Bildschirme (Compose, auch die Karte "Ort wählen"), Zustandshalter, Navigation, Theme, Activities, Manifest, Debug-Galerie | `:platform`, `:viewlogic`, `:model`, Compose, Haze, MapLibre |

### 3.2 Abhängigkeitsrichtung

```
Layers, top to bottom (an arrow means "depends on"):

  :app ---------------------> :platform, :viewlogic, :model
  :platform ----------------> :core (api), :remote, :store, :ical (implementation)
  :core --------------------> :model (api), :ical, :remote, :store (implementation)
  :viewlogic, :ical --------> :model (api)
  :remote, :store ----------> no project module
  :model -------------------> nothing

          :app
     :platform     :viewlogic
       :core
  :ical  :remote  :store
          :model
```

- Abhängigkeiten zeigen nur nach unten. `:model` darf jeder benutzen.
- `:remote` und `:store` kennen kein anderes Projektmodul. `:core` bildet ihre Typen auf `:model` ab.
- Ports (Kotlin-Interfaces), die nur Android erfüllen kann, liegen in `:core` und werden in `:platform` umgesetzt: `CredentialStore`, `PendingLoginStore`, `SettingsStore`, `AlarmScheduler`, `ReminderNotifier`, `SyncScheduler`, `ConnectivityMonitor`, `ApkInstaller`, `LocalDataWiper`, `PermissionReader`. Ports aus tieferen Modulen: `WindowsZoneMapper` (`:ical`), `XmlParserFactory` (`:remote`).
- **Alle** `:core`-Ports und die internen Haken (`ReminderRefresher`, 8.8) legt das erste `:core`-Paket (AP-12) an, jeweils mit einer No-op-Umsetzung (`NoOpAlarmScheduler` usw.) für Tests und für die Zeit, bis die echte Umsetzung kommt. Kein Paket benutzt eine Schnittstelle, die erst ein späteres Paket anlegt (M1).
- Die Schnittstelle zum Server ist `DavClient` (und `LoginFlowApi`, `OcsApi`, `GitHubReleasesApi`) in `:remote`, zusammen mit der OkHttp-Umsetzung. `:core` hängt nur an der Schnittstelle, Tests ersetzen sie durch Fakes.
- Die Datenbank ist in `:core` nicht hinter einer Schnittstelle versteckt: `:core` benutzt die SQLDelight-Abfragen direkt, der Treiber (`SqlDriver`) wird hineingereicht (Android-Treiber aus `:platform`, im Test JDBC im Speicher). So laufen Sync-Tests gegen echtes SQLite.
- Durchgesetzt wird die Richtung wie bei KeyPass nur über die Gradle-Abhängigkeiten.
- Ausnahme von "OkHttp-Typen bleiben in `:remote`" (TE-03): Die `Call.Factory` der Kartenkacheln geht von `:remote` an `:platform`, weil MapLibre sie als HTTP-Client braucht (`MapSupport`). Sie erlaubt nur die beiden Hosts der Karte, nur über https, mit eigenem User-Agent und ohne Weiterleitungen (7.12). Sonst reicht kein OkHttp-Typ über `:remote` hinaus.

### 3.3 Paketaufteilung

| Modul | Pakete |
|---|---|
| `:model` | `model` (Ids, Kalender, Vorkommen), `model.event` (Felder, Zeiten, Erinnerung, Wiederholung, Serienumfang), `model.sync`, `model.settings`, `model.account`, `model.place` (Kartenpunkte, Treffer, Standort, TE-03) |
| `:ical` | `ical.text` (Zeilen, Komponenten, Parser, Writer), `ical.value` (Datum/Zeit, Dauer, Text, Periode), `ical.zone` (TimeZoneResolver, WindowsZoneMapper, VTimeZoneBuilder), `ical.recur` (RecurrenceExpander, RRULE-Codec), `ical.event` (EventReader, EventEditor, NewEventBuilder, SeriesEditor), `ical.alarm`, `ical.importing` |
| `:remote` | `remote.http` (Client-Fabrik, Timeouts, User-Agent, Fehlerklassen), `remote.xml` (Pull-Parser-Hilfen, Multistatus), `remote.dav` (DavClient, Anfragen, Antworten), `remote.login` (Login Flow v2, status.php, App-Passwort, Wipe), `remote.github`, `remote.place` (Nominatim-Client, Kachel-`Call.Factory`, Hosts der Karte, TE-03), später `remote.sharing` (Stufe 2) |
| `:store` | `store` (Fabrik `createDatabase(driver)`), `src/main/sqldelight/de/lulurobb/nckalender/store/db/*.sq`. Spalten nur als `TEXT`/`INTEGER`, keine Adapter auf `:model`-Typen (`:store` kennt `:model` nicht); die Abbildung auf Enums macht `:core` |
| `:core` | `core.time`, `core.settings`, `core.account`, `core.store` (LocalStore), `core.occurrence`, `core.sync`, `core.event`, `core.importing`, `core.reminder`, `core.update`, `core.calendar`, `core.place` (`PlaceLookup`, `RequestSpacer`, `ShortAddress`, TE-03) |
| `:viewlogic` | `viewlogic.period`, `viewlogic.grid` (Geometrie, Spuren, Ganztagsleiste), `viewlogic.month`, `viewlogic.agenda`, `viewlogic.gesture`, `viewlogic.color` |
| `:platform` | `platform` (NcPlatform), `platform.db`, `platform.keystore`, `platform.settings`, `platform.net`, `platform.sync`, `platform.reminder`, `platform.notification`, `platform.update`, `platform.system` (Akzent, Berechtigungen, Tagesmodus), `platform.login` (Custom Tabs), `platform.place` (`MapSupport`, `DeviceLocation`, TE-03) |
| `:app` | `state/` (AppController, AppViewModel, AppPlatform, NcPlatformAdapter, AppRoute, BackDispatch, AppMessages, Mapping), `ui/theme`, `ui/components`, `ui/icons`, `ui/common`, `ui/setup`, `ui/calendar` (mit `week/`, `month/`, `day/`, `drawer/`), `ui/detail`, `ui/form` (mit `recurrence/`), `ui/conflict`, `ui/importing`, `ui/settings`, `ui/licenses`, `ui/search` (leerer Tab), `ui/map` (`LocationPickerModel`, `LocationPickerScreen`, `LocationPickerRoute`, `MapLibreMap`, TE-03); `src/debug/.../ui/gallery` |

### 3.4 Erweiterbarkeit ohne Umbau (Abschnitt 16)

- **Aufgaben (AU-01):** Tabelle `calendar_object` speichert jedes Objekt mit Komponententyp und Rohtext, der Sync ist komponentenneutral (alle Objekte einer Sammlung). Für Aufgaben kommt eine Indextabelle `task` (fällig, erledigt, Priorität) neben `occurrence` dazu und reine Aufgabenkalender werden in den Sync aufgenommen (ein Schalter `SyncScope` in `:core`). Der Textbaum in `:ical` ist nicht an VEVENT gebunden, `SeriesEditor` arbeitet auf beliebigen wiederholbaren Komponenten.
- **Anhänge (AH-01):** `ATTACH`-Zeilen bleiben im Rohtext erhalten. Große Objekte (über 1 MB) liegen als Datei (5.2), damit eingebettete Anhänge die Datenbank nicht sprengen.
- **Tablet und Querformat (TA-01):** Ansichten bekommen ihre Maße aus `viewlogic`-Geometrie mit übergebener Breite, nicht aus festen Annahmen. Bildschirme sind zustandslose `Screen`-Funktionen und lassen sich später in zweispaltigen Layouts zusammensetzen.

### 3.5 Domänentypen in `:model` (verbindlich, AP-01)

`:model` enthält alle Typen, die zwischen `:core`/`:platform` und `:app` fließen, mit vollständigen Feldern. So kann `AppPlatform` (9.1) in AP-06 nur mit `:model`-Typen entstehen. Typen, die nur innerhalb eines Moduls gebraucht werden (z. B. `DavClient`-Ergebnisse, Gesten-Zustände, UI-Zustände wie `CalendarMode`), liegen in ihrem Modul. Nach AP-01 ändert `:model` nur ein Paket, das allein läuft (13.1); Ergänzungen werden im Bericht genannt.

```kotlin
// ---- package de.lulurobb.nckalender.model (Ids.kt, Calendar.kt, Occurrence.kt) ----
@JvmInline value class CalendarId(val value: Long)
@JvmInline value class ObjectId(val value: Long)

enum class ComponentType { VEVENT, VTODO, VJOURNAL, OTHER }
/** Subscriptions are shown from stage 2 on (FR-04). */
enum class CalendarKind { OWN, SHARED, SUBSCRIPTION }
/** How a SHARED calendar reached the user. UNKNOWN until the server shows a reliable signal (KA-07, 14.1 Nr. 1); NONE for own calendars. */
enum class ShareKind { NONE, UNKNOWN, USER, GROUP }

/** Derived from DAV:current-user-privilege-set, never from names (TE-14). */
data class CalendarRights(val canCreate: Boolean, val canModify: Boolean, val canDelete: Boolean) {
    val readOnly: Boolean get() = !canCreate && !canModify && !canDelete
}

data class CalendarInfo(
    val id: CalendarId,
    val displayName: String,
    val color: Int,              // effective ARGB: serverColor ?: palette color (since 2026-12-09 always the server colour, 15.4)
    val serverColor: Int?,
    // colorOverride removed on 2026-12-09: the calendar colour is always the server colour (KA-03, 15.4)
    val kind: CalendarKind,
    val shareKind: ShareKind,    // KA-07
    val ownerName: String?,
    val rights: CalendarRights,
    val components: Set<ComponentType>,
    val hidden: Boolean,         // KA-02, this device only
    val order: Int,
    val isServerDefault: Boolean, // TE-15
)

/** One occurrence: the object plus the RECURRENCE-ID value in the master's DTSTART form ("" for single events). */
data class OccurrenceRef(val objectId: ObjectId, val recurrenceKey: String)

sealed interface EventTime {
    /** [endInclusive] is the last day shown (DTEND minus one day); DTEND <= DTSTART counts as one day, so endInclusive >= start. */
    data class AllDay(val start: LocalDate, val endInclusive: LocalDate) : EventTime
    /** [zoneId] null = floating time (no TZID in the source). */
    data class Timed(val start: Instant, val end: Instant, val zoneId: String?) : EventTime
}

data class Occurrence(
    val ref: OccurrenceRef,
    val calendarId: CalendarId,
    val title: String,
    val location: String?,
    val time: EventTime,
    val color: Int,
    val isRecurring: Boolean,
    val readOnly: Boolean,       // no edit, no gestures: calendar rights (TE-14) or invitation (14.1 Nr. 7)
    val hasConflict: Boolean,
)

// ---- package ...model.event (Reminder.kt, Recurrence.kt, EventFields.kt, Change.kt) ----
sealed interface ReminderSpec {
    data class BeforeStart(val minutes: Int) : ReminderSpec               // 0 = at start (ES-05)
    data class AllDayAt(val daysBefore: Int, val time: LocalTime) : ReminderSpec // ES-06, local time
    data class Absolute(val at: Instant) : ReminderSpec
    /** A VALARM the form cannot edit, kept unchanged. [key] = alarm key (6.9). [visible] = DISPLAY/AUDIO alarm shown
     *  as a removable chip ("Benutzerdefinierte Erinnerung"); false = kept silently (EMAIL and others, 14.1 Nr. 11). */
    data class Kept(val key: String, val visible: Boolean) : ReminderSpec
}

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }
sealed interface MonthlyMode {
    data object ByMonthDay : MonthlyMode
    /** [nth] 1..5, or -1 for the last. */
    data class ByNthWeekday(val nth: Int, val day: DayOfWeek) : MonthlyMode
}
sealed interface RecurrenceEnd {
    data object Never : RecurrenceEnd
    data class Until(val date: LocalDate) : RecurrenceEnd   // last day with an occurrence, inclusive
    data class Count(val n: Int) : RecurrenceEnd
}
data class RecurrenceSpec(
    val frequency: Frequency,
    val interval: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),               // WEEKLY only; empty = weekday of the start
    val monthlyMode: MonthlyMode = MonthlyMode.ByMonthDay,   // MONTHLY only
    val end: RecurrenceEnd = RecurrenceEnd.Never,
)
sealed interface RecurrenceInfo {
    data object None : RecurrenceInfo
    data class Representable(val spec: RecurrenceSpec) : RecurrenceInfo
    data class Custom(val rule: String) : RecurrenceInfo      // raw RRULE value, untouched (WH-07)
}
sealed interface RecurrenceChoice {
    data object Unchanged : RecurrenceChoice
    data object None : RecurrenceChoice
    data class Set(val spec: RecurrenceSpec) : RecurrenceChoice
}
enum class SeriesScope { THIS, THIS_AND_FOLLOWING, ALL }

data class EventFields(
    val title: String,
    val time: EventTime,
    val calendarId: CalendarId,
    val description: String?,
    val location: String?,
    val reminders: List<ReminderSpec>,
    val recurrence: RecurrenceChoice,
)

data class EventDetail(
    val ref: OccurrenceRef,
    val calendarId: CalendarId,
    val title: String,
    val time: EventTime,
    val description: String?,
    val location: String?,
    val reminders: List<ReminderSpec>,
    val recurrence: RecurrenceInfo,
    val canEdit: Boolean,        // calendar canModify and not an invitation (TE-08, TE-14, 14.1 Nr. 7)
    val canDelete: Boolean,      // calendar canDelete and not an invitation
    val isInvitation: Boolean,   // attendee, not organizer (14.1 Nr. 7)
    val hasConflict: Boolean,
    val uploadRejected: Boolean, // server rejected the upload of this object (M6, 14.1 Nr. 4)
)

/** Both versions of a conflict (SY-08). [mine] null = own change was a deletion; [server] null = deleted on the server. */
data class ConflictView(val objectId: ObjectId, val mine: EventDetail?, val server: EventDetail?)
enum class ConflictChoice { KEEP_MINE, TAKE_SERVER }   // for DELETED_ON_SERVER: keep own version / accept deletion

@JvmInline value class UndoToken(val id: Long)          // valid while the snackbar shows (14.1 Nr. 6)
enum class ChangeRejection { READ_ONLY, NOT_FOUND, END_BEFORE_START, SCOPE_NOT_ALLOWED }
sealed interface ChangeResult {
    data class Saved(val undo: UndoToken?) : ChangeResult
    data class Rejected(val reason: ChangeRejection) : ChangeResult
}

// ---- package ...model.importing (Import.kt) ----
enum class ImportProblem { NO_EVENTS, UNREADABLE, TOO_LARGE }
sealed interface ImportTarget {
    data object New : ImportTarget
    data class Update(val objectId: ObjectId, val calendarId: CalendarId) : ImportTarget  // IM-04, 14.1 Nr. 8
}
data class ImportItem(val index: Int, val title: String, val time: EventTime, val location: String?, val target: ImportTarget)
data class ImportPreview(
    val sessionId: Long,         // parsed file kept in :core until commit or cancel
    val fileName: String?,
    val items: List<ImportItem>, // targets resolved for the calendar passed to the preview
    val skippedTasks: Int,
    val problem: ImportProblem?,
)
data class ImportResult(val created: Int, val updated: Int)

// ---- package ...model.sync (Sync.kt) ----
enum class SyncTrigger { APP_START, LOCAL_CHANGE, PERIODIC, MANUAL, NETWORK, SETUP }
/** Run-level failure classes (SY-07, KO-04). Exception texts are never shown or stored (SE-02). */
enum class SyncProblem { AUTH_INVALID, CERTIFICATE, FORBIDDEN, CALENDAR_GONE, SERVER_ERROR, THROTTLED, STORAGE_FULL, PROTOCOL }
enum class SyncOutcome { SUCCESS, PARTIAL, OFFLINE, AUTH_INVALID, FAILED, NO_ACCOUNT }

/** What the UI observes about the sync (SY-09, SY-10). */
data class SyncOverview(
    val running: Boolean,
    val offline: Boolean,
    val pendingCount: Int,
    val conflictCount: Int,
    val rejectedCount: Int,      // objects in state REJECTED (M6)
    val authInvalid: Boolean,
    val problem: SyncProblem?,
    val lastSuccessAt: Instant?,
    val oldestPendingAt: Instant?,
    val lastUploadFailed: Boolean,
)

/** Result of one run. [id] grows by one per run (KeyPass pattern). */
data class SyncReport(
    val id: Long,
    val trigger: SyncTrigger,
    val finishedAt: Instant,
    val outcome: SyncOutcome,
    val problem: SyncProblem?,
    val uploaded: Int,
    val downloaded: Int,
    val newConflicts: Int,
    val newRejected: Int,
)

/** One-time messages (SY-07, 14.1 Nr. 4). A remote wipe is not a notice (the database is gone), see AppSettings.wipeNoticePending. */
enum class NoticeKind { CALENDAR_GONE, WRITE_REVOKED, OBJECT_REJECTED }
data class Notice(
    val id: Long,
    val kind: NoticeKind,
    val calendarName: String?,
    val eventTitle: String?,     // OBJECT_REJECTED
    val count: Int,              // dropped or rejected changes
    val createdAt: Instant,
    val snackbarShown: Boolean,
    val acknowledged: Boolean,   // listed in the sync details until acknowledged
)

// ---- package ...model.settings (Settings.kt) ----
enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class WeekStart { MONDAY, SATURDAY, SUNDAY }
enum class SyncInterval { MIN_15, HOUR_1, MANUAL }
enum class DefaultTimedReminder { NONE, AT_START, MINUTES_5, MINUTES_10, MINUTES_15, MINUTES_30, HOUR_1, DAY_1 }
enum class DefaultAllDayReminder { NONE, SAME_DAY_9, DAY_BEFORE_9, DAY_BEFORE_18 }
/** Persisted main view (AN-06); the day view is stored as MONTH. The UI state with the day view is CalendarMode in :app. */
enum class CalendarView { WORK_WEEK, WEEK, MONTH }
data class AppSettings(
    val weekStart: WeekStart = WeekStart.MONDAY,                                         // ES-02
    val showWeekNumbers: Boolean = true,                                                 // ES-03
    val defaultDurationMinutes: Int = 60,                                                // ES-04: 15, 30, 45, 60, 90, 120
    val defaultTimedReminder: DefaultTimedReminder = DefaultTimedReminder.MINUTES_15,     // ES-05
    val defaultAllDayReminder: DefaultAllDayReminder = DefaultAllDayReminder.DAY_BEFORE_18, // ES-06
    val themeMode: ThemeMode = ThemeMode.SYSTEM,                                         // DA-02
    val syncInterval: SyncInterval = SyncInterval.HOUR_1,                                // SY-06
    val lastView: CalendarView = CalendarView.WORK_WEEK,                                 // AN-06
    val hourHeightDp: Int = 60,                                                          // AN-08, 14..160
    // draftHintDone (GE-02) removed on 2026-12-09: the hint "Tippen zum Anlegen" is no longer shown
    val lastUpdateCheckAt: Long? = null,                                                 // UP-01, epoch ms
    val wipeNoticePending: Boolean = false,                                              // remote wipe happened (7.2)
)

// ---- package ...model.account (Account.kt) ----
enum class AccountState { ACTIVE, AUTH_INVALID }
data class AccountView(val server: String, val loginName: String, val displayName: String?, val state: AccountState)
enum class SetupError {
    EMPTY_ADDRESS, HTTPS_REQUIRED, INVALID_ADDRESS, UNREACHABLE, CERTIFICATE, NOT_NEXTCLOUD,
    MAINTENANCE, SERVER_ERROR, UNEXPECTED_RESPONSE, EXPIRED, OTHER_ACCOUNT,
}
sealed interface SetupView {
    data class EnterServer(val prefill: String, val error: SetupError?, val relogin: Boolean) : SetupView
    data object CheckingServer : SetupView
    data class WaitingForBrowser(val loginUrl: String, val expiresAt: Instant, val relogin: Boolean) : SetupView
    data object Discovering : SetupView
    data object Done : SetupView
}

// ---- package ...model.system (Permissions.kt) ----
data class PermissionState(val notificationsAllowed: Boolean, val exactAlarmsAllowed: Boolean)   // ER-07

// ---- package ...model.update (Update.kt) ----
enum class UpdateFailure { OFFLINE, NO_RELEASE, NO_APK, DOWNLOAD, NOT_NEWER, WRONG_PACKAGE, SIGNATURE_MISMATCH, INSTALL_FAILED, CANCELLED }
sealed interface UpdateState {
    data object NotConfigured : UpdateState
    data class Idle(val lastCheckAt: Instant?) : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Instant) : UpdateState
    data class Available(val version: String, val sizeBytes: Long?) : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState
    data class NeedsInstallPermission(val version: String) : UpdateState   // UP-03
    data class Installing(val version: String) : UpdateState
    data class Failed(val reason: UpdateFailure) : UpdateState              // UP-05
}
```

Abweichungen vom ersten Stand aus AP-01 (Phase 2 gleicht den Code an): `ShareKind` und `CalendarInfo.shareKind` neu; Regel für `EventTime.AllDay` bei DTEND <= DTSTART; `ReminderSpec.Kept` mit `visible`; `EventDetail` mit `canEdit`, `canDelete`, `isInvitation`, `uploadRejected` statt `readOnly`; neu `ConflictChoice`, `UndoToken`, `ChangeRejection`, `ChangeResult`, Paket `model.importing`, `SyncOutcome`; `SyncOverview` mit `rejectedCount` und `lastUploadFailed`; `SyncReport` mit `outcome`, `uploaded`, `downloaded`, `newConflicts`, `newRejected`; `NoticeKind` = `CALENDAR_GONE`, `WRITE_REVOKED`, `OBJECT_REJECTED` (ohne `CHANGES_REJECTED`, `REMOTE_WIPE`); `Notice` mit `eventTitle`, `snackbarShown`, `acknowledged`; `AppSettings.wipeNoticePending`; `SetupError`, `SetupView` (in `model.account`), `PermissionState` (`model.system`), `UpdateState`, `UpdateFailure` (`model.update`).

---

## 4. Bibliotheken

Geprüft am 09.12.2026 über die Maven-Metadaten (`maven-metadata.xml`), POM- und Gradle-Moduldateien bei Maven Central (`repo1.maven.org`) und Google Maven (`dl.google.com/android/maven2`). "Geprüft" heißt: Version existiert, Lizenzangabe im POM gelesen, direkte Abhängigkeiten gelesen. Apache-2.0, BSD und MIT sind mit GPLv3 vereinbar (allgemein bekannte Einstufung der FSF; die FSF-Lizenzliste war am 09.12.2026 nicht abrufbar, HTTP 429, deshalb nicht erneut nachgelesen).

### 4.1 In der App enthalten (Laufzeit)

| Koordinaten | Version | Zweck | Lizenz | GPLv3 | Wichtige transitive Abhängigkeiten (Lizenz) | Quelle | Stand |
|---|---|---|---|---|---|---|---|
| `androidx.compose:compose-bom` (ui, foundation, material3, ui-tooling-preview) | 2026.09.00 (Compose 1.12.1, Material3 1.4.0) | Oberfläche | Apache-2.0 | ja | weitere `androidx.*` (Apache-2.0) | Google Maven | geprüft (BOM-POM, Lizenz von ui 1.12.1 und material3 1.4.0, `minCompileSdk=37` aus der AAR) |
| `androidx.activity:activity-compose` | 1.13.0 | Activity, BackHandler, Ergebnis-APIs | Apache-2.0 | ja | lifecycle 2.9.4, navigationevent 1.0.0, core-ktx 1.18.0 (Apache-2.0) | Google Maven | geprüft |
| `dev.chrisbanes.haze:haze`, `haze-blur` | 2.2.0 | Hintergrund-Unschärfe der Leisten (DA-01) | Apache-2.0 | ja | `org.jetbrains.compose.ui`/`animation` 1.12.2 und `org.jetbrains.androidx.lifecycle` 2.11.0 (JetBrains, Apache-2.0, verweisen auf AndroidX 1.12.1), `haze-utils`, core-ktx 1.19.1, collection 1.7.0 | Maven Central | geprüft |
| `androidx.browser:browser` | 1.10.0 | Custom Tab für Login Flow v2 | Apache-2.0 | ja | core, annotation, concurrent-futures, `com.google.guava:listenablefuture` 1.0 (Apache-2.0) | Google Maven | geprüft |
| `androidx.glance:glance-appwidget` | 1.2.0 | Startbildschirm-Widgets (WI-01 bis WI-04) | Apache-2.0 | ja | glance, datastore-preferences, work-runtime-ktx, compose-runtime, core-remoteviews (alle `androidx.*`, Apache-2.0) | Google Maven | geprüft am 09.12.2026 (Maven-Metadaten, `.module` und POM; Lizenz im POM gelesen; 1.3.0 nur alpha). Abdeckung in `third_party.tsv` durch `androidx.*:*` |
| `androidx.work:work-runtime` | 2.12.0 | Hintergrund-Sync, Neuplanung | Apache-2.0 | ja | room-runtime 2.7.0 (intern in WorkManager), tracing, jspecify 1.0.0 (Apache-2.0) | Google Maven | geprüft |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core`, `-android` | 1.11.0 | Nebenläufigkeit, Flows | Apache-2.0 | ja | kotlin-stdlib | Maven Central | geprüft |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.13.0 | JSON lesen (Login Flow, `status.php`, OCS, GitHub), nur `JsonElement`-API | Apache-2.0 | ja | serialization-core (Apache-2.0) | Maven Central | geprüft (gebaut mit Kotlin 2.4.10) |
| `com.squareup.okhttp3:okhttp` | 5.5.1 | HTTP/TLS | Apache-2.0; enthält die **Public Suffix List** als Datendatei (`assets/PublicSuffixDatabase.list` in der Android-AAR, `okhttp3/internal/publicsuffix/` im JVM-JAR), Lizenz **MPL-2.0** | ja (MPL-2.0 erlaubt die Verbindung mit GPLv3 über die "Secondary License"-Klausel; die Liste trägt keinen Ausschluss-Hinweis) | okio 3.18.x (Apache-2.0); Android-Variante zusätzlich `androidx.startup:startup-runtime` 1.2.0 und annotation (Apache-2.0) | Maven Central | geprüft (Gradle-Modul mit Varianten `okhttp-jvm`/`okhttp-android`) |
| `app.cash.sqldelight:runtime`, `coroutines-extensions` | 2.4.1 | Datenbankzugriff, Flows | Apache-2.0 | ja | kotlin-stdlib, coroutines | Maven Central | geprüft |
| `app.cash.sqldelight:android-driver` | 2.4.1 | SQLite-Treiber auf Android | Apache-2.0 | ja | `androidx.sqlite:sqlite`, `sqlite-framework` 2.7.1 (Apache-2.0, Google Maven) | Maven Central | geprüft |
| `org.dmfs:lib-recur` | 0.17.1 (07.04.2024, neueste) | RRULE-Entfaltung | Apache-2.0 | ja | `org.dmfs:rfc5545-datetime` 0.3, `org.dmfs:jems2` 2.23.1 (beide Apache-2.0, POM geprüft). JAR-Größen 165 KB, 33 KB, 143 KB | Maven Central | geprüft |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.4.21 | Kotlin | Apache-2.0 | ja | `org.jetbrains:annotations` (Apache-2.0) | Maven Central | geprüft |
| `org.maplibre.gl:android-sdk-opengl` | 13.8.0 | Karte im Formular (TE-03), OpenGL-Variante, Native-Code für `arm64-v8a` | BSD-2-Clause (`LicenseRef-MapLibre-Native`, enthält Texte der gebündelten Teile) | ja | `maplibre-android-gestures` 0.0.4 (BSD-2-Clause, `LicenseRef-MapLibre-Gestures`), `android-sdk-geojson` und `android-sdk-turf` 6.0.1 (maplibre-java, Apache-2.0), `com.jakewharton.timber:timber` 5.0.1 (Apache-2.0), `com.google.code.gson:gson` 2.10.1 (Apache-2.0) | Maven Central | eingebaut am 10.12.2026, Lizenzen in `third_party.tsv` und `assets/licenses/LicenseRef-MapLibre-*.txt`; Versionen der Abhängigkeiten aus dem Gradle-Zwischenspeicher gelesen |

Ergebnis: Alle Laufzeit-Bibliotheken stehen unter Apache-2.0, dazu die in OkHttp enthaltene Public Suffix List unter MPL-2.0 (geprüft: Datei in der AAR, Lizenzkopf der Quelldatei auf publicsuffix.org). Seit dem 10.12.2026 kommt MapLibre Native unter BSD-2-Clause hinzu (mit eigenen Lizenztexten, 10.5). Die Lizenzseite braucht neben der GPLv3 der App den Apache-2.0- und den MPL-2.0-Text sowie die beiden `LicenseRef`-Texte von MapLibre (Abschnitt 10.5).

Haze zieht die JetBrains-Artefakte `org.jetbrains.compose.ui:ui-android` 1.12.2 usw. Geprüft: Die AAR ist eine 6-KB-Hülle ohne Klassen, die auf `androidx.compose.ui:ui` 1.12.1 verweist; doppelte Klassen sind daher nicht zu erwarten. AP-01 prüft das trotzdem einmal mit `:app:checkDebugDuplicateClasses`.

### 4.2 Nur beim Bauen oder Testen (nicht in der APK)

| Koordinaten | Version | Zweck | Lizenz | Quelle | Stand |
|---|---|---|---|---|---|
| `com.android.tools.build:gradle` (AGP) | 9.5.3 | Android-Build | Apache-2.0 | Google Maven | geprüft (Version, Kompatibilität) |
| Kotlin-Gradle-Plugin, Compose-Compiler-Plugin | 2.4.21 | Übersetzen | Apache-2.0 | Maven Central | geprüft (Marker) |
| `app.cash.sqldelight` Gradle-Plugin, `sqlite-3-30-dialect` | 2.4.1 | Code aus `.sq`-Dateien | Apache-2.0 (Build-Klassenpfad enthält u. a. `org.jgrapht:jgrapht-core` 1.5.3, LGPL-2.1/EPL-2.0, wird nicht ausgeliefert) | Maven Central | geprüft |
| `org.junit:junit-bom`, `junit-jupiter`, `junit-platform-launcher` | 6.1.3 | JVM-Tests | EPL-2.0 (nur Test, nicht ausgeliefert) | Maven Central | geprüft |
| `org.jetbrains.kotlin:kotlin-test`, `kotlinx-coroutines-test` | 2.4.21, 1.11.0 | Assertions, Test-Dispatcher | Apache-2.0 | Maven Central | geprüft |
| `com.squareup.okhttp3:mockwebserver3` | 5.5.1 | HTTP-Mocks | Apache-2.0 | Maven Central | geprüft (hängt nur an okhttp-jvm und stdlib) |
| `app.cash.sqldelight:sqlite-driver` | 2.4.1 | SQLite auf der JVM (Tests) | Apache-2.0; bringt `org.xerial:sqlite-jdbc` 3.53.4.0 (Apache-2.0) | Maven Central | geprüft; dass sqlite-jdbc native Bibliotheken für Windows x64 enthält, ist **nicht geprüft** (bekannt, nicht nachgelesen) |
| `com.squareup.okhttp3:okhttp-tls` | 5.5.1 (wie OkHttp) | Wegwerf-TLS-Zertifikat im Speicher für Tests des Netzwerkmoduls (nichts wird auf die Platte geschrieben, kein Schlüssel) | Apache-2.0 (nur Test, nicht ausgeliefert) | Maven Central | im Versionskatalog eingetragen |
| `net.sf.kxml:kxml2` | 2.3.0 | `XmlPullParser` für JVM-Tests | POM: "BSD style" und "Public Domain" | Maven Central | geprüft |
| `com.ibm.icu:icu4j` | 79.1 | Windows-Zonennamen in JVM-Tests (gleiche API wie `android.icu`) | Unicode-3.0 (nur Test) | Maven Central | geprüft (neueste, keine Abhängigkeiten, etwa 15 MB) |
| `androidx.test:runner` 1.7.0, `androidx.test.ext:junit` 1.3.0, `junit:junit` 4.13.2, `ui-test-junit4` | wie KeyPass | Gerätetests (lokal) | Apache-2.0 bzw. EPL-1.0 | Google Maven / Maven Central | Versionen aus KeyPass übernommen, nicht neu geprüft |

### 4.3 Bewusst nicht verwendet

| Kandidat | Grund |
|---|---|
| ical4j 4.5.0 | Abschnitt 6.1: Neu-Serialisierung statt zeilengenauer Änderung, vier Pflicht-Abhängigkeiten, Android-Zeitzonenfehler erst in 4.4.0 behoben |
| biweekly 0.6.8 | seit 01/2024 ruhig, `java.util.Date`, keine Windows-Zonen |
| Room 2.8.5 mit KSP | DAO-Tests bräuchten Robolectric oder ein Gerät, zusätzliches Plugin |
| AboutLibraries (Plugin) | Plugin nur im Gradle Plugin Portal (geprüft: 404 bei Maven Central, 303 beim Portal) |
| Hilt, Koin | KeyPass verdrahtet von Hand, reicht hier ebenso |
| Navigation Compose | KeyPass leitet die Route aus dem Zustand ab |
| DataStore, `security-crypto` | `SharedPreferences` reicht (wie KeyPass); `EncryptedSharedPreferences` ist abgekündigt |
| Glance (zunächst) | Widgets waren Stufe 2; seit S2-4 verwendet die App Glance 1.2.0 (Abschnitt 4.1) |
| Robolectric, Mockito, MockK, Turbine | Fakes statt Mocks (KeyPass-Stil), `kotlinx-coroutines-test` reicht für Flows |
| OkHttp `logging-interceptor` | SE-02 |
| Google Play Services Location (`play-services-location`) | Karte und Standort ohne Google-Dienste (Entscheidung 10.12.2026): Standort über den `LocationManager` |
| Google Maps SDK | Entscheidung für das OpenStreetMap-Umfeld, braucht Schlüssel und Konto |

---

## 5. Datenmodell und Datenbank

### 5.1 Grundsätze

- Eine SQLite-Datenbank **pro Konto** (Slot, 16.2: `nckalender_a<k>.db`, bis zur Version mit einem Konto `nckalender.db`), Schema in `:store` (`src/main/sqldelight/de/lulurobb/nckalender/store/db/`). Fremdschlüssel eingeschaltet (`PRAGMA foreign_keys=ON` je Verbindung: Android über `AndroidSqliteDriver.Callback.onConfigure`, JDBC über die Eigenschaft `foreign_keys=true`), WAL-Modus auf Android.
- Zeiten als `INTEGER` Millisekunden seit Epoche (UTC), Tage als Epoch-Day (`LocalDate.toEpochDay()`).
- Der Rohtext eines Objekts ist die Wahrheit. Alle anderen Spalten sind daraus abgeleitet und jederzeit neu berechenbar.
- Kontobezogene lokale Einstellungen (ausgeblendet, zuletzt benutzter Kalender; eine eigene Geräte-Farbe gibt es seit 09.12.2026 nicht mehr) liegen in der Datenbank. Abmelden löscht die Datei (KO-06).

### 5.2 Tabellen

```sql
-- KO-01: exactly one account row per database file (one database per account, see section 16).
CREATE TABLE account (
  id INTEGER NOT NULL PRIMARY KEY CHECK (id = 1),
  server_url TEXT NOT NULL,              -- validated https base URL after status.php redirects (7.2), may contain a sub path
  login_name TEXT NOT NULL,              -- Basic auth user from Login Flow v2 (loginName)
  user_id TEXT NOT NULL,                 -- from current-user-principal, never built from loginName
  display_name TEXT,
  principal_href TEXT NOT NULL,
  calendar_home_href TEXT NOT NULL,
  user_addresses TEXT NOT NULL DEFAULT '', -- calendar-user-address-set (mailto:), one per line, lower case (m2)
  default_calendar_href TEXT,            -- schedule-default-calendar-URL (TE-15)
  last_used_calendar_href TEXT,          -- TE-15
  server_version TEXT,                   -- from status.php
  state TEXT NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | AUTH_INVALID (KO-04)
  created_at INTEGER NOT NULL
);

CREATE TABLE calendar (
  id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
  href TEXT NOT NULL UNIQUE,             -- collection path, normalized (HrefNormalizer, 7.1)
  display_name TEXT NOT NULL,
  server_color INTEGER,                  -- ARGB from calendar-color (#RRGGBB or #RRGGBBAA, alpha ignored)
  color_override INTEGER,                -- KA-03, legacy: unused since 2026-12-09 (always the server colour), never read; stays because the schema is frozen
  sort_order INTEGER NOT NULL DEFAULT 0,
  kind TEXT NOT NULL,                    -- OWN | SHARED | SUBSCRIPTION
  share_kind TEXT NOT NULL DEFAULT 'NONE', -- NONE | UNKNOWN | USER | GROUP (KA-07, 14.1 Nr. 1)
  owner_display_name TEXT,
  can_create INTEGER NOT NULL,
  can_modify INTEGER NOT NULL,
  can_delete INTEGER NOT NULL,
  components TEXT NOT NULL,              -- "VEVENT,VTODO", empty = all allowed (RFC 4791)
  hidden INTEGER NOT NULL DEFAULT 0,     -- KA-02, this device only
  sync_enabled INTEGER NOT NULL DEFAULT 1, -- 0 for task-only lists and subscriptions in the MVP
  ctag TEXT,
  sync_token TEXT,                       -- stored and sent unchanged
  supports_sync_collection INTEGER NOT NULL DEFAULT 1,
  force_full_sync INTEGER NOT NULL DEFAULT 0,
  missing_count INTEGER NOT NULL DEFAULT 0, -- consecutive plausible listings without this calendar (M7)
  last_full_sync_at INTEGER,
  last_synced_at INTEGER
);

CREATE TABLE calendar_object (
  id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
  calendar_id INTEGER NOT NULL REFERENCES calendar(id) ON DELETE CASCADE,
  href TEXT NOT NULL,                    -- normalized server path; new objects: "<calendar href><uuid>.ics", chosen locally
  uid TEXT NOT NULL,
  component TEXT NOT NULL,               -- VEVENT | VTODO | VJOURNAL | OTHER (main component)
  etag TEXT,                             -- last known server ETag exactly as received; NULL = never confirmed by the server
  ics TEXT,                              -- current local content (raw iCalendar); never selected in list queries
  ics_file TEXT,                         -- set instead of ics for objects over 1 MB (file in noBackupFilesDir)
  state TEXT NOT NULL DEFAULT 'CLEAN',   -- CLEAN | PENDING | CONFLICT | REJECTED (5.5)
  deleted INTEGER NOT NULL DEFAULT 0,    -- tombstone: deleted locally, server delete pending; hidden in the UI
  ever_sent INTEGER NOT NULL DEFAULT 0,  -- 1 as soon as a PUT was started (M4)
  local_version INTEGER NOT NULL DEFAULT 0, -- +1 per local edit, guards uploads against concurrent edits
  reject_status INTEGER,                 -- HTTP status of the final rejection (M6), no text
  summary TEXT,                          -- derived, for lists and later search (SU-01)
  location TEXT,
  description TEXT,
  is_recurring INTEGER NOT NULL DEFAULT 0,
  is_invitation INTEGER NOT NULL DEFAULT 0, -- ORGANIZER is someone else and an ATTENDEE is the user (14.1 Nr. 7)
  first_start_utc INTEGER,
  last_end_utc INTEGER,                  -- NULL = endless series
  suppress_scheduling INTEGER NOT NULL DEFAULT 0, -- imported invitations: send x-nc-scheduling: false
  updated_at INTEGER NOT NULL,
  UNIQUE (calendar_id, href)
);
CREATE INDEX calendar_object_uid ON calendar_object(uid);

-- Materialized occurrences of VEVENT objects (5.3).
CREATE TABLE occurrence (
  object_id INTEGER NOT NULL REFERENCES calendar_object(id) ON DELETE CASCADE,
  recurrence_key TEXT NOT NULL,          -- '' for single events, else RECURRENCE-ID value in DTSTART form
  calendar_id INTEGER NOT NULL,
  start_utc INTEGER NOT NULL,            -- all-day and floating: computed in expansion_window.zone_id
  end_utc INTEGER NOT NULL,              -- exclusive
  all_day INTEGER NOT NULL,
  start_day INTEGER NOT NULL,            -- epoch day of the first day shown
  end_day INTEGER NOT NULL,              -- epoch day of the last day shown (inclusive, >= start_day)
  zone_dependent INTEGER NOT NULL,       -- all-day or floating: recomputed after a zone change
  summary TEXT,                          -- only for overrides; NULL = take calendar_object.summary
  location TEXT,                         -- only for overrides; NULL = take calendar_object.location
  is_override INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (object_id, recurrence_key)
);
CREATE INDEX occurrence_start_end ON occurrence(start_utc, end_utc);   -- as built: composite instead of occurrence_start
CREATE INDEX occurrence_end ON occurrence(end_utc);

CREATE TABLE expansion_window (
  id INTEGER NOT NULL PRIMARY KEY CHECK (id = 1),
  from_utc INTEGER NOT NULL,
  to_utc INTEGER NOT NULL,
  zone_id TEXT NOT NULL                  -- device zone used for all-day and floating rows
);

-- SY-04: at most one waiting operation per object, ordered by seq.
CREATE TABLE pending_op (
  seq INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
  object_id INTEGER NOT NULL UNIQUE REFERENCES calendar_object(id) ON DELETE CASCADE,
  op TEXT NOT NULL,                      -- PUT | DELETE
  enqueued_at INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,   -- failed attempts with a transient error (M6)
  last_failure TEXT                      -- failure class only, never a message (SE-02)
);

-- SY-08
CREATE TABLE conflict (
  object_id INTEGER NOT NULL PRIMARY KEY REFERENCES calendar_object(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,                    -- MODIFIED_ON_SERVER | DELETED_ON_SERVER
  local_op TEXT NOT NULL,                -- PUT | DELETE (what was waiting)
  server_ics TEXT,                       -- NULL when deleted on the server
  server_ics_file TEXT,                  -- set instead of server_ics for very large server versions (like calendar_object.ics_file)
  server_etag TEXT,
  detected_at INTEGER NOT NULL
);

-- ER-01..ER-06: reminder instances for the expansion window, built for all calendars, hidden ones filtered in the queries.
CREATE TABLE reminder (
  object_id INTEGER NOT NULL REFERENCES calendar_object(id) ON DELETE CASCADE,
  recurrence_key TEXT NOT NULL,
  alarm_key TEXT NOT NULL,               -- hash of VALARM text + index of the VALARM in its component + repeat index (m7)
  trigger_utc INTEGER NOT NULL,
  occurrence_start_utc INTEGER NOT NULL,
  occurrence_end_utc INTEGER NOT NULL,
  planned_at INTEGER NOT NULL,           -- first time this row existed; kept when the row is rebuilt with the same trigger_utc, reset when trigger_utc changes (M3)
  PRIMARY KEY (object_id, recurrence_key, alarm_key)
);
CREATE INDEX reminder_trigger ON reminder(trigger_utc);

CREATE TABLE fired_reminder (
  fire_key TEXT NOT NULL PRIMARY KEY,    -- uid|recurrence_key|alarm_key|trigger_utc
  fired_at INTEGER NOT NULL              -- rows older than 14 days are pruned
);

CREATE TABLE sync_state (
  id INTEGER NOT NULL PRIMARY KEY CHECK (id = 1),
  last_success_at INTEGER,
  last_attempt_at INTEGER,
  offline INTEGER NOT NULL DEFAULT 0,
  last_upload_failed INTEGER NOT NULL DEFAULT 0,
  problem TEXT,                          -- SyncProblem or NULL
  problem_since INTEGER,
  last_principal_check_at INTEGER
);

-- One-time messages for the UI (SY-07, 14.1 Nr. 4).
CREATE TABLE notice (
  id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
  kind TEXT NOT NULL,                    -- CALENDAR_GONE | WRITE_REVOKED | OBJECT_REJECTED
  calendar_name TEXT,
  event_title TEXT,
  count INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  snackbar_shown INTEGER NOT NULL DEFAULT 0,
  acknowledged INTEGER NOT NULL DEFAULT 0
);
```

Migrationen: Version 1 ist das Schema oben. Jede spätere Änderung als `.sqm`-Datei mit `verifyMigrations` (SQLDelight prüft sie beim Bauen).

### 5.3 Vorberechnete Vorkommen statt Berechnung beim Anzeigen

| Kriterium | Berechnung beim Anzeigen | Vorberechnete Tabelle (gewählt) |
|---|---|---|
| Woche/Monat blättern (Abschnitt 16 Leistung) | alle Serien plus Ausnahmen laden, Text parsen, entfalten, je Seite | eine Bereichsabfrage über einen Index |
| Nächste Erinnerung (ER-03) | über alle Serien rechnen | `MIN(trigger_utc)` über einen Index |
| Speicher | keiner | geschätzt 20.000 Zeilen bei 3.000 Objekten und 100 Serien, wenige MB |
| Pflege | keine | nach jeder Änderung eines Objekts dessen Zeilen neu schreiben; nach Zeitzonenwechsel die zonenabhängigen Zeilen |
| Suche (SU-01, Stufe 2) | gleich | Suche läuft über `calendar_object`, Termine einer Serie ergeben sich aus `occurrence` |

Regeln:

1. Fenster: anfangs vom Monatsbeginn vor 12 Monaten bis 24 Monate nach dem aktuellen Monat. Beim App-Start und bei Datumswechsel wird das Ende nachgezogen.
2. Fragt die Oberfläche einen Bereich außerhalb an (weit geblättert), erweitert `OccurrenceMaterializer.ensureCovered(range)` das Fenster in Schritten von 12 Monaten, bevor die Abfrage läuft. Einzeltermine haben immer genau eine Zeile, unabhängig vom Fenster.
3. Endlose Serien werden bis zum Fensterende entfaltet. Riesige Serien werden mit `FastForwarded` (lib-recur) bis zum Fensterbeginn übersprungen, höchstens 5.000 Vorkommen je Objekt und Fenster (Schutz vor fehlerhaften Regeln).
4. Ganztägige und schwebende Zeilen werden in der Zone aus `expansion_window.zone_id` berechnet. Weicht die Gerätezone ab (Start, `ACTION_TIMEZONE_CHANGED`), werden alle Objekte mit `zone_dependent`-Zeilen neu entfaltet und danach die Erinnerungen neu geplant (ER-05).
5. Nur VEVENT-Objekte haben Zeilen. VTODO folgt später mit eigener Tabelle (3.4).
6. Ganztägig mit `DTEND <= DTSTART` gilt als ein Tag (`end_day = start_day`), damit `EventTime.AllDay.endInclusive` nie vor dem Beginn liegt.

**Stand der Umsetzung (AP-12 Teil 2 nach Review):** Die Fenstergrenzen liegen auf UTC-Monatsanfängen. Der berechnete Bereich ist auf heute minus 10 Jahre bis heute plus 10 Jahre begrenzt (die Ansichten reichen nicht weiter). `ensureCovered` erweitert in 12-Monats-Schritten, je Schritt eine Transaktion. Serien, die in einem Fenster die Obergrenze je Objekt erreichen (z. B. stündlich), bekommen die Markierung `occurrences_incomplete`; die Detailansicht soll darauf hinweisen.

### 5.4 Wichtige Abfragen

Listenabfragen nennen ihre Spalten ausdrücklich und lesen **nie** `ics` (Grenze des `CursorWindow` von etwa 2 MB je Zeile, M10). Der Rohtext wird nur einzeln über `objectContent(id)` gelesen (`ics` bzw. Datei aus `ics_file`).

```sql
-- Occurrences of visible calendars in [from, to) (week, month, day).
selectInRange:
SELECT o.object_id, o.recurrence_key, o.calendar_id, o.start_utc, o.end_utc, o.all_day, o.start_day, o.end_day,
       COALESCE(o.summary, obj.summary) AS title, COALESCE(o.location, obj.location) AS location,
       c.color_override, c.server_color, c.can_modify, obj.state, obj.is_recurring, obj.is_invitation
FROM occurrence o
JOIN calendar c ON c.id = o.calendar_id
JOIN calendar_object obj ON obj.id = o.object_id
WHERE o.start_utc < :to AND (o.end_utc > :from OR o.start_utc >= :from)
  AND c.hidden = 0 AND obj.deleted = 0
ORDER BY o.all_day DESC, o.start_utc, o.end_utc DESC;

-- SY-04 coalescing: replace the waiting operation of an object and move it to the end of the queue.
deleteOpOfObject: DELETE FROM pending_op WHERE object_id = :objectId;
insertOp: INSERT INTO pending_op(object_id, op, enqueued_at) VALUES (?, ?, ?);

nextOps:
SELECT p.seq, p.object_id, p.op, p.attempts, o.calendar_id, o.href, o.etag, o.uid, o.deleted, o.ever_sent,
       o.local_version, o.suppress_scheduling
FROM pending_op p JOIN calendar_object o ON o.id = p.object_id
WHERE o.state = 'PENDING'
ORDER BY p.seq;
pendingCount: SELECT COUNT(*) FROM pending_op p JOIN calendar_object o ON o.id = p.object_id WHERE o.state = 'PENDING';

-- IM-04
objectsByUid: SELECT id, calendar_id, href, etag, state, deleted FROM calendar_object WHERE uid = :uid;

-- ER-03 next alarm and ER-05/M3 catch-up; hidden calendars (ER-06) and tombstones are filtered here.
nextTrigger:
SELECT MIN(r.trigger_utc) FROM reminder r
JOIN calendar_object obj ON obj.id = r.object_id
JOIN calendar c ON c.id = obj.calendar_id
WHERE r.trigger_utc > :now AND c.hidden = 0 AND obj.deleted = 0
  AND (obj.uid || '|' || r.recurrence_key || '|' || r.alarm_key || '|' || r.trigger_utc)
      NOT IN (SELECT fire_key FROM fired_reminder);

selectDue:
SELECT r.object_id, r.recurrence_key, r.alarm_key, r.trigger_utc, r.occurrence_start_utc, r.occurrence_end_utc, obj.uid
FROM reminder r
JOIN calendar_object obj ON obj.id = r.object_id
JOIN calendar c ON c.id = obj.calendar_id
WHERE r.trigger_utc <= :now            -- due (the caller passes now + 30 s)
  AND r.planned_at <= r.trigger_utc    -- known before it was due: missed, not created late (M3)
  AND (r.occurrence_end_utc > :realNow  -- P8: only while the event has not ended ...
       OR r.trigger_utc >= :lateLimit)  -- ... except a trigger that just happened (as built, see below)
  AND c.hidden = 0 AND obj.deleted = 0
  AND (obj.uid || '|' || r.recurrence_key || '|' || r.alarm_key || '|' || r.trigger_utc)
      NOT IN (SELECT fire_key FROM fired_reminder);
```

**Stand der Umsetzung (5.2, 5.4, 8.2, AP-04 nach Review):**

- `selectDue` hat ein Spätlimit (`lateLimit = jetzt - Gnadenfrist`): Eine Erinnerung am oder nach dem Ende eines Termins ohne Dauer (oder `RELATED=END`) wird noch innerhalb der Gnadenfrist zugestellt, obwohl das Vorkommen schon vorbei ist.
- `planned_at` bleibt nur erhalten, wenn `trigger_utc` gleich bleibt; ändert sich der Auslösezeitpunkt (Termin verschoben), gilt die Zeile als neu und `planned_at` wird zurückgesetzt, damit ein bereits vergangener neuer Zeitpunkt nicht verspätet zugestellt wird.
- Beobachtete Zählabfragen (`pendingCount`, Konflikt- und Abweisungsanzahl, Konfliktliste) verbinden über `calendar_object` (und `calendar`), weil SQLDelight Fremdschlüssel-Kaskaden nicht verfolgt und Beobachter sonst nicht benachrichtigt werden.
- Schreibende Abfragen für Upload-Ergebnisse sind versionsgeschützt (`WHERE ... local_version = :localVersion AND state = 'PENDING'`): Hat der Nutzer das Objekt während des Hochladens geändert, wird das Ergebnis nicht blind übernommen.
- Zusammengesetzter Index `occurrence_start_end(start_utc, end_utc)` für `selectInRange`.
- Tabelle `conflict` hat `server_ics_file` für sehr große Serverfassungen (wie `calendar_object.ics_file`).
- Reparaturabfrage `selectPendingObjectsWithoutOp`: findet Objekte im Zustand `PENDING` ohne Zeile in `pending_op`; der Sync reiht sie neu ein.

Die UI beobachtet `selectInRange`, Kalenderliste, `pendingCount`, Konflikt- und Abweisungsanzahl, Notizen und `sync_state` als Flows (`asFlow().mapToList(dispatcher)`).

### 5.5 Zustände eines Objekts

| `state` | `deleted` | `pending_op` | Bedeutung |
|---|---|---|---|
| CLEAN | 0 | keine | entspricht dem Server (`etag` gesetzt) |
| PENDING | 0 | PUT | lokal neu (`etag` NULL) oder geändert, wartet auf Upload |
| PENDING | 1 | DELETE | Grabstein: lokal gelöscht, in der UI unsichtbar, wartet auf Löschen am Server |
| CONFLICT | 0 oder 1 | PUT/DELETE (blockiert) | Server und lokale Änderung weichen ab, Zeile in `conflict`, Upload wartet auf die Wahl des Nutzers (7.7) |
| REJECTED | 0 | PUT (blockiert) | Server lehnt den Upload endgültig ab (M6): lokale Fassung bleibt, gilt als nicht hochgeladen, Fehler in den Sync-Details, Rest läuft weiter (7.5, 14.1 Nr. 4) |

Ein Objekt mit `etag` NULL und `ever_sent = 0` (nie gesendet) verschwindet beim Löschen sofort samt Warteschlangen-Zeile. Mit `ever_sent = 1` wird es zum Grabstein mit `DELETE` (7.6), weil ein laufendes oder verlorenes `PUT` es schon auf dem Server angelegt haben kann (M4).

### 5.6 Tests ohne Gerät

- `:store` und `:core` testen gegen `JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })` plus `NcDatabase.Schema.create(driver)`. Gleiche `.sq`-Dateien wie auf Android.
- Der Dialekt 3.30 verhindert Syntax, die Android 13 (SQLite 3.32) nicht kann, schon beim Übersetzen (z. B. `RETURNING`, erst 3.35). Restrisiko: unterschiedliches Laufzeitverhalten zwischen sqlite-jdbc 3.53 und Android 3.32 (14.4). Ein Gerätetest in `:platform` (`androidTest`) öffnet die echte Datenbank einmal und führt die Kernabfragen aus (lokal auf dem eigenen AVD, AP-27).

### 5.7 Was nicht in der Datenbank liegt

| Daten | Ort |
|---|---|
| App-Passwort | AES-GCM-verschlüsselt mit Keystore-Schlüssel `nck_a<k>_credentials` (zweiter Platz `_b`), Datei `a<k>_credentials.bin` in `noBackupFilesDir`, je Konto (KO-03, 7.2, 16.2) |
| Laufender Login (Poll-Token, Endpunkt, Startzeit) | ebenso verschlüsselt, eigene Datei, nach Ende gelöscht |
| Geräte-Einstellungen (ES-02 bis ES-06, SY-06, DA-02, letzte Ansicht AN-06, Hinweis GE-02 gesehen, Stundenhöhe AN-08, letzte Update-Prüfung) | `SharedPreferences` `settings` |
| Objekte über 1 MB | Dateien `noBackupFilesDir/a<k>_objects/<id>.ics`, je Konto (16.2) |
| Konten-Verzeichnis (aktives Konto, Liste der Konten, Zustand eines laufenden Abmeldens) | `SharedPreferences` `nck_accounts`, ein JSON-Wert (16.3) |
| Heruntergeladene Update-APK | `cacheDir/updates/`, nach der Installation gelöscht |

---

## 6. iCalendar

### 6.1 Entscheidung: eigener Textbaum plus lib-recur

Die Empfehlung aus `prototyp-ergebnisse.md` 8 wird übernommen, nach eigener Abwägung:

| Kriterium | Eigener Textbaum + lib-recur | ical4j 4.5.0 |
|---|---|---|
| TE-13 (nichts geht verloren) | Unveränderte Zeilen werden Byte für Byte zurückgeschrieben, nur geänderte Eigenschaften neu erzeugt. Der Beweis ist ein einfacher Test: alle nicht berührten Zeilen identisch | Objektmodell, beim Schreiben wird alles neu serialisiert (Faltung, Parameter, Escaping). Treue müsste erst gezeigt werden, Validierung kann fremde, leicht fehlerhafte Daten ablehnen |
| WH-01 bis WH-07 | lib-recur kann alle RRULE-Teile einschließlich `BYSETPOS`, Ordnungszahlen, `RSCALE`; RDATE/EXDATE über `Merged`/`Difference`; Überschreibungen (`RECURRENCE-ID`) baut das Projekt selbst (wenig Code) | vollständig, aber 4.4.0 und 4.5.0 korrigieren noch Fehler in Wiederholung und Überschreibungen |
| TE-12 | `java.time`, Windows-Namen über Android-ICU, VTIMEZONE als Rückfall | eigene Registry, auf Android bis 4.4.0 fehlerhaft |
| Abhängigkeiten, Größe | 3 kleine JARs (zusammen etwa 340 KB), alle Apache-2.0 | 1,7 MB plus slf4j, commons-lang3, commons-codec, threeten-extra |
| Aufwand | Parser und Writer etwa 400 Zeilen, Werte etwa 400, Editor und Serien etwa 600, jeweils mit Tests | Parser gespart, Editor und Serienlogik bleiben trotzdem, zusätzlich Anpassung an die Neu-Serialisierung |
| Risiko | lib-recur ist 0.x und seit 04/2024 ruhig | aktiv gepflegt |

Gegenmaßnahmen: lib-recur nur hinter der eigenen Schnittstelle `RecurrenceExpander`; bei einem Fehler wird der Apache-2.0-Quelltext nach `:ical` übernommen (mit Lizenzhinweis). Scheitert lib-recur an einem Testfall, dient ical4j 4.5.0 als Ersatz **nur für die Entfaltung**, das Schreiben bleibt am Textbaum.

### 6.2 Textbaum (`ical.text`)

```kotlin
sealed interface IcsNode
class IcsComponent(val name: String, val children: MutableList<IcsNode>) : IcsNode
class IcsProperty(
    val name: String,                 // upper case
    val params: List<IcsParameter>,
    val value: String,                // raw value text, still escaped
    internal val rawLines: List<String>?, // original physical lines; null = new or changed
) : IcsNode
data class IcsParameter(val name: String, val values: List<String>)
class IcsDocument(val root: IcsComponent /* VCALENDAR */)

object IcsParser { fun parse(text: String): IcsDocument }   // IcsParseException only if no VCALENDAR at all
object IcsWriter { fun write(doc: IcsDocument): String }
```

Lesen:

1. UTF-8 dekodieren, BOM entfernen.
2. In physische Zeilen trennen (CRLF, LF oder CR). Eine Zeile, die mit Leerzeichen oder Tab beginnt, setzt die vorige fort (Entfalten: Zeilenumbruch und genau ein Leerzeichen entfernen). Die physischen Zeilen jeder logischen Zeile werden aufbewahrt.
3. Logische Zeile zerlegen: Name bis `;` oder `:`, Parameter `NAME=wert[,wert]` mit Anführungszeichen, Wert nach dem ersten `:` außerhalb von Anführungszeichen.
4. `BEGIN`/`END` bauen den Baum. Fehlendes `END` am Dateiende wird ergänzt, ein `END` ohne passendes `BEGIN` schließt bis zur passenden Komponente (tolerant, wie Server und andere Clients).
5. Unbekannte Eigenschaften und Komponenten bleiben unverändert im Baum.

Schreiben:

1. Unveränderte Eigenschaften: ihre ursprünglichen physischen Zeilen (alte Faltung bleibt).
2. Neue oder geänderte Eigenschaften: `NAME;PARAM=wert:WERT`, Parameterwerte mit `:`, `;` oder `,` in Anführungszeichen, gefaltet nach 75 Oktetten, ohne UTF-8-Zeichen zu zerteilen.
3. Zeilenende immer CRLF.

Zusage, durch Tests belegt: `IcsWriter.write(IcsParser.parse(x)) == x` mit auf CRLF vereinheitlichten Zeilenenden, für alle Testdateien.

**Stand der Umsetzung (AP-02 nach Review):**

- Der Baum hat einen **dritten Knotentyp** `IcsUnparsed(rawLines)` für Zeilen, die keine Eigenschaft sind (Müllzeilen, Text vor und nach dem Kalender, Zeilen ohne `:`). Sie werden unverändert zurückgeschrieben.
- **Entfalten auf Byte-Ebene:** `IcsParser.parse(bytes)` entfaltet auf den Bytes, weil andere Erzeuger auch mitten in einem mehrbytigen UTF-8-Zeichen falten. Dekodiert wird je logischer Zeile (strenges UTF-8, Rückfall windows-1252). Nur eine betroffene Eigenschaft wird neu gefaltet. Folge: `:remote` liefert Rohbytes (7.4); `parse(text: String)` bleibt für Texte, die schon dekodiert sind.
- `IcsParser.parseAll(...)` liefert mehrere `VCALENDAR`-Objekte aus einer Datei (Import, 6.11); `parse` nimmt das erste.
- Schutz vor feindlichen Eingaben: Schachtelungstiefe höchstens 32, lineare Laufzeit auch bei 100.000 verschachtelten `BEGIN` oder 60.000 losen `END`, Zeilen bis 1 MB. RFC 6868 (Kodierung in Parameterwerten) ist umgesetzt.
- Normalisierungen (Inhalt bleibt erhalten): Zeilenenden werden CRLF, BOM entfällt, ein fehlendes `END` wird ergänzt, eine geänderte Eigenschaft wird neu gefaltet.
- Die Datenbank speichert den Text, den der Writer erzeugt (nicht die Eingabebytes), siehe 6.11.

### 6.3 Werte und Zeitzonen (TE-12)

- `IcsDateTime`: `Date(LocalDate)`, `Floating(LocalDateTime)`, `Utc(Instant)`, `Zoned(LocalDateTime, tzid)`. Dazu `IcsDuration` (RFC 5545, auch negativ und Wochen), `IcsPeriod` (RDATE), Text-Escaping (`\\`, `\;`, `\,`, `\n`).
- `TimeZoneResolver.resolve(tzid, document): ResolvedZone(zoneId, exact)` in dieser Reihenfolge:
  1. IANA-Name über `ZoneId.of` (nach Entfernen bekannter Präfixe wie `/mozilla.org/20050126_1/` oder `/softwarestudio.org/...`, vorher und nachher Leerzeichen und Anführungszeichen weg).
  2. Windows-Name über `WindowsZoneMapper` (Port in `:ical`). Android: `android.icu.util.TimeZone.getIDForWindowsID(id, "001")` in `:platform`. JVM-Tests: dieselbe Methode aus ICU4J (`com.ibm.icu.util.TimeZone`, nur Testabhängigkeit, wird nicht ausgeliefert).
  3. VTIMEZONE des Dokuments: Kandidaten mit gleichem Standard-Offset suchen und Übergänge im Jahr des Termins vergleichen; passt einer, diesen nehmen (`exact = true`). Sonst fester Offset aus `STANDARD/TZOFFSETTO` (`exact = false`).
  4. Sonst Gerätezone, `exact = false`.
- Beim Ändern bleiben `TZID` und VTIMEZONE unverändert, wenn die Zone **exakt** aufgelöst wurde: Neue Zeiten werden in die ursprüngliche Zone umgerechnet (verhindert verschobene Serien über die Sommerzeit). Schwebende Zeiten bleiben schwebend.
- Ist die Zone **nicht exakt** auflösbar (Schritt 3 mit festem Offset oder Schritt 4) und ändert der Nutzer die Zeit, schreibt der Editor die geänderten Zeit-Eigenschaften (`DTSTART`, `DTEND`; bei Serien mit Umfang "Alle" auch `RDATE`, `EXDATE` und `RECURRENCE-ID` mit gleichem Zeitpunkt) in der **Gerätezone** mit neuer `TZID` und erzeugter VTIMEZONE. Die alte VTIMEZONE bleibt, solange eine andere Eigenschaft sie noch nennt. Ohne Zeitänderung wird nichts umgeschrieben (m6).
- Neue Termine bekommen die Gerätezone als `TZID` und eine VTIMEZONE, die `VTimeZoneBuilder` aus `ZoneRules` erzeugt (DST-Regeln als jährliche RRULE, Zonen ohne Sommerzeit nur `STANDARD`).

### 6.4 Termin lesen (`EventReader`)

Ein Kalenderobjekt hat genau eine UID. Ergebnis: `ParsedEvent(uid, master, overrides: Map<recurrenceKey, Component>, rangeOverrides, alarms)`.

| Feld der App | iCalendar | Regel |
|---|---|---|
| Titel (TE-01) | `SUMMARY` | entescapt; fehlt er, zeigt die UI "(Ohne Titel)" |
| Beginn, Ende (TE-01) | `DTSTART`, `DTEND` oder `DURATION` | ohne Ende: `DATE` = 1 Tag, `DATE-TIME` = Dauer 0 |
| Ganztägig | `DTSTART;VALUE=DATE` | |
| Beschreibung (TE-02) | `DESCRIPTION` | |
| Ort (TE-03) | `LOCATION` | |
| Erinnerungen (ER-01) | `VALARM` | 6.9 |
| Wiederholung (WH) | `RRULE`, `RDATE`, `EXDATE`, Komponenten mit `RECURRENCE-ID` | 6.5 |
| Abgesagte Einzeltermine | Überschreibung mit `STATUS:CANCELLED` | wird wie gelöscht behandelt (nicht angezeigt) |
| Einladung (14.1 Nr. 7) | `ORGANIZER`, `ATTENDEE` | `isInvitation`, wenn ein `ORGANIZER` existiert, dessen Adresse **nicht** in den Adressen des Nutzers (`account.user_addresses`, 7.3) steht, und ein `ATTENDEE` eine dieser Adressen hat. Vergleich ohne Groß-/Kleinschreibung, mit und ohne `mailto:`. `EventReader` bekommt die Adressen als Parameter |

Alles andere wird nicht ausgewertet und bleibt erhalten (Teilnehmer, Organisator, Anhänge, Farbe, Klasse, Kategorien, `X-`-Eigenschaften).

### 6.5 Wiederholungen entfalten (WH-01 bis WH-07)

`RecurrenceExpander.expand(source: RecurringEvent, window: TimeWindow, deviceZone: ZoneId): Expansion`. **Stand der Umsetzung (AP-07):** `RecurringEvent` bündelt den Master (`VEVENT` ohne `RECURRENCE-ID`), die Überschreibungen derselben UID und das `IcsDocument` (für `VTIMEZONE`). `Expansion` trägt `occurrences` und die Merker `truncated` (Grenze von 5.000 Vorkommen erreicht), `invalidRule` (eine `RRULE` ist nicht lesbar; die übrige Serie, mindestens der Master, wird trotzdem geliefert) und `multipleRules`. lib-recur iteriert nur **eine** einzelne `RRULE` als Ortszeiten; `UNTIL`, `EXDATE`, `RDATE`, mehrere Regeln, Überschreibungen (auch `RANGE=THISANDFUTURE`), Sommerzeit-Lücken und -Überlappungen sind eigener Code auf `java.time`. Der Schritt 3 unten beschreibt das ursprünglich vorgesehene lib-recur-Zusammenspiel (`Difference`/`Merged`) und gilt nicht mehr wörtlich.

1. Beginn des Masters mit Zone (6.3), Dauer = Ende minus Beginn.
2. Ohne `RRULE` und `RDATE`: ein Vorkommen.
3. Sonst `Difference(Merged(OfRule(rrule, start), OfList(rdates)), OfList(exdates))` mit lib-recur, Iteration in der Zone des Beginns (schwebend und ganztägig im lib-recur-Format "floating"/"all-day"), mit `FastForwarded` bis kurz vor den Fensterbeginn, Abbruch hinter dem Fensterende oder nach 5.000 Vorkommen. Mehrere `RRULE`-Zeilen (selten) werden vereinigt und als "nicht im Formular abbildbar" markiert.
4. `EXDATE` vergleicht wie lib-recur genau (Datum gegen Datum, Zeitpunkt gegen Zeitpunkt). Unterschiedliche Formen (z. B. `EXDATE` als UTC bei Beginn mit `TZID`) werden vorher auf die Form des Beginns umgerechnet.
5. Überschreibungen: Zu jedem `RECURRENCE-ID` (auf die Form des Beginns normalisiert) ersetzt die Überschreibung das Vorkommen (eigener Beginn, eigenes Ende, eigene Felder und eigene Alarme). Eine Überschreibung ohne passendes regelmäßiges Vorkommen wird trotzdem angezeigt.
6. `RECURRENCE-ID;RANGE=THISANDFUTURE` (fremde Daten) wird gelesen: Verschiebung und Dauer gelten für alle folgenden Vorkommen bis zur nächsten solchen Überschreibung. Die App schreibt diese Form nie (6.7).
7. `recurrence_key` = Wert des `RECURRENCE-ID` in der Form, in der die App ihn schreiben würde (Form des `DTSTART` des Masters). Er identifiziert ein Vorkommen über Sync, Erinnerung und Benachrichtigung hinweg.
8. Formular-Abbildung (`RecurrenceCodec`): Eine Regel ist abbildbar, wenn sie nur `FREQ`, `INTERVAL`, `COUNT` oder `UNTIL` und je nach Frequenz `BYDAY` (wöchentlich: Wochentage; monatlich: genau ein Wochentag mit Ordnungszahl 1 bis 4 oder -1), `BYMONTHDAY` (monatlich, genau ein Wert gleich Tag des Beginns) enthält und es keine `RDATE` gibt. Sonst `RecurrenceInfo.Custom` (WH-07): wird korrekt angezeigt, im Formular als "Benutzerdefiniert" geführt und nur geändert, wenn der Nutzer die Wiederholung neu festlegt.

### 6.6 Ändern mit kleinstem Eingriff (TE-13)

`EventEditor.apply(document, target, newFields, scope, now): EditResult` (`Single(document)` oder `Split(oldDocument, newDocument)`):

1. Neue Felder werden mit den gelesenen verglichen. Nur geänderte Felder führen zu Änderungen.
2. `SUMMARY`, `LOCATION`, `DESCRIPTION`: Wert ersetzen, Parameter behalten. Ändert sich die Beschreibung, werden `ALTREP` und `X-ALT-DESC` (HTML-Fassung aus Outlook) entfernt, sonst zeigen andere Programme den alten Text. Leerer Wert entfernt die Eigenschaft.
3. Zeiten: gleiche Wertart und gleiche `TZID` wie vorher (6.3). Hatte der Termin `DURATION`, wird `DURATION` angepasst statt `DTEND` hinzuzufügen. Wechsel ganztägig/mit Uhrzeit setzt `VALUE=DATE` bzw. Gerätezone mit VTIMEZONE.
4. Bei jeder Änderung: `DTSTAMP` und `LAST-MODIFIED` auf jetzt (UTC). `SEQUENCE` plus 1, wenn sich Zeit oder Wiederholung geändert haben (fehlt sie, wird `SEQUENCE:1` gesetzt).
5. Alarme: neue `VALARM` anhängen, entfernte löschen, alle anderen unberührt (6.9).
6. Nie angefasst: `ATTENDEE`, `ORGANIZER`, `ATTACH`, `CLASS`, `COLOR`, `TRANSP`, `CATEGORIES`, `X-*`, VTIMEZONE, unbekannte Komponenten.
7. Tests prüfen für jeden Änderungsfall, dass alle nicht betroffenen Zeilen byte-gleich bleiben.

**Inhaltsgleichheit (`IcsEquivalence.sameContent(a, b)`, M5):** zwei Fassungen gelten als gleich, wenn ihre Komponentenbäume nach dem Entfalten dieselben Eigenschaften mit denselben Werten und Parametern enthalten, unabhängig von Faltung, Zeilenenden, Reihenfolge der Eigenschaften innerhalb einer Komponente und dem Wert von `DTSTAMP`. Der Sync benutzt das, um verlorene Antworten und scheinbare Konflikte zu erkennen (7.5, 7.7).

### 6.7 Serien ändern und löschen (WH-05, WH-06)

| Aktion | Nur dieser Termin | Dieser und alle folgenden | Alle Termine |
|---|---|---|---|
| Ändern | Überschreibung mit `RECURRENCE-ID` anlegen (Kopie des Masters ohne `RRULE`/`RDATE`/`EXDATE`, dann die Änderung) oder vorhandene ändern. Kalender und Wiederholung sind gesperrt (`docs/DESIGN.md` 6.9) | Serie teilen (unten). Ist das Vorkommen das erste der Serie: wie "Alle" | Master ändern. Wird der Beginn verschoben, wandern `EXDATE` und `RECURRENCE-ID` um dieselbe Verschiebung mit, damit Ausnahmen haften bleiben. Bei Tagesverschiebung abbildbarer Regeln werden `BYDAY`/`BYMONTHDAY` mitverschoben; bei nicht abbildbaren Regeln bietet die Abfrage "Alle" für Tagesverschiebungen nicht an (Annahme 14.1 Nr. 13) |
| Löschen | `EXDATE` in der Form des Beginns hinzufügen, eine Überschreibung dieses Vorkommens entfernen | alte Serie kürzen wie unten Schritt 1, keine neue Serie. **Ist das Vorkommen das erste der Serie: ganzes Objekt löschen** (sonst läge `UNTIL` vor `DTSTART`, M11) | ganzes Objekt löschen |

**`UNTIL` beim Kürzen**, je nach Form des `DTSTART` (RFC 5545 3.3.10):

| `DTSTART` | `UNTIL` |
|---|---|
| mit `TZID` oder UTC | Beginn des gewählten Vorkommens in UTC minus 1 Sekunde, Form `...Z` (wie der Webkalender) |
| schwebend (ohne `TZID`, ohne `Z`) | Beginn des gewählten Vorkommens als schwebende Ortszeit minus 1 Sekunde, **ohne** `Z` |
| ganztägig (`VALUE=DATE`) | `DATE` = Tag vor dem gewählten Vorkommen (wie der Webkalender es schreibt, ist offen, 14.2) |

`COUNT` wird beim Kürzen entfernt.

**Teilen einer Serie ("Dieser und alle folgenden"), wie der Nextcloud-Webkalender (calendar-js, `prototyp-ergebnisse.md` 8):**

1. Alte Serie (bleibt Objekt und Adresse): `RRULE` bekommt `UNTIL` nach der Tabelle oben. `RDATE`, `EXDATE` und Überschreibungen ab dem gewählten Vorkommen werden entfernt.
2. Neue Serie (neues Objekt, neue Adresse `<uuid>.ics`, neue `UID`): Kopie des Masters mit `DTSTART`/`DTEND` des gewählten Vorkommens plus Änderung, `CREATED`/`DTSTAMP`/`LAST-MODIFIED` = jetzt, `SEQUENCE:0`, ohne `RECURRENCE-ID`, `RDATE`, `EXDATE` und ohne Überschreibungen. Hatte die Regel `COUNT`, wird es um die Zahl der Vorkommen vor dem gewählten verringert (mindestens 1).
3. Beide tragen `RELATED-TO;RELTYPE=SIBLING:<UID der anderen>`.
4. Teilnehmer der neuen Serie bekommen `RSVP=TRUE` (wie calendar-js; im MVP selten, TE-13 erhält sie).
5. Reihenfolge in der Warteschlange: erst das Anlegen der neuen Serie, dann die Änderung der alten (lieber kurz doppelt als kurz verloren, 7.6).

### 6.8 Ganztägig und mehrtägig

- Ganztägig: `DTSTART;VALUE=DATE` und `DTEND;VALUE=DATE` exklusiv. Das Formular zeigt das Ende inklusiv (Ende minus 1 Tag).
- Mehrtägig für die Darstellung (AN-04, AN-12, AN-19) wie im früheren Klickdummy (`isBar`, entfernt am 10.12.2026): ganztägig, oder der letzte Tag liegt nach dem ersten Tag, wobei ein Ende genau um 0:00 zum Vortag zählt. Termine mit Uhrzeit über Mitternacht (z. B. 22 bis 2 Uhr) sind damit Balken in der Ganztagsleiste.
- Reine Logik in `viewlogic` (`EventSpan.of(time, zone)` mit `firstDay`, `lastDay`, `isBar`).

### 6.9 Erinnerungen in iCalendar (ER-01, ER-10)

| Formular (ES-05, ES-06, ER-01) | geschriebener `TRIGGER` |
|---|---|
| Zu Beginn | `TRIGGER:PT0S` |
| n Minuten vorher (5, 10, 15, 30) | `TRIGGER:-PT{n}M` |
| 1 Stunde vorher | `TRIGGER:-PT1H` |
| 1 Tag vorher | `TRIGGER:-P1D` |
| Ganztägig, d Tage vorher um Uhrzeit t | relativ zu 0:00 des ersten Tages: `-(d * 24 h) + t`, z. B. am selben Tag 9 Uhr `TRIGGER:PT9H`, am Vortag 9 Uhr `TRIGGER:-PT15H`, am Vortag 18 Uhr `TRIGGER:-PT6H` |

Neue Alarme immer als Hinweis-Erinnerung (ER-10):

```
BEGIN:VALARM
ACTION:DISPLAY
DESCRIPTION:Reminder
TRIGGER:-PT15M
END:VALARM
```

Lesen: relative Auslöser zu `START` (Vorgabe) oder `END`, absolute Auslöser (`VALUE=DATE-TIME`), `REPEAT`/`DURATION` (zusätzliche Auslöser). Als Erinnerung zählen `ACTION:DISPLAY` und `ACTION:AUDIO`. Abbildung auf `ReminderSpec`: Auslöser, die die Tabelle oben erzeugt, werden `BeforeStart` bzw. `AllDayAt`; absolute werden `Absolute` (Chip mit Datum und Uhrzeit, entfernbar, nicht bearbeitbar); andere `DISPLAY`/`AUDIO`-Alarme (z. B. `RELATED=END`, nach dem Beginn, mit `REPEAT`) werden `Kept(key, visible = true)` (Chip "Benutzerdefinierte Erinnerung", entfernbar); `EMAIL` und andere Arten werden `Kept(key, visible = false)`: unverändert im Text, nicht im Formular, keine Benachrichtigung (Annahme 14.1 Nr. 11).

**Alarmschlüssel (m7):** `alarm_key` = Hash aus dem Rohtext des VALARM **plus seiner Position** unter den VALARMs seiner Komponente (plus Wiederholungsindex bei `REPEAT`). Zwei gleiche VALARMs in einem Termin bekommen so verschiedene Schlüssel.

**Zeitrechnung der Auslöser (m5):** Tage und Wochen einer Dauer sind Kalendertage, Stunden, Minuten und Sekunden sind genaue Zeit (RFC 5545 3.3.6). Bei ganztägigen Terminen wird vom lokalen Datum gerechnet: `start.minusDays(d).atTime(t)` bzw. `start.atStartOfDay().plus(dauer)` als `LocalDateTime` und erst danach mit der Gerätezone in einen Zeitpunkt umgewandelt. So stimmt "am Vortag um 18 Uhr" auch an Tagen der Zeitumstellung. Bei Terminen mit `TZID` werden Tage in deren Zone gerechnet, die Zeitanteile auf dem Zeitpunkt.

### 6.10 Neue Termine (`NewEventBuilder`)

```
BEGIN:VCALENDAR
VERSION:2.0
PRODID:-//NC Kalender//NC Kalender 0.1.0//DE
CALSCALE:GREGORIAN
BEGIN:VEVENT
UID:<random UUID>
DTSTAMP:<now UTC>
CREATED:<now UTC>
LAST-MODIFIED:<now UTC>
SEQUENCE:0
SUMMARY:...
DTSTART;TZID=<device zone>:20261209T140000      (all-day: DTSTART;VALUE=DATE:20261209)
DTEND;TZID=<device zone>:20261209T150000
LOCATION / DESCRIPTION / RRULE / VALARM ... only if set
END:VEVENT
BEGIN:VTIMEZONE ... (from VTimeZoneBuilder, not for all-day)
END:VCALENDAR
```

Adresse: `<Kalender-href><UID>.ics`. Bestehende `PRODID` fremder Objekte bleiben unverändert.

### 6.11 Import (IM-01, IM-02, IM-04)

`IcsImportSplitter.split(text): List<ImportCandidate>`:

1. Datei parsen (tolerant wie 6.2). **Stand der Umsetzung:** `IcsParser.parseAll(bytes)`, damit mehrere `VCALENDAR` in einer Datei jeweils eigene Dokumente ergeben; Zeilen außerhalb bleiben als `IcsUnparsed` erhalten. Die Datenbank speichert den Text, den der Writer erzeugt.
2. VEVENT-Komponenten nach `UID` gruppieren (Master plus Überschreibungen). Fehlende `UID` bekommt eine neue.
3. Je UID ein eigenes Kalenderobjekt: `VCALENDAR` mit `VERSION`, `PRODID` und `CALSCALE` der Datei, den VEVENTs dieser UID und den VTIMEZONEs, auf die sie verweisen. `METHOD` wird weggelassen (in CalDAV-Objekten nicht erlaubt, RFC 4791). Die VEVENT-Zeilen selbst bleiben unverändert.
4. VTODO und VJOURNAL in der Datei werden im MVP übersprungen und in der Vorschau als "nicht unterstützt" gezählt.
5. Je Kandidat wird lokal nach gleicher `UID` gesucht (`objectsByUid`, IM-04). Ziel (14.1 Nr. 8): gibt es eine Kopie im gewählten Kalender, wird diese aktualisiert; sonst die erste Kopie in einem beschreibbaren Kalender (nach Kalender-Reihenfolge); gibt es keine beschreibbare Kopie, wird der Termin neu im gewählten Kalender angelegt. Weiter in 10.1.
6. Ob ein Kandidat eine fremde Einladung ist (für `suppress_scheduling`), entscheidet derselbe Vergleich mit `account.user_addresses` wie in 6.4.

---

## 7. Sync

Grundlage für das Serververhalten: `prototyp-ergebnisse.md` 1 bis 3 (belegt aus Quelltext und Doku, am Server noch nicht geprüft).

### 7.1 Grundsätze

- **Offline-first (SY-03):** Die Oberfläche liest nur aus der Datenbank. Jede eigene Änderung wird erst lokal geschrieben (Objekt, Vorkommen, Erinnerungen, Warteschlange in einer Transaktion), dann wird ein Sync angestoßen. Nichts wartet auf den Server.
- Ein Sync-Lauf gleichzeitig (`Mutex` in `SyncCoordinator`, 7.9).
- Anfragen an den Server laufen nacheinander (einfacher, schonend für den Server).
- ETags werden genau so gespeichert und zurückgeschickt, wie sie ankamen (mit Anführungszeichen). Maßgeblich ist der ETag aus dem XML (`getetag`). Der `ETag`-Header einer `PUT`-Antwort wird nur übernommen, wenn er stark ist (kein `W/`) und in Anführungszeichen steht; sonst wird nachgeladen (Proxy-Risiko, 14.2).
- **Hrefs werden normalisiert gespeichert** (m3): `HrefNormalizer` zerlegt den Pfad in Segmente, dekodiert die Prozent-Kodierung und kodiert jedes Segment wieder einheitlich (RFC 3986, Hex-Ziffern groß). Gespeichert, verglichen und für Anfragen benutzt wird nur diese Form, damit unterschiedliche Kodierungen aus `sync-collection` und `multiget` keine Doppel unter `UNIQUE(calendar_id, href)` erzeugen.
- Nie annehmen, dass ein Kalender `sync-token` hat.
- Zwei OkHttp-Clients aus derselben Basis (gemeinsamer Verbindungspool über `newBuilder()`): **Nextcloud-Client** mit Basic-Auth (`loginName` und App-Passwort) und **GitHub-Client ohne** Anmeldung (m10). Gleicher `User-Agent` an allen Anfragen: `NC Kalender/<versionName> (Android <release>; <Gerätemodell>)`, ohne Serverdaten. `Build.MODEL` und `Build.VERSION.RELEASE` werden bereinigt: nur druckbares ASCII (0x20 bis 0x7E), alles andere wird `_`, höchstens 128 Zeichen insgesamt (OkHttp lehnt andere Zeichen in Headern ab; Nextcloud kürzt auf 128). **Für die OpenStreetMap-Dienste der Karte (TE-03)** gilt ein eigener, verkürzter User-Agent ohne Gerätedaten: `NC Kalender/<versionName> (+https://github.com/LuluRobb/NC-Kalender)` (`UserAgent.openStreetMap`), weil Nominatim einen erkennbaren Anwendungsnamen verlangt.

### 7.2 Anmeldung (KO-02 bis KO-05) und Zugangsdaten (KO-03)

Zustände in `core.account.SetupFlow` (nach außen `SetupView` aus `:model`): `EnterServer(prefill, error, relogin)`, `CheckingServer`, `WaitingForBrowser(loginUrl, expiresAt, relogin)`, `Discovering`, `Done`. Die Berechtigungsseite (ER-07) ist danach ein eigener Schritt der Oberfläche.

1. Eingabe normalisieren: Leerzeichen weg; ohne Schema `https://` voranstellen; `http://` wird abgelehnt (`SetupError.HTTPS_REQUIRED`, "Nur HTTPS-Verbindungen sind erlaubt.", SE-01); Endungen `/`, `/index.php`, `/login` entfernen; Unterpfad (z. B. `/nextcloud`) bleibt.
2. `GET {eingabe}/status.php` (interaktive Zeitlimits, 7.12). **Weiterleitungen** von `https` nach `https` werden hier gefolgt (höchstens 5), nach `http` nie (m8). Die **Basis-URL** ist die endgültige Adresse ohne `/status.php`; sie wird später `account.server_url`. Nicht erreichbar: `UNREACHABLE` (KO-05-Text). Zertifikatsfehler: `CERTIFICATE`, nie umgehen. Antwort muss JSON mit `installed=true` sein (sonst `NOT_NEXTCLOUD`); `maintenance=true` ergibt `MAINTENANCE`; Version merken.
3. `POST {basis}/index.php/login/v2` (ohne Body). Antwort: `login`, `poll.endpoint`, `poll.token`. Angenommene Fälle (m9):
   - Beide URLs müssen `https` sein, sonst `UNEXPECTED_RESPONSE`.
   - **Abfragen** gehen immer an `{basis}/index.php/login/v2/poll`, egal welcher Host in `poll.endpoint` steht. Das Poll-Token verlässt so nie die geprüfte Basis (wer Token und Endpunkt hat, bekommt das App-Passwort).
   - **Anmeldeseite:** Hat `login` denselben Host wie die Basis, wird sie unverändert geöffnet. Sonst werden Schema, Host und Port durch die der Basis ersetzt, Pfad und Token bleiben (ein falsch eingestellter Proxy liefert oft einen internen Hostnamen; die Basis ist nachweislich erreichbar). Ob das hinter dem AIO-Proxy nötig ist: Offen (Server).
4. Laufenden Login verschlüsselt speichern (`PendingLoginStore`: Basis, Token, Startzeit), damit ein beendeter App-Prozess fortsetzen kann.
5. Anmeldeseite im Custom Tab öffnen (Rückfall `ACTION_VIEW`).
6. Abfragen: `POST {basis}/index.php/login/v2/poll` mit Formularfeld `token`. Alle 2 s, solange die App sichtbar ist, und sofort bei Rückkehr in den Vordergrund. 404 und Netzfehler: weiter. 20 Minuten nach Schritt 3: `EXPIRED`, zurück zu Schritt 1. **Stand der Umsetzung (AP-03 nach Review):** Die Schleife beachtet `Retry-After` und weicht bei Fehlern zurück (Backoff). Der Ablauf ist aus einem gespeicherten Start fortsetzbar. Die einmalige Zustellung der 200-Antwort ist gegen Abbruch (Cancellation) geschützt; geht der Antwortkörper verloren, endet der Ablauf mit einem klaren, endgültigen Fehler (`ProtocolIssue.ANSWER_LOST`) statt weiter zu pollen.
7. 200: `server`, `loginName`, `appPassword` **sofort** in den `CredentialStore` schreiben (die Antwort kommt nur einmal), dann den laufenden Login löschen. `server` aus der Antwort wird nur geprüft (muss `https` sein; **Stand der Umsetzung:** das Feld darf auch fehlen), aber **nicht** übernommen: `account.server_url` bleibt die geprüfte Basis aus Schritt 2, weil `server` aus der Server-Konfiguration stammt und hinter einem Proxy einen internen Namen tragen kann.
8. Entdeckung (7.3), Konto-Zeile anlegen, ersten vollständigen Sync anstoßen (`SyncTrigger.SETUP`, im Hintergrund), weiter zur Berechtigungsseite.

`KeystoreCredentialStore` (`:platform`): Schlüssel `nck_credentials` (je Konto `nck_a<k>_credentials`, 16.2) im `AndroidKeyStore`, AES-256/GCM, ohne Nutzer-Authentisierung (Hintergrund-Sync), Inhalt `{server, loginName, appPassword}` als JSON verschlüsselt in `noBackupFilesDir/credentials.bin` (IV plus Chiffrat, Schreiben über Temp-Datei und Umbenennen). Das Passwort liegt nie im Klartext auf dem Speicher und nie in der Datenbank.

**Erneute Anmeldung (KO-04):** 401 setzt `account.state = AUTH_INVALID`, der Sync ruht, Daten und Warteschlange bleiben. Der Sync-Hinweis zeigt "Anmeldung abgelehnt" mit Aktion. Die Aktion startet den Ablauf ab Schritt 2 mit fester Serveradresse (`relogin = true`). Danach Entdeckung: gleiche `user_id` = Zugangsdaten ersetzen, Zustand `ACTIVE`, Sync. Andere `user_id` = `OTHER_ACCOUNT` (Hinweis, zum Wechseln abzumelden), keine Datenänderung (Annahme 14.1 Nr. 10). Mit mehreren Konten (16) kann man das andere Konto stattdessen über "Konto hinzufügen" einrichten.

**Doppelte Konten (KO-08):** `SetupFlow.promote` prüft in einem Slot ohne Konto über den eingespeisten `isDuplicate(serverUrl, userId)` (Vergleich mit allen Einträgen des Konten-Verzeichnisses, 16.8), ob Server und `user_id` schon vorhanden sind. Dann wird der Kandidat verworfen, sein App-Passwort widerrufen und `SetupError.ACCOUNT_EXISTS` gemeldet. Die erneute Anmeldung (KO-04) ist davon nicht betroffen.

**Remote-Wipe:** Nach einem 401 fragt die App einmal `POST {basis}/index.php/core/wipe/check` mit `token=<App-Passwort>`. Antwortet der Server `{"wipe":true}`, löscht die App alle lokalen Daten wie beim Abmelden (ohne Warnung, ohne Widerruf), meldet `POST /index.php/core/wipe/success`, setzt `AppSettings.wipeNoticePending` (die Datenbank ist danach leer) und zeigt die Einrichtung mit einem Hinweis (Annahme 14.1 Nr. 10). Mit mehreren Konten (16.9) betrifft das nur das Konto, dessen Wipe angeordnet wurde, und danach kommt das zuletzt benutzte andere Konto hoch. Bei einem inaktiven Konto fällt ein Wipe erst nach dem Wechsel auf (kein Prüfen inaktiver Konten).

### 7.3 Entdeckung und Kalenderliste (KA-01, TE-14)

1. `PROPFIND /remote.php/dav/` (Depth 0) mit `d:current-user-principal`.
2. `PROPFIND <principal>` (Depth 0) mit `c:calendar-home-set`, `d:displayname`, `c:schedule-default-calendar-URL` und **`c:calendar-user-address-set`** (m2; die `mailto:`-Adressen landen klein geschrieben in `account.user_addresses`, gebraucht für Einladungen 6.4 und den Import 6.11). Bei der Einrichtung, danach höchstens einmal täglich und bei "Jetzt synchronisieren".
3. `PROPFIND <home>` (Depth 1) mit: `d:resourcetype`, `d:displayname`, `cs:getctag`, `d:sync-token`, `c:supported-calendar-component-set`, `ic:calendar-color`, `ic:calendar-order`, `d:current-user-privilege-set`, `oc:owner-principal`, `nc:owner-displayname`, `oc:read-only`, `nc:deleted-at` (Namensräume wie `prototyp-ergebnisse.md` 3).
4. Filter: Kalender ist, wer `caldav:calendar` im `resourcetype` hat und nicht `nc:deleted-calendar`. Inbox, Outbox, Papierkorb fallen dadurch heraus. `cs:subscribed` (Abonnements) wird im MVP übersprungen.
5. Abbildung: `kind = SHARED`, wenn `oc:owner-principal` vom eigenen Principal abweicht, sonst `OWN`. `share_kind`: `NONE` bei eigenen, `UNKNOWN` bei geteilten (Gruppen- und Einzelfreigaben sind beim Empfänger nicht unterscheidbar, `prototyp-ergebnisse.md` 3; Annahme 14.1 Nr. 1, Offen Server). Rechte: `canCreate = bind | write | all`, `canModify = write-content | write | all`, `canDelete = unbind | write | all`. Komponenten leer = alle. `sync_enabled` = Kalender kann VEVENT. Farbe aus `#RRGGBB[AA]`, fehlt sie: Palettenfarbe nach Reihenfolge (`docs/DESIGN.md` 2.3, `CalendarPalette`).
6. **Plausibilität der Liste (M7):** Eine Liste gilt nur als vollständig, wenn die Antwort ein lesbares Multistatus ist, das Home selbst mit Status 200 enthält und kein `propstat` mit 5xx; und wenn sie mindestens einen Kalender enthält, sofern lokal mindestens einer existiert. Eine unplausible Liste aktualisiert vorhandene Kalender, löscht aber nichts.

### 7.4 Schnittstellen

```kotlin
// :remote - interface plus OkHttp implementation; :core depends on the interface only.
interface DavClient {
    suspend fun currentUserPrincipal(): DavResult<String>
    suspend fun principal(principalHref: String): DavResult<PrincipalInfo>   // home, displayname, default calendar, user addresses
    suspend fun calendars(homeHref: String): DavResult<CalendarListing>     // calendars + plausibility facts (7.3 step 6)
    suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights>   // Depth 0, after a 403
    suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta>
    suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>>  // calendar-query, all components
    suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<FetchedObject>>
    suspend fun get(href: String): DavResult<FetchedObject?>                  // null = 404
    suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome>
    suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome>
}

sealed interface DavResult<out T> {
    data class Ok<T>(val value: T) : DavResult<T>
    data class Failed(val failure: RemoteFailure) : DavResult<Nothing>
}
sealed interface Precondition { data object CreateOnly : Precondition; data class IfMatch(val etag: String) : Precondition }
sealed interface PutOutcome {
    data class Stored(val etag: String?) : PutOutcome              // etag null: server changed the data, reload
    data object PreconditionFailed : PutOutcome                    // 412
    data class UidConflict(val existingHref: String?) : PutOutcome // 409 no-uid-conflict
}
sealed interface DeleteOutcome { data object Deleted : DeleteOutcome; data object NotFound : DeleteOutcome; data object PreconditionFailed : DeleteOutcome }
data class SyncDelta(val changed: List<HrefEtag>, val deleted: List<String>, val newToken: String)
data class FetchedObject(val href: String, val etag: String?, val ics: String?)  // ics null = 404 inside multiget

sealed interface RemoteFailure {
    data object Unreachable : RemoteFailure      // DNS, connect, timeout, no route
    data object Certificate : RemoteFailure      // TLS handshake / peer unverified
    data object AuthInvalid : RemoteFailure      // 401
    data object Forbidden : RemoteFailure        // 403 (not valid-sync-token)
    data object NotFound : RemoteFailure         // 404 on a collection
    data object InvalidSyncToken : RemoteFailure // 403 with DAV:valid-sync-token
    data class Rejected(val status: Int) : RemoteFailure               // 400, 405, 409 (other), 413, 415, 422 on PUT/DELETE (M6)
    data class Throttled(val retryAfterSeconds: Long?) : RemoteFailure // 429
    data class ServerError(val status: Int) : RemoteFailure            // 5xx incl. 503 maintenance
    data object InsufficientStorage : RemoteFailure                    // 507
    data class Protocol(val issue: String) : RemoteFailure             // unparsable answer, unexpected redirect; fixed code, no content
}

// :remote - XML parser port (Android: android.util.Xml.newPullParser(), tests: KXmlParser()).
fun interface XmlParserFactory { fun newParser(): org.xmlpull.v1.XmlPullParser }

// :core - ports implemented in :platform. All created in AP-12 together with NoOp* implementations (M1).
interface CredentialStore { fun load(): Credentials?; fun save(credentials: Credentials); fun clear() }
interface PendingLoginStore { fun load(): PendingLogin?; fun save(login: PendingLogin); fun clear() }
interface SettingsStore { val settings: StateFlow<AppSettings>; fun update(transform: (AppSettings) -> AppSettings) }
interface SyncScheduler { fun requestSoon(trigger: SyncTrigger); fun setInterval(interval: SyncInterval); fun cancelAll() }
interface ConnectivityMonitor { val online: StateFlow<Boolean> }
interface AlarmScheduler { fun scheduleNext(at: Instant?); fun exactAllowed(): Boolean }
interface ReminderNotifier { fun show(reminder: DueReminder); fun cancelAll() }
interface PermissionReader { fun read(): PermissionState }
interface ApkInstaller { suspend fun install(apk: File): InstallResult; fun canRequestInstalls(): Boolean }
interface LocalDataWiper { fun wipeFiles() }   // database files, objects/, credentials, pending login, update cache

// :core - internal hook so that sync and event service can trigger reminder work before AP-16 exists (8.8).
interface ReminderRefresher { fun objectsChanged(ids: Collection<ObjectId>); fun allChanged() }

// :core - engine. SyncOverview and SyncReport are :model types (3.5).
class SyncEngine(dav: DavClient, db: NcDatabase, materializer: OccurrenceMaterializer,
                 reminders: ReminderRefresher, time: TimeSource) {
    suspend fun run(request: SyncRequest): SyncReport
}
class SyncCoordinator(engine: SyncEngine, scope: CoroutineScope, time: TimeSource) {
    val overview: StateFlow<SyncOverview>
    val lastReport: StateFlow<SyncReport?>      // id grows by one per run (KeyPass pattern)
    fun request(trigger: SyncTrigger)           // sets the re-run flag and starts the runner (7.9)
    suspend fun runUntilIdle(trigger: SyncTrigger): SyncReport
}
```

**Stand der Umsetzung (AP-03 und AP-08, ersetzt die Skizze oben, soweit sie abweicht):**

- `FetchedObject.ics` ist `ByteArray?` (Rohbytes, damit `IcsParser.parse(bytes)` auf Byte-Ebene entfalten kann, 6.2); `put` nimmt den Text (`ics: String`).
- Die Schnittstellen in `:remote` heißen `StatusApi`, `LoginFlowApi`, `AppPasswordApi`, `WipeApi`, `GitHubReleasesApi` und `DavClient`. Alle werden von `RemoteApiFactory` erzeugt; `:core` kennt nur die Schnittstellen.
- `DavResult`, `RemoteFailure` und `ProtocolIssue` liegen im Paket `remote.http`, nicht bei `DavClient`.
- Weiterleitungen folgt der Code **selbst, Sprung für Sprung** (nur `https` nach `https`, höchstens 5); OkHttp folgt keiner Weiterleitung. Der `DavClient` folgt gar keiner (`Protocol(UNEXPECTED_REDIRECT)`).
- Eine ETag-Angabe aus der `PUT`-Antwort gilt nur, wenn sie stark ist, in Anführungszeichen steht und kein Proxy-Suffix trägt; sonst ist `Stored(etag = null)` und der Aufrufer lädt neu.

### 7.5 Ablauf eines Sync-Laufs

Fehler gibt es auf drei Ebenen (7.8): **Lauf** (bricht alles ab), **Upload-Phase** (beendet nur das Hochladen, Herunterladen läuft weiter) und **Objekt** (betrifft nur dieses Objekt, der Rest läuft weiter).

`SyncEngine.run(request)`:

1. **Vorbedingung:** Konto vorhanden, Zustand `ACTIVE`, Zugangsdaten lesbar. Sonst Ergebnis `AUTH_INVALID` bzw. `NO_ACCOUNT`, kein Netzverkehr.
2. **Kalenderliste:** Principal (wenn fällig, 7.3 Schritt 2), dann Home (Schritt 3). Neue Kalender einfügen, geänderte Eigenschaften übernehmen (lokaler Wert `hidden` bleibt; `color_override` wird seit 09.12.2026 nicht mehr ausgewertet), wieder aufgetauchte Kalender bekommen `missing_count = 0`.
   - Fehlt ein Kalender in einer **plausiblen** Liste (7.3 Schritt 6): `missing_count + 1`. Erst bei `missing_count >= 2` (zwei aufeinanderfolgende erfolgreiche, plausible Läufe, M7) wird er entfernt: Hat er wartende Änderungen, entsteht zuerst die Notiz `CALENDAR_GONE` mit Kalendername und Anzahl, dann wird er lokal gelöscht (Objekte, Vorkommen, Erinnerungen per Kaskade; Annahme 14.1 Nr. 4).
   - **Schreibrecht entzogen** (`canCreate`/`canModify`/`canDelete` fällt weg) bei wartenden Änderungen in diesem Kalender: deren Warteschlangen-Zeilen werden entfernt, Objekte mit `etag` werden auf die Serverfassung zurückgesetzt (`force_full_sync = 1`, Schritt 4 holt sie), nie bestätigte Neuanlagen lokal entfernt, Notiz `WRITE_REVOKED` mit Anzahl (Annahme 14.1 Nr. 4).
3. **Hochladen** in `seq`-Reihenfolge (7.6), nur Objekte im Zustand `PENDING` (Konflikte und abgewiesene Objekte sind blockiert):
   1. Vor dem Senden eines `PUT` in einer Transaktion `ever_sent = 1` setzen (M4).
   2. `PUT` mit Rohtext: `etag` NULL = `If-None-Match: *`, sonst `If-Match: <etag>`; Header `x-nc-scheduling: false`, wenn `suppress_scheduling` gesetzt ist.
   3. `Stored(etag)`: in einer Transaktion `etag` setzen. Ist das Objekt inzwischen ein Grabstein (`deleted = 1`), bleibt die `DELETE`-Zeile und läuft mit diesem ETag. Ist `local_version` seit dem Lesen unverändert, Zustand `CLEAN` und Zeile löschen, sonst bleibt `PENDING` (neuere Änderung wartet). Gibt es die Zeile gar nicht mehr (nur möglich, wenn der Kalender inzwischen entfernt wurde), sendet die Engine sofort ein `DELETE` mit dem erhaltenen ETag (M4). `Stored(null)`: `GET`, Serverfassung (ggf. vom Server repariert) als `ics` übernehmen, sofern `local_version` unverändert, sonst nur den ETag; Vorkommen und Erinnerungen neu berechnen.
   4. `PreconditionFailed` (412): `GET` auf die Adresse.
      - 200 und `IcsEquivalence.sameContent(server, lokal)`: Das ist ein früheres eigenes Hochladen mit verlorener Antwort (M5). ETag übernehmen, `CLEAN` (bzw. bei neuerer lokaler Änderung `PENDING` mit neuem ETag).
      - 200, Bedingung war `CreateOnly` und gleiche UID: eigenes früheres Hochladen, vom Server verändert. ETag übernehmen und mit `If-Match` erneut senden (die eigene Fassung gilt).
      - 200 sonst: Konflikt `MODIFIED_ON_SERVER` (7.7). 404: Konflikt `DELETED_ON_SERVER`. Kalender bekommt `force_full_sync = 1`.
   5. `UidConflict(existingHref)` (409): Die UID liegt am Server schon unter anderer Adresse im selben Kalender (Import-Fall IM-04). Adresse auf `existingHref` umstellen, ETag per `GET` holen, mit `If-Match` erneut senden.
   6. `DELETE`: Grabstein mit `etag` NULL (nur bei `ever_sent = 1`): erst `GET`; 404 = Zeile entfernen; 200 mit gleicher UID = `DELETE` mit dem geholten ETag. Sonst `DELETE` mit `If-Match`: `Deleted` oder `NotFound` = Objekt endgültig entfernen; `PreconditionFailed` = `GET`: 200 = Konflikt `MODIFIED_ON_SERVER` mit `local_op = DELETE`, 404 = entfernen.
   7. **Objekt-Ebene (M6):** `Rejected(status)` (400, 405, 409 ohne `no-uid-conflict`, 413, 415, 422): Objekt `REJECTED`, `reject_status` setzen, Zeile bleibt blockiert, Notiz `OBJECT_REJECTED` mit Titel, **weiter mit der nächsten Zeile**. `Forbidden` (403): `calendarRights` lesen; fehlt das Schreibrecht, wie Schritt 2 "Schreibrecht entzogen", sonst wie `Rejected`. `ServerError` 500, 502, 504 für dieses Objekt: `attempts + 1`, `last_failure` setzen; ab `attempts >= 5` wie `Rejected`, sonst endet die Upload-Phase (Reihenfolge bleibt erhalten), Herunterladen läuft weiter.
   8. **Upload-Phase:** `InsufficientStorage` (507, Kontingent voll): Upload-Phase beenden, Problem `STORAGE_FULL`, Zeilen und Zähler unverändert, Herunterladen läuft weiter.
   9. **Lauf-Ebene:** `AuthInvalid` (Konto `AUTH_INVALID`, Wipe-Prüfung 7.2), `Unreachable`, `Certificate`, `Throttled`, `ServerError` 503: ganzen Lauf abbrechen, kein Herunterladen.
4. **Herunterladen** je Kalender mit `sync_enabled = 1` (auch nach einem Ende der Upload-Phase):
   1. Überspringen, wenn `ctag` unverändert, `sync_token` vorhanden, `force_full_sync = 0` und der letzte Vollabgleich jünger als 14 Tage ist.
   2. Mit `supports_sync_collection`: `REPORT sync-collection` mit gespeichertem Token (leer beim ersten Mal, **ohne** `d:limit`). `InvalidSyncToken`: Token löschen, einmal Vollabgleich. Kalender ohne Token-Unterstützung (z. B. App-Kalender): `supports_sync_collection = 0`, Vollabgleich.
   3. Vollabgleich (erstes Mal, ungültiger Token, `force_full_sync`, Sicherheitsnetz alle 14 Tage, letzter erfolgreicher Lauf älter als 30 Tage wegen Token-Bereinigung am Server): `REPORT calendar-query` mit `getetag` über alle Objekte, Vergleich mit lokal: neue oder geänderte ETags laden, lokal vorhandene Hrefs mit `etag`, die fehlen, gelten als gelöscht.
   4. Geänderte Hrefs, deren ETag lokal schon gleich ist (Echo des eigenen Hochladens), überspringen. Rest per `calendar-multiget` in Paketen zu 50 laden. Je Objekt in einer Transaktion, die den lokalen Zustand neu liest:
      - nicht vorhanden: einfügen (`CLEAN`), `is_invitation` berechnen (6.4);
      - `CLEAN`: `ics` und `etag` ersetzen;
      - `PENDING` (PUT) und Serverfassung inhaltsgleich mit der lokalen: ETag übernehmen, `CLEAN`, Zeile löschen (M5);
      - `PENDING` (PUT) sonst, oder `REJECTED`: Konflikt `MODIFIED_ON_SERVER` (Serverfassung in `conflict`), lokaler Inhalt bleibt;
      - `PENDING` (DELETE): Konflikt `MODIFIED_ON_SERVER` mit `local_op = DELETE`;
      - `CONFLICT`: Serverfassung in `conflict` aktualisieren; ist sie jetzt inhaltsgleich mit der lokalen, Konflikt auflösen (`CLEAN`);
      - 404 innerhalb von multiget (z. B. privater Termin, für Sharees unsichtbar): wie gelöscht behandeln.
   5. Gelöschte Hrefs: `CLEAN` = entfernen; `PENDING` (PUT) mit `etag` oder `REJECTED` mit `etag` = Konflikt `DELETED_ON_SERVER`; `PENDING` (DELETE) = entfernen (beide Seiten einig); unbekannt oder nie bestätigt = ignorieren.
   6. Nach jedem geänderten Objekt: abgeleitete Spalten, Vorkommen (5.3) und `ReminderRefresher.objectsChanged`.
   7. Erst wenn alle Änderungen des Kalenders angewendet sind: neuen Token, `ctag`, `last_synced_at` (und nach Vollabgleich `last_full_sync_at`, `force_full_sync = 0`) speichern. Bricht der Lauf ab, wird beim nächsten Mal derselbe Bereich erneut geholt (idempotent).
5. **Abschluss:** `sync_state` schreiben (`last_attempt_at`; `last_success_at` nur ohne Lauf-Abbruch; `offline`; `last_upload_failed`; `problem`), `SyncReport` mit `SyncOutcome` (`SUCCESS`, `PARTIAL` bei Upload-Phasen- oder Objektfehlern, `OFFLINE`, `AUTH_INVALID`, `FAILED`) veröffentlichen. Erinnerungen über `ReminderRefresher` (8.8).
6. **Themenfarbe (DA-01, DA-07, AP-38):** Nach jedem abgeschlossenen Lauf mit `SUCCESS` oder `PARTIAL` (`coordinator.lastReport`) ruft die Verdrahtung `ServerThemeService.refresh()` (9.5), um die Akzentfarbe des Servers zu aktualisieren. Das gehört nicht zur `SyncEngine`: `sync_state` und `SyncReport` bleiben unberührt, ein Fehler lässt die gespeicherte Farbe stehen. Bei `OFFLINE`, `AUTH_INVALID` und `FAILED` gibt es keinen Aufruf. Der Dienst fragt nach einer gespeicherten Antwort höchstens alle 10 Minuten wieder (9.5), nicht bei jedem Lauf. Den zweiten Auslöser (Konto erscheint, einmal bei jedem Start der App) beschreibt 9.5; beide hängen an `NcPlatform.watchServerTheme` (über `ServerThemeTriggers`), nicht an der `SyncEngine`.

### 7.6 Warteschlange (SY-04)

- Höchstens eine Zeile pro Objekt. Hochgeladen wird immer der **aktuelle** Rohtext des Objekts, nicht ein gespeicherter Zwischenstand.
- Zusammenfassen (alles in der Transaktion der lokalen Änderung):

| Vorher | Neue lokale Aktion | Ergebnis |
|---|---|---|
| nichts | Anlegen oder Ändern | `PUT` ans Ende |
| nichts | Löschen, `etag` gesetzt | Grabstein: `deleted = 1`, `DELETE` ans Ende |
| `PUT`, `etag` NULL, `ever_sent = 0` | Löschen | Objekt und Zeile sofort entfernen (nie gesendet) |
| `PUT`, `etag` NULL, `ever_sent = 1` | Löschen | Grabstein: `deleted = 1`, `DELETE` ans Ende (M4; läuft ein `PUT` gerade, übernimmt 7.5 Schritt 3.3 den ETag) |
| `PUT` | Ändern | `PUT`, Zeile behält ihre Stelle (Stand der Umsetzung, siehe unten) |
| `PUT`, `etag` gesetzt | Löschen | Grabstein, `DELETE` (Stelle der Zeile bleibt, siehe unten) |
| Konflikt | Ändern | Inhalt wird aktualisiert, Zeile bleibt blockiert bis zur Wahl |
| abgewiesen (`REJECTED`) | Ändern | Zustand wieder `PENDING`, `attempts = 0`, Zeile ans Ende (neuer Versuch mit neuem Inhalt) |
| abgewiesen | Löschen | wie die Zeilen oben je nach `etag`/`ever_sent` |

- Mehrteilige Aktionen werden in einer Transaktion in fester Reihenfolge eingereiht: Serie teilen = neue Serie, dann alte; Kalender wechseln = Anlegen im Zielkalender (gleiche UID, neue Adresse), dann Löschen im alten; Import mehrerer Termine = Dateireihenfolge. Grund: lieber kurz doppelt als kurz verloren. Wird ein Teil davon abgewiesen (M6), läuft der Rest trotzdem; der abgewiesene Teil bleibt lokal sichtbar und in den Sync-Details.
- **Stand der Umsetzung (AP-04):** Eine zusammengefasste Zeile **behält ihre Stelle** in der Reihenfolge (`replaceOp`); nur eine neue Zeile wird hinten angehängt. Sonst könnte eine spätere Änderung am ersten Teil eines geordneten Paares (z. B. beim Serienteilen: neue Serie, dann alte) es hinter das zweite schieben. "Ans Ende" in der Tabelle oben gilt deshalb nur für Objekte, die noch keine Zeile haben; hat das Objekt schon eine (auch `PUT` zu `DELETE`), bleibt ihre Stelle.
- **Stand der Umsetzung (AP-13b, 7.6 und 7.7):** Die Reihenfolge geordneter Paare gilt auch für Grabsteine: Die Paar-Reihenfolge gilt auch für Grabsteine, erkannt über `RELATED-TO` mit `SIBLING`. `confirmUpload` liefert ein Dreiwertergebnis statt eines Wahrheitswertes (Einzelheiten im Quelltext von `:core`; der ETag wird laut Commit 811b7d0 immer übernommen).
- Neustart von App und Gerät: Die Zeilen liegen in der Datenbank, der nächste Lauf arbeitet sie ab.

### 7.7 Konflikte (SY-08) und abgewiesene Objekte

| Zustand | Auslöser | Nächster Zustand |
|---|---|---|
| `PENDING` (PUT) | 412 und `GET` 200 mit anderem Inhalt, oder Download meldet eine inhaltlich andere Fassung | `CONFLICT/MODIFIED_ON_SERVER` (Serverfassung gespeichert) |
| `PENDING` (PUT) | 412 bzw. Download mit **inhaltsgleicher** Fassung | `CLEAN` (kein Konflikt, M5) |
| `PENDING` (PUT, `etag` gesetzt) | 412 und `GET` 404, oder Download meldet Löschung | `CONFLICT/DELETED_ON_SERVER` |
| `PENDING` (DELETE) | 412 und `GET` 200, oder Download meldet Änderung | `CONFLICT/MODIFIED_ON_SERVER` mit `local_op = DELETE` |
| `CONFLICT/MODIFIED_ON_SERVER` | beide Seiten werden inhaltsgleich (z. B. gleiche Änderung im Web) | `CLEAN` |
| `CONFLICT/MODIFIED_ON_SERVER` | Wahl "Meine behalten" (`KEEP_MINE`) | `etag = server_etag`, `PENDING`, Zeile wieder aktiv (nächstes `PUT`/`DELETE` mit dem neuen ETag) |
| `CONFLICT/MODIFIED_ON_SERVER` | Wahl "Server übernehmen" (`TAKE_SERVER`) | `ics = server_ics`, `etag = server_etag`, `deleted = 0`, `CLEAN`, Zeile gelöscht |
| `CONFLICT/DELETED_ON_SERVER` | "Eigene Fassung behalten" (`KEEP_MINE`) | `etag = NULL`, `PENDING` (`PUT` mit `If-None-Match: *` an dieselbe Adresse; Nextcloud entfernt dabei den Papierkorbeintrag gleicher UID) |
| `CONFLICT/DELETED_ON_SERVER` | "Löschung übernehmen" (`TAKE_SERVER`) | Objekt lokal entfernen |
| jeder Konflikt | "Später" | bleibt, Termin zeigt das Warnsymbol, Sync-Hinweis bleibt |
| `REJECTED` | in den Sync-Details "Erneut versuchen" | `PENDING`, `attempts = 0` |
| `REJECTED` | in den Sync-Details "Server-Fassung übernehmen" | mit `etag`: Serverfassung holen, `CLEAN`; ohne `etag` (nie angenommen): Objekt lokal entfernen |

Der Konfliktdialog (`docs/DESIGN.md` 6.17: zwei Spalten "Deine Version" und "Server-Version" mit markierten Unterschieden) bekommt beide Fassungen als `ConflictView` (3.5). Mehrere Konflikte werden nacheinander angeboten.

### 7.8 Fehlerklassen (SY-07, KO-04, M6)

| Ursache | `RemoteFailure` | Ebene | Reaktion | Sichtbar |
|---|---|---|---|---|
| `UnknownHostException`, `ConnectException`, `SocketTimeoutException`, `NoRouteToHostException`, Verbindungsabbruch | `Unreachable` | Lauf | Abbruch, `offline = 1` | Hinweis "Offline" (kein Fehler), bei manuellem Sync Snackbar KO-05-Text |
| `SSLHandshakeException`, `SSLPeerUnverifiedException`, `CertificateException` | `Certificate` | Lauf | Abbruch, Problem `CERTIFICATE` | Sync-Details; bei manuellem Sync Snackbar |
| 401 | `AuthInvalid` | Lauf | Abbruch, Konto `AUTH_INVALID`, Wipe-Prüfung | Hinweis "Anmeldung abgelehnt" mit Aktion (KO-04) |
| 429 | `Throttled` | Lauf | Abbruch, nächster Auslöser versucht erneut | Sync-Details, bei manuellem Sync Snackbar |
| 503 | `ServerError(503)` | Lauf | wie 429 (Wartungsmodus) | wie 429 |
| 507 | `InsufficientStorage` | Upload-Phase | Hochladen endet, Herunterladen läuft | Problem `STORAGE_FULL` in Sync-Details und Snackbar |
| 500, 502, 504 bei `PUT`/`DELETE` | `ServerError` | Objekt | `attempts + 1`, Upload-Phase endet; ab 5 Versuchen `REJECTED` | nach 5 Versuchen Notiz und Sync-Details |
| 400, 405, 409 (andere), 413, 415, 422 | `Rejected(status)` | Objekt | sofort `REJECTED`, nächste Zeile | Notiz `OBJECT_REJECTED`, Sync-Details, Termin zeigt Hinweis in der Detailansicht |
| 403 bei `PUT`/`DELETE` | `Forbidden` | Objekt oder Kalender | Rechte lesen; ohne Schreibrecht `WRITE_REVOKED`, sonst `REJECTED` | Notiz |
| 403 `valid-sync-token` | `InvalidSyncToken` | Kalender | Vollabgleich | nichts |
| 404 Sammlung | `NotFound` | Kalender | zählt wie "fehlt in der Liste" (7.5 Schritt 2) | erst nach Bestätigung Notiz |
| 412, 409 `no-uid-conflict` | Ergebnis von `put`/`delete` | Objekt | 7.5 Schritte 3.4 und 3.5 | ggf. Konflikt-Hinweis |
| unlesbare Antwort, Weiterleitung | `Protocol` | Lauf | Abbruch | Sync-Details |

**Stand der Umsetzung (AP-03 und AP-08 nach Review):**

- Ein TLS-Fehler ist nur dann `Certificate`, wenn wirklich eine Zertifikats- oder Host-Namen-Prüfung gescheitert ist (Ursache oder unterdrückte Ausnahme enthält ein Zertifikatsproblem, oder `SSLPeerUnverifiedException`). Jeder andere TLS-Fehler, auch eine während des Handshakes abgebrochene Verbindung, zählt als `Unreachable`. Die Zeile `SSLHandshakeException` in der Tabelle ist entsprechend eingeschränkt zu lesen.
- OkHttp probiert alle Adressen eines Hosts und meldet nur den letzten Fehler; die früheren hängen als unterdrückte Ausnahmen daran. Ein Zertifikatsfehler kann sich so hinter "Verbindung abgelehnt" verstecken (z. B. IPv6 zuerst, IPv4 danach). Der `FailureClassifier` prüft deshalb auch die unterdrückten Ausnahmen (begrenzt).
- Der Nextcloud-Client verweigert Anfragen an jeden anderen Ursprung als den des Kontos (Basic-Auth geht nur dorthin).
- Zusätzliche `ProtocolIssue`-Codes: `TRUNCATED` (Antwort mit 507-Eintrag für die Sammlung, wird nie angewendet), `UNSUPPORTED_REPORT` (REPORT nicht unterstützt) und `ANSWER_LOST` (die einmalige 200-Antwort des Login Flows ging verloren).

**Stand der Umsetzung (AP-13a und AP-13b nach Review):** Protokollfehler und 500, 502, 504 bei einem `REPORT` gelten auf Kalenderebene (der Lauf endet als `PARTIAL`, die anderen Kalender laufen weiter). Nur 503 und 429 (sowie offline, Zertifikat und 401) beenden den ganzen Lauf. Je Kalender gibt es eine Wartezeit von 6 Stunden nach einem solchen Fehler. Ein Kalender, der in der Liste fehlt, wird erst nach 24 Stunden zwischen zwei Beobachtungen lokal entfernt; verschwindet mehr als die Hälfte der Kalender auf einmal, gilt die Antwort als unplausibel und nichts wird entfernt. Verlust der Schreibrechte: Neue, noch nie hochgeladene Termine werden nicht gelöscht, sondern als `REJECTED` behalten. Nicht lesbare Termine vom Server erscheinen als Hinweis in den Sync-Details.

Keine dieser Meldungen enthält Ausnahmetexte, Adressen oder Termininhalte (SE-02); Notizen enthalten nur Kalendername, Termintitel und Anzahl (Nutzerdaten in der Oberfläche, nie in Logs). Die Zuordnung Ausnahme bzw. Status zu Fehlerklasse ist eine reine Funktion in `:remote` (`FailureClassifier`) mit Tabellentest.

### 7.9 Auslöser (SY-05, SY-06) und Wiederholungsmerker

| Auslöser | Umsetzung |
|---|---|
| Start der App | `MainActivity.onStart`: Lauf, wenn der letzte Versuch älter als 5 Minuten ist oder Änderungen warten |
| Nach jeder eigenen Änderung | `SyncScheduler.requestSoon(LOCAL_CHANGE)`: setzt den Wiederholungsmerker im Koordinator und reiht die einmalige WorkManager-Arbeit `sync-now` ein (`ExistingWorkPolicy.KEEP`, beschleunigt mit `setExpedited`, Rückfall normal, Bedingung Netz verbunden). Läuft auch zu Ende, wenn die App sofort verlassen wird |
| Hintergrund-Intervall | `PeriodicWorkRequest` 15 Minuten oder 1 Stunde, Bedingung Netz verbunden, eindeutiger Name `sync-periodic` (`UPDATE` bei Intervallwechsel); "Nur manuell" löscht die Arbeit. Standard 1 Stunde (SY-06) |
| "Jetzt synchronisieren" | `runUntilIdle(MANUAL)` im App-Bereich, Ergebnis als Snackbar |
| Netz kommt zurück (nur im Vordergrund) | `ConnectivityManager.registerDefaultNetworkCallback`, solange eine Activity läuft: Lauf, wenn Änderungen warten oder der letzte Lauf "offline" war (z. B. VPN eingeschaltet) |

**Stand der Umsetzung (AP-26):** Der Start-Auslöser ist `NcPlatform.onAppForeground()`, aufgerufen aus `MainActivity.onStart` (über `NcPlatformAdapter`). Die Methode läuft nur, wenn der letzte Versuch älter als 5 Minuten ist oder Änderungen warten (7.9, Tabelle); schnelles Wechseln zwischen Apps löst keinen Abgleich aus. Die Update-Prüfung beim Start (UP-01, höchstens einmal in 24 Stunden) ist davon getrennt.

**Keine verlorenen Weckrufe (m10):** `request(trigger)` setzt zuerst `rerun = true` (atomar) und startet dann einen Läufer. Der Läufer macht `mutex.withLock { while (rerun.getAndSet(false)) run() }`. Jede Anfrage, die während eines Laufs kommt, wird nach dessen Ende unter derselben Sperre gesehen; eine Anfrage nach der letzten Prüfung startet ihren eigenen Läufer, der auf die Sperre wartet. WorkManager-Worker rufen `runUntilIdle` im selben Prozess auf; `KEEP` verwirft eine doppelte Arbeit, der Merker trägt die Anfrage trotzdem.

Kein Worker wiederholt sich bei "nicht erreichbar" selbst (`Result.success()`), damit Hintergrundarbeit nur im eingestellten Intervall läuft (Abschnitt 16, Akku). `AuthInvalid` beendet ebenfalls ohne Wiederholung.

### 7.10 Was die Oberfläche beobachtet (SY-09, SY-10)

`SyncCoordinator.overview` liefert `SyncOverview` (Typ aus `:model`, 3.5) aus `sync_state`, `pendingCount`, Konflikt- und Abweisungsanzahl, Kontozustand und Laufzustand. Der Sync-Hinweis der Hauptansicht ist eine reine Funktion `syncHint(overview, now)` in `:app` (Rangfolge, nur einer gleichzeitig):

1. Anmeldung abgelehnt (Warnfarbe, tippen = erneut anmelden)
2. Konflikt (Warnfarbe, "Konflikt - hier tippen zum Lösen")
3. Offline, mit Anzahl wartender Änderungen, falls welche warten
4. Wartende Änderungen ohne Offline, nur wenn die älteste länger als 60 s wartet oder `lastUploadFailed` (kein Aufblinken bei jedem Speichern, Annahme 14.1 Nr. 16). Damit die 60 s ohne neues Datenbankereignis greifen, kombiniert das Modell `overview` mit einem Takt (`ticker` alle 15 s, nur solange `pendingCount > 0`).
5. sonst nichts

Abgewiesene Objekte erscheinen nicht im Hinweis (kein Handeln in der Hauptansicht möglich), sondern als einmalige Snackbar (Notiz) und dauerhaft in den Sync-Details.

Sync-Details (SY-10, Einstellungen > Synchronisation): letzter erfolgreicher Sync, Anzahl wartender Änderungen, Art eines bestehenden Fehlers (Text je `SyncProblem`), Liste der Notizen bis zur Bestätigung ("OK" setzt `acknowledged`) und der abgewiesenen Termine mit "Erneut versuchen" und "Server-Fassung übernehmen" (7.7), Intervall, "Jetzt synchronisieren". Jede Notiz erscheint außerdem einmal als Snackbar (`snackbar_shown`).

### 7.11 Abmelden (KO-06)

Beschrieben ist das Abmelden des **aktiven** Kontos. Mit mehreren Konten (16) gilt: Alle Löschschritte betreffen nur den Slot dieses Kontos (16.2), die Geräte-Einstellungen und die anderen Konten bleiben. Der Zustand "Abmelden läuft" steht im Eintrag des Kontos im Konten-Verzeichnis (`teardown`), nicht mehr in `AppSettings.teardownPending` (16.9). Nach Schritt 7 kommt das zuletzt benutzte andere Konto hoch, nur ohne weitere Konten beginnt die Einrichtung. Das Abmelden eines **nicht aktiven** Kontos läuft ohne Neustart über `InactiveAccounts` (16.9).

1. `pendingChangesForLogout()` liefert die Zahl wartender und abgewiesener Änderungen. Größer 0: Dialog mit Anzahl (`docs/DESIGN.md` 6.13, "Abmelden?").
2. Nach Bestätigung: Sync-Koordinator sperren und laufenden Lauf abbrechen, WorkManager-Arbeiten löschen (`SyncScheduler.cancelAll`).
3. Ist der Server erreichbar: `DELETE {basis}/ocs/v2.php/core/apppassword` mit `OCS-APIRequest: true`, Zeitlimit 5 s, Ergebnis egal.
4. Alarm abmelden (`AlarmScheduler.scheduleNext(null)`), alle Benachrichtigungen der App entfernen (`ReminderNotifier.cancelAll`).
5. Datenbank schließen und über `LocalDataWiper` löschen (`nckalender.db`, `-wal`, `-shm`, `objects/`, der Kartenzwischenspeicher `mbgl-offline.db` mit `-journal`, `-wal`, `-shm`), Zugangsdaten und Keystore-Schlüssel löschen, laufenden Login löschen, `cacheDir/updates` leeren.
6. Geräte-Einstellungen (Darstellung, Wochenbeginn, KW, Dauer, Standarderinnerungen, Intervall) bleiben (Annahme 14.1 Nr. 12).
7. Route wechselt zur Einrichtung.

**Stand der Umsetzung (AP-26):** Der Dialog erscheint immer, auch bei 0 wartenden Änderungen (Abweichung von Schritt 1, Annahme in `PROJEKTSTAND.md` Abschnitt 5); bei Anzahl größer 0 nennt er sie. Nach dem Abmelden und nach einem Fern-Wipe startet die App den Prozess neu: `RestartActivity` (nicht exportiert, `android:process=":restart"`, ohne Oberfläche) startet die Start-Activity und beendet den alten Prozess; bleibt das aus, beendet ein Notfall-Beenden den alten Prozess nach einer Frist (Rückfall). Bleibt das Löschen der lokalen Daten unvollständig, zeigt die App "Erneut versuchen" (`NcPlatform.retryTeardown`).

### 7.12 Netzwerk und Sicherheit (SE-01 bis SE-03)

- Nur `https`: Eingabe, Weiterleitungen, Login-URLs, Server-URL und GitHub-Adressen werden geprüft. `res/xml/network_security_config.xml`: `cleartextTrafficPermitted="false"`, Vertrauensanker nur `system` (keine Nutzerzertifikate). Kein eigener `TrustManager`, keine Ausnahme (SE-01).
- Weiterleitungen (m8): Nextcloud-Client für DAV und Login Flow `followRedirects(false)` (eine Weiterleitung bei DAV-Methoden ist unerwartet, Ergebnis `Protocol`); nur die Serverprüfung (`status.php`, 7.2 Schritt 2) folgt `https`-zu-`https`-Weiterleitungen und übernimmt die Endadresse als Basis. GitHub-Client `followRedirects(true)`. Überall `followSslRedirects(false)`, damit kein Wechsel zu `http` passiert.
- Zeitlimits: interaktiv (Einrichtung, manuelle Aktionen) Verbindung 8 s, Lesen 30 s, Aufruf 60 s; Hintergrund Verbindung 8 s, Lesen 60 s (große Antworten beim ersten Sync).
- Kein HTTP-Logging, kein `android.util.Log`, keine Absturzberichte. Ausnahmetexte werden nie angezeigt oder gespeichert, nur Fehlerklassen (SE-02).
- Verbindungen (SE-03) nur zu: der Basis-URL aus dem Konto; `api.github.com` und `github.com` für die Update-Prüfung; den Download-Hosts der Release-Dateien, auf die GitHub weiterleitet (`*.githubusercontent.com`, z. B. `objects.githubusercontent.com` und `release-assets.githubusercontent.com`). Der GitHub-Client prüft jeden Host jeder Weiterleitung gegen diese Liste (Interceptor) und bricht sonst ab. Keine Telemetrie. Abonnements laufen ab Stufe 2 über den Server (Header `X-NC-CalDAV-Webcal-Caching: On`), nicht über fremde Adressen.
- **Karte im Formular (TE-03, ab 10.12.2026):** Zusätzlich `tiles.openfreemap.org` (Stil, Kacheln, Schriften) und `nominatim.openstreetmap.org` (Suche und Adresse), und zwar nur, solange die Karte offen ist. Beide Clients aus `:remote` erlauben genau diese Hosts (Namensvergleich ohne Unterdomänen; `HostPolicy` prüft auch den Port, nur 443), nur https, ohne Weiterleitungen, mit dem User-Agent aus 7.1; die `Call.Factory` für MapLibre ist der einzige OkHttp-Typ, der `:remote` verlässt (3.2). An Nominatim gehen nur Suchtext und Kartenposition. Regeln des Dienstes in `PlaceLookup` (9.11): höchstens eine Anfrage pro Sekunde für die ganze App (mindestens 1,1 s), nie während des Tippens, Zwischenspeicher, 10 Minuten Pause nach 403, 429, 418 oder 509 (länger bei `Retry-After`, verdoppelt bis 24 Stunden, nach Erfolg zurückgesetzt, in den Einstellungen gespeichert). `www.openstreetmap.org/copyright` wird nur im Browser geöffnet, nur auf Tipp auf die Quellenangabe. Der Kartenzwischenspeicher `mbgl-offline.db` liegt im App-Ordner und wird beim Abmelden gelöscht (`AndroidLocalDataWiper`, 7.11).

---

## 8. Erinnerungen

### 8.1 Grundsatz (ER-11, ER-12)

Erinnerungen entstehen **nur** aus den VALARMs im Termin, so wie der Server ihn liefert. Es gibt keinen lokalen Erinnerungsspeicher pro Nutzer. Folgen aus dem Serververhalten (`prototyp-ergebnisse.md` 4, am Server zu prüfen):

- Geteilte Lese-Schreib- und Gruppenkalender: Eine Erinnerung steht im gemeinsamen Termin und gilt für alle. Das Formular zeigt dort den Hinweis aus dem früheren Dummy ("In geteilten und Gruppenkalendern werden Erinnerungen mit dem Termin gespeichert und können für alle Nutzer des Kalenders gelten.").
- Nur-lesen-Freigaben: Der Server entfernt VALARMs beim Lesen, es gibt dort keine Erinnerungen, die App baut keinen Ersatz.
- Liefert der Server in einem nur lesbaren Kalender doch VALARMs (z. B. Geburtstagskalender), werden sie wie alle anderen eingeplant.

### 8.2 Berechnung (`core.reminder.ReminderPlanner`)

1. Für jedes Vorkommen eines nicht gelöschten Objekts, dessen Ende nach `jetzt - 1 Tag` liegt und dessen Beginn vor dem Fensterende: Alarme der wirksamen Komponente (bei Überschreibungen deren eigene Alarme) lesen. Zeilen entstehen für **alle** Kalender; ausgeblendete Kalender (ER-06) und Grabsteine filtern die Abfragen `nextTrigger` und `selectDue` (5.4). So braucht Ein-/Ausblenden keinen Neuaufbau, nur eine Neuplanung (m11).
2. Auslösezeit nach 6.9 (Kalendertage als Ortszeit, Zeitanteile genau, m5): relativ zu Beginn oder Ende des Vorkommens; ganztägig ab 0:00 des ersten Tages in der Gerätezone; absolut als fester Zeitpunkt (bei Serien nur einmal); `REPEAT`/`DURATION` ergeben weitere Zeilen.
3. Nur `DISPLAY` und `AUDIO` (6.9).
4. Zeilen je Objekt ersetzen (nach jeder Änderung des Objekts; alle nach Zeitzonenwechsel oder Fenstererweiterung). Dabei bleibt `planned_at` einer Zeile mit gleichem Schlüssel erhalten (`INSERT ... ON CONFLICT DO UPDATE` ohne `planned_at`), neue Zeilen bekommen `planned_at = jetzt`. **Stand der Umsetzung:** Ändert sich `trigger_utc` einer Zeile, wird `planned_at` ebenfalls auf jetzt gesetzt (siehe 5.4).
5. `nextTrigger(now)`: frühester Auslöser nach `now`, der noch nicht in `fired_reminder` steht.
6. `due(now)` (`selectDue`): Auslöser bis `now + 30 s`, noch nicht ausgelöst, **vor** seiner Fälligkeit schon bekannt (`planned_at <= trigger_utc`) und Vorkommen noch nicht vorbei (`occurrence_end_utc > now`; **Stand der Umsetzung:** oder Auslöser höchstens eine Gnadenfrist alt, damit eine Erinnerung am Ende eines Termins ohne Dauer noch zugestellt wird, 5.4). Damit werden verpasste Erinnerungen (Gerät aus, App beendet) nachgeholt, solange der Termin läuft oder noch kommt (Annahme 14.1 Nr. 9, ohne Kennzeichen "verspätet"). Eine Erinnerung, die erst nach ihrem Auslösezeitpunkt entsteht (z. B. Termin in 5 Minuten mit Erinnerung 15 Minuten vorher), wird nicht nachträglich gezeigt.

Rein in `:core`, mit `MutableClock` auf der JVM testbar.

**Stand der Umsetzung (AP-16 nach Review):**

- Der Planungshorizont ist `min(Fensterende, Beginn des nächsten Monats + 24 Monate)`.
- Geplant wird über gespeicherte Planungsmarken (`reminder_planned` je Objekt); ein Objekt ohne Marke wird neu berechnet, eine Zonenänderung löscht die Marken.
- Bei einem Neuaufbau wegen der Zone bleiben bereits ausgelöste Schlüssel erhalten (Übertrag der `fired_reminder`-Schlüssel auf die neuen Zeilen), damit nichts doppelt erscheint.
- Termine, die das Handy erst nach der Erinnerungszeit erfährt (z. B. offline), erinnern noch, solange sie laufen, wenn sie vor der Erinnerungszeit angelegt wurden (`CREATED`, `DTSTAMP`, `LAST-MODIFIED`). Geänderte Einzeltermine einer Serie ohne eigene Erinnerung erben die der Serie nicht (RFC 5545).
- Karenz verpasster Erinnerungen: 30 Minuten (gilt auch für Termine ohne Dauer).

### 8.3 Planen beim System (`:platform`)

- Berechtigung **`USE_EXACT_ALARM`** (normale Berechtigung, bei der Installation erteilt, nicht widerrufbar, für Kalender gedacht; Play-Richtlinie spielt bei GitHub-Verteilung keine Rolle). `SCHEDULE_EXACT_ALARM` wird nicht deklariert.
- Immer nur **ein** Alarm beim System: `AlarmManager.setExactAndAllowWhileIdle(RTC_WAKEUP, nextTrigger, pendingIntent)`, `PendingIntent` auf `ReminderAlarmReceiver` (nicht exportiert), feste Request-Id, `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT`. Kein nächster Auslöser = `cancel`.
- Vor dem Planen `canScheduleExactAlarms()` prüfen; ist es unerwartet `false`, wird `setAndAllowWhileIdle` benutzt und der Berechtigungsstatus zeigt "nicht erlaubt" (8.6).
- `setAlarmClock` wird nicht verwendet (Wecker-Symbol, für Wecker gedacht).

### 8.4 Zustellen und Planen: ein Weg für alle Auslöser (ER-03, ER-05, M3)

Jeder Weg, der Erinnerungen plant, ruft **dieselbe** Funktion `ReminderService.deliverDueAndSchedule(now)`:

1. `due(now)` lesen, je Treffer Benachrichtigung zeigen und `fired_reminder` schreiben (in dieser Reihenfolge je Erinnerung, damit nach einem Abbruch höchstens eine doppelt erscheint, keine fehlt).
2. `fired_reminder` älter als 14 Tage löschen.
3. `nextTrigger(now)` beim System planen (8.3) bzw. abmelden.

Aufrufer: `ReminderAlarmReceiver` (Alarm fällig), `RescheduleWorker` (Neustart, Uhrzeit, Zeitzone, App-Update, 8.6), jeder App-Start, das Ende jedes Sync-Laufs und jede eigene Änderung (über `ReminderRefresher`, 8.9), Ein- und Ausblenden eines Kalenders.

**Stand der Umsetzung (AP-16 und AP-18 nach Review):** Die Reihenfolge ist zustellen, auffrischen (Zeilen der geänderten Objekte), reparieren (fehlende oder veraltete Planung), zustellen. Schlägt eine Benachrichtigung fehl, wird die Erinnerung nicht als ausgelöst markiert und der Alarm in 1 Minute neu gesetzt. Es erscheinen höchstens 10 Erinnerungen einzeln, der Rest als eine Sammelmeldung. Erinnerungen vibrieren.

Benachrichtigung:

- `ReminderAlarmReceiver.onReceive`: `goAsync()`, auf einem IO-Dispatcher `deliverDueAndSchedule(now)` (unter 10 s).
- Kanal `reminders` ("Erinnerungen"), Wichtigkeit hoch, Kategorie `CATEGORY_EVENT`, Standardton. Inhalt: Titel des Termins, Text Zeit (z. B. "Heute, 14:00 - 15:00") und Ort, `setWhen` = Beginn. Sichtbarkeit `VISIBILITY_PRIVATE` mit öffentlicher Fassung "Termin-Erinnerung" (Systemeinstellung "sensible Inhalte" entscheidet, Annahme 14.1 Nr. 17). Notification-Id = stabiler Hash aus UID, `recurrence_key`, `alarm_key`.
- Tippen (ER-04): `PendingIntent` auf `MainActivity` mit Aktion `de.lulurobb.nckalender.OPEN_OCCURRENCE`, Extras Objekt-Id, UID und `recurrence_key`, `setAutoCancel(true)`. Die App öffnet die Detailansicht genau dieses Vorkommens (bei Serien der betreffende Termin). Ist das Objekt weg (Id oder UID), Snackbar "Termin nicht mehr vorhanden". Wegwischen verwirft. Keine Aktionen (kein Schlummern, keine Navigation).

### 8.5 Neuplanung bei Systemereignissen (ER-05)

`SystemEventsReceiver` (exportiert, nur geschützte Systemaktionen) für `BOOT_COMPLETED` (Berechtigung `RECEIVE_BOOT_COMPLETED`), `TIME_SET`, `TIMEZONE_CHANGED` und `MY_PACKAGE_REPLACED`. Er startet eine beschleunigte einmalige WorkManager-Arbeit `reschedule` (`RescheduleWorker`):

1. Bei geänderter Zone: zonenabhängige Vorkommen und alle Erinnerungszeilen neu berechnen (5.3 Regel 4).
2. Fenster nachziehen.
3. `deliverDueAndSchedule(now)` (8.4): zuerst verpasste Erinnerungen zustellen, dann den nächsten Alarm planen.

Der App-Start macht dasselbe (Sicherheit, z. B. nach "Beenden erzwingen", das alle Alarme löscht und nicht behebbar ist).

**Stand der Umsetzung (AP-18):** Die Empfänger sind im Manifest `exported="false"`. Das genügt auch für `SystemEventsReceiver`, weil geschützte Systemsendungen (`BOOT_COMPLETED` usw.) einem nicht exportierten Empfänger zugestellt werden; "exportiert" im Text oben ist damit überholt.

### 8.6 Berechtigungen (ER-07)

`PermissionState(notificationsAllowed, exactAlarmsAllowed)` (`:model`) aus `NotificationManager.areNotificationsEnabled()` und `AlarmManager.canScheduleExactAlarms()` über den Port `PermissionReader`, neu gelesen bei jedem Fortsetzen der Activity (`AppScreens.onResumed()` -> `platform.refreshPermissions()`; bei einer Drehung entfällt das, dort können sich Rechte nicht ändern). Die Seite "Berechtigungen" liest nach ihren eigenen Aktionen noch einmal (`rememberPermissionActions(onChanged)`), es gibt keinen Auffrischer je Seite.

- Benachrichtigungen: erster Druck auf "Erlauben" fragt `POST_NOTIFICATIONS` per Laufzeitdialog; ist sie dauerhaft abgelehnt, öffnet der Button `Settings.ACTION_APP_NOTIFICATION_SETTINGS`.
- Genaue Alarme: mit `USE_EXACT_ALARM` gibt es keinen Schalter im System. Die Zeile zeigt "Erlaubt"; nur wenn `canScheduleExactAlarms()` doch `false` liefert, erscheint "Erlauben" (App-Infos, `ACTION_APPLICATION_DETAILS_SETTINGS`). Keine Zeile für Samsungs Akku-Einstellung im MVP (Annahme 14.1 Nr. 2).
- Erreichbar in der Einrichtung ("Fast geschafft") und unter Einstellungen > Berechtigungen (eigene Unterseite `SettingsPage.PERMISSIONS`, eigene Gruppe in der Wurzel zwischen "Synchronisation" und "App"). Einrichtung und Einstellungen benutzen dieselbe Zeile ("Noch nicht erlaubt", gefüllter Knopf "Erlauben", ganze Zeile tippbar). Der Wert der Wurzelzeile ("Alles erlaubt", "Benachrichtigungen nicht erlaubt", "Genaue Alarme nicht erlaubt", "Zwei Berechtigungen fehlen") und die Warnfläche auf der Seite Erinnerungen (Textbutton "Berechtigungen") kommen aus demselben `PermissionState`.

### 8.7 Standarderinnerungen (ER-02, ES-05, ES-06)

- Nur an selbst angelegten Terminen: Formular "Neuer Termin" (Plus-Button, Entwurf, Doppeltippen, langes Drücken im Monat) und "Zum Kalender hinzufügen" anderer Apps (IM-03, das Formular zeigt sie, der Nutzer kann sie entfernen). Nicht beim Import von Dateien, nicht beim Verschieben (Annahme 14.1 Nr. 14).
- Mit Uhrzeit: ES-05; ganztägig: ES-06. Wechselt der Nutzer im neuen Formular "Ganztägig", wird die vorbelegte Standarderinnerung gegen die andere getauscht, solange er die Erinnerungen nicht selbst geändert hat.
- Auch in geteilten Kalendern mit Schreibrecht (ER-11), mit Hinweis im Formular.

### 8.8 Einladungen

Erinnerungen an Einladungen (14.1 Nr. 7) werden wie alle anderen aus dem Termin geplant. Da Einladungen im MVP nur lesbar sind, lassen sich ihre Erinnerungen nicht ändern (TN-03/TN-04 kommen mit Stufe 2).

### 8.9 Nach Sync oder eigener Änderung

`EventService` und `SyncEngine` kennen nur den Haken `ReminderRefresher` (in AP-12 mit No-op-Umsetzung angelegt, M1). Die echte Umsetzung aus AP-16 baut die Zeilen der geänderten Objekte neu und ruft `deliverDueAndSchedule(now)`. Ein-/Ausblenden ruft nur `deliverDueAndSchedule(now)`. Abmelden ruft `AlarmScheduler.scheduleNext(null)` und `ReminderNotifier.cancelAll()`.

---

## 9. Oberfläche

### 9.1 Muster (wie KeyPass)

- Zwei Activities: `MainActivity` (die App) und `ExternalEventActivity` (Aufrufe von außen, 10.1). Beide nutzen dieselben Modelle und Bildschirme.
- Genau ein `ViewModel` je Activity: `state/AppViewModel` hält die `AppPlatform`-Umsetzung und `AppController`. `AppController` hält die Modelle aller Bildschirme und den Overlay-Zustand (Dialog, Sheet, Seitenleiste).
- Pro Bildschirm in `ui/<bereich>/`: `<Bereich>Model.kt` (Zustandshalter, kein `ViewModel`, Konstruktor mit `platform: AppPlatform`, `scope`, `time: TimeSource`, `messages: AppMessages`, optional `computeDispatcher`, `StateFlow`s, rein JVM-testbar), `<Bereich>Route.kt` (sammelt Flows, ruft Screen), `<Bereich>Screen.kt` (zustandslos, nimmt Zustand und Lambdas, auch in der Galerie).
- Ein Snackbar-Platz: `AppMessages` (`StateFlow<UiMessage?>`, `post`, `dismiss`), `UiMessage` als `sealed interface` mit Textschlüssel und optionaler Aktion ("Rückgängig"), Abbildung von Ergebnissen in `state/MessageMapping.kt` und `state/SyncMapping.kt`.
- `TimeSource` (Uhr und Zone, Zone bei jedem Zugriff neu gelesen): `:app` hat eine eigene kleine Klasse wie KeyPass (`state/TimeSource.kt`), damit AP-06 nicht von `:core`-Paketen abhängt; in Tests `MutableClock`.

**`AppPlatform`** (in `state/AppPlatform.kt`) ist das Interface zwischen Oberfläche und `:platform`/`:core`. Es benutzt **nur Typen aus `:model`** (3.5) und Kotlin/Java-Standardtypen (M2). AP-06 legt es vollständig an, dazu `FakeAppPlatform` (Tests und Galerie). Die echte Umsetzung `NcPlatformAdapter` entsteht erst in AP-21, wenn alle `:core`- und `:platform`-Dienste fertig sind, und deckt dann alle Methoden ab; spätere Pakete ändern sie nur, wo ihre Bildschirme es brauchen.

```kotlin
interface AppPlatform {
    val account: StateFlow<AccountView?>
    val setup: StateFlow<SetupView>
    val settings: StateFlow<AppSettings>
    val calendars: StateFlow<List<CalendarInfo>>
    val syncOverview: StateFlow<SyncOverview>
    val lastSyncReport: StateFlow<SyncReport?>
    val notices: StateFlow<List<Notice>>
    val permissions: StateFlow<PermissionState>
    val update: StateFlow<UpdateState>
    val versionName: String

    // Views and detail
    fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>>
    fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?>
    fun conflicts(): Flow<List<ConflictView>>
    fun rejectedEvents(): Flow<List<EventDetail>>

    // Events (results and undo, 14.1 Nr. 6)
    suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields // TE-15, ER-02
    suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields?
    suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean): Set<SeriesScope>             // WH-05, 14.1 Nr. 13
    suspend fun createEvent(fields: EventFields): ChangeResult
    suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult
    suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult
    suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult
    suspend fun undo(token: UndoToken): ChangeResult
    suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice)
    suspend fun retryRejected(objectId: ObjectId)
    suspend fun takeServerVersion(objectId: ObjectId)

    // Calendars
    fun setCalendarHidden(id: CalendarId, hidden: Boolean)
    suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult   // KA-03: colour always goes to the server (setCalendarColor removed 2026-12-09)

    // Import (IM-02 to IM-05)
    suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview
    suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview
    suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult

    // Sync and notices
    fun requestSync(trigger: SyncTrigger)
    fun markNoticeShown(id: Long)
    fun acknowledgeNotice(id: Long)

    // Setup, account, settings, permissions, update
    fun submitServer(address: String)
    fun cancelLogin()
    fun startRelogin()
    suspend fun pendingChangesForLogout(): Int
    suspend fun logout()
    fun updateSettings(transform: (AppSettings) -> AppSettings)
    fun refreshPermissions()
    fun checkForUpdate()
    fun startUpdate()
}
```

### 9.2 Routen und Zurück (AN-18)

```kotlin
sealed interface AppRoute {
    data class Setup(val step: SetupStep) : AppRoute        // ServerEntry, Waiting, Permissions (also re-login)
    data class Main(val tab: MainTab, val settingsPage: SettingsPage?) : AppRoute
    data class Detail(val ref: OccurrenceRef) : AppRoute
    data class Form(val session: FormSessionId) : AppRoute
    data object Recurrence : AppRoute
    data object LocationPicker : AppRoute                   // map "Ort wählen" (TE-03), depth 3 above the form
    data class Import(val source: ImportSource) : AppRoute
    data object Licenses : AppRoute
    data class LicenseDetail(val id: String) : AppRoute
}

/** First match wins: 1 setup or re-login flow active, 2 first-run permission step open,
 *  3 top of the in-app stack, 4 the main view with tab and settings page. Never stored. */
fun computeRoute(account: AccountView?, setup: SetupView, firstRunPermissionsOpen: Boolean,
                 stack: List<InAppScreen>, tab: MainTab, settingsPage: SettingsPage?): AppRoute

/** UI state of the calendar tab; the persisted AppSettings.lastView (CalendarView) has no day view. */
sealed interface CalendarMode {
    data class WorkWeek(val monday: LocalDate) : CalendarMode
    data class Week(val start: LocalDate) : CalendarMode
    data class Month(val month: YearMonth, val selected: LocalDate?) : CalendarMode
    data class Day(val date: LocalDate) : CalendarMode
}
```

Die Tagesansicht ist kein Stapeleintrag, sondern ein Zustand der Kalenderansicht (`CalendarMode.Day(date)`, m11).

`SettingsPage` kennt die Unterseiten der Einstellungen, darunter ab 10.12.2026 `PERMISSIONS` (Seite "Berechtigungen", ER-07). Die Navigation ist flach (AN-18): Die Warnfläche der Seite Erinnerungen setzt `settingsPage` auf `PERMISSIONS`, Zurück führt von dort zur Einstellungs-Wurzel, nicht zurück zu Erinnerungen.

Zurück ist eine reine Funktion `backAction(state): BackAction` in `state/BackDispatch.kt`, erste passende Regel gewinnt:

1. Dialog offen: schließen (mit der Abbruch-Wirkung des Dialogs, z. B. Serienfrage "Abbrechen" setzt die Geste zurück).
2. Sheet offen: schließen.
3. Seitenleiste offen: schließen.
4. Auswahl oder Entwurf in Arbeitswoche/Woche: Auswahl beenden (Entwurf verwerfen, geänderten Termin speichern, ggf. Serienfrage, GE-02, GE-03).
5. Unterbildschirm auf dem Stapel: entfernen (Formular mit Änderungen: Dialog "Änderungen verwerfen?"). Die Karte "Ort wählen" (`AppRoute.LocationPicker`, Tiefe 3 über dem Formular) wird so entfernt (`PopScreen`) und lässt den Ortstext unverändert; nach einem Prozessende wird sie nicht wiederhergestellt.
6. Tagesansicht: zurück zum Monat des gezeigten Tages, dieser Tag ausgewählt (AN-05).
7. Konto-Bildschirm (Einstellungen > Konto), der aus dem Kalender geöffnet wurde, also über die Kontenauswahl "Konten verwalten" (Flag `accountFromCalendar`): zurück direkt zum Kalender (Tab Kalender), nicht zur Einstellungs-Wurzel. Über den Tab Einstellungen geöffnet gilt Regel 8.
8. Einstellungs-Unterseite: zurück zur Einstellungs-Wurzel.
9. Tab Einstellungen: Tab Kalender.
10. Sonst: kein eigener Handler, Android schickt die App in den Hintergrund (auch Predictive Back).

Ein einziger `BackHandler` in `AppRoot`, aktiv solange `backAction` nicht Regel 10 ist. Tabs, Seitenleiste, Plus-Button und Ansichtswechsel beenden eine bestehende Auswahl vorher wie Regel 4 (im früheren Dummy `guardSel`).

**App geht in den Hintergrund mit Auswahl (GE-03, M8, Annahme 14.1 Nr. 5):** Bei `ON_STOP` wird ein Entwurf verworfen und ein geänderter **Einzeltermin** sofort gespeichert. Ein geänderter **Serientermin** wird nicht gespeichert (die Serienfrage WH-05 kann im Hintergrund nicht erscheinen): Auswahl und geänderte Zeit bleiben im `AppController` (überlebt Hintergrund und Konfigurationswechsel), und bei `ON_START` erscheint die Serienfrage. Wurde der Prozess inzwischen beendet, ist die ungespeicherte Gestenänderung verloren (es wurde nichts gespeichert).

### 9.3 Theme und Tokens (`ui/theme`)

- Alle Tokens aus `docs/DESIGN.md` 2 bis 4 als Kotlin-Werte, hell und dunkel: `NcColors` (alle Farb-Tokens aus 2.1), `NcTypography` (Stufen aus 3, Systemschrift, Ziffern mit `fontFeatureSettings = "tnum"`), `NcDimens` (Abstände, Höhen, Trefferflächen aus 4), `NcShapes` (Radien), `NcElevation` (`el1`, `el3`, `lift`), `NcMotion` (`dur1` 100, `dur2` 200, `dur3` 300 ms, `easeOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)`, Schließen `CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)`).
- Bereitgestellt über `CompositionLocal`s und den Zugriff `NcTheme.colors`, `NcTheme.type` usw. (wie `MaterialTheme.colorScheme`).
- Zusätzlich ein abgeleitetes Material-3-`ColorScheme`, damit Material-Bausteine (Schalter, Textfeld-Cursor, Fortschritt) passen: `primary = accentFill`, `onPrimary = onAccent`, `primaryContainer = accentSoft`, `onPrimaryContainer = accent`, `background`/`surface = bg`, `surfaceContainer* = group`, `onSurface = label`, `onSurfaceVariant = label2`, `outline = outline`, `outlineVariant = sep`, `error = danger`, `inverseSurface = inverse`, `inverseOnSurface = onInverse`, `inversePrimary = inverseAccent`.
- Tokens ohne Material-Rolle (`bar`, `barSolid`, `glassSolid`, `grid`, `gridHalf`, `fill`, `fill2`, `fill3`, `press`, `label3`, `dayCircle`, `dayInk`, `now`, `warning`, `positive`, `pastFade`) gibt es nur in `NcColors`. Eigene Bausteine benutzen immer `NcTheme`, nie Material-Rollen direkt.
- Gedrückt-Rückmeldung als Material-Ripple (geändert 09.12.2026, `docs/DESIGN.md` 1, Punkt 4): auf allen anklickbaren Elementen, Gedrückt-Anteil 10 % (hell) bzw. 12 % (dunkel) der Inhaltsfarbe, 24 % auf gefüllten Flächen (gefüllter Button, Plus-Button, gewählter Chip, Aktion der Snackbar); runde Elemente (Icon-Buttons, Farbkreise, Wochentagskreise, Schalter-Knopf, Zähler-Knöpfe) mit rundem, ungebundenem Ripple (`FilledRipple`, `RippleConventionTest` prüft die Konvention); der Fokus zeigt sich am Fokusring. Das Token `press` bleibt für einzelne Flächen (es stammt aus dem früheren Dummy).
- Farbrechnung (Mischen, Kontrast, `inkFor` für DA-06, Abschwächen vergangener Termine um 35 %) als reine Funktionen in `viewlogic.color.ColorMath`, getestet auf der JVM.

### 9.4 Durchscheinende Leisten (DA-01, Haze)

- `ui/components/BarSurface.kt` ist die einzige Stelle, die Haze kennt. Parameter `material = Translucent | Opaque`.
- Der Inhalt der Hauptansicht und der Unterbildschirme trägt `Modifier.hazeSource(hazeState)`. Obere Leiste (mit Statusleistenbereich, Umschalter und Sync-Hinweis), Navigationsleiste (mit Gestenbereich), Fußleisten, Seitenleiste und Sheets zeichnen über `BarSurface` mit Unschärfe 20 dp und Tönung `bar` (hell 90 %, dunkel 88 %). Die Haze-2.x-API (`hazeSource`, `hazeBlur`, `HazeInput.Backdrop`, `HazeBlurStyle`) steht in `prototyp-ergebnisse.md` 6 und ist beim Einbau gegen die Doku von 2.2.0 zu prüfen.
- **Stand der Umsetzung (AP-06 nach Emulator-Prüfung):** Keine Sättigungsverstärkung hinter der Unschärfe. Seitenleiste und Sheets sind 94 % bzw. 92 % deckend statt 90 % bzw. 88 % (Abweichung vom damaligen Designkonzept, jetzt so in `docs/DESIGN.md` 2.4), weil sonst farbige Wolken der Termine durchschienen. Das Sheet malt unter der Unschärfe immer eine deckende Grundfläche und liegt über der Navigationsleiste.
- Deckender Rückfall (`docs/DESIGN.md` 2.4): `bar-solid` bzw. `glass-solid`. Er gilt bei eingeschaltetem Energiesparmodus (`PowerManager.isPowerSaveMode`, Annahme 14.1 Nr. 15) und über einen Schalter der Debug-Galerie ("Transparenz reduzieren"). Ergibt die Messung am Gerät ruckelnde Zeitachsen, wird `Opaque` zur Vorgabe (eine Zeile, 14.3).
- Deckend sind Dialoge (`glass-solid`), Menüs, Snackbar (`inverse`) und "Heute". Der Plus-Button ist seit dem 10.12.2026 (Entscheidung des Projektinhabers) ein Symbol-Button in der oberen Leiste, die Snackbar steht auf allen Tabs 12 dp über der Navigationsleiste (`SnackbarPlacement.ABOVE_NAV_BAR`).
- Sheets und Seitenleiste liegen **im selben Fenster** wie der Inhalt, sonst kann Haze nicht dahinter weichzeichnen: eigener `SheetHost` (Overlay in `AppRoot`, Ziehen am Griff schließt über `anchoredDraggable`, DA-05) und eigene Seitenleiste (von links, Abdunklung 32 % auch über der Navigationsleiste, öffnen nur über das Menü-Symbol, schließen über Abdunklung, Zurück, Wischen nach links; KA-07). Kein `ModalBottomSheet` (eigenes Fenster). Dialoge dürfen ein eigenes Fenster haben, weil sie deckend sind.
- Nichts Animiertes in den Quellbereich, wo vermeidbar (die Jetzt-Linie springt einmal pro Minute).

### 9.5 Akzent, Hell/Dunkel, Texte, Querformat

- **Akzent (DA-01):** Bei der Quelle "Hintergrundbild" (DA-07) liest `platform.system.SystemAccent` `android.R.color.system_accent1_600` (Ton 40, hell) und `system_accent1_200` (Ton 80, dunkel). `accent` = Ton 40 hell bzw. Ton 80 dunkel, `accentFill` = Ton 40 in beiden. `accentSoft`, `dayCircle`, `dayInk` werden wie im CSS abgeleitet (`AccentPalette.derive`); liegt `dayInk` auf `dayCircle` unter 4,5:1, wird `dayInk` schrittweise abgedunkelt (hell) bzw. aufgehellt (dunkel). Ohne lesbare Systemfarbe gilt Blau (`#0878BA` / `#29AEF7`). `now` und `danger` folgen dem Akzent nie. Ob One UI die Palette liefert: Offen (Gerät). Standardquelle ist seit der Akzentfarbe aus Nextcloud der Server (nächster Punkt).
- **Akzentquelle (DA-01, DA-07, AP-36 bis AP-39):** Die Einstellung `AppSettings.accentSource` (`AccentSource`: `NEXTCLOUD` Standard, `WALLPAPER`, `DEFAULT`, Schlüssel `accent_source`, geräteweit, D3) wählt, woher die zwei Töne der `AccentPalette` kommen (`docs/DESIGN.md` 2.2). Die Pipeline:
  - `:remote`: `ServerThemingClient` (`remote/ocs/`, Schnittstelle `ServerThemingApi.theming(): DavResult<ServerTheming?>`, über `RemoteApiFactory.serverThemingApi`) ruft `GET {Server}/ocs/v2.php/cloud/capabilities` mit `OCS-APIRequest: true`, `Accept: application/json` und dem App-Passwort (Basic, bestehende 2-MB-Grenze für JSON). Zeitgrenzen: eigenes Profil `HttpTimeouts.THEMING` (Verbindung 8 s, Lesen 30 s, ganzer Aufruf 60 s), damit ein Server, der nur tröpfelt oder hängt, den Aufruf und die Sperre des Dienstes nicht endlos offen hält; die anderen Clients behalten ihre Profile. Gelesen wird nur das Farbfeld `theming.color` (nur `#rgb` und `#rrggbb` mit ASCII-Ziffern `0-9a-fA-F`, sonst `color = null`; Unicode-Ziffern wie Ganzbreite zählen nicht). Fehlt der Themenblock, ist das Ergebnis `Ok(null)`. Name, Slogan und Adressen des Blocks liest der Client nie; `ServerTheming` enthält nur die Farbe, und diese ist eine öffentliche Gestaltungsangabe, deshalb darf das erzeugte `toString` sie zeigen (SE-02: nichts anderes vom Server kann darüber austreten).
  - `:core`: `ServerThemeService.refresh()` (`core/theme/`) holt die Zugangsdaten über `accountService.credentialsForRun()`, ruft den Client und schreibt das Ergebnis über den Port `ServerThemeStore`. Fehler (offline, 401, 5xx, kein JSON, keine Zugangsdaten) lassen die gespeicherte Farbe stehen, `Ok(null)` löscht sie, Abbruch wird weitergereicht. Ein 401 behandelt der Dienst selbst nicht, das macht der Abgleich (7.2). **Frist:** Der Dienst merkt sich im Arbeitsspeicher (nicht dauerhaft) Zeitpunkt und Server der letzten **gespeicherten** Antwort (monotone Uhr `SystemClock::elapsedRealtime`, im Test eine Uhr zum Setzen). Liegt sie unter 10 Minuten zurück (`MIN_INTERVAL_MILLIS`) und ist der Server derselbe, fragt `refresh()` nichts und liefert `FRESH`. Auch "keine Farbe" aus einer gültigen Antwort zählt, damit ein Server ohne Themenangaben nicht bei jedem Abgleich gefragt wird; ein Fehler startet die Frist nicht (offline wird beim nächsten Auslöser neu gefragt). Weil die Aufrufe nacheinander laufen und die Frist erst nach dem Warten geprüft wird, kosten der erste Auslöser nach dem Prozessstart (Konto erscheint) und der erste Abgleich zusammen nur eine Anfrage. Jeder Prozessstart fragt einmal. **Ergebnis:** `STORED` nur, wenn der Port das Schreiben bestätigt hat: `ServerThemeStore.write` liefert `Boolean` (`true`: der Eintrag besteht und hält die Farbe danach, auch wenn er sie schon hielt; `false`: noch kein Eintrag im Verzeichnis oder Abmeldung läuft, nichts geschrieben). Bei `false` liefert der Dienst `KEPT` und startet keine Frist. Der Dienst vergleicht die Antwort nicht selbst mit der zwischengespeicherten Farbe (sie liest auch für "kein Platz" als `null`); den Vergleich "unverändert, nichts schreiben" macht der Speicher. `SettingsService.setAccentSource` setzt die Einstellung.
  - `:platform`: Die Serverfarbe steht am Eintrag des Kontos im Konten-Verzeichnis (`serverColor`, ARGB oder `null`, 16.3), `RegistryServerThemeStore` implementiert den Port für den gebundenen Slot. `NcPlatform` stellt `serverAccentColor: StateFlow<Int?>` bereit, beim Bau synchron aus dem Verzeichnis gelesen (kein falsch gefärbtes erstes Bild). Die Farbe verschwindet mit dem Konto (Abmelden, Wipe). **Bekannte Grenze:** Ein Konto, das seit dieser Version noch nie aktiv war (Konto hinzugefügt oder von einer älteren Version, dann nur im Verzeichnis geführt), hat noch kein `serverColor`: Der Prozess, der es hinzufügt oder verlässt, hat kein Netz mehr, um die Farbe vorab zu lesen. Das erste Bild nach dem ersten Wechsel auf ein solches Konto ist deshalb Standardblau, bis der Auslöser "Konto erscheint" die Farbe gelesen und gespeichert hat (einmal je Konto, danach steht sie im Verzeichnis, 16.15). Das ist angenommen und nicht behoben.
  - Weitere OCS-/HTTP-Clients in `:remote` (alle über `http.nextcloud`, Basic nur zum eigenen Ursprung, nur https, keine automatischen Weiterleitungen): `ServerThemingClient` (oben) und `AvatarClient` (`remote/avatar/`, AP-42, `AvatarApi.avatar(userId, etag): DavResult<AvatarAnswer>`, über `RemoteApiFactory.avatarApi`, Profil `THEMING`, Profilbild KO-12, 16.16).
  - `:viewlogic`: `ServerAccent.tones(argb): AccentTonePair?` (`viewlogic/color/`) rechnet sRGB nach CIELAB/LCh, liefert `null` bei Buntheit unter 10 (`MIN_CHROMA`), begrenzt L* für Hell auf 30 bis 50 (`LIGHT_L`) und für Dunkel auf 65 bis 80 (`DARK_L`) bei gleichem Farbton, und senkt bei Verlassen des sRGB-Bereichs die Buntheit durch Halbieren des Intervalls. Das Paar geht unverändert in `AccentPalette.derive`, der 4,5:1 weiter erzwingt.
  - `:app`: `AccentSourceResolver` (`ui/theme/`, reine Funktion) bildet Quelle, Serverfarbe und Systemakzent auf die Töne ab: `NEXTCLOUD` mit verwendbarer Serverfarbe = deren Töne, sonst Standardblau (D2); `WALLPAPER` = `SystemAccent.read`, sonst Standardblau; `DEFAULT` = Standardblau. `MainActivity` und `ExternalEventActivity` lesen Einstellung und Serverfarbe nicht mehr einmalig, sondern sammeln `combine(settings, serverAccentColor)`, sodass eine Änderung die Oberfläche sofort umfärbt. `NcWidgets` nutzt denselben Resolver für `WidgetColors.of`, und `WidgetRefresher` zeichnet bei einer Änderung der Quelle oder der Serverfarbe neu (zusätzlicher Auslöser im äußeren `merge`).
  - Auslöser des Lesens (`platform/theme/ServerThemeTriggers`, gestartet von `NcPlatform.watchServerTheme`, sobald der Start `Running` erreicht; außerhalb der `SyncEngine`, deren `sync_state` und `SyncReport` unberührt bleiben): (1) nach jedem abgeschlossenen Lauf des Koordinators mit `SUCCESS` oder `PARTIAL` (7.5 Schritt 6, über `coordinator.lastReport`; jeder Lauf zählt, auch Start, manuell, Hintergrund, nach einer eigenen Änderung); (2) wenn das Konto "bereit" wird, also Konto-Zeile und Eintrag im Konten-Verzeichnis beide vorhanden sind. Das ist nach Einrichtung oder erneuter Anmeldung der Fall und außerdem **einmal bei jedem Prozessstart**, solange das Konto da ist (das holt auch eine Farbe nach, die offline nicht gelesen werden konnte). Beide Wege laufen nacheinander, der Dienst serialisiert zusätzlich; ein Auslöser wird übersprungen, solange `SlotGuard`/`allowed` ablehnt (Prozess verlässt den Slot, Datenbank geschlossen, Abmeldung offen). Eine Ausnahme außer Abbruch wird verschluckt, der Zwischenspeicher bleibt. Ohne Verbindung gilt der Zwischenspeicher. Keine neue Bibliothek.
  - Fehlerfälle des Clients: `ServerThemeService` behandelt ein 401 **nie** selbst (die gespeicherte Farbe bleibt, das Konto wird vom nächsten Abgleich als `AUTH_INVALID` erkannt, 7.2). Eine Weiterleitung (auch auf einen fremden Server) wird nicht verfolgt und ergibt `Protocol(UNEXPECTED_REDIRECT)`, eine Antwort über 2 MB oder ohne lesbares JSON `Protocol(UNREADABLE)`; beides lässt die gespeicherte Farbe stehen.
  - Lesezeitpunkt der Systemfarbe (`WALLPAPER`): `SystemAccent.read` läuft einmal je Aktivität (`MainActivity`, `ExternalEventActivity`) und je Zeichnen eines Widgets, nicht laufend. Ein Wechsel des Hintergrundbilds wirkt daher erst beim nächsten Öffnen bzw. Zeichnen. Die Vorschau der Widgets im Auswahlmenü des Startbildschirms (`previewLayout`) bleibt das Standardblau; Texte der Optionen: "Nextcloud", "Hintergrundbild", "Standard (Blau)".
- **Hell/Dunkel (DA-02), app-lokal (m12):** `NcTheme(dark = ...)` bekommt `dark` aus der Einstellung: System = `isSystemInDarkTheme()`, Hell = `false`, Dunkel = `true`. `MainActivity` liest die Einstellung vor `setContent` synchron aus den `SharedPreferences` und setzt Fensterhintergrund (`window.setBackgroundDrawable`) und Symbolfarben der Systemleisten (`enableEdgeToEdge` mit `SystemBarStyle` passend zu `dark`), damit vor dem ersten Frame nichts in der falschen Farbe blitzt. Kein `UiModeManager.setApplicationNightMode`: Die Doku beschreibt `MODE_NIGHT_AUTO` als Umschalten nach Ort und Sensoren und nennt keinen Wert für "keine Übersteuerung"; wer einmal `YES` gesetzt hat, könnte nicht sicher zu "System" zurück. Folge: Ressourcen in `values-night` folgen dem System, nicht der Übersteuerung; deshalb liegen Farben nur im Theme (Kotlin), nicht in `values-night`, außer der Startbildschirm-Farbe (der System-Startbildschirm kann bei abweichender Übersteuerung kurz in der Systemfarbe erscheinen, hingenommen).
- **Texte (DA-03):** Alle sichtbaren Texte in `app/src/main/res/values/strings.xml` (Deutsch, unqualifiziert, `resources.properties` mit `unqualifiedResLocale=de-DE`), Mengenangaben als `plurals`, Datumsmuster als Ressourcen. `:core` und `:viewlogic` liefern nie Text, nur Werte und Enums. Texte aus `:platform` (Benachrichtigungskanal, Erinnerungstext) in `platform/src/main/res/values/strings.xml` mit Präfix `platform_`. Englisch (DA-04, Stufe 2) wird nur `values-en` hinzufügen. Wortlaute aus dem früheren Klickdummy übernehmen (heute: `docs/DESIGN.md`).
- **Querformat (AN-11):** keine feste Ausrichtung, alle Bildschirme scrollen, Maße der Ansichten kommen aus den tatsächlichen Abmessungen (`BoxWithConstraints`), der Zustand überlebt das Drehen (`AppViewModel`, `SaveableStateHolder` für Scrollpositionen).

### 9.6 Kalenderansichten: Aufbau

```
CalendarRoute -> CalendarScreen (stateless)
  TopBar (BarSurface): menu icon, title, "Heute"; switcher (AN-01); sync hint (SY-09)
  Content (hazeSource): AnimatedContent(key = period)
     WorkWeek / Week -> WeekPage: DayHeaderRow, AllDayArea, TimeGrid (verticalScroll)
     Month           -> MonthPage: WeekdayRow, optional KW column, 5 or 6 MonthWeekRows
     Day             -> DayAgendaPage: AgendaHeader (back arrow, day circle, weekday, date), LazyColumn
  PlusButton (GE-08)
  NavBar (BarSurface): Kalender, Suche (no reaction, AN-16), Einstellungen
```

- Zeiträume aus `viewlogic.period`: `WorkWeek` (Mo bis Fr, AN-02), `Week` (Wochenbeginn ES-02, AN-03), `Month`, `Day`. Titel (AN-17) aus `PeriodTitle` (Monat/Jahr, Monatswechsel "Dez. / Jan. 2027", KW nach ISO 8601; bei Wochen mit Beginn Samstag oder Sonntag gilt die KW des Montags der Woche, AN-09).
- Blättern (GE-10): `AnimatedContent`, 24 % seitlich plus Einblenden, 300 ms, `easeOut`; bei reduzierten Animationen (Systemskala 0) nur Einblenden 100 ms. Während des Wischens folgt der Inhalt gedämpft dem Finger (40 % des Wegs).
- Daten: `CalendarModel` fragt `platform.occurrences(range)` für den sichtbaren Zeitraum plus je einen Nachbarzeitraum (Vorladen) und berechnet die Layouts aus `viewlogic` auf `Dispatchers.Default`.
- **Zeitachse (`TimeGrid`):** pro Seite ein eigener `Layout` in einem `verticalScroll`, Höhe 24 mal Stundenhöhe, Stundenspalte 50 dp, Linien über `drawBehind`, Terminblöcke nach `LaneLayout`, Jetzt-Linie (AN-13, immer `now`), Wochenende getönt in "Woche" (AN-14), vergangene Termine abgeschwächt (AN-15), nur lesbare schraffiert, Konflikt mit Warnsymbol. Stundenhöhe 14 bis 160 dp, Standard 60 (AN-08), in den Einstellungen gemerkt. Die senkrechte Position wird über einen gemeinsamen `TimeAxisState` an die neue Seite weitergegeben. Beim Öffnen steht die aktuelle Uhrzeit etwas oberhalb der Mitte (40 % von oben, AN-07).
- **Ganztagsleiste (AN-12):** Balken 18 dp nach `AllDayPacking`, alle Reihen sichtbar, mehrtägige Balken durchgehend über die sichtbaren Tage.
- **Monat (AN-04, GE-05 bis GE-07):** Zellen mit Tageszahl (heute gefüllt, ausgewählt getönter Kreis `dayCircle`/`dayInk`, Gewicht 600), Balken 16 dp nach `MonthWeekLayout` mit "+N", KW-Spalte bei ES-03.
- **Tagesansicht (AN-05, AN-19):** `LazyColumn` aus `AgendaBuilder` (Zeilen, Trennlinie, Jetzt-Markierung), Kopf mit Zurück-Pfeil am linken Rand, Wischen wechselt den Tag, Tippen öffnet die Detailansicht, sonst keine Termin-Gesten. Scrollposition bleibt beim Zurück aus der Detailansicht erhalten.
- **Plus-Button (GE-08):** Ziel-Tag aus `NewEventDefaults` (Monat: ausgewählter Tag; Tagesansicht: gezeigter Tag; Wochen: heute, wenn sichtbar, sonst erster sichtbarer Tag), Beginn zur nächsten vollen Stunde der aktuellen Uhrzeit; an heute nach 23 Uhr wird es 0:00 des Folgetags, an anderen Tagen höchstens 23:00 (wie im früheren Dummy `openNewForm`). Dauer ES-04.
- **"Heute" (GE-11):** hervorgehoben, wenn heute nicht sichtbar ist; sonst blass, scrollt zur aktuellen Uhrzeit bzw. in der Tagesliste zur Jetzt-Markierung.
- **Stand der Umsetzung (AP-05 nach Review):** Die Zeitachse hat in ihrer Geometrie unten 80 dp Fülle (`TimeAxis.BOTTOM_PADDING_DP`, Navigationsleiste 72 + 8; geändert am 10.12.2026 auf Entscheidung des Projektinhabers, vorher 160 wegen des schwebenden Plus-Buttons; die App setzt den Wert mit der **gemessenen** Höhe der Navigationsleiste inklusive Systembereich selbst, Näheres in 9.11 "Nachtrag Plus-Button"), damit der letzte Termin über der Navigationsleiste erreichbar bleibt. Ein Termin ohne Dauer um Mitternacht wird als 15-Minuten-Block gezeichnet. Das Monatslayout folgt dem früheren Klickdummy und `docs/DESIGN.md` 6.5: längere Balken zuerst, Balken vor Terminen mit Uhrzeit, Zeilen je Woche geschnitten. Die Tagesliste liefert ein Ende um Mitternacht als solches, damit die Oberfläche "24:00" ausgibt (Annahme 14.1 Nr. 20). In der **Arbeitswoche** zählt an einem Samstag oder Sonntag die Mo-bis-Fr-Woche der aktuellen ISO-Woche als Woche, die "heute" enthält (für die Hervorhebung von "Heute", GE-11; Annahme 14.1 Nr. 19).

### 9.7 Gesten (GE-01 bis GE-15)

**Aufteilung:** Die Entscheidung, was eine Berührung bedeutet, trifft die reine Zustandsmaschine `viewlogic.gesture.WeekGestureMachine` (bzw. `MonthGestureMachine`). Der Compose-Adapter in `ui/calendar/week/TimeGridGestures.kt` übersetzt nur Zeigerereignisse in Eingaben und Wirkungen in Aktionen.

**Compose-Ansatz:** Über dem `verticalScroll` liegt ein `pointerInput`, der Ereignisse im Durchgang `PointerEventPass.Initial` liest, sie an die Maschine gibt und sie verbraucht (`consume()`), wenn die Maschine sie beansprucht (Wischen, langes Drücken, Ziehen, Pinch). Senkrechtes Scrollen bleibt beim eingebauten `verticalScroll` (mit Schwung). Zeitlimit für langes Drücken über `withTimeoutOrNull(400)`, automatisches Scrollen über `withFrameMillis`, Vibration über `LocalHapticFeedback` (`LongPress`, Raster-Tick je 15 Minuten, Tageswechsel).

```kotlin
data class GestureConfig(
    val longPressMs: Long = 400, val touchSlopPx: Float,          // 8 dp
    val doubleTapMs: Long = 300, val doubleTapSlopPx: Float,      // 24 dp (GE-15)
    val snapMinutes: Int = 15, val minDurationMinutes: Int = 15,
    val autoScrollEdgePx: Float, val handleHitPx: Float,          // 56 dp, 44 dp
    val swipeThresholdPx: Float, val defaultDurationMinutes: Int,  // ES-04
)
sealed interface GestureInput {
    data class Down(val pos: Offset2, val timeMs: Long) : GestureInput
    data class Move(val pos: Offset2, val timeMs: Long) : GestureInput
    data class Up(val pos: Offset2, val timeMs: Long) : GestureInput
    data class LongPressTimeout(val timeMs: Long) : GestureInput
    data object ExtraPointerDown : GestureInput
    data object Cancel : GestureInput
    data class Frame(val timeMs: Long) : GestureInput
    data class EndSelection(val reason: EndReason) : GestureInput   // BACK, TAP_OUTSIDE, OTHER_EVENT, VIEW_CHANGE, BACKGROUND
}
sealed interface GestureEffect {
    data class Haptic(val kind: HapticKind) : GestureEffect          // LONG_PRESS, TICK, DAY_CHANGE (GE-14)
    data class SwipeProgress(val dx: Float) : GestureEffect
    data class Page(val delta: Int) : GestureEffect                  // GE-10
    data class Zoom(val scale: Float, val focusY: Float) : GestureEffect // AN-08
    data class AutoScroll(val pxPerSecond: Float) : GestureEffect   // GE-13, 0 = stop
    data class ShowDraft(val draft: DraftView?) : GestureEffect      // GE-02
    data class ShowSelection(val selection: SelectionView?) : GestureEffect // GE-03, GE-09, GE-12
    data class OpenDetail(val ref: OccurrenceRef) : GestureEffect    // GE-04
    data class OpenNewForm(val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean) : GestureEffect
    data class CommitChange(val ref: OccurrenceRef, val newTime: EventTime) : GestureEffect
}
class WeekGestureMachine(config: GestureConfig) {
    val state: GestureState
    fun onInput(input: GestureInput, geometry: GridGeometry): GestureResult   // effects + consume flag
}
```

`GridGeometry` kennt sichtbare Tage, Spaltenbreite, Stundenhöhe, Scroll-Position, Rechtecke der Termine und Balken und beantwortet `hitTest(pos)`: `DayHeader`, `AllDayBar(id)`, `AllDayFree(day)`, `BarHandle(id, side)`, `Event(id, writable)`, `Handle(id, top|bottom)`, `FreeTime(day, minute)`. Ziehpunkte haben 44 dp Trefferfläche; bei Blöcken unter 44 dp reicht sie nur nach außen (`docs/DESIGN.md` 7).

**Stand der Umsetzung (AP-09, ersetzt die Skizze oben, soweit sie abweicht):**

- Die Maschine wird mit `onInput(input, geometry, zone)` bedient (`zone` für Zeiten der Wirkungen); Ergebnis `GestureResult(effects, consume)`.
- Pinch hat eigene Eingaben mit beiden Fingerpositionen: `ExtraPointerDown(first, second, timeMs)`, `PinchMove(first, second)`, `PinchEnd`. Die Wirkung `Zoom` trägt **absolute** Werte (`hourHeightPx`, `scrollY`, `focusY`), keinen Faktor.
- Es gibt **eine** Wirkung `ShowSelection(ActiveSelection?)` für Entwurf, Termin und Balken (`ActiveSelection.Draft`, `.Event`, `.Bar`); `ShowDraft` entfällt.
- Eine Eingabe `Resume` meldet die Rückkehr aus dem Hintergrund; eine zurückgehaltene Serienänderung stellt dann ihre Frage (14.1 Nr. 5). `CommitChange` trägt zusätzlich `isRecurring`.
- Der Monat hat eigene Wirkungen (`SelectDay`, `OpenDay`, `OpenNewFormForDay`, `ShowDayRange`); `DaySwipeMachine` deckt die Tagesliste ab.
- Aufgelöst in der Logik (252 Tests im Modul `:viewlogic`): Die erste Bewegung über die Berührungsschwelle entscheidet zwischen waagerechtem Blättern und senkrechtem Scrollen; langes Drücken feuert nur, wenn keins von beiden eintrat. Bei einer Auswahl blättert eine seitliche Bewegung nie, senkrechtes Scrollen und Pinch gehen weiter. Pinch wird nur während eines Ziehens ignoriert. Ein Druck auf den ausgewählten Block oder einen Ziehpunkt zieht sofort. Doppeltippen wird von allem dazwischen abgebrochen. Ein Zieh-Zustand deckt Anlegen, Verschieben, Größe ändern und Balken verschieben ab (15-Minuten-Raster, Mindestdauer, Grenze der sichtbaren Tage, Vibration je Schritt). Das Auto-Scrollen folgt dem gehaltenen Finger.

Wichtigste Übergänge:

| Zustand | Eingabe | Ergebnis |
|---|---|---|
| Ruhe | Down | Gedrückt (Ziel gemerkt) |
| Gedrückt | Bewegung über Schwelle, waagerecht, keine Auswahl | Wischen (Seite folgt), beim Loslassen über Schwelle oder mit Schwung `Page(+1/-1)` |
| Gedrückt | Bewegung über Schwelle, senkrecht | Scrollen (nicht verbraucht, `verticalScroll` übernimmt) |
| Gedrückt | 400 ms auf freier Zeit | Vibration, Entwurf zeichnen: Beginn auf 15 Minuten abgerundet, Dauer ES-04, Ziehen legt das Ende fest (GE-02) |
| Gedrückt | 400 ms auf beschreibbarem Termin | Vibration, Auswahl mit Ziehpunkten, sofort Verschieben möglich (GE-03) |
| Gedrückt | 400 ms auf nur lesbarem Termin (Kalenderrecht oder Einladung, 14.1 Nr. 7), Ganztags-Freifläche oder Tageskopf | nichts (TE-14, `docs/DESIGN.md` 7) |
| Gedrückt | 400 ms auf beschreibbarem Balken | Balken-Auswahl mit Punkten links und rechts (GE-09) |
| Gedrückt | Loslassen auf Termin, keine Auswahl | `OpenDetail` (GE-04) |
| Gedrückt | Loslassen auf anderem Termin bei Auswahl | Auswahl beenden (speichern), nichts öffnen (GE-04) |
| Gedrückt | Loslassen auf ausgewähltem Termin | `OpenDetail`; auf dem Entwurf: `OpenNewForm` mit seinem Zeitraum, kein Hinweistext mehr (entfallen 09.12.2026, GE-02) |
| Gedrückt | Loslassen auf freier Zeit mit Auswahl/Entwurf | Auswahl beenden (GE-01) |
| Gedrückt | Loslassen auf freier Zeit ohne Auswahl | Warten auf zweiten Tipp: zweiter Tipp innerhalb 300 ms und 24 dp auf freier Zeit = `OpenNewForm` an der Stelle (GE-15), sonst nichts |
| Auswahl | Down auf Block oder Ziehpunkt, dann Bewegung | Ziehen ohne erneutes langes Drücken: Verschieben (auch auf andere sichtbare Tage), Beginn oder Ende (mindestens 15 Minuten); Balken um ganze Tage, Punkte ändern Beginn- oder Endtag (mindestens 1 Tag, GE-12) |
| Ziehen | Bewegung | auf 15 Minuten einrasten, Vibration je Schritt und bei Tageswechsel, nur innerhalb der sichtbaren Tage, automatisches Scrollen in 56 dp am Rand, je näher, desto schneller (GE-13). Während des Ziehens hat der Block die **volle Spaltenbreite** (keine Spur, `docs/DESIGN.md` 7, M9); nach dem Loslassen gilt wieder `LaneLayout` |
| Auswahl | Wischen waagerecht | kein Blättern (GE-10); senkrecht scrollt weiter (`docs/DESIGN.md` 7: "Während einer Auswahl blättert Wischen nicht (senkrechtes Scrollen geht)") |
| Auswahl | `EndSelection` (außer `BACKGROUND`) | geändert: `CommitChange` (App fragt bei Serien einmal WH-05, "Abbrechen" setzt zurück, danach Snackbar "Termin geändert" mit "Rückgängig"); unverändert: nichts; Entwurf: verwerfen ohne Rückfrage |
| Auswahl | `EndSelection(BACKGROUND)` | Entwurf verwerfen; geänderter Einzeltermin: `CommitChange`; geänderter Serientermin: Auswahl und Änderung behalten, Serienfrage bei der Rückkehr (9.2, 14.1 Nr. 5) |
| Ruhe oder Auswahl (nicht während eines Ziehens) | zweiter Finger | Pinch: Stundenhöhe `clamp(alt * Faktor, 14, 160)`, Fokuspunkt bleibt stehen (`neuScroll = (scroll + fokusY) * neu / alt - fokusY`). Eine bestehende Auswahl oder ein Entwurf bleibt erhalten und wird mit der neuen Geometrie gezeichnet (M9). Während eines Ziehens wird der zweite Finger ignoriert |

`MonthGestureMachine`: Tippen wählt den Tag (GE-05); Tippen auf den gewählten Tag öffnet die Tagesansicht, bei leerem Tag das Formular (GE-06); langes Drücken auf einen Tag mit Ziehen über weitere Tage tönt die Zellen und öffnet beim Loslassen das Formular (ein Tag: Zeit wie Plus-Button; mehrere: ganztägig, GE-07); waagerechtes Wischen blättert. Die Tagesansicht nutzt nur das Wischen.

### 9.8 Reine Layoutfunktionen (`:viewlogic`)

- `LaneLayout.assign(items, minVisualMinutes)` (AN-10): sichtbares Intervall je Termin `[Beginn, max(Ende, Beginn + minVisualMinutes)]` (Mindesthöhe der Blöcke in Minuten bei der aktuellen Stundenhöhe), sortiert nach Beginn, längere zuerst, dann Id; Gruppen aus transitiv überlappenden Intervallen; je Gruppe gierig die erste freie Spur; Spurenzahl = Spuren der Gruppe; Breite `1 / Spurenzahl`. Nie gestapelt (`docs/DESIGN.md` 6.3).
- `AllDayPacking.pack(bars, visibleDays)`: nach erstem Tag, längere zuerst; jeder Balken in die erste Reihe, die über seine sichtbaren Tage frei ist; keine Reihenbegrenzung.
- `MonthWeekLayout.layout(bars, week, maxRows)`: gleiche Packung; hat ein Tag mehr Balken als Reihen, zeigt er `maxRows - 1` Balken und "+N".
- `AgendaBuilder.build(day, occurrences, now, zone)` (AN-19): ganztägige und mehrtägige zuerst (längere zuerst, dann Beginn, dann Titel) mit Zeitspalte "Ganztägig" bzw. "Beginn"/"Ende" an erstem und letztem Tag; Trennlinie nur, wenn es beide Arten gibt; dann Termine mit Uhrzeit nach Beginn, Ende, Titel; Jetzt-Markierung nur an heute vor dem ersten Termin mit Uhrzeit, der nach jetzt beginnt, sonst nach dem letzten; vergangen- und Konfliktkennzeichen; Unterzeile (Ort, bei mehrtägigen erst der Zeitraum).
- `EventSpan` (6.8), `NewEventDefaults` (GE-08), `TodayState` (GE-11), `PeriodTitle` (AN-09, AN-17), `ColorMath` (DA-06).

### 9.9 Formulare, Detail, Dialoge, Rückgängig

- **Detailansicht (TE-08):** Farbstreifen, Titel, Hinweise (nur lesbar; Einladung als Hinweis "Einladung von <Organisator> - nur lesbar", Wortlaut im Stil der Hinweise des früheren Dummys, 14.1 Nr. 7; Konflikt mit Tippen zum Lösen; "Nicht hochgeladen - Server hat die Änderung abgelehnt" bei `uploadRejected` mit Verweis auf die Sync-Details), Gruppe Zeit/Wiederholung/Kalender/Ort (ohne Karten-Button, seit 10.12.2026), Erinnerungen, Beschreibung; Bearbeiten-Stift nur bei `canEdit`; Fußleiste "Termin löschen" (rot umrandet) nur bei `canDelete` (TE-14). Löschen fragt nach (TE-11), bei Serien mit den erlaubten Umfängen (WH-05).
- **Bearbeiten einer Serie:** Erst fragt ein Dialog den Umfang (Nur dieser Termin, Dieser und alle folgenden, Alle Termine; angeboten wird `allowedScopes`), dann öffnet das Formular in diesem Umfang. Bei "Nur dieser Termin" sind Kalender und Wiederholung gesperrt (`docs/DESIGN.md` 6.9).
- **Formular (TE-01 bis TE-03, TE-07, TE-16):** Titel, Kalender-Chips (nur `canCreate`, vorgewählt nach TE-15: zuletzt benutzter, sonst Standardkalender des Servers, sonst erster eigener beschreibbarer, `core.calendar.DefaultCalendarChooser`), Ganztägig, Beginn/Ende als Datums- und Uhrzeit-Pillen (Material-Datums- und Zeitauswahl als Dialog), Wiederholung (öffnet 5.10), Erinnerungen als Eingabe-Chips plus Sheet "+ Erinnerung" (`Kept`-Alarme mit `visible` als Chip "Benutzerdefinierte Erinnerung", nur entfernbar), Hinweis ER-11 bei geteilten Kalendern, Ort mit Karten-Knopf rechts im Feld ("Ort auf der Karte wählen", öffnet den Bildschirm "Ort wählen" nur auf Tippen, nie von selbst, 9.11, TE-03), Beschreibung. Speichern prüft Ende nach Beginn. Schließen mit Änderungen: "Änderungen verwerfen?".
- **Wiederholung (WH-01 bis WH-04, WH-07):** Chips Nie/Täglich/Wöchentlich/Monatlich/Jährlich, Intervall-Stepper, Wochentagskreise, monatlich nach Datum oder n-tem Wochentag (einschließlich "letzter"), Ende Nie/Am Datum/Nach n Terminen, Zusammenfassung. Nicht abbildbare Regeln erscheinen als "Benutzerdefiniert" und bleiben unverändert, bis der Nutzer eine neue Wiederholung wählt. Die Zusammenfassungstexte erzeugt `:app` aus `RecurrenceSpec` über Ressourcen.
- **Konfliktdialog (SY-08):** nach `docs/DESIGN.md` 6.17, zwei Spalten, Buttons "Später", "Meine behalten"/"Server übernehmen" bzw. "Eigene Fassung behalten"/"Löschung übernehmen".
- **Dialoge** als eigene `NcDialog`-Komponente nach `docs/DESIGN.md` 5 (Breite 312, Radius 28, Buttons rechts als Textbuttons, ab drei untereinander).

**Rückgängig (GE-03, m1, Annahme 14.1 Nr. 6):** Jede Änderung, Verschiebung und Löschung liefert `ChangeResult.Saved(undo)`. Die Snackbar "Termin geändert" bzw. "Termin gelöscht" mit "Rückgängig" steht 8 s; danach verfällt das Token. `EventService` hält je Token im Speicher die Vorher-Fassungen aller berührten Objekte (Rohtext, Kalender, Adresse, UID) und die neu angelegten Objekte. Rückgängig ist immer eine **neue** lokale Änderung, auch wenn die erste schon hochgeladen ist:

| Ursprüngliche Aktion | Rückgängig |
|---|---|
| Ändern, Verschieben (alle Umfänge außer Teilen) | Vorher-Rohtext als neue Änderung schreiben (`PUT` mit aktuellem ETag) |
| Serie teilen | alte Serie auf den Vorher-Rohtext zurück, neue Serie löschen (Regeln 7.6) |
| Kalender wechseln | zurück in den alten Kalender (wieder Anlegen dort, Löschen im neuen) |
| Löschen, Grabstein noch nicht gesendet | Grabstein aufheben, alte Fassung und Zustand wiederherstellen, `DELETE`-Zeile entfernen |
| Löschen, schon am Server gelöscht | neu anlegen mit gleicher UID und gleicher Adresse (`If-None-Match: *`, Nextcloud entfernt den Papierkorbeintrag gleicher UID) |

Liefert Rückgängig selbst einen Konflikt oder eine Abweisung, gelten die normalen Regeln (7.7).

**Stand der Umsetzung (AP-15 nach Review):** Das Rückgängig-Fenster ist 10 Sekunden lang (nicht 8 s wie oben), und Rückgängig geht nur, solange der Termin unverändert ist. Speichern im Formular führt gegen den gemerkten Ausgangsstand des Formulars zusammen (`form base`), sodass zwischenzeitliche Änderungen (z. B. durch den Sync) nicht überschrieben werden. Teilen einer Serie und Verschieben in einen anderen Kalender gehen erst, wenn ein Konflikt am Objekt gelöst ist.

### 9.10a Start der App (Stand der Umsetzung, AP-26)

Der Startablauf liegt in `:platform` (`startup/StartupSequence`, `StartController`, `NcPlatform.start`), die Anzeige in `MainActivity` (`StartupGate`, geteilt mit `ExternalEventActivity`).

- **`StartController`** führt den Ablauf genau einmal aus und lässt jeden Aufrufer darauf warten. Ein Aufruf während des Starts wartet auf den laufenden, nie läuft der Ablauf doppelt. Der Lauf hängt am Bereich der Plattform, nicht am Aufrufer. Nach einem Fehler steht der Zustand wieder auf `NotStarted`, der nächste Aufruf beginnt neu ("Erneut versuchen"). In anderen Prozessen als dem Hauptprozess (z. B. `:restart`) startet nichts.
- **Fehlerbildschirm.** Lässt sich die lokale Datenbank nicht öffnen oder wirft der Start, zeigt `MainActivity` eine Meldung mit "Erneut versuchen" (kein Löschen von Daten). Ebenso bei einem unvollständigen Abmelden oder Wipe (7.11) des Slots dieses Prozesses. Ein Konten-Verzeichnis, das eine neuere App-Version geschrieben hat, zeigt eine eigene Meldung ohne Knopf und ändert nichts (16.15).
- **`accountLoaded`.** `AppPlatform.accountLoaded` meldet, dass der Konto-Zustand gelesen ist. Bis dahin und bis die Datenbank offen ist zeigt die App nur den Fensterhintergrund; erst danach folgt der erste Bildschirm. So sieht ein angemeldeter Nutzer nie kurz die Serveradresse oder die Anmeldung. Ein ausfallender Konto-Strom zeigt den Fehlerbildschirm.
- **Konten-Slot (Stufe 3, 16.5):** Vor allem anderen steht fest, an welchen Slot dieser Prozess gebunden ist (`activeKey` oder `nextKey`, ohne Konten-Verzeichnis `1`). Der Startablauf bereitet zuerst den Speicher vor (Schritt 0: bei fehlendem Verzeichnis die Bereinigung der alten Daten, 16.11), schließt dann alle angefangenen Abmeldungen aller Konten ab, räumt verwaiste Slots leise auf (16.10), öffnet die Datenbank des gebundenen Slots und startet den Abgleich des Verzeichnisses mit der Datenbank (`RegistryMirror`, 16.3). Schlägt Schritt 0 fehl, zeigt die App "Abmelden nicht abgeschlossen" mit "Erneut versuchen".
- **Sync beim Öffnen** nach 7.9 (`onAppForeground`, nicht Teil des Startablaufs).

### 9.10 Debug-Galerie

`app/src/debug/kotlin/.../ui/gallery/` mit `GalleryActivity`, `Scenarios.kt`, `FakeData.kt` (nur erfundene Termine, Namen wie "Anna Muster", keine echten Daten), Start per `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id> -e theme dark`, dazu Extra `glass off`. Jedes UI-Arbeitspaket ergänzt Szenarien für **jeden** Bildschirm und Zustand, mindestens: Login (leer, Fehler HTTPS, nicht erreichbar, Hinweis nach Remote-Wipe), Warten, Berechtigungen (erlaubt/nicht erlaubt), Arbeitswoche/Woche (leer, normal, Überlappung 3 Spuren, Ganztagsleiste mehrreihig, Entwurf mit Hinweis, Auswahl, nur lesbar, vergangen, Konflikt), Monat (normal, "+N", ausgewählter Tag, heute ausgewählt), Tagesansicht (heute mit Jetzt-Markierung, leerer Tag, mehrtägig, lange Texte), Seitenleiste, Sync-Hinweis (offline mit Zahl, Anmeldung abgelehnt, Konflikt), Detail (normal, nur lesbar, Einladung, nicht hochgeladen, Serie), Formular (neu, bearbeiten, "Nur dieser Termin", Fehler), Wiederholung (alle Arten, benutzerdefiniert), Erinnerungs-Sheet, Serienfrage, Konfliktdialog (geändert, gelöscht), Import (neu, schon vorhanden, mehrere, Fehler), Einstellungen (Wurzel und alle Unterseiten, Sync-Details mit Notizen und abgewiesenen Terminen), Abmelden-Dialog, Updates (verfügbar, Download, nicht eingerichtet), Lizenzen, Karte "Ort wählen" (`map-empty`, `map-search-hits`, `map-candidate` mit echtem Modell auf der Fake-Plattform, `map-zoom-in`, `map-resolving`, `map-offline`, `map-search-failed`, `map-location-denied`, `map-map-failed`; `MapScenarios.kt`, ohne echte Karte). Querformat-Varianten für Woche, Monat und Formular.

### 9.11 Karte im Formular (TE-03, Entscheidung des Projektinhabers vom 10.12.2026)

Das Formular hat im Feld "Ort" rechts den Knopf "Ort auf der Karte wählen" (immer aktiv, nur im Formular). Er öffnet den Vollbild-Bildschirm "Ort wählen" (`ui/map`, Texte in `res/values/strings_map.xml`). Die Detailansicht hat keinen Karten-Knopf mehr, der `geo:`-Aufruf an eine externe Karten-App ist entfernt (`DetailMapRemovedTest`). In den Termin kommt nur Text: kein iCalendar-`GEO`, keine Koordinaten.

**Entscheidungen des Projektinhabers:** OpenStreetMap-Umfeld (keine Google-Dienste, kein Schlüssel); Suchfeld, "Mein Standort" und Start am vorhandenen Ort; automatische Suche beim Öffnen; "Übernehmen" ersetzt den Ortstext; nur `arm64-v8a` für Release und Dev (Debug alle ABIs); User-Agent `NC Kalender/<Version> (+https://github.com/LuluRobb/NC-Kalender)` (`UserAgent.openStreetMap`); bewusste Nutzung des öffentlichen Nominatim-Dienstes nach dessen Nutzungsbedingungen (https://operations.osmfoundation.org/policies/nominatim/: höchstens 1 Anfrage pro Sekunde, eigener User-Agent, keine Suche während des Tippens, Zwischenspeicher, Herkunftshinweis, auf Wunsch abschalten).

**Bausteine:**

| Modul | Baustein | Aufgabe |
|---|---|---|
| `:model` | `model.place` | `GeoPoint`, `GeoBounds`, `PlaceHit`, `PlaceResult`, `DeviceFix` |
| `:remote` | `NominatimClient` (`PlaceApi`), Kachel-`Call.Factory`, `OsmHosts` | Suche und Rückwärtssuche; HTTP-Client für MapLibre. Host-Liste genau `tiles.openfreemap.org` und `nominatim.openstreetmap.org`, nur https, eigener User-Agent, keine Weiterleitungen (eine Weiterleitung ist ein Fehler) |
| `:core` | `PlaceLookup`, `RequestSpacer`, `ShortAddress` | mindestens 3 Zeichen Suchtext; offline keine Anfrage; Zwischenspeicher der letzten 50 Antworten (LRU); app-weit mindestens 1,1 s zwischen zwei Anfragen; Reihenfolge der Prüfungen Zwischenspeicher, offline, Pause, Anfrage; 10 Minuten Pause nach 403, 429, 418 oder 509 (länger bei `Retry-After`), jede weitere Abweisung verdoppelt sie bis 24 Stunden, ein Erfolg setzt sie zurück; die Pause liegt in den Einstellungen (`place_paused_until`, `place_pause_millis`) und überlebt einen Neustart; kurze Adresse, z. B. "Musterstraße 12, 12345 Musterstadt" (bei einem benannten Ort mit dem Namen davor, ohne Straße der erste Teil des Anzeigenamens, zuletzt die Koordinaten; höchstens 200 Zeichen) |
| `:platform` | `MapSupport`, `DeviceLocation` | MapLibre erst beim ersten Öffnen der Karte einrichten (Logging aus, `Call.Factory` aus `:remote`); Standort über den `LocationManager`, eine Position je Tipp, nichts gespeichert |
| `:platform` | `AndroidLocalDataWiper` | löscht beim Abmelden und Remote-Wipe auch den Kartenzwischenspeicher `mbgl-offline.db` (mit `-journal`, `-wal`, `-shm`) |
| `:app` | `LocationPickerModel`, `LocationPickerScreen`, `LocationPickerRoute`, `MapLibreMap` | Zustand, Bildschirm, Anbindung; `MapLibreMap` bettet die Karte per `AndroidView` ein (`MapHolder` besitzt die `MapView`, gibt sie frei und reagiert auf `onLowMemory`; `textureMode`, kein Kompass, kein Drehen und Kippen, Herkunftshinweis nicht von MapLibre, sondern vom Bildschirm gezeichnet) |

**Ablauf:** Der Bildschirm zeigt oben die Leiste "Ort wählen", das Suchfeld (Suche erst mit der Such-Taste, höchstens 5 Treffer mit Name und Detail), die Karte mit fester Nadel in der Mitte, "Mein Standort" unten rechts, den Herkunftshinweis "© OpenFreeMap © OpenMapTiles © OpenStreetMap-Mitwirkende" unten links (immer sichtbar) und unten eine Karte mit der Adresse an der Nadel und "Übernehmen". Die Adresse wird gesucht, wenn die Karte 600 ms stillsteht, nur bei Zoom 15 oder mehr und nur nach einer Bewegung ab 10 m; darunter steht "Zum Auswählen näher heranzoomen." "Übernehmen" ersetzt den Ortstext des Formulars durch die kurze Adresse (`FormModel.applyPickedLocation`), Zurück lässt ihn unverändert. Start: Steht im Feld ein Text (3 bis 200 Zeichen, keine Web-Adresse), springt eine automatische Suche zum ersten Treffer. Sonst eine Übersicht von Deutschland. Die Position des Geräts wird beim Start nie gelesen (`lastKnownLocation` ist entfernt), nur nach Tipp auf "Mein Standort". Die automatische Suche läuft nur für Text, der wie eine Adresse aussieht (mindestens ein Buchstabe, nicht überwiegend Ziffern, kein Link, keine E-Mail-Adresse, kein "/", "@", "?", "=", kein Domainname, kein Wort ab 6 Zeichen aus Buchstaben und Ziffern, kein Stichwort wie "Passwort", "PIN", "Code", "Meeting" oder "ID" mit Doppelpunkt oder Zahl dahinter); die erste Bewegung geschieht ohne Animation. "Übernehmen" ist gesperrt, solange die Adresse unbekannt ist oder die Karte bewegt wird, und wirkt nur einmal. `resolving` setzt eine Kartengeste nur ab Zoom 15; es bleibt nicht hängen: die Standort-Bewegung hat eine Frist von 3 Sekunden (danach wird die Adresse am Ziel trotzdem abgefragt), und `LocationPickerModel.onMapAttached()` (vom neuen Kartenfenster gerufen) holt die Adresse an der Kameraposition nach, wenn der Gestenabschluss verloren ging (Drehen). Die Quellenangabe (Trefferfläche 48 dp) ist antippbar und öffnet `https://www.openstreetmap.org/copyright` im Browser. Die Offline-Anzeige folgt `AppPlatform.internetAvailable` (verdrahtet mit `ConnectivityMonitor.online`), nicht dem Sync-Zustand; kommt das Internet zurück, lädt eine gescheiterte Karte selbst neu (höchstens alle 5 Sekunden, Uhr des Modells), Fehler nach dem geladenen Stil werden ignoriert. Der Bildschirm rückt über die Tastatur (`imePadding`), ein Tipp auf die Karte blendet sie aus. "Mein Standort": zuerst die Berechtigung (genau oder ungefähr) erfragen, dann eine Position holen, bei genauer Position Zoom 17, bei ungefährer Zoom 13 mit dem Hinweis "Nur ungefährer Standort." Meldungen: offline, Suche nicht möglich, nichts gefunden, keine Adresse, Standort verweigert (bei dauerhafter Ablehnung mit "Einstellungen"), Standort aus (mit "Einstellungen"), Standort nicht gefunden, Karte nicht ladbar (mit "Erneut versuchen"), Karte auf dem Gerät nicht verfügbar. Texte und Maße: `docs/DESIGN.md` 6.20.

**Navigation:** `AppRoute.LocationPicker` (Tiefe 3, über dem Formular), `InAppScreen.LocationPicker`; Zurück ist `PopScreen`. Der Bildschirm hat höchstens ein `LocationPickerModel`, es entsteht beim Öffnen aus dem Formular (mit dem Ortstext) und fällt beim Verlassen weg. Nach einem Prozessende wird nichts wiederhergestellt (die Karte öffnet nie von selbst). `EventScreens.pickerModel()` ist nullable: Das Modell entsteht erst, wenn der Push bestätigt ist. Zurück läuft über `AppController.popScreenIf` (entfernt nur, wenn der Bildschirm noch oben liegt), im Host `EventHost.backFrom`, das auch der Wiederholungs-Bildschirm benutzt.

**Netz und Datenschutz:** Neue Hosts nur, solange die Karte offen ist (7.12). An Nominatim gehen nur Suchtext und Kartenposition, kein Termindatum und keine Zugangsdaten. Die App schreibt keine Adressen oder Koordinaten ins Log (MapLibre-Logging aus, `SourceRulesTest` verbietet Logging).

**Größe:** Die MapLibre-Bibliothek bringt Native-Code mit. Release-APK 18,1 MB (vorher 6,5 MB, +11,5 MB), nur `arm64-v8a` (`ndk { abiFilters += "arm64-v8a" }` in `release` und `dev`), Debug alle ABIs.

**Prüfung:** JVM-Tests `NominatimClientTest`, `ShortAddressTest`, `RequestSpacerTest`, `PlaceLookupTest`, `DeviceLocationTest`, `LocationPickerModelTest`, `FormModelTest`, `EventScreensTest`, `AppRouteTest`, `BackDispatchTest`, `AppControllerTest`, `DetailMapRemovedTest`, dazu der Wiper-Test mit dem echten Konstruktor (löscht `mbgl-offline.db` mit `-journal`, `-wal`, `-shm`). `:app` hat dafür die Test-Abhängigkeit `testImplementation(project(":remote"))`. Stand nach der Durchsicht (alle 12 Befunde behoben): `:model` 48, `:remote` 378, `:core` 966, `:platform` 207, `:viewlogic` 299, `:app` 1055 Tests grün. Auf dem Emulator mit einer vorübergehenden Galerie-Verdrahtung geprüft: MapLibre startet, Stil, Sprites und Kacheln laden (OkHttp 5.5.1), die Nadel steht in der Mitte, Verschieben löst die Adressabfrage aus. **Nicht auf dem Gerät geprüft** (das Formular braucht eine Nextcloud-Anmeldung, die in der Build-Umgebung fehlt): die erste Bewegung, Kacheln über den App-Client unter R8 (Host-Liste, Port, User-Agent), Zurück und Übernehmen, echter Standort und Berechtigungsdialog, Erneut-versuchen nach Kartenfehler, der ganze Ablauf aus dem echten Formular (`docs/servertest-plan.md` Abschnitt 4).

**Nachtrag Plus-Button (10.12.2026):** Das "+" ist ein Symbol-Button ("Termin anlegen") in der oberen Leiste der Hauptansicht, rechts von "Heute"; es gibt keinen schwebenden Button (`NcFab` ist entfernt, ebenso `NcDimens.fab`, `NcDimens.gestureBar`, `NcColors.glassThick` und das Icon `nc_ic_bell_off`; `NcShapes.fab` bleibt für den Indikator der Navigationsleiste). Die Wochen- und die Tagesliste enden an der **gemessenen** Höhe der Navigationsleiste plus 8 dp (`wiring/AppContent.kt` misst die Leiste: größer von gemessener Höhe und 72 dp plus Systembereich; eine große Schrift macht die Leiste höher). Die Snackbar steht auf den Tabs 12 dp über der Leiste und um deren Mehrhöhe angehoben (`LocalNavigationBarExtra`, `snackbarBottomOffset`), auf anderen Bildschirmen 16 dp über dem unteren Rand. Der Titel der oberen Leiste wird mit einem `TextMeasurer` gemessen: mittig, wenn er passt, sonst so nah an der Mitte wie die Symbole es erlauben; er verkleinert sich selbst von 18 sp bis 13 sp. `CalendarTopBarInstrumentedTest` (9 Tests) und alle 28 Gerätetests liefen auf dem Emulator `nck_api36` grün (dabei zwei alte Testfehler in `ColorChoiceInstrumentedTest` und `DrawerRowInstrumentedTest` behoben).

---

## 10. Weitere Teile des MVP

### 10.1 Import und Aufrufe von außen (IM-01 bis IM-05)

`ExternalEventActivity` (exportiert, Standard-Startmodus, läuft in der Aufgabe der aufrufenden App, damit Zurück dorthin führt) mit Intent-Filtern:

| Filter | Zweck |
|---|---|
| `ACTION_VIEW`, Schemata `content` und `file`, Typen `text/calendar`, `text/x-vcalendar`, `application/ics` | .ics öffnen (IM-01) |
| `ACTION_SEND`, dieselben Typen (`EXTRA_STREAM`) | .ics teilen (IM-01) |
| `ACTION_INSERT` und `ACTION_EDIT`, Typen `vnd.android.cursor.dir/event` und `vnd.android.cursor.item/event` | "Zum Kalender hinzufügen" (IM-03) |

Ablauf:

1. Ohne Konto: Hinweis, zuerst in NC Kalender anzumelden, mit Button zur App.
2. Datei lesen über `contentResolver.openInputStream`, höchstens 5 MB, UTF-8 (mit Rückfall ISO-8859-1 bei ungültigem UTF-8).
3. `ImportService.preview(text, fileName, calendarId)`: Kandidaten (6.11), je Kandidat Titel, Zeit, Ort und Ziel `New` oder `Update` (gleiche UID lokal, IM-04; Regel 6.11 Schritt 5, Annahme 14.1 Nr. 8), Anzahl übersprungener Aufgaben, Fehler "Die Datei enthält keine Termine". Die Datei bleibt bis zum Import oder Abbruch in einer Sitzung (`sessionId`); wechselt der Nutzer den Kalender-Chip, berechnet `retargetImport` die Ziele neu. Die Vorschau zeigt "Schon vorhanden - wird aktualisiert" und den Kalender der Kopie, wenn er vom gewählten abweicht.
4. Bildschirm "Termine importieren" (Vollbilddialog, kein Sheet, IM-02) mit Kalender-Chips (nur beschreibbare, vorgewählt nach TE-15) und "Importieren".
5. `ImportService.commit`: neue Termine als neue Objekte im gewählten Kalender (Warteschlange, geht offline). Termine mit Ziel `Update` werden in der gewählten Kopie ersetzt: die VEVENTs der Datei ersetzen die alten, die lokalen VALARMs bleiben, wenn die Datei keine hat. Ist der Termin eine fremde Einladung (`ORGANIZER` nicht unter `account.user_addresses`, 6.11 Schritt 6), wird `suppress_scheduling` gesetzt (Header `x-nc-scheduling: false`, Wirkung Offen Server) und er ist danach nur lesbar (14.1 Nr. 7). Keine Standarderinnerung (8.7).
6. Snackbar "N Termine importiert", die Activity schließt sich und gibt an die aufrufende App zurück.

"Zum Kalender hinzufügen": `InsertIntentMapper` (`:core`, rein) liest `title`, `description`, `eventLocation`, `beginTime`, `endTime` (Millisekunden), `allDay` (dann Beginn und Ende als UTC-Datum wie im Kalenderspeicher üblich), `rrule` (nur wenn abbildbar). Fehlt das Ende: Beginn plus ES-04; fehlt der Beginn: wie Plus-Button. Öffnet das Formular "Neuer Termin" mit Standarderinnerung; nach dem Speichern zurück zur aufrufenden App.

Import aus der Seitenleiste (IM-05): `ActivityResultContracts.OpenDocument` mit den .ics-Typen und `application/octet-stream`, dann derselbe Ablauf in `MainActivity` (Route `Import`).

**Stand der Umsetzung (AP-24, Review-Korrekturen in 762c337):**

- **Nur `content`-Adressen.** Das Schema `file` ist nicht unterstützt und steht in keinem Intent-Filter (die Tabelle oben nennt es noch). Der Ablauf liest nur die Datei, die der Aufrufer übergibt (`ExternalIntents`, `ImportFiles`).
- **Grenze und Zeichensatz wie im Kern (6.2):** höchstens 10 MB (`ImportFiles.MAX_BYTES`, gleich `IcsImportSplitter.MAX_BYTES`, nicht 5 MB wie in Schritt 2), UTF-8 mit Rückfall auf windows-1252 (nicht ISO-8859-1) je ungültiger Zeile; Byte-Order-Marken für UTF-8 und UTF-16 werden erkannt.
- **Eigene Activity.** `ExternalEventActivity` ist exportiert, hat `android:taskAffinity=""` und läuft deshalb in der Aufgabe der aufrufenden App (Zurück führt dorthin). Sie wartet auf den Start der Plattform (`StartupGate`, wie `MainActivity`), läuft auch während einer erneuten Anmeldung weiter und zeigt ohne Konto einen Hinweis, zuerst in NC Kalender anzumelden. Der Aufruf wird nicht gemerkt: Nach der Einrichtung ruft man erneut auf.
- Ausgeblendete Kalender stehen für Import, neue Termine und Kalenderwechsel nicht zur Auswahl. Die Snackbar nach dem Import nennt übersprungene ältere Fassungen.

### 10.2 Einstellungen (ES-01 bis ES-06)

Werte und Vorgaben: `AppSettings` in `:model` (3.5): Wochenbeginn Montag (ES-02), KW an (ES-03), Standarddauer 60 Minuten aus 15, 30, 45, 60, 90, 120 (ES-04), Standarderinnerung 15 Minuten vorher (ES-05), ganztägig am Vortag 18 Uhr (ES-06), Darstellung System (DA-02), Intervall 1 Stunde (SY-06), Startansicht Arbeitswoche (AN-06).

Alle Geräte-Einstellungen gelten für alle Konten gemeinsam (D3, 16.13). `PrefsSettingsStore` in `:platform` (Muster `PrefsSettingsRepository` von KeyPass), Schlüssel als Konstanten, unbekannte Werte fallen auf die Vorgabe zurück. Aufbau der Seiten nach `docs/DESIGN.md` 6.13: Konto-Karte (öffnet die Seite "Konten", KO-07), "Allgemein" (Darstellung, Kalender, Erinnerungen), "Synchronisation", "Berechtigungen" (eigene Unterseite, 8.6), "App" (Updates, Über die App). Auswahlwerte sind keine Chips, sondern Auswahlzeilen mit verankertem Menü (`NcSelectRow`, `NcMenuChoiceItem`, Entscheidung vom 10.12.2026); bei mehr als etwa 8 Optionen oder erklärenden Unterzeilen gilt ein Bottom Sheet mit `NcRadioRow` (`docs/DESIGN.md` 5).

### 10.3 Update-Prüfung und Installation (UP-01 bis UP-05)

- Repository aus `BuildConfig.UPDATE_REPO` (`owner/repo`). Leer: Einstellungen > Updates zeigt "Update-Prüfung ist in diesem Build nicht eingerichtet", keine Netzanfrage. Die Release-Workflows setzen es auf `LuluRobb/NC-Kalender` (2.9), lokale Builds und der dev-Build lassen es leer.
- Prüfung (`UpdateService` in `:core`, Client `GitHubReleasesApi` in `:remote`): beim Start höchstens einmal in 24 Stunden still im Hintergrund, und auf Knopfdruck. `GET https://api.github.com/repos/{owner}/{repo}/releases/latest` mit `Accept: application/vnd.github+json`. Dieser Endpunkt liefert nur fertige Releases, keine Entwürfe und Vorabversionen (UP-04; GitHub-Doku, nicht neu nachgelesen). 404 = keine Release.
- `tag_name` `vX.Y.Z` wird numerisch mit der installierten Basisversion verglichen. Neuer: Hinweis "Update verfügbar" mit Versionsnummer (Wortlaut aus dem früheren Dummy, UP-02). Asset ist die einzige `.apk` der Release.
- "Aktualisieren": `canRequestPackageInstalls()`; nein: Erklärung (Text aus dem früheren Dummy) und `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` mit `package:`-URI, danach erneut prüfen (UP-03).
- Download mit dem GitHub-Client (ohne Anmeldung, 7.1) nach `cacheDir/updates/update.apk` mit Fortschritt, höchstens 100 MB; Weiterleitungen nur zu `*.githubusercontent.com` (7.12).
- Prüfen vor dem Installieren: `getPackageArchiveInfo(..., GET_SIGNING_CERTIFICATES)`: gleicher Paketname, höherer `versionCode`, gleiches Signaturzertifikat (SHA-256) wie die installierte App. Sonst Meldung (UP-05).
- Installieren über `PackageInstaller` (Session, `MODE_FULL_INSTALL`, Commit mit `PendingIntent` auf `InstallResultReceiver`, `FLAG_MUTABLE` nötig für die Status-Extras). `STATUS_PENDING_USER_ACTION`: Bestätigungsdialog von Android starten (UP-02). Erfolg: App wird ersetzt, nach dem Neustart Snackbar "NC Kalender wurde auf Version x aktualisiert". Fehler oder Abbruch: Meldung, installierte Version unverändert (UP-05).
- Manifest: `REQUEST_INSTALL_PACKAGES`.
- **Stand der Umsetzung (AP-16 und AP-18 nach Review):** Der Download läuft über `GitHubDownloadApi` in `:remote`: nur https und GitHub-Hosts, Größenprüfung, atomares Schreiben (Datei erst nach vollständigem Download an ihren Platz), Abbruch räumt auf. Die Vorprüfung von Paket, Version und Signatur läuft vor der Installationssitzung. Ist die App beim Download im Hintergrund, kommt die Bestätigung als Benachrichtigung "Update bereit". Die Sitzung hat ein Zeitlimit von 2 Minuten. Eine gefundene neue Version bleibt über einen Neustart sichtbar.

### 10.4 Sicherheit und Datensicherung (SE-01 bis SE-04)

- Manifest: `android:allowBackup="false"` und `android:dataExtractionRules="@xml/data_extraction_rules"`, das für `cloud-backup` **und** `device-transfer` alle Bereiche ausschließt (`root`, `file`, `database`, `sharedpref`, `external`). Ab Android 12 reicht `allowBackup="false"` allein für die Geräteübertragung nicht (SE-04).
- `android:networkSecurityConfig` wie 7.12.
- Berechtigungen: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `USE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`, `REQUEST_INSTALL_PACKAGES`, seit 10.12.2026 `ACCESS_COARSE_LOCATION` und `ACCESS_FINE_LOCATION` (nur für "Mein Standort" auf der Karte, TE-03: erst auf Tippen erfragt, eine Position je Tipp, nie im Hintergrund). Die Standort-Funktionen (`android.hardware.location`, `.gps`, `.network`) sind `required="false"`, die `ACCESS_WIFI_STATE`-Berechtigung und die WLAN-Funktion, die MapLibre mitbringt, sind per `tools:node="remove"` aus dem Manifest entfernt. WorkManager bringt seine eigenen mit.
- Exportiert sind nur: `MainActivity` (Launcher), `ExternalEventActivity` (Intent-Filter), `SystemEventsReceiver` (nur geschützte Systemaktionen). `<queries>` für den Custom-Tabs-Dienst.
- Karten (TE-03): Der `geo:`-Aufruf an eine externe Karten-App ist seit 10.12.2026 entfernt. Die Karte ist in der App (9.11), öffnet nur auf Tippen des Karten-Knopfs im Formular und nutzt nur die zwei Hosts aus 7.12 (Port 443); `www.openstreetmap.org/copyright` öffnet nur der Browser auf Tipp auf die Quellenangabe.
- Regelprüfungen als JVM-Test `SourceRulesTest` in `:app`: keine `android.util.Log`, `println`, `printStackTrace` in `src/main` aller Module (SE-02); keine `http://`-Adressen und keine Hosts außer `*.example.org`, `*.invalid`, `api.github.com`, `github.com` und (genau, ohne Unterdomänen) `tiles.openfreemap.org`, `nominatim.openstreetmap.org` und `www.openstreetmap.org` in Quellen und Testdaten (Regel "keine Serveradresse").

### 10.5 Lizenzseite

- `app/src/main/assets/licenses/third_party.tsv`: Zeilen `Muster<TAB>Anzeigename<TAB>SPDX<TAB>Projektadresse`, z. B. `androidx.*:*`, `org.jetbrains.kotlin:*`, `org.jetbrains.kotlinx:*`, `org.jetbrains.compose.*:*`, `org.jetbrains.androidx.*:*`, `org.jetbrains:annotations`, `com.squareup.okhttp3:*`, `com.squareup.okio:*`, `app.cash.sqldelight:*`, `org.dmfs:*`, `dev.chrisbanes.haze:*`, `com.google.guava:listenablefuture`, `org.jspecify:jspecify`, seit 10.12.2026 `org.maplibre.gl:android-sdk-opengl` (`LicenseRef-MapLibre-Native`), `org.maplibre.gl:maplibre-android-gestures` (`LicenseRef-MapLibre-Gestures`), `org.maplibre.gl:android-sdk-geojson` und `-turf` (Apache-2.0), `com.jakewharton.timber:timber`, `com.google.code.gson:gson` (beide Apache-2.0).
- Eigene Zeile für die in OkHttp enthaltene Public Suffix List: `com.squareup.okhttp3:okhttp*` zusätzlich mit `MPL-2.0` und Verweis auf https://publicsuffix.org (eine TSV-Zeile darf mehrere Lizenzen nennen, durch Komma getrennt).
- Texte: `assets/licenses/Apache-2.0.txt`, `assets/licenses/MPL-2.0.txt` (neu, m12), `assets/licenses/GPL-3.0.txt` (gleich der `LICENSE` im Repository-Wurzelordner), `assets/licenses/LicenseRef-MapLibre-Native.txt` und `assets/licenses/LicenseRef-MapLibre-Gestures.txt` (BSD-2-Clause-Texte mit den Urheberangaben von MapLibre und Mapbox; die SPDX-Kennung `LicenseRef-...` verweist auf diese Dateien).
- Gradle-Aufgabe `verifyThirdPartyNotices` in `app/build.gradle.kts` (ohne Plugin): liest die aufgelösten Module von `releaseRuntimeClasspath` (über `incoming.resolutionResult.rootComponent` als Provider, damit konfigurations-cache-tauglich) und bricht ab, wenn ein Modul zu keinem Muster passt (Liste der fehlenden). Läuft mit `check` und vor `assembleRelease`. Wer eine Abhängigkeit hinzufügt, ergänzt die Datei.
- Bildschirme: "Über die App" (Version, Build, Commit, Lizenz GPLv3, Hinweis "inoffizielle App für Nextcloud", Eintrag "Open-Source-Lizenzen") nach dem Muster `AboutScreen` von KeyPass; Liste (nach Anzeigename gruppiert) und Detail mit Lizenztext.

---

## 11. Teststrategie

| Was | Wo | Wie |
|---|---|---|
| iCalendar-Rundlauf, Werte, Zeitzonen, Wiederholung, Editor, Serien, Alarme, Import | `:ical` `src/test` | Synthetische Testdateien in `src/test/resources/ics/` (Webkalender-artig, Outlook-artig mit Windows-Zone, Apple-artig, Serien mit Überschreibungen, `EXDATE`, `RDATE`, `BYSETPOS`, `RANGE=THISANDFUTURE`, Teilnehmer, Anhänge, `X-`-Eigenschaften, gefaltete UTF-8-Zeilen, LF statt CRLF). Rundlauf-Test über alle Dateien. Tabellentests für RRULE nach den Beispielen aus RFC 5545 3.8.5.3 (eigene Formulierung). Sommerzeit-Fälle Europe/Berlin (29.03. und 25.10.2026). Editor-Tests prüfen, dass unberührte Zeilen byte-gleich bleiben. Serienteilung nach den Regeln von calendar-js, auch ganztägig und mit `COUNT` |
| HTTP, XML, JSON, Fehlerklassen | `:remote` `src/test` | `MockWebServer`: Methode, Pfad, Header (`Depth`, `If-Match`, `If-None-Match`, `Content-Type`, `User-Agent`, `Authorization`, `x-nc-scheduling`), Body. Antworten als synthetische XML-Dateien in `src/test/resources/dav/` im Stil von sabre/dav (Kalenderliste mit eigenem, geteiltem nur lesen, geteiltem lesen/schreiben, Geburtstag, Abo, Papierkorb, gelöschtem Kalender; `sync-collection` mit Änderung, 404-Löschung, neuem Token; 403 `valid-sync-token`; 412; 409 `no-uid-conflict`; `PUT` mit und ohne ETag-Header). Login Flow: 404 bis 200, Einmaligkeit, Ablauf, fremder Host. Fehlerklassen als Tabellentest |
| Schema und Abfragen | `:store` `src/test` | JDBC-SQLite im Speicher: Bereichsabfrage (Grenzen, Dauer 0, ganztägig, Titel aus Überschreibung oder Objekt per `COALESCE`), Zusammenfassen der Warteschlange, Kaskaden, Eindeutigkeit, `nextTrigger` und `selectDue` (ausgeblendet, Grabstein, `planned_at`, Termin vorbei) |
| Sync-Engine, Konflikte, Warteschlange, Konto, Vorkommen, Erinnerungen, Termin-Dienst, Import, Update | `:core` `src/test` | Echte Datenbank (JDBC) plus `FakeDavServer` (zustandsbehafteter Fake von `DavClient`: Sammlungen, ETag = MD5 des Inhalts, Token-Protokoll, Bereinigung alter Token, Fehler auf Wunsch). Szenariotests nach Anforderung benannt (z. B. `SY-08 server change while own change waits shows both versions`). Dazu einige Ende-zu-Ende-Tests mit echtem `OkHttpDavClient` gegen `MockWebServer`. `MutableClock` für Zeit. `kotlinx-coroutines-test` Pflichtfälle aus der Durchsicht: Grabstein nach laufendem oder verlorenem `PUT` (M4), verlorene Antwort mit inhaltsgleicher Serverfassung (M5), abgewiesenes Objekt blockiert den Rest nicht und wird nach 5 Versuchen `REJECTED` (M6), unvollständige oder leere Kalenderliste löscht nichts, erst zwei plausible Läufe (M7), verpasste Erinnerungen nach Neustart (M3), Wiederholungsmerker ohne verlorenen Weckruf (m10) |
| Ansichtslogik und Gesten | `:viewlogic` `src/test` | Reine Funktionen; Gesten als Ereignisfolgen ("Down bei t0, Timeout, Move, Up" ergibt erwartete Wirkungen) für jede Zeile der Tabelle in 9.7 |
| Android-Klebstoff | `:platform` `src/test` und `src/androidTest` | JVM: reine Teile (Einstellungs-Abbildung, Intent-Zuordnung, Akzentableitung). Gerät (lokal, eigenes AVD, nicht in jedem Paket): Keystore-Speicher, Datenbank auf echtem SQLite 3.32, Alarm planen, Empfänger |
| Zustandshalter, Routen, Zurück, Meldungen | `:app` `src/test` | `FakeAppPlatform`, `computeRoute`, `backAction`, `syncHint`, Modelle (Formular-Validierung, Serienfrage, Rückgängig), Theme-Ableitung (Kontrast), `SourceRulesTest` |
| Bildschirme | `:app` `src/androidTest` und Galerie | wenige Compose-Tests (lokal). Sichtprüfung per Galerie-Screenshots auf dem eigenen AVD, hell und dunkel, hoch und quer (AP-27). Nur wenn genug Speicher frei ist und nicht parallel zu Gradle |

Stil wie KeyPass: JUnit Jupiter, `kotlin.test`-Assertions (**Stand der Umsetzung:** in `:app` und `:platform` `org.junit.jupiter.api.Test` mit `kotlin.test`-Assertions; die reinen Module verwenden `kotlin.test.Test`), Testnamen als Sätze in Backticks (Englisch), Fakes statt Mocks (`Fake*`), Hilfsdateien `TestSupport.kt`, Testklassen `<Klasse>Test`, Testpakete spiegeln die Hauptpakete. Keine echten Daten, keine echte Serveradresse. Jedes Paket lässt die Tests seiner eigenen Module grün zurück; den vollen Lauf macht der Orchestrator je Welle (13.1).

Nicht ohne Server oder Gerät prüfbar: siehe 14.2 und 14.3. Diese Punkte werden nicht als erledigt gemeldet.

---

## 12. Anforderungen und Umsetzung

Alle MUSS-Anforderungen. Spalte "Prüfung": **S** = vollständig nur mit echtem Server prüfbar, **G** = nur auf dem Gerät prüfbar, **E** = Entscheidung des Projektinhabers offen (14.1). Ohne Kennzeichen: mit JVM-Tests und Galerie prüfbar.

| ID | Umsetzung (Modul, Komponente) | AP | Prüfung |
|---|---|---|---|
| KO-01 | `:store` Tabelle `account` (eine Zeile je Datenbankdatei), `:core` `SetupFlow`; ab Stufe 3 `AccountRegistry` (16.3), `:platform` Slots (16.2) | 04, 14, 30, 31 | G (Neustart) |
| KO-02 | `:remote` `StatusClient`, `LoginFlowClient`; `:core` `SetupFlow`; `:platform` Custom Tab; `:app` Login und Warten | 03, 14, 17, 21 | S (AIO-Proxy, Heimnetz/VPN), G (Browserwechsel) |
| KO-03 | `:platform` `KeystoreCredentialStore` | 17 | G (Keystore), S (Eintrag als Gerät in Nextcloud) |
| KO-04 | `:remote` 401-Klasse; `:core` Kontozustand, erneute Anmeldung, Wipe-Prüfung; `:app` Sync-Hinweis | 03, 13a, 14, 21, 22a | S (401 statt 403), E (Wipe, anderes Konto) |
| KO-05 | `:remote` `FailureClassifier`; `:app` Login-Meldung | 03, 21 | |
| KO-06 | `:core` `LogoutService`, `AccountTeardown` mit `TeardownMarker`; `:platform` `LocalDataWiper` je Slot; `:app` Konten-Seite und Dialog | 14, 17, 25a, 30, 31, 33 | E (was bleibt), S (Widerruf) |
| KO-07 | `:core` `AccountRegistryRules.switchTo`; `:platform` `AccountSwitcher`; `:app` Konten-Seite (`AccountsModel`) | 30, 32, 33 | G (Neustart) |
| KO-08 | `:core` `AccountRegistryRules.beginAdd`, `cancelAdd`, `SetupFlow.promote` mit `isDuplicate`; `:platform` `AccountSwitcher`; `:app` Einrichtung im Hinzufügen-Modus | 30, 32, 33 | S (Browser-Sitzung, Widerruf), G |
| KO-09 | gebundener Slot beim Bau (16.5), `RegistryTeardownMarker`, Hinweis `wipeNoticePending` | 31, 33 | S (Wipe eines inaktiven Kontos) |
| KO-10 | `:platform` `InactiveAccounts`, `LogoutService.pendingChangesForLogout()`; `:app` Menü der Zeile | 32, 33 | S (Widerruf) |
| KO-11 | `:platform` `LegacyDataCleanup` | 31 | G (Update einer alten Installation) |

KO-01 und KO-07 bis KO-11 sind SOLL (Stufe 3), stehen aber hier, weil KO-01 und KO-06 die MVP-Zeilen ersetzen.
| SY-01 | `:remote` `DavClient`; `:core` `SyncEngine` | 08, 13a, 13b | S |
| SY-02 | `SyncEngine` ohne Zeitfenster, Vorkommen-Fenster nur für die Anzeige | 13a | S (Dauer erster Sync) |
| SY-03 | lokales Schreiben in `EventService`, UI liest nur die DB | 12, 15, 22a | |
| SY-04 | `pending_op`, Grabsteine, 7.6 | 04, 13b | |
| SY-05 | `SyncCoordinator` mit Wiederholungsmerker, `SyncScheduler`, Start und Netz-Callback | 13a, 18, 26 | G (Zeitpunkte) |
| SY-06 | WorkManager periodisch, Einstellung | 18, 25a | G (One UI verzögert) |
| SY-07 | `RemoteFailure`, Fehlerebenen 7.8, Notizen | 03, 13a, 13b, 22b, 25a | E (abgewiesene Änderungen) |
| SY-08 | `conflict`, Zustandsmaschine 7.7, Inhaltsgleichheit, Konfliktdialog | 10a, 13b, 22b | S (412-Verhalten) |
| SY-09 | `SyncOverview`, `syncHint` mit Takt | 13a, 22a | E (60-s-Regel) |
| SY-10 | Einstellungen > Synchronisation mit Notizen und abgewiesenen Terminen | 25a | |
| AN-01 | Umschalter in der oberen Leiste | 22a | |
| AN-02 | `viewlogic.period.WorkWeek` | 05, 19a | |
| AN-03 | `viewlogic.period.Week`, ES-02 | 05, 19a | |
| AN-04 | `MonthWeekLayout`, Monatsseite | 05, 20 | |
| AN-05 | Tagesansicht, `backAction` Regel 6 | 05, 06, 20 | |
| AN-06 | `AppSettings.lastView` | 12, 17, 20, 22a | |
| AN-07 | Startposition der Zeitachse | 19a | |
| AN-08 | Pinch in `WeekGestureMachine`, Stundenhöhe | 09, 19b | G (Flüssigkeit) |
| AN-09 | `PeriodTitle`, KW-Spalte, ES-03 | 05, 20, 22a | |
| AN-10 | `LaneLayout` | 05, 19a | |
| AN-11 | alle Bildschirme scrollend, Maße aus Abmessungen | 19a bis 25b, 27 | G/Emulator |
| AN-12 | `AllDayPacking`, `EventSpan` | 05, 19a | |
| AN-13 | Jetzt-Linie, Jetzt-Markierung (`AgendaBuilder`) | 05, 19a, 20 | |
| AN-14 | Wochenendtönung | 19a | |
| AN-15 | `ColorMath`, Abschwächen | 05, 19a, 20 | |
| AN-16 | Navigationsleiste, Tab Suche ohne Reaktion | 06, 22a | |
| AN-17 | Kopfzeile | 22a | |
| AN-18 | `backAction` | 06, 19b, 22a | |
| AN-19 | `AgendaBuilder`, Tagesliste | 05, 20 | |
| GE-01 | `WeekGestureMachine` | 09, 19b | |
| GE-02 | Entwurf (der Hinweis `draftHintDone` ist entfallen) | 09, 19b | |
| GE-03 | Auswahl, Ziehen, `CommitChange`, Serienfrage, Hintergrund-Regel, Rückgängig (`EventService`) | 09, 15, 19b, 23a | G (Greifbarkeit), E (Hintergrund, Rückgängig) |
| GE-04 | `OpenDetail` | 09, 19b, 23a | |
| GE-05 | `MonthGestureMachine` | 09, 20 | |
| GE-06 | `MonthGestureMachine` | 09, 20 | |
| GE-07 | `MonthGestureMachine` | 09, 20 | |
| GE-08 | `NewEventDefaults` | 05, 22a | |
| GE-09 | Balken-Auswahl | 09, 19b | |
| GE-10 | Wischen in den Maschinen, `AnimatedContent` | 09, 19a, 20 | G (gegen Scrollen) |
| GE-11 | `TodayState`, "Heute" | 05, 22a | |
| GE-12 | Balken-Punkte | 09, 19b | |
| GE-13 | `AutoScroll` | 09, 19b | G |
| GE-14 | Vibration über `LocalHapticFeedback` | 19b | G |
| GE-15 | Doppeltippen | 09, 19b | |
| TE-01 | `EventReader`/`EventEditor`, Formular | 10a, 10b, 23b | |
| TE-02 | wie TE-01 | 10a, 10b, 23b | |
| TE-03 | Ort als Textfeld; Kartenauswahl im Formular (seit 10.12.2026): `:app` `ui/map`, `:core` `PlaceLookup`, `ShortAddress`, `:remote` `NominatimClient` und Kachel-`Call.Factory`, `:platform` `MapSupport`, `DeviceLocation` (9.11) | 10a, 23a, 23b, Karte 10.12.2026 | G (Standort, Kacheln über den App-Client, Ablauf aus dem Formular, offline) |
| TE-07 | Formular Erinnerungen und Wiederholung | 23b | |
| TE-08 | Detailansicht | 23a | |
| TE-11 | Rückfrage, Serienumfang | 15, 23a | |
| TE-12 | `TimeZoneResolver`, Editor behält bzw. ersetzt `TZID` (6.3) | 07, 10a, 10b | G (ICU Windows-Namen), S (Outlook-Daten) |
| TE-13 | Textbaum, kleinster Eingriff | 02, 10b | S (echte Daten) |
| TE-14 | Rechte aus Privilegien, Einladungen nur lesbar, Gesten und Aktionen gesperrt | 08, 10a, 12, 19b, 23a | S (Antworten), E (Einladungen) |
| TE-15 | `DefaultCalendarChooser` | 12, 15 | |
| TE-16 | Kalender-Chips | 23b | |
| IM-01 | `ExternalEventActivity`, Intent-Filter | 24 | G (welche Apps) |
| IM-02 | `ImportService`, Import-Bildschirm | 10b, 15, 24 | |
| IM-03 | `InsertIntentMapper`, Formular | 15, 24 | G (Auflösung des Intents) |
| IM-04 | `objectsByUid`, Zielregel 6.11, 409-Behandlung | 10b, 13b, 15, 24 | E (mehrere Kopien) |
| IM-05 | Dateiauswahl aus der Seitenleiste | 22b, 24 | |
| WH-01 | `RecurrenceCodec`, Wiederholungs-Bildschirm | 07, 10a, 23b | |
| WH-02 | wie WH-01 | 07, 10a, 23b | |
| WH-03 | wie WH-01 (n-ter Wochentag, letzter) | 07, 10a, 23b | |
| WH-04 | wie WH-01 (`UNTIL`, `COUNT`) | 07, 10a, 23b | |
| WH-05 | `SeriesEditor`, `allowedScopes`, Serienfragen | 10b, 15, 19b, 23a | S (Vergleich mit Webkalender), E (Alle bei Sonderregeln) |
| WH-06 | Überschreibungen, `EXDATE` | 07, 10b | |
| WH-07 | `RecurrenceInfo.Custom` | 07, 10a, 23b | |
| KA-01 | Kalenderliste, `kind`, `share_kind` | 08, 12, 13a, 22b | E (Gruppen), S |
| KA-02 | `calendar.hidden` | 12, 22b | |
| KA-03 | Farbwahl in den Kalender-Einstellungen, immer die Serverfarbe (`setCalendarServerColor`, `calendar.color_override` nur noch Altlast, 15.4) | 12, 22b | Server: PROPPATCH bestätigt (b2, b11 bis b14) |
| KA-07 | Seitenleiste | 22b | E (Gruppen) |
| ER-01 | `AlarmCodec`, Erinnerungs-Chips | 10a, 23b | |
| ER-02 | Standarderinnerungen im neuen Formular | 15, 23b, 25a | |
| ER-03 | `ReminderPlanner`, `deliverDueAndSchedule`, `AlarmManager`, Benachrichtigung | 16, 18 | G |
| ER-04 | Tipp-Ziel `OPEN_OCCURRENCE` | 18, 26 | G |
| ER-05 | `SystemEventsReceiver`, `RescheduleWorker`, Zustellen verpasster Erinnerungen | 16, 18, 26 | G, E (Nachholen) |
| ER-06 | Ausgeblendete Kalender in `nextTrigger`/`selectDue` gefiltert | 04, 16 | |
| ER-07 | Berechtigungsseite, `PermissionState` | 17, 21, 25a | E (Alarm-Zeile, Akku-Hinweis), G |
| ER-10 | nur `ACTION:DISPLAY` beim Schreiben | 10a | |
| ER-11 | Alarme nur aus dem ICS, Hinweis im Formular | 10a, 16, 23b | S |
| ER-12 | kein lokaler Ersatz | 16 | S |
| DA-01 | Theme, `BarSurface`/Haze, Systemakzent; Akzent aus Nextcloud (9.5) | 06, 17, 35 bis 39 | G (Leistung, Akzent auf One UI, Farben auf dem Gerät) |
| DA-02 | app-lokales Hell/Dunkel, Einstellung | 06, 25a | |
| DA-03 | `strings.xml`, keine Texte in `:core`/`:viewlogic` | alle UI-Pakete | |
| DA-05 | `SheetHost` | 06 | G (Gefühl) |
| DA-06 | `ColorMath.inkFor`, volle Färbung | 05, 19a, 20 | |
| DA-07 | Einstellung "Akzentfarbe", `AccentSourceResolver`, `ServerAccent`, `ServerThemeService` (9.5) | 35 bis 39 | G (Farben auf dem Gerät) |
| ES-01 | Einstellungs-Bildschirme | 25a | |
| ES-02 | `AppSettings.weekStart` | 12, 17, 25a | |
| ES-03 | `AppSettings.showWeekNumbers` | 12, 17, 25a | |
| ES-04 | `AppSettings.defaultDurationMinutes` | 12, 17, 25a | |
| ES-05 | `AppSettings.defaultTimedReminder` | 12, 17, 25a | |
| ES-06 | `AppSettings.defaultAllDayReminder` | 12, 17, 25a | |
| UP-01 | `UpdateService`, `GitHubReleasesApi` | 03, 16, 25b, 26 | E (Repository unbekannt) |
| UP-02 | Hinweis, Download, PackageInstaller | 16, 18, 25b | G |
| UP-03 | Erlaubnis "Unbekannte Apps installieren" | 18, 25b | G |
| UP-04 | `releases/latest` | 03, 16 | E (Repository) |
| UP-05 | Fehlerfälle, Signaturprüfung | 16, 18, 25b | G |
| SE-01 | nur HTTPS, Weiterleitungen nur https zu https, Network Security Config | 01, 03 | S (Zertifikat) |
| SE-02 | kein Logging, `SourceRulesTest` | 01, alle | |
| SE-03 | nur Server, GitHub und `*.githubusercontent.com`, solange die Karte offen ist auch `tiles.openfreemap.org` und `nominatim.openstreetmap.org` (7.12) | 03, 18, Karte 10.12.2026 | |
| SE-04 | `allowBackup`, `dataExtractionRules` | 01 | G (Sicherung prüfen) |

---

## 13. Arbeitspakete für das MVP

### 13.1 Regeln für alle Pakete (Entscheidung des Orchestrators B1)

- **Ein Arbeitsbaum, keine Worktrees.** Ein Paket = ein Agent in einem Durchgang, einschließlich Tests. Es liest vorher dieses Dokument, `ANFORDERUNGEN.md` (betroffene IDs) und bei UI-Paketen `docs/DESIGN.md` (Wortlaute und Maße; im Zweifel gilt der Code).
- **Jeder Gradle-Aufruf über `tools/gradle-locked.sh`** (2.8), mit `NCK_PACKAGE=<AP>` in der Umgebung. Nie `./gradlew` direkt, nie `--no-daemon`.
- **Fertig heißt:** die Tests **der eigenen Module** grün (`bash tools/gradle-locked.sh :<modul>:test`; bei `:platform` `:platform:testDebugUnitTest`; bei `:app` `:app:testDebugUnitTest` und `:app:assembleDebug`). Ein Paket ruft **nie** Aufgaben auf, die Module eines parallel laufenden Pakets übersetzen (insbesondere kein `./gradlew test` über alles). Dazu: keine neuen Compiler-Warnungen im eigenen Code; Anforderungs-IDs im KDoc; Texte in Ressourcen; kam eine Abhängigkeit dazu, `third_party.tsv` ergänzt (die Prüfaufgabe läuft beim Orchestrator); Bericht mit Ergebnis, Abweichungen von diesem Plan (mit Grund) und neuen Produktfragen (mit Annahme).
- **Wellen:** Der Orchestrator führt nach jeder Welle einmal `bash tools/gradle-locked.sh test :app:assembleDebug` aus und committet erst danach (Deutsch, kurzer Satzteil, ohne Präfix, ohne Schlusspunkt).
- **Parallel** laufen nur Pakete, bei denen **keines der geänderten Module im Übersetzungspfad des anderen Pakets liegt** (gegenseitig). Abhängigkeiten (3.2): `:ical`, `:remote`, `:store`, `:viewlogic` hängen nur an `:model` und sind untereinander unabhängig; `:core` übersetzt `:ical`, `:remote`, `:store`; `:platform` übersetzt `:core` und darunter; `:app` übersetzt **alle** Module. Folge: `:core`- und `:platform`-Pakete dürfen höchstens neben `:viewlogic`-Paketen laufen, `:app`-Pakete laufen **immer allein**. Die Regel "ein paralleles Paket hält sein Modul bei jedem Gradle-Aufruf übersetzbar" wird **nicht** benutzt: Ein Agent kann nicht garantieren, dass sein Modul zwischen zwei Dateiänderungen übersetzbar ist, wenn ein anderer Agent gerade baut.
- `:model` (nach AP-01 Phase 2) und `gradle/libs.versions.toml` ändert nur ein Paket, das allein läuft; jede Änderung steht im Bericht.
- **Stand der Umsetzung (ersetzt die Parallelitätsregel und den Wellen-Commit oben, soweit sie abweichen):**
  - UI-Pakete und Logik-Pakete laufen **parallel in einem Arbeitsbaum**, weil `:app` vorläufig nur von `:model` und `:viewlogic` abhängt. Die Abhängigkeit von `:platform` kommt im Verdrahtungspaket (AP-21) zurück.
  - Ablauf eines Pakets: umsetzen, Tests der eigenen Module grün, **Commit**, unabhängige Durchsicht, Korrekturen aus der Durchsicht als **Folge-Commit**. Die Durchsicht folgt erst nach dem ersten Commit, damit das nächste Paket nicht für die Dauer der Durchsicht blockiert ist.
  - AP-12 ist geteilt: Teil 1 (Ports, Zeit, Einstellungen, lokaler Speicher, Kalender; erledigt) und Teil 2 (Vorkommen-Materialisierer, Terminabfragen; nach AP-10a). AP-14 (Konto) wird vor den Sync-Paketen gemacht, mit Nahtstellen für die Sync-Engine.
- Prototyp-Pakete melden ihre Ergebnisse im Bericht; der Orchestrator trägt sie in `docs/prototyp-ergebnisse.md` (Abschnitt "Code-Prototypen") ein.
- Reihenfolge: Die Stufe-0-Prototypen (gegen Mocks, auf der JVM) sind die ersten Fassungen der echten Module (`:ical`, `:remote`, `:viewlogic`), kein Wegwerf-Build. Danach folgt die Reihenfolge von Stufe 1, soweit die Abhängigkeiten es erlauben (Anmeldung und Sync im Kern zuerst). Abweichungen: Das UI-Grundgerüst (AP-06) kommt früh, weil es die Werkzeugkette mit Compose 1.12 und Haze früh prüft (Risiko 14.4); die `:app`-Pakete laufen geschlossen nach `:core` und `:platform`, weil sie alle Module übersetzen.

**Stand der Pakete Stufe 3 (14.12.2026):** AP-28 bis AP-34 sind umgesetzt und geprüft (AP-28 Build-Umgebung, AP-29 Dokumente, AP-30 `:model`/`:core`, AP-31 und AP-32 `:platform`, AP-33 `:app`, AP-34 Prüfung und Abgleich). Stand der Prüfung in AP-34: `test :app:assembleDebug :app:lintDebug :platform:lintDebug :app:assembleRelease :app:compileDebugAndroidTestKotlin` grün, 3800 JVM-Tests (`:model` 52, `:remote` 378, `:ical` 481, `:store` 106, `:viewlogic` 315, `:core` 1007, `:platform` 315, `:app` 1118, `servercheck` 28), Lint 0 Fehler (`:app` 59 Warnungen und 3 Hinweise, `:platform` 1 Warnung, keine davon neu durch Stufe 3). `connectedDebugAndroidTest` auf `nck_api36`: `:platform` 52 und `:app` 50 Tests grün (mit deutscher Systemsprache des Emulators; mit englischer Sprache scheitern bekanntermaßen `BackgroundDeviceTest.theChannelIsCreatedWithGermanNameAndHighImportance` und `WiringDeviceTest.theSummaryNotificationNamesTheCountAndHasNoTapTarget`, weil sie deutsche Texte erwarten). Galerie-Sichtprüfung (Konten-Seite mit drei Konten hell und dunkel, deutsch und englisch, Wechsel-Overlay, Abmelden-Dialog eines weiteren Kontos, Einrichtung im Hinzufügen-Modus) ohne Layoutprobleme. AP-35 bis AP-40 (Akzentfarbe aus Nextcloud) stehen im nächsten Absatz. Abweichungen der Umsetzung vom Entwurf: 16.15.

**Stand der Pakete Akzentfarbe (14.12.2026):** AP-35 bis AP-40 sind umgesetzt (Commits `c29268e` AP-35, `917a501` AP-36, `9e6e440` AP-37, `62c6dfd` AP-38, `98b5e44` AP-39; AP-40 Prüfung und Abgleich). Prüfung in AP-40: `test :app:assembleDebug :app:lintDebug :platform:lintDebug :app:assembleRelease :app:compileDebugAndroidTestKotlin :servercheck:compileTestKotlin` grün, 3910 JVM-Tests (`:model` 52, `:remote` 391, `:ical` 481, `:store` 106, `:viewlogic` 315, `:core` 1037, `:platform` 366, `:app` 1131, `servercheck` 31), Lint 0 Fehler (`:app` 59 Warnungen und 3 Hinweise, `:platform` 1 Warnung, unverändert gegenüber AP-34). `connectedDebugAndroidTest` auf `nck_api36` (deutsche Systemsprache): `:platform` 52 und `:app` 50 Tests grün. Galerie-Sichtprüfung mit den Beispielfarben Nextcloud-Blau, Gelb, Marineblau, Rot und Grau (Monat, Woche, Tag, Darstellung, Auswahlmenü, hell und dunkel) ohne Farb- oder Layoutprobleme; Grau ergibt wie vorgesehen Standardblau. Nicht ohne Server oder Telefon prüfbar bleiben: Prüfung a2b gegen den echten Server (Eigentümer, `docs/servertest-plan.md`) und die Handprüfungen Nr. 35 bis 52. Abweichungen der Umsetzung vom Entwurf: Auslöser einmal je Prozessstart zusätzlich zum Abgleich (9.5), Haken in `NcPlatform.watchServerTheme` über `ServerThemeTriggers` statt im Abgleich, `ServerThemeService` behandelt kein 401, fremde Weiterleitung `UNEXPECTED_REDIRECT`, über 2 MB `UNREADABLE`, Systemfarbe nur je Aktivität bzw. Widget-Zeichnung gelesen, Widget-Vorschau im Auswahlmenü bleibt Standardblau, Optionstext "Standard (Blau)". Testlücken geschlossen: Gerätetests `AccentTonesInstrumentedTest` belegen, dass `rememberAccentTones` mit `NcTheme` schon in der ersten Komposition die zwischengespeicherte Serverfarbe nutzt und bei Änderung von Einstellung oder Serverfarbe sofort umfärbt, JVM-Tests `WidgetAccentTest` belegen den Widget-Auslöser (`accentRedraws`: Startwert verworfen, nur echte Änderungen der aufgelösten Töne lösen aus).

**Stand der Pakete Profilbild (15.12.2026, Version 0.3.0):** AP-41 bis AP-48 sind erledigt. Commits: AP-41 `704dda9`, AP-42 `bb5dbf5`, AP-43 `e43f79e`, AP-44 `41b3994`, AP-45 `8626073`, AP-46 und AP-47 zusammen `d5bd2b6`, AP-48 (Prüfung, Servercheck a2c, Abgleich der Dokumente) mit dem Commit dieser Änderung. Entwurf und bekannte Abweichungen in 16.16. Entscheidungen des Projektinhabers vom 15.12.2026: **D-A1** die Kontenauswahl ist ein Bottom Sheet (vorhandenes `AppSheet`, `NcSheetHost`), kein Dialog. **D-A2** nicht aktive Konten bekommen ihr fehlendes Profilbild einmalig nachgetragen, nur das aktive Konto aktualisiert. **D-A3** kein Online-Status in 0.3.0.

### 13.2 Übersicht

| AP | Titel | Module | hängt ab von |
|---|---|---|---|
| 01 | Projektgerüst und Domänentypen (Phase 1 erledigt; Phase 2: Angleichen an diesen Plan) | alle (Gerüst), `:model` | - |
| 02 | iCalendar-Textbaum und Werte (Prototyp Rundlauf) | `:ical` | 01 |
| 03 | HTTP-Basis, Login Flow v2, OCS, GitHub (Prototyp Login) | `:remote` | 01 |
| 04 | Datenbankschema und Abfragen | `:store` | 01 |
| 05 | Zeiträume, Geometrie, Layouts, Farben | `:viewlogic` | 01 |
| 06 | UI-Grundgerüst: Theme, Bausteine, `AppPlatform`, Routen, Galerie | `:app` | 01, 05 |
| 07 | Zeitzonen und Wiederholungen (Prototyp) | `:ical` | 02 |
| 08 | CalDAV-Client (Prototyp `sync-collection`, ETag) | `:remote` | 03 |
| 09 | Gesten-Zustandsmaschinen (Prototyp Gestenlogik) | `:viewlogic` | 05 |
| 10a | Termine lesen, Wiederholungs- und Alarm-Codec, neue Termine, Inhaltsgleichheit | `:ical` | 07 |
| 10b | Termine ändern, Serien, Import-Aufteilung | `:ical` | 10a |
| 11 | Teilen und Activity (Stufe-0-Prototyp) | `:remote` | **zurückgestellt**, nicht Teil der MVP-Folge (Entscheidung des Orchestrators) |
| 12 Teil 1 | Kern: alle Ports mit No-op-Umsetzung, Zeit, Einstellungen, lokaler Speicher, Kalender (erledigt) | `:core` | 04 |
| 12 Teil 2 | Kern: Vorkommen-Materialisierer, Terminabfragen | `:core` | 10a, 12 Teil 1 |
| 13a | Sync: Kalenderliste, Herunterladen, Koordinator, Überblick, Notizen | `:core` | 08, 12 |
| 13b | Sync: Hochladen, Grabsteine, Fehler je Objekt, Konflikte und ihre Auflösung | `:core` | 10a, 13a |
| 14 | Konto: Einrichtung, erneute Anmeldung, Wipe, Abmelden (vor den Sync-Paketen, mit Nahtstellen für die Sync-Engine) | `:core` | 03, 12 Teil 1 |
| 15 | Termin-Dienst mit Rückgängig, Import | `:core` | 10b, 14 |
| 16 | Erinnerungsplanung und Update-Dienst | `:core` | 15 |
| 17 | Plattform-Basis | `:platform` | 16 |
| 18 | Hintergrund, Alarme, Benachrichtigungen, Installer | `:platform` | 17 |
| 19a | Arbeitswoche und Woche: Darstellung | `:app` | 06, 09, 18 |
| 19b | Arbeitswoche und Woche: Gesten, Auswahl, Serienfrage, Rückgängig | `:app` | 19a |
| 20 | Monat und Tagesansicht | `:app` | 19b |
| 21 | Anmeldung, Berechtigungen, erneute Anmeldung, `NcPlatformAdapter` | `:app` | 20 |
| 22a | Hauptansicht und Datenanbindung | `:app` | 21 |
| 22b | Seitenleiste, Farbe, Konfliktdialog, Notizen | `:app` | 22a |
| 23a | Detailansicht, Serienumfang, Löschen, Rückgängig | `:app` | 22b |
| 23b | Formular, Wiederholung, Erinnerungen | `:app` | 23a |
| 24 | Import und Aufrufe von außen | `:app` | 23b |
| 25a | Einstellungen, Konto/Abmelden, Darstellung, Sync-Details | `:app` | 24 |
| 25b | Updates, Über die App, Lizenzen | `:app` | 25a |
| 26 | Gesamtverdrahtung | `:app` (kleine Anpassungen in `:platform`) | 25b |
| 27 | Endkontrolle: Lint, Release-Build, Gerätetests, Galerie | alle (nur Korrekturen) | 26 |
| 28 | Stufe 3: Build-Umgebung und Ausgangsstand (JDK, Basis-Testlauf) | keine Quelltexte | 27 |
| 29 | Stufe 3: Dokumentation mehrere Konten (Anforderungen, Design, dieser Plan, Servertest) | nur Dokumente | 28 |
| 30 | Stufe 3: `:model` und `:core`: Konten-Verzeichnis-Regeln, Marker, Abmelden je Konto, Dublettenschutz | `:model`, `:core` | 29 |
| 31 | Stufe 3: `:platform`: Slots, Verzeichnis-Speicher, Bereinigung alter Daten, Start | `:platform` | 30 |
| 32 | Stufe 3: `:platform`: Kontowechsel, Hinzufügen, Abbrechen, Abmelden inaktiver Konten | `:platform` | 31 |
| 33 | Stufe 3: Oberfläche: Konten-Seite, Hinzufügen-Modus, Hinweise | `:app` | 32 |
| 34 | Stufe 3: Prüfung und Abgleich der Dokumente | alle (nur Korrekturen) | 33 |
| 35 | Akzentfarbe aus Nextcloud: Dokumentation (Anforderungen, Design, dieser Plan, Servertest) | nur Dokumente | 29 |
| 36 | Akzentfarbe: `ServerAccent` (Farbrechnung, Helligkeitsgrenzen) | `:viewlogic` | 05 |
| 37 | Akzentfarbe: Capabilities- und Themenclient | `:remote` | 03 |
| 38 | Akzentfarbe: Zwischenspeicher im Verzeichnis, `ServerThemeService`, Auslöser nach dem Abgleich | `:core`, `:platform` | 30, 31, 36, 37 |
| 39 | Akzentfarbe: Auflösung, Theme, Widgets, Einstellung "Akzentfarbe" | `:app` | 38 |
| 40 | Akzentfarbe: Prüfung, Servercheck a2b, Abgleich der Dokumente | alle (nur Korrekturen) | 39 |
| 41 | Profilbild und Kontenauswahl: Dokumentation und Version 0.3.0 (erledigt) | nur Dokumente, `app/build.gradle.kts` | 40 |
| 42 | Profilbild: `AvatarClient` (Abruf, Prüfung von Typ und Dateikopf) (erledigt) | `:remote` | 41 |
| 43 | Profilbild: `AccountAvatar`, `AccountAvatarService`, Ports (erledigt) | `:model`, `:core` | 42 |
| 44 | Profilbild: Slot-Namen, Wipe, `AvatarImageNormalizer`, `SlotAvatarStore`, Auslöser, Nachtragung (erledigt) | `:platform` | 43 |
| 45 | Profilbild: `NcAvatar` mit Bild und Palette, `AppPlatform.accountAvatars` (erledigt) | `:app` | 44 |
| 46 | Kontenauswahl (Sheet), Einstiege, `SwitchingOverlay` in die Wurzel (erledigt) | `:app` | 45 |
| 47 | Seite "Konten verwalten", Dialog "Konto entfernen?" (erledigt) | `:app` | 46 |
| 48 | Prüfung, Servercheck a2c, Abgleich der Dokumente (erledigt) | alle (nur Korrekturen) | 47 |

Hinweis zu 19a: Die Darstellung hängt fachlich nur an 06 und 09; weil `:app` alle Module übersetzt, beginnt sie aber erst, wenn kein `:core`- oder `:platform`-Paket mehr läuft (nach 18).

**Sichere Wellen** (eckige Klammern = parallel; alles andere einzeln nacheinander):

`[01]` -> `[02, 03, 04, 05]` -> `[07, 08, 09]` -> `[06]` -> `[10a]` -> `[10b]` -> `[12]` -> `[13a]` -> `[13b]` -> `[14]` -> `[15]` -> `[16]` -> `[17]` -> `[18]` -> `[19a]` -> `[19b]` -> `[20]` -> `[21]` -> `[22a]` -> `[22b]` -> `[23a]` -> `[23b]` -> `[24]` -> `[25a]` -> `[25b]` -> `[26]` -> `[27]`

**Wellen Stufe 3 (mehrere Konten, AP-28 bis AP-34):** `[28, 29]` -> `[30]` -> `[31]` -> `[32]` -> `[33]` -> `[34]`. AP-29 ist reine Dokumentation und läuft neben allem. AP-30 ändert `:model` und läuft allein (oder neben Dokumenten). AP-31 und AP-32 sind `:platform`-Pakete und laufen nicht gleichzeitig mit `:app` oder `:remote`. AP-33 und AP-34 laufen allein. AP-35 bis AP-40 (Akzentfarbe) stehen im nächsten Absatz.

**Wellen Akzentfarbe (AP-35 bis AP-40, DA-01, DA-07):** gemeinsam mit den Stufe-3-Wellen gezählt, `[28, 29]` -> `[30]` -> `[31, 36]` -> `[32]` -> `[33]` -> `[34]` -> `[35, 37]` -> `[38]` -> `[39]` -> `[40]`. AP-36 ist ein reines `:viewlogic`-Paket und läuft neben AP-31, AP-32 und AP-37. AP-35 ist reine Dokumentation und läuft neben allem (hier nach AP-34, damit der Abgleich der Dokumente der Mehrkonten-Stufe schon abgeschlossen ist). AP-37 ist ein `:remote`-Paket und läuft nicht neben `:core`- oder `:platform`-Paketen. AP-38 (`:core` und `:platform`, ändert das Konten-Verzeichnis), AP-39 (`:app`) und AP-40 laufen allein. Den Teil von `:model` (`AccentSource`, `AppSettings.accentSource`) liefert AP-30.

**Wellen Profilbild (AP-41 bis AP-48, KO-12, 15.12.2026):** Welle 1 `[41, 42]` (Dokumente und `:remote`), Welle 2 `[43]` -> `[44]` (`:model`/`:core`, dann `:platform`), Welle 3 `[45]` -> `[46]` -> `[47]` (`:app`, nacheinander, weil sie sich Texte und `AccountScreen` teilen), Welle 4 `[48]`. Pakete mit `:remote`, `:core` oder `:platform` laufen nicht neben `:app`-Paketen.

- Welle 2 und 3: vier bzw. drei Module ohne gegenseitige Abhängigkeit (`:ical`, `:remote`, `:store`, `:viewlogic`). Dauert AP-04 länger, darf es in Welle 3 weiterlaufen.
- Ab Welle 4 gibt es keine sichere Parallelität mehr: Alle späteren Module übersetzen `:ical`, und `:viewlogic` ist nach AP-09 fertig. Parallel nur bei mindestens 8 GB freiem Speicher, sonst auch Welle 2 und 3 nacheinander in Nummernfolge.

### 13.3 Pakete im Einzelnen

**AP-01 Projektgerüst und Domänentypen**
- Phase 1 (erledigt, noch nicht gebaut): Gerüst nach Abschnitt 2 und 3 mit allen acht Modulen, `:model`-Typen im ersten Schnitt.
- Phase 2: `:model` an 3.5 angleichen (Liste der Abweichungen dort); `tools/gradle-locked.sh` nach 2.8 und `.gradle-lock/` in `.gitignore`; `assets/licenses/MPL-2.0.txt` und die MPL-Zeile in `third_party.tsv` (10.5); `ModelTest` an die neuen Typen anpassen.
- Prüfen: `bash tools/gradle-locked.sh test :app:assembleDebug` grün mit JDK 17, ohne Zugriff auf `plugins.gradle.org` (Gradle-Ausgabe prüfen); einmal `:app:checkDebugDuplicateClasses` (Haze/JetBrains-Artefakte, 4.1). Bericht mit Build-Dauer und Speicherbedarf.
- Abhängig: keins. Parallel: nein.

**AP-02 iCalendar-Textbaum und Werte (Prototyp Rundlauf)**
- Ziel: 6.2 und Werte aus 6.3 (ohne Zonenauflösung).
- Dateien: `ical/src/main/kotlin/.../ical/text/*`, `.../ical/value/*`, `ical/src/test/resources/ics/*` (mindestens 15 synthetische Dateien wie in 11).
- Tests: Rundlauf aller Dateien byte-gleich (CRLF), LF-Eingabe, Faltung mit Umlauten und Mehrbyte-Zeichen, Parameter mit Anführungszeichen, tolerantes `END`, Escaping, Datum/Zeit/Dauer/Periode.
- Fertig: `:ical:test` grün, Bericht mit Befunden für die Prototyp-Ergebnisse.
- Abhängig: 01. Parallel: 03, 04, 05.

**AP-03 HTTP-Basis, Login Flow v2, OCS, GitHub (Prototyp Login)**
- Ziel: `remote.http` (Basis-Client und daraus Nextcloud-Client mit Anmeldung und GitHub-Client ohne, Zeitlimits, bereinigter User-Agent, HTTPS-Prüfung, Weiterleitungsregeln 7.12 einschließlich Host-Liste für GitHub; `FailureClassifier` mit allen Klassen aus 7.8), `remote.login` (`StatusClient` mit https-zu-https-Weiterleitungen und Endadresse, `LoginFlowClient` mit Start und Abfrage nach 7.2 Schritt 3 und 6, `AppPasswordClient.revoke`, `WipeClient`), `remote.github` (`GitHubReleasesApi.latest`), JSON über `JsonElement`.
- Tests: `MockWebServer` für jeden Aufruf (Header, Methoden, Form-Body); Login: 404, 404, 200, danach 404; Abfrage geht an die Basis, auch wenn `poll.endpoint` einen anderen Host nennt; `login` mit fremdem Host wird auf die Basis umgeschrieben; `http` in `login`/`endpoint` abgelehnt; `status.php` mit Weiterleitung https zu https (Basis = Endadresse) und https zu http (abgelehnt); User-Agent mit Nicht-ASCII-Gerätenamen; Fehlerklassen-Tabelle; GitHub: Release mit APK, ohne APK, 404, Weiterleitung zu erlaubtem und zu fremdem Host.
- Fertig: `:remote:test` grün, Bericht für die Prototyp-Ergebnisse (Frage 1).
- Abhängig: 01. Parallel: 02, 04, 05.

**AP-04 Datenbankschema und Abfragen**
- Ziel: Schema 5.2, Abfragen 5.4 mit ausdrücklichen Spalten und alle CRUD-Abfragen, die `:core` braucht (Kalender upsert inkl. `missing_count`, Objekt einfügen/ersetzen/Grabstein/löschen, `objectContent`, Vorkommen je Objekt ersetzen, Warteschlange, Konflikte, Erinnerungen mit `ON CONFLICT` unter Erhalt von `planned_at`, `sync_state`, `notice`), Fabrikfunktion.
- Tests: JDBC im Speicher (5.6): Bereichsgrenzen, Dauer 0, ganztägig, Titel per `COALESCE`, ausgeblendet, Grabstein; Zusammenfassen und Reihenfolge der Warteschlange; Kaskaden; `UNIQUE`; `nextTrigger` und `selectDue` (ausgelöst, ausgeblendet, `planned_at`, Termin vorbei).
- Fertig: `:store:test` grün, Schema-Datei für Migrationen erzeugt.
- Abhängig: 01. Parallel: 02, 03, 05, 07, 08, 09.

**AP-05 Zeiträume, Geometrie, Layouts, Farben**
- Ziel: `viewlogic.period` (Zeiträume, Nachbarn, sichtbare Tage, KW, Titel-Daten), `EventSpan`, `GridGeometry` mit `hitTest`, `LaneLayout`, `AllDayPacking`, `MonthWeekLayout`, `AgendaBuilder`, `NewEventDefaults`, `TodayState`, `ColorMath` (9.8).
- Tests: KW-Grenzfälle (Jahreswechsel, Wochenbeginn Sa/So), Arbeitswoche unabhängig vom Wochenbeginn, Spuren (3 Überlappungen, Kette, Berührung ohne Überlappung, Mindesthöhe), Packung mehrtägiger Balken, "+N", Tagesliste (Reihenfolge, Beginn/Ende-Beschriftung, Jetzt-Markierung vor/nach), ganztägig mit DTEND gleich DTSTART, Plus-Button um 23:30, Kontrast `inkFor` für alle `PAL`-Farben.
- Fertig: `:viewlogic:test` grün.
- Abhängig: 01. Parallel: 02, 03, 04.

**AP-06 UI-Grundgerüst**
- Ziel: 9.1 bis 9.5 ohne fachliche Bildschirme.
- Dateien: `ui/theme/*` (Tokens, `AccentPalette`, Material-Abbildung, app-lokales Hell/Dunkel), `ui/components/*` (`BarSurface` mit Haze und Rückfall, obere Leiste, Navigationsleiste, Buttons, Chips, Felder, Gruppen, Schalter, `NcDialog`, `SheetHost`, Seitenleisten-Rahmen, Snackbar, Tooltip, Sync-Hinweis-Baustein), `ui/icons/*` (die Strich-Icons als Vector-Drawables, ursprünglich nach dem früheren Klickdummy gezeichnet; eigenes Werk), `state/*` (`AppViewModel`, `AppController`, **`AppPlatform` vollständig nach 9.1, nur mit `:model`-Typen**, `FakeAppPlatform`, `TimeSource`, `AppRoute`/`computeRoute`, `CalendarMode`, `BackDispatch`, `AppMessages`, `UiMessage`), `AppRoot` mit Bildschirmwechsel (24 px von rechts plus Einblenden), Galerie-Gerüst mit Bausteinen hell/dunkel und Schalter "Transparenz reduzieren", `MainActivity` setzt Fensterhintergrund und Systemleisten vor `setContent` (9.5), `values/strings.xml`.
- `AppViewModel` bekommt in diesem Paket `FakeAppPlatform` nur im Debug-Quellsatz für die Galerie; `MainActivity` zeigt bis AP-21 einen Platzhalter.
- Tests: `computeRoute`, `backAction` (jede Regel), `AccentPalette` (Kontrast mindestens 4,5:1 für Blau und drei weitere Akzente), `AppMessages`, Hell/Dunkel-Auswahl.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün; Galerie zeigt alle Bausteine.
- Abhängig: 01, 05. Parallel: nein (`:app`).

**AP-07 Zeitzonen und Wiederholungen (Prototyp)**
- Ziel: `TimeZoneResolver` (6.3 einschließlich `exact`), `WindowsZoneMapper` (Port) mit Testumsetzung über ICU4J, `VTimeZoneBuilder`, `RecurrenceExpander` (6.5 Schritte 1 bis 7) über lib-recur.
- Tests: Tabellentests der RFC-5545-Beispiele (eigene Formulierung), `BYSETPOS`, letzter Freitag, Schaltjahr 29.02., `UNTIL` als Datum, UTC und schwebend, `COUNT`, `RDATE`, `EXDATE` in anderer Form als `DTSTART`, Überschreibung verschoben, abgesagt, `RANGE=THISANDFUTURE`, Sommerzeit Europe/Berlin, schwebend, Windows-Namen ("W. Europe Standard Time" und andere), unbekannte TZID mit und ohne VTIMEZONE, Schutzgrenze 5.000.
- Fertig: `:ical:test` grün, Bericht (Vollständigkeit von lib-recur, Auffälligkeiten) für die Prototyp-Ergebnisse (Frage 8).
- Abhängig: 02. Parallel: 04, 08, 09.

**AP-08 CalDAV-Client (Prototyp `sync-collection` und ETag)**
- Ziel: `remote.xml` (Pull-Parser-Hilfen, Multistatus mit Propstat-Status), `remote.dav` (`DavClient`, `OkHttpDavClient` mit allen Methoden aus 7.4 einschließlich `calendarRights` und Plausibilitätsangaben der Liste, Anfragekörper aus 7.3 und 7.5, `HrefNormalizer`, Rechte aus Privilegien, Farbe, `calendar-user-address-set`), `XmlParserFactory`.
- Tests: wie Abschnitt 11 (`:remote`), einschließlich `PUT` ohne ETag-Header, schwachem ETag, 412 bei `CreateOnly` und `IfMatch`, 409 mit Adresse, 400/413/422 als `Rejected`, `DELETE` 404, 403 `valid-sync-token`, 404 im multiget, unterschiedlich kodierte Hrefs ergeben dieselbe Normalform, Liste ohne Home oder mit 5xx-Propstat ist unplausibel.
- Fertig: `:remote:test` grün, Bericht für die Prototyp-Ergebnisse (Frage 2 und 3).
- Abhängig: 03. Parallel: 04, 07, 09.

**AP-09 Gesten-Zustandsmaschinen (Prototyp Gestenlogik)**
- Ziel: `WeekGestureMachine`, `MonthGestureMachine`, Wischen für die Tagesansicht, `AutoScroll`, `PinchZoom`, `GestureConfig` (9.7).
- Tests: jede Zeile der Übergangstabelle in 9.7 als Ereignisfolge, dazu: nur lesbar und Einladung, Auswahl sperrt Blättern, **Pinch während einer Auswahl erlaubt und Auswahl bleibt**, Pinch während des Ziehens ignoriert, volle Spaltenbreite während des Ziehens, Doppeltippen nicht bei Auswahl/Termin/Balken/Tageskopf, Ziehen nur in sichtbaren Tagen, Mindestdauer 15 Minuten bzw. 1 Tag, Vibration je Raster und Tageswechsel, Ziehpunkte bei kurzen Blöcken nach außen, `EndSelection(BACKGROUND)` bei Einzel- und Serientermin.
- Fertig: `:viewlogic:test` grün; Bericht nennt, was nur am Gerät beurteilt werden kann.
- Abhängig: 05. Parallel: 04, 07, 08.

**AP-10a Termine lesen, Codecs, neue Termine, Inhaltsgleichheit**
- Ziel: `EventReader` (6.4 einschließlich Einladung über Nutzeradressen), `RecurrenceCodec` (6.5 Schritt 8), `AlarmCodec` (6.9: Abbildung auf `ReminderSpec`, Alarmschlüssel mit Position, Zeitrechnung m5), `NewEventBuilder` mit `VTimeZoneBuilder`-Nutzung (6.10), `IcsEquivalence` (6.6).
- Tests: Felder aus allen Testdateien, Einladung erkannt/nicht erkannt (mit und ohne `mailto:`, Groß/klein), alle ES-05/ES-06-Werte lesen und schreiben, "am Vortag 18 Uhr" am Tag der Zeitumstellung, zwei gleiche VALARMs mit verschiedenen Schlüsseln, `Kept` sichtbar/unsichtbar, abbildbare und benutzerdefinierte Regeln, neue Termine ganztägig und mit Uhrzeit, Inhaltsgleichheit trotz anderer Faltung, Reihenfolge und `DTSTAMP`.
- Fertig: `:ical:test` grün.
- Abhängig: 07. Parallel: nein (ab hier übersetzen alle anderen offenen Module `:ical`).

**AP-10b Termine ändern, Serien, Import-Aufteilung**
- Ziel: `EventEditor` (6.6 einschließlich nicht exakter Zonen, 6.3), `SeriesEditor` (6.7 einschließlich Löschen ab dem ersten Vorkommen und `UNTIL`-Tabelle), `IcsImportSplitter` (6.11 mit Hilfsfunktion für fremde Einladungen).
- Tests: byte-gleiche unberührte Zeilen je Änderungsfall, Teilen nach calendar-js (mit `COUNT`, ganztägig, schwebend, erstes Vorkommen), "Dieser und alle folgenden" löschen am ersten Vorkommen löscht das Objekt, "Alle" mit Verschiebung von `EXDATE`/`RECURRENCE-ID`, Tagesverschiebung abbildbarer Regeln, Löschen je Umfang, `X-ALT-DESC` beim Ändern der Beschreibung entfernt, Zeitänderung bei nicht auflösbarer `TZID` ergibt Gerätezone, Import mit zwei Terminen und `METHOD:REQUEST`.
- Fertig: `:ical:test` grün.
- Abhängig: 10a. Parallel: nein.

**AP-11 Teilen und Activity (zurückgestellt)**
- Nicht Teil der MVP-Folge (Entscheidung des Orchestrators). Inhalt für später: Anfrage- und Antwortformate aus `prototyp-ergebnisse.md` 7 und 9.5 in `remote.sharing` und `remote.activity`, Tests mit `MockWebServer`.

**AP-12 Kern: Ports, Zeit, Einstellungen, lokaler Speicher, Vorkommen, Abfragen, Kalender**
- Ziel: **alle `:core`-Ports aus 7.4 und der Haken `ReminderRefresher`, jeweils mit No-op-Umsetzung** (M1); `core.time` (`TimeSource`, `MutableClock` für Tests); `core.settings` (`SettingsService` über `SettingsStore`); `core.store.LocalStore` (Transaktionen über `NcDatabase`, Objekte über 1 MB als Datei in einem übergebenen Ordner, `objectContent`); `core.occurrence.OccurrenceMaterializer` (5.3); `core.event.EventQueries` (`occurrences(range)` als Flow mit `ensureCovered`, `detail(ref)` mit `canEdit`/`canDelete`/`isInvitation`/`uploadRejected`); `core.calendar` (`CalendarRepository`: Liste, ausblenden, Farbe; `DefaultCalendarChooser` TE-15).
- Tests: JDBC; Fenster erweitern; Zeitzonenwechsel; Abfrage eines weit entfernten Monats; Flows melden Änderungen; Detailrechte für Einladung und nur lesbaren Kalender.
- Fertig: `:core:test` grün.
- Abhängig: 04, 10a (und 10b fertig, weil `:ical` nicht parallel geändert werden darf). Parallel: nein.

**AP-13a Sync: Kalenderliste, Herunterladen, Koordinator**
- Ziel: `SyncEngine` mit 7.5 Schritten 1, 2, 4, 5 (Entdeckungsdaten aus dem Konto, Plausibilität und `missing_count`, Schreibrecht entzogen, `sync-collection`, Vollabgleich, Anwenden mit Zustandsprüfung und Inhaltsgleichheit), `SyncCoordinator` mit `runUntilIdle` und Wiederholungsmerker (7.9), `SyncOverview`, `SyncReport`, Notizen; `FakeDavServer` als Testhilfe.
- Tests: Erstabgleich, Abgleich mit Token, Echo des eigenen Uploads, Löschung am Server, ungültiger Token, Kalender ohne `sync-token`, Sicherheitsnetz nach 14/30 Tagen, leere oder unvollständige Liste löscht nichts, Kalender erst nach zweitem plausiblem Lauf entfernt (mit und ohne wartende Änderungen, Notiz), Rechteverlust, Anfrage während eines Laufs startet genau einen weiteren Lauf, offline bricht still ab, 401.
- Fertig: `:core:test` grün.
- Abhängig: 08, 12. Parallel: nein.

**AP-13b Sync: Hochladen, Grabsteine, Fehler je Objekt, Konflikte**
- Ziel: 7.5 Schritt 3, 7.6, 7.7 einschließlich `ConflictService` (Wahl, Auflösung bei Inhaltsgleichheit) und den Aktionen für abgewiesene Objekte; Ende-zu-Ende-Tests mit `OkHttpDavClient` und `MockWebServer`.
- Tests: Reihenfolge und Zusammenfassen, Upload während lokaler Änderung (`local_version`), Löschen eines nie gesendeten Objekts, Löschen während laufendem `PUT` (Grabstein übernimmt ETag), Grabstein ohne ETag nach verlorener Antwort (GET, dann DELETE), verlorene Antwort beim Ändern mit inhaltsgleicher Serverfassung (kein Konflikt), 409, alle Zeilen aus 7.7, `Rejected` blockiert nicht den Rest und Download läuft weiter, 500 fünfmal ergibt `REJECTED`, 507 beendet nur das Hochladen, Bearbeiten eines abgewiesenen Objekts reiht neu ein.
- Fertig: `:core:test` grün.
- Abhängig: 10a, 13a. Parallel: nein.

**AP-14 Konto: Einrichtung, erneute Anmeldung, Wipe, Abmelden**
- Ziel: `core.account` (`SetupFlow` 7.2 mit `SetupView`/`SetupError`, Entdeckung 7.3 Schritte 1 und 2 einschließlich Nutzeradressen, Konto-Zeile, erneute Anmeldung, Wipe-Prüfung mit `wipeNoticePending`), `LogoutService` (7.11).
- Tests: Fakes für Ports und `:remote`-Schnittstellen: alle Zustände, Fortsetzen nach Prozessende, Ablauf, HTTPS-Ablehnung, KO-05, Basis aus Weiterleitung, `server` aus der Antwort wird nicht übernommen, gleiche und andere `user_id`, Wipe true/false, Abmelden mit und ohne Verbindung, Zählung wartender und abgewiesener Änderungen.
- Fertig: `:core:test` grün.
- Abhängig: 03, 13b. Parallel: nein.

**AP-15 Termin-Dienst mit Rückgängig, Import**
- Ziel: `core.event.EventService` (anlegen, ändern mit Umfang, verschieben per Geste, löschen mit Umfang, Kalenderwechsel, `allowedScopes`, Rückgängig nach 9.9, Standarderinnerungen 8.7, Rechte- und Einladungsprüfung, Einreihen und `SyncScheduler.requestSoon`, `ReminderRefresher`), `core.importing.ImportService` (Sitzung, Vorschau, Zielregel 6.11, Commit, 10.1), `InsertIntentMapper`.
- Tests: jeder Umfang für Ändern und Löschen, Rückgängig nach Ändern, Teilen, Kalenderwechsel und Löschen (vor und nach dem Hochladen), nur lesbar und Einladung werden abgelehnt, Standarderinnerung nur bei neuen Terminen, Import neu/vorhanden im gewählten Kalender/vorhanden in anderem beschreibbarem/nur in nur lesbarem Kalender, ohne Alarme, fremde Einladung setzt `suppress_scheduling`, Intent-Extras.
- Fertig: `:core:test` grün.
- Abhängig: 10b, 14. Parallel: nein.

**AP-16 Erinnerungsplanung und Update-Dienst**
- Ziel: `core.reminder` (`ReminderPlanner` 8.2 mit `planned_at`, `ReminderService.deliverDueAndSchedule` 8.4, echte `ReminderRefresher`-Umsetzung 8.9), `core.update.UpdateService` (10.3 ohne Android-Teile, über `ApkInstaller`).
- Tests: relative, absolute, `END`-bezogene, wiederholte Alarme, ganztägig (alle ES-06-Werte), Serien, ausgeblendet, verpasst und nachgeholt (Neustart-Fall), zu spät angelegt (nicht gezeigt), Termin vorbei (nicht gezeigt), Sommerzeitwechsel, Zonenwechsel, `nextTrigger`; Update: Versionsvergleich, 24-Stunden-Drossel, nicht eingerichtet, kein APK-Asset.
- Fertig: `:core:test` grün.
- Abhängig: 15. Parallel: nein.

**AP-17 Plattform-Basis**
- Ziel: `NcPlatform` (Aufbau aller Dienste von Hand), SQLDelight-Android-Treiber (Fremdschlüssel, WAL), `KeystoreCredentialStore`, `KeystorePendingLoginStore`, `PrefsSettingsStore`, `ConnectivityMonitor`, `AndroidXmlParserFactory`, `IcuWindowsZoneMapper`, `SystemAccent`, `CustomTabsLauncher`, `LocalDataWiper`, `AndroidPermissionReader`, `platform_`-Strings.
- Tests: JVM für die Abbildung der Einstellungen (über ein schmales Schlüssel-Wert-Interface) und die User-Agent-Bereinigung; Gerätetests (`androidTest`) für Keystore und Datenbank schreiben, ausgeführt in AP-27.
- Fertig: `:platform:testDebugUnitTest` grün.
- Abhängig: 16. Parallel: nein.

**AP-18 Hintergrund, Alarme, Benachrichtigungen, Installer**
- Ziel: `SyncWorker` (periodisch und einmalig, beschleunigt, ruft `runUntilIdle`), `WorkManagerSyncScheduler`, `RescheduleWorker` (8.5), `AndroidAlarmScheduler` (8.3), `ReminderAlarmReceiver`, `SystemEventsReceiver`, Benachrichtigungskanal und `AndroidReminderNotifier` (8.4), `PackageInstallerApkInstaller` und `InstallResultReceiver` (10.3), Manifest-Einträge in `platform/src/main/AndroidManifest.xml`.
- Tests: JVM für reine Teile (Notification-Id, Intent-Extras, Auswahl der Alarm-Methode); Gerätetests in AP-27.
- Fertig: `:platform:testDebugUnitTest` grün.
- Abhängig: 17. Parallel: nein.

**AP-19a Arbeitswoche und Woche: Darstellung**
- Ziel: `ui/calendar/week/*` ohne Gesten: Tageskopf, Ganztagsleiste, Zeitachse mit Linien, Terminblöcke nach `LaneLayout`, Jetzt-Linie, Wochenende, vergangen, Schraffur für nur lesbar, Konfliktsymbol, Startposition (AN-07), gemeinsamer Blätter-Container (`AnimatedContent`) für alle Ansichten; `CalendarModel` Grundteil (Modus, Zeitraum, Vorkommen über `AppPlatform`, Vorladen).
- Tests: `CalendarModel` mit `FakeAppPlatform` (Zeitraumwechsel, Vorladen, Abbildung der Vorkommen); Galerie-Szenarien der Wochenansichten aus 9.10.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 06, 09, 18 (Reihenfolge). Parallel: nein.

**AP-19b Arbeitswoche und Woche: Gesten**
- Ziel: Gesten-Adapter 9.7 (Initial-Durchgang, Verbrauchen, langes Drücken, Doppeltippen, Wischen, Pinch auch mit Auswahl, automatisches Scrollen, Vibration), Entwurf und Auswahl mit Ziehpunkten, volle Spaltenbreite beim Ziehen, Zeitpille (der Hinweis "Tippen zum Anlegen" ist inzwischen entfallen), `CalendarModel` Auswahlteil (Speichern beim Beenden je Grund, Hintergrund-Regel 9.2, Serienfrage mit `allowedScopes`, Snackbar mit Rückgängig).
- Tests: `CalendarModel` (jeder `EndReason`, Serienfrage und Abbrechen, Hintergrund mit Einzel- und Serientermin, Rückgängig, nur lesbar und Einladung); Galerie (Entwurf, Auswahl, Ziehen).
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 19a. Parallel: nein.

**AP-20 Monat und Tagesansicht**
- Ziel: `ui/calendar/month/*` (Raster, Balken, "+N", Auswahlkreis, langes Drücken über Tage), `ui/calendar/day/*` (Kopf, Liste, Jetzt-Markierung, Wischen, Zurück zum Monat), Ansichtswechsel und letzte Ansicht (AN-06), "Heute" und Plus-Button-Ziel.
- Tests: `CalendarModel` (Monat/Tag, `CalendarMode`), Galerie-Szenarien.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 19b. Parallel: nein.

**AP-21 Anmeldung, Berechtigungen, erneute Anmeldung, `NcPlatformAdapter`**
- Ziel: `ui/setup/*` (`SetupModel`, Login, Warten mit Abfragen im Lebenszyklus, Berechtigungen "Fast geschafft", Hinweis nach Remote-Wipe), **`NcPlatformAdapter` vollständig** (alle Methoden von `AppPlatform` gegen die fertigen Dienste aus `NcPlatform`), `NcApplication` initialisiert `NcPlatform`, `AppViewModel` benutzt den Adapter.
- Tests: `SetupModel` (alle Zustände und `SetupError`-Texte, KO-05, HTTPS), Route-Wechsel nach Erfolg, Adapter-Abbildungen mit Fakes der Dienste.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 20 (und damit 14, 17, 18). Parallel: nein.

**AP-22a Hauptansicht und Datenanbindung**
- Ziel: endgültige Hauptansicht (Kopfzeile AN-17, Umschalter, Sync-Hinweis mit `syncHint` und Takt, Navigationsleiste, Tab Suche ohne Reaktion, Plus-Button), `CalendarModel` an den echten Adapter, Startansicht AN-06.
- Tests: `syncHint`-Rangfolge einschließlich 60-s-Regel mit Takt, Plus-Button-Ziel je Modus.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 21. Parallel: nein.

**AP-22b Seitenleiste, Farbe, Konfliktdialog, Notizen**
- Ziel: Seitenleiste KA-07 (Kontokopf, Gruppen "Eigene Kalender"/"Geteilt" nach `kind`/`share_kind`, Farbpunkt (nur Anzeige; das Farb-Sheet ist inzwischen entfernt, 15.3), Schalter KA-02, Stift zu den Kalender-Einstellungen, Eintrag ".ics-Datei importieren" mit Dateiauswahl), Konfliktdialog (7.7), Notizen einmal als Snackbar.
- Tests: Seitenleisten-Modell (Gruppierung, Ein-/Ausblenden), Konfliktmodell (alle Wahlen, mehrere Konflikte nacheinander), Notiz nur einmal.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 22a. Parallel: nein.

**AP-23a Detailansicht, Serienumfang, Löschen, Rückgängig**
- Ziel: Detailansicht 9.9 (Rechte, Hinweise für nur lesbar, Einladung, Konflikt, abgewiesen; der Karten-Button von damals ist seit 10.12.2026 entfernt, 9.11), Dialog Serienumfang mit `allowedScopes`, Löschen mit Rückfrage, Snackbar mit Rückgängig, Anbindung des Gesten-Commits aus AP-19b an den echten Dienst.
- Tests: `DetailModel` (Rechte, Einladung, abgewiesen), Löschablauf je Umfang, Rückgängig.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 22b. Parallel: nein.

**AP-23b Formular, Wiederholung, Erinnerungen**
- Ziel: Formular 9.9 (Kalender-Chips, Zeiten, Ganztägig, Ort mit Karte (ab 10.12.2026 die Kartenauswahl aus 9.11), Beschreibung, Verwerfen-Dialog), Wiederholungs-Bildschirm, Erinnerungs-Sheet, Standarderinnerung und Wechsel ganztägig, Hinweis ER-11.
- Tests: `FormModel` (Validierung, Standarderinnerung, Sperren bei "Nur dieser Termin", benutzerdefinierte Regel bleibt, `Kept`-Chips), `RecurrenceModel` (alle Arten), Galerie.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 23a. Parallel: nein.

**AP-24 Import und Aufrufe von außen**
- Ziel: 10.1 (`ImportModel`/Bildschirm mit `retargetImport` beim Chip-Wechsel, `ExternalEventActivity` mit Intent-Filtern, Dateiauswahl aus der Seitenleiste, "Zum Kalender hinzufügen" ins Formular).
- Tests: `ImportModel`, Intent-Auswertung (reine Funktion), Galerie.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 23b. Parallel: nein.

**AP-25a Einstellungen, Konto/Abmelden, Darstellung, Sync-Details**
- Ziel: Einstellungs-Wurzel und Unterseiten Konto (KO-06 mit Anzahl), Darstellung (DA-02 app-lokal), Kalender (ES-02 bis ES-04), Erinnerungen (ES-05, ES-06, Berechtigungen), Synchronisation (SY-06, SY-10 mit Notizen bis zur Bestätigung und abgewiesenen Terminen mit Aktionen).
- Tests: `SettingsModel`, `SyncDetailsModel`, Abmelden-Ablauf, Galerie.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 24. Parallel: nein.

**AP-25b Updates, Über die App, Lizenzen**
- Ziel: 10.3 (Oberfläche und Installationsablauf mit `UpdateState`), 10.5 ("Über die App", Liste aus TSV, Detail mit Lizenztext einschließlich MPL-2.0).
- Tests: `UpdateModel` (alle Zustände), Lizenzliste aus TSV, Galerie.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün.
- Abhängig: 25a. Parallel: nein.

**AP-26 Gesamtverdrahtung**
- Ziel: Start (`deliverDueAndSchedule` und Fenster nachziehen, Update-Prüfung UP-01, Sync beim Start SY-05, Startansicht AN-06), `MainActivity` mit `OPEN_OCCURRENCE` (ER-04) und `onNewIntent`, Netz-Callback im Vordergrund, Intervall bei Einstellungsänderung, Hintergrund-Regel für Auswahl (9.2), Snackbar nach Update, Vollständigkeitsprüfung der Galerie (jeder Bildschirm, jeder Zustand aus 9.10).
- Tests: Controller-Tests für Start und Intents, ein JVM-Durchstich `:core` mit JDBC und `MockWebServer` (Einrichtung, erster Sync, Termin anlegen, Upload, Konflikt).
- Fertig: `bash tools/gradle-locked.sh test :app:assembleDebug` grün (allein, deshalb erlaubt).
- Abhängig: 25b. Parallel: nein.

**AP-27 Endkontrolle**
- Ziel: `test`, `:app:lintDebug` (Fehler beheben), `:app:assembleRelease` (unsigniert, R8; Keep-Regeln wo nötig), `verifyThirdPartyNotices`; eigenes AVD nur für NC Kalender anlegen (nicht `kpm_*`, `xphone_*`), `androidTest` von `:platform` und `:app`, Galerie-Screenshots hell/dunkel, hoch/quer, Abgleich mit `docs/DESIGN.md`. Nur bei genug freiem Speicher, Emulator nie parallel zu Gradle.
- Fertig: Bericht mit Befunden, Liste der weiter offenen Geräte- und Serverpunkte (14.2, 14.3).
- Abhängig: 26. Parallel: nein.

**AP-28 Build-Umgebung und Ausgangsstand (Stufe 3)**
- Ziel: `local.properties` prüfen (vorhanden, nicht überschreiben), `--version` über die Sperre, `:model:test`, dann `test :app:assembleDebug`, `:app:lintDebug :platform:lintDebug`, `:app:assembleRelease :app:compileDebugAndroidTestKotlin`. Scheitert das installierte JDK, nur je Aufruf von `tools/gradle-locked.sh` `JAVA_HOME` auf das Temurin 21 aus dem Gradle-Ordner setzen (keine globale Änderung, ein JDK für die ganze Sitzung). Optional einmal das AVD `nck_api36` starten und beenden.
- Fertig: Bericht mit JDK-Ergebnis und Ausgangs-Testzahl; grün oder Fehler mit Ursache.
- Abhängig: 27. Parallel: Welle 0 neben AP-29 (das macht keine Gradle-Aufrufe).

**AP-29 Dokumentation mehrere Konten (Stufe 3)**
- Ziel: `ANFORDERUNGEN.md` (KO-01, KO-06 neu, KO-07 bis KO-11, KA-07, ES-01, Abschnitte 18, 19, 20.2), `docs/DESIGN.md` (1, 6.6, 6.13, 6.19, 8, 9.1), dieses Dokument (1, 5, 7, 9.10a, 10.2, 12, 13, neuer Abschnitt 16) und `docs/servertest-plan.md` (Abschnitt 4: Handprüfungen). Kein Quelltext, kein Gradle.
- Fertig: IDs stimmig, Umlaute erhalten, keine Gedankenstriche.
- Abhängig: 28. Parallel: ja, mit allem.

**AP-30 `:model` und `:core`: Konten-Verzeichnis-Regeln**
- Ziel: `:model`: `SetupError.ACCOUNT_EXISTS`, `AccountListItem(key, serverUrl, loginName, displayName, active, authInvalid)` (`toString` verbirgt Felder, SE-02), `AccountActionResult { RESTARTING, DONE, BUSY, FAILED }`. `:core` `core/account/`: `AccountRegistry.kt` (`AccountKey`, `RegisteredAccount`, `AccountRegistryState`, `AccountRegistryRules` mit `boundKey`, `beginAdd`, `cancelAdd`, `switchTo`, `mirror`, `markTeardown`, `completeTeardown`, `isDuplicate`, `pendingTeardowns`, `orphanKeys`, `listItems`), `AccountRegistryStore.kt` (Port, dazu `InMemoryAccountRegistryStore`), `TeardownMarker.kt` (`pendingKind()`, `mark(kind)`, `complete()`, `RegistryTeardownMarker(store, key)`); `AccountTeardown` bekommt den Marker statt `settings.teardownPending` (Schritte 1 und 8 und `completePendingTeardown()`); `SetupFlow.promote` mit `isDuplicate`.
- Tests: `AccountRegistryRulesTest` (alle Übergänge und die Invarianten aus 16.4), `AccountTeardownTest` (Marker, Absturz und Wiederholung), `SetupFlowTest` (Dublette, erneute Anmeldung unberührt), `ModelTest`.
- Fertig: `bash tools/gradle-locked.sh :model:test :core:test` grün, KDoc mit Anforderungs-IDs.
- Abhängig: 29. Parallel: nein (ändert `:model`), höchstens neben Dokumenten.

**AP-31 `:platform`: Slots, Verzeichnis-Speicher, Bereinigung, Start**
- Ziel: `platform/account/`: `AccountSlotNames` (16.2, `of(k)`, `keyOfFile`, `keyOfAlias`), `PrefsAccountRegistryStore` (16.3), `SlotPorts` (Zugangsdaten, laufender Login, Löscher, Sync-Stand, Marker, Teardown je Schlüssel), `LegacyDataCleanup` (16.11), `SlotHousekeeping` (angefangene Abmeldungen abschließen, verwaiste Slots, 16.10), `RegistryMirror`. Geändert: `NcPlatform` (Bindung beim Bau, 16.5), `StartupSequence` (Schritt 0), `AndroidLocalDataWiper` (Slot-Parameter), `KeystoreCredentialStore` und `KeystorePendingLoginStore` (Konstruktor mit Dateiname und Alias), `PrefsSyncVersionStore` (Dateiname), `ClosableSqlDriver` (Sperre).
- Tests: JVM (Namen eindeutig und ohne Überschneidung mit den alten, Verzeichnis-Speicher, Bereinigung wiederholbar, Aufräumen, `StartupSequenceTest`); Gerät (Keystore-Slots unabhängig, Bereinigung der alten Namen, Aufräumen).
- Fertig: `:platform:testDebugUnitTest` grün, Gerätetests auf dem Emulator, wenn kein anderer Gradle-Lauf läuft.
- Abhängig: 30. Parallel: nur neben `:viewlogic`-Paketen.

**AP-32 `:platform`: Kontowechsel, Hinzufügen, Abbrechen, Abmelden inaktiver Konten**
- Ziel: `AccountSwitcher` (`switchTo`, `beginAdd`, `cancelAdd`, 16.6 und 16.7, ein Mutex gemeinsam mit dem Abmelden), `InactiveAccounts` (`pendingChanges(key)`, `logout(key)`, 16.9), `NcPlatform`: `accountList`, `returnToAccount`, `switchAccount`, `addAccount`, `cancelAddAccount`, `pendingChangesOf`, `logoutAccount`, Verdrahtung von `isDuplicate`; `AndroidChangeNotifier.cancelAll()`.
- Tests: Reihenfolge und Rücknahme der Schritte mit Fakes, genau ein Neustart, Verzeichnis-Übergänge; Abmelden eines inaktiven Kontos (Slot-Dateien und Schlüssel weg, aktiver Slot unberührt).
- Fertig: `:platform:testDebugUnitTest` grün; kein Wechsel, während ein Abmelden läuft.
- Abhängig: 31. Parallel: nein.

**AP-33 Oberfläche: Konten-Seite und Hinzufügen-Modus**
- Ziel: `AppPlatform` (neue Mitglieder mit Vorgaben), `FakeAppPlatform`, `NcPlatformAdapter`, `AppController` (Zurück im Hinzufügen-Modus bricht ab, Berechtigungsschritt nur bei fehlender Berechtigung, einmaliger Hinweis bei Wipe oder gescheitertem Widerruf), `AccountScreen` wird die Seite "Konten" (`AccountsModel`), `SettingsRoute`, `SetupScreens`, `SetupModel`, `SetupTexts` ("Konto bereits vorhanden", "Zurück zu <Name>", Browser-Hinweis), `strings.xml` (de, en), Galerie-Szenarien. Aufbau nach `docs/DESIGN.md` 6.13 und 6.19.
- Tests: `AccountsModelTest`, `LogoutModelTest`, `SetupModelTest`, `SetupTextsTest`, `AppControllerTest`, `AdapterMappingTest`, neu `AccountsInstrumentedTest` mit `FakeAppPlatform`.
- Fertig: `:app:testDebugUnitTest` und `:app:assembleDebug` grün, TalkBack-Beschriftungen.
- Abhängig: 32. Parallel: nein.

**AP-34 Prüfung und Abgleich der Dokumente (Stufe 3)**
- Ziel: voller Lauf `test :app:assembleDebug :app:lintDebug :platform:lintDebug :app:assembleRelease :app:compileDebugAndroidTestKotlin`, danach beide `connectedDebugAndroidTest` auf `nck_api36`, Galerie-Screenshots (Konten-Seite hell, dunkel, Englisch, Einrichtung im Hinzufügen-Modus), Abgleich von 16 und der Anforderungen mit dem Code, Liste der Handprüfungen (`docs/servertest-plan.md` Abschnitt 4). Die Passworteingabe im Browser beim Login Flow v2 machen Agenten nicht.
- Fertig: alles grün, Screenshots ohne Layoutprobleme.
- Abhängig: 33. Parallel: nein.

**AP-35 Dokumentation Akzentfarbe aus Nextcloud**
- Ziel: `ANFORDERUNGEN.md` (DA-01 neu gefasst, DA-07 neu, ES-01, Abschnitte 17, 18, 20.2), `docs/DESIGN.md` (1, 2.2, 6.13, 9.1), dieses Dokument (7.5, 9.5, 12, 13, 16.3) und `docs/servertest-plan.md` (Servercheck a2b, Handprüfung Nr. 47 bis 52).
- Fertig: IDs stimmig, Umlaute erhalten, keine Gedankenstriche.
- Abhängig: 29. Parallel: ja, mit allem (keine Gradle-Aufrufe).

**AP-36 `:viewlogic`: `ServerAccent`**
- Ziel: `viewlogic/color/ServerAccent.kt`: sRGB nach CIELAB/LCh und zurück, `parseCssHex` (`#rgb`, `#rrggbb`), `tones(argb): AccentTonePair?`, Konstanten `LIGHT_L` 30 bis 50, `DARK_L` 65 bis 80, `MIN_CHROMA` 10 (9.5).
- Tests: Rundlauf sRGB-Lab-sRGB bis auf 1 je Kanal; Farbe im Bereich unverändert (`#00679E`); Gelb, Marineblau, Rot, Schwarz, Grau, Weiß; Ergebnis immer in sRGB; Farbton bis auf 3 Grad gleich; mit einer Testkopie der Ableitung erreichen alle Farben 4,5:1 (Gegenprobe in AP-39).
- Fertig: `bash tools/gradle-locked.sh :viewlogic:test` grün.
- Abhängig: 05. Parallel: neben AP-31, AP-32 und AP-37 (nur `:viewlogic`).

**AP-37 `:remote`: Capabilities- und Themenclient**
- Ziel: `remote/ocs/ServerThemingClient.kt`: `ServerThemingApi { suspend fun theming(): DavResult<ServerTheming?> }`, `ServerTheming(color: Int?)`, interner OkHttp-Client mit `readJsonObject`, `RemoteApiFactory.serverThemingApi(baseUrl, credentials, timeouts = THEMING)` (9.5; `THEMING` = 8 s / 30 s / ganzer Aufruf 60 s).
- Tests (`MockWebServer`, nur Beispiel-Hosts): Header; `#RRGGBB` und `#rgb`; Themenblock fehlt = `Ok(null)`; ungültige Farbe = `Ok(color = null)`; 401, 5xx, kein JSON, über 2 MB; fremde Weiterleitung abgelehnt; Name und Slogan nie in `toString`.
- Fertig: `bash tools/gradle-locked.sh :remote:test` grün.
- Abhängig: 03. Parallel: neben AP-35 und AP-36, nicht neben `:core`- oder `:platform`-Paketen.

**AP-38 `:core` und `:platform`: Zwischenspeicher, `ServerThemeService`, Auslöser**
- Ziel: `:platform`: `SettingsMapping` Schlüssel `accent_source`; `RegisteredAccount.serverColor` samt Kodierung im Verzeichnis-Speicher (`RegistryMirror` lässt es unberührt); `RegistryServerThemeStore`; `NcPlatform`: träge `serverTheme`, Auslöser nach dem Abgleich und bei neuem Konto, `serverAccentColor: StateFlow<Int?>` für den gebundenen Slot. `:core`: `SettingsService.setAccentSource`, neu `core/theme/ServerThemeService.kt` und Port `ServerThemeStore`. (`AccentSource` und `AppSettings.accentSource` liefert AP-30.)
- Tests: Dienst (Erfolg, Themenblock fehlt, Fehler behält Zwischenspeicher, keine Zugangsdaten, offline, Abbruch wird weitergereicht); `PrefsSettingsStoreTest` und `SettingsMapping` (Vorgabe, unbekannte Werte); `serverColor` Rundlauf im Verzeichnis.
- Fertig: `bash tools/gradle-locked.sh :model:test :core:test :platform:testDebugUnitTest` grün.
- Abhängig: 30, 31, 36, 37. Parallel: nein.

**AP-39 Oberfläche: Auflösung, Theme, Widgets, Einstellung "Akzentfarbe"**
- Ziel: `ui/theme/AccentSourceResolver.kt` (rein); `MainActivity` und `ui/importing/ExternalEventActivity` sammeln `combine(settings, serverAccentColor)` statt einmaligem Lesen; `NcTheme` (KDoc); `widget/NcWidgets.kt` (`WidgetColors.of`) und `widget/WidgetRefresher.kt` (Auslöser im äußeren `merge`); `ui/settings/SettingsScreens.kt` (`AppearanceScreen`: `NcSelectRow` "Akzentfarbe" nach "Design"), `SettingsRoute.kt`, `SettingsModel.kt`, `SettingsTexts.kt`; Texte in `strings.xml` (de und en); Galerie-Szenarien mit Beispielfarben.
- Tests: `AccentSourceResolverTest`; `AccentPaletteTest` mit Serverfarben (4,5:1 hell und dunkel); `SettingsModelTest`; `WidgetBuildersTest`, falls betroffen.
- Fertig: `bash tools/gradle-locked.sh :app:testDebugUnitTest :app:assembleDebug` grün; mit gespeicherter Farbe kein falsch gefärbtes erstes Bild, Wechsel der Einstellung färbt sofort um, Widgets zeichnen neu.
- Abhängig: 38. Parallel: nein.

**AP-40 Prüfung Akzentfarbe, Servercheck a2b, Abgleich der Dokumente**
- Ziel: voller Lauf wie AP-34, Emulator-Screenshots mit vier Beispielfarben in Hell und Dunkel; neue Prüfung a2b in `servercheck` (`ReadChecks.kt`, nutzt den Parser der App, nur Lesen, druckt nur "Farbe vorhanden/gültig", nie den Wert). Der Servercheck-Lauf gegen den echten Server nur mit Freigabe des Projektinhabers, sonst nur Übersetzen und Offline-Tests. Dokumente und Handprüfliste abgleichen.
- Umsetzung: `servercheck/.../ReadChecks.kt` Prüfung `a2b` (Reihenfolge 3, die folgenden Prüfungen eine Stelle weiter) mit `ThemeSummary` (nur "Farbe vorhanden/gueltig", "keine verwendbare Farbe" oder "kein Themenblock", nie der Wert) und Offline-Test `ThemeSummaryTest`. Der echte Lauf steht aus (Eigentümer, Zeile a2b im Servertest-Plan).
- Fertig: alles grün, Screenshots ohne Farb- oder Layoutprobleme.
- Abhängig: 39. Parallel: nein.

**AP-41 Profilbild und Kontenauswahl: Dokumentation und Version (erledigt)**
- Ziel: `ANFORDERUNGEN.md` (KO-12 neu, KO-06, KO-07, KO-10, KA-07, ES-01, AN-17), `docs/DESIGN.md` (5, 6.2, 6.6, 6.13, 6.13a neu, 6.19, 10), dieses Dokument (9.5, 13, 16.2, 16.9, 16.10, neuer Abschnitt 16.16), `docs/servertest-plan.md` (Servercheck a2c, Handprüfungen, Begriff "Konto entfernen"), `app/build.gradle.kts` (`baseVersion` 0.3.0).
- Abhängig: 40. Parallel: neben AP-42.

**AP-42 `:remote`: `AvatarClient` (erledigt, Commit `bb5dbf5`)**
- Ziel: `remote/ocs/AvatarClient.kt`: `AvatarApi { suspend fun avatar(userId: String, etag: String?): DavResult<AvatarAnswer> }`, `sealed AvatarAnswer { Image(bytes, mime, etag, custom), Generated(etag), NotModified, NotFound }`, `RemoteApiFactory.avatarApi(baseUrl, credentials, timeouts = THEMING)`.
- Tests (`MockWebServer`, nur Beispiel-Hosts): 200 mit PNG und JPEG; `X-NC-IsCustomAvatar` 0, 1 und fehlend; 304 mit `If-None-Match` unverändert (mit Anführungszeichen und `W/`); 404; 401 als `AuthInvalid`; SVG, Text, HTML und falscher Dateikopf als `Protocol`; über 2 MB als Fehler; Weiterleitung als `UNEXPECTED_REDIRECT`; Benutzer-ID wird als ein Pfadsegment kodiert; `http` abgelehnt.
- Fertig: `bash tools/gradle-locked.sh :remote:test` grün. Abhängig: 41. Parallel: neben AP-41.

**AP-43 `:model` und `:core`: `AccountAvatarService` (erledigt, Commit `e43f79e`)**
- Ziel: `:model`: `AccountAvatar(key, path, version)` (`toString` ohne Pfad), `AccountListItem.userId` (nicht in `toString`). `:core`: Ports `AvatarApiFactory`, `AvatarStore` (`meta(key)`, `write(key, answer): Boolean`), Zugangsdaten je Slot, Uhr; `refreshBound()` mit Frist von 1 Stunde, `backfillInactive(keys)`, Mutex.
- Tests: Frist (200, 304, 404 zählen, Fehler nicht), Nachtragung nur ohne Meta, kein Abruf bei `authInvalid`, Fehler still, keine Zugangsdaten in `toString`.
- Fertig: `:model:test :core:test` grün. Abhängig: 42.

**AP-44 `:platform`: Speicher, Wipe, Auslöser (erledigt, Commit `41b3994`)**
- Ziel: Namen und Muster (16.2), `AndroidLocalDataWiper.forSlot`, `AvatarImageNormalizer`, `SlotAvatarStore` mit synchron gefülltem `StateFlow<Map<Int, AccountAvatar>>`, zweiter Auslöser neben `ServerThemeTriggers`, Nachtragung mit `tryLock`, `NcPlatform.accountAvatars` und `refreshAccountAvatars()`.
- Tests: JVM-Tests für Namen, Muster, Speicher und Wipe; instrumentierter Test des Normalizers.
- Fertig: `:platform:testDebugUnitTest` grün. Abhängig: 43.

**AP-45 `:app`: Darstellung (erledigt, Commit `8626073`)**
- Ziel: `NcAvatar(initials, image, seed, size, badge)`, Palette (reine Funktion), `rememberAvatarImage`, `AppPlatform.accountAvatars` und `refreshAccountAvatars()` (Vorgaben leer), `NcPlatformAdapter`, `FakeAppPlatform`. Abhängig: 44.

**AP-46 `:app`: Kontenauswahl (erledigt, Commit `d5bd2b6`)**
- Ziel: `ui/settings/AccountSheet.kt`, Profilbild-Knopf in der Kopfzeile, Kontokopf der Seitenleiste, `accountFromDrawer` wird `accountFromCalendar`, `SwitchingOverlay` in `wiring/AppContent.kt`. Abhängig: 45.

**AP-47 `:app`: Konten verwalten (erledigt, Commit `d5bd2b6`, zusammen mit AP-46)**
- Ziel: `AccountScreen` als Seite "Konten verwalten" (alle Konten, Menü je Zeile, Häkchen am Profilbild), Dialog "Konto entfernen?" mit Kontokopf. Abhängig: 46.

**AP-48 Prüfung Profilbild, Servercheck a2c, Abgleich der Dokumente (erledigt)**
- Ziel: voller Lauf wie AP-40, Galerie-Screenshots, Servercheck a2c nur offline (nie gegen den echten Server ohne Freigabe), Abgleich der Dokumente, `PROJEKTSTAND.md`. Abhängig: 47.

---

## 14. Offene Punkte und Risiken

### 14.1 Produkt- und UX-Fragen mit gesetzter Annahme

Nr. 1 bis 9 sind Entscheidungen des Orchestrators (P1 bis P8), die übrigen Annahmen dieses Plans. Alle sind Fragen an den Projektinhaber; umgesetzt wird die Annahme.

| Nr. | Frage | Umgesetzte Annahme |
|---|---|---|
| 1 | KA-07: Gruppenfreigaben sind beim Empfänger nicht von Einzelfreigaben zu unterscheiden. Soll die Überschrift "Gruppen" im MVP entfallen? | Keine Überschrift "Gruppen" im MVP, alle Freigaben unter "Geteilt". Das Modell führt `ShareKind` (`UNKNOWN`), damit die Überschrift zurückkommen kann, sobald ein Test am echten Server ein verlässliches Merkmal zeigt (Offen Server). |
| 2 | ER-07: Mit `USE_EXACT_ALARM` gibt es in Android keinen Schalter für genaue Alarme. Reicht die Zeile mit "Erlaubt"? Ist ein Hinweis auf Samsungs "Nie schlafende Apps" gewünscht? | Berechtigungsseite und Einstellungen zeigen die Zeile "Genaue Alarme" mit "Erlaubt"; "Erlauben" nur, wenn `canScheduleExactAlarms()` `false` liefert. Keine Akku-Zeile für Samsung im MVP. |
| 3 | KA-03: Soll die Farbänderung auch im Webkalender gelten (bei geteilten Kalendern nur für einen selbst)? | Ursprünglich nur auf diesem Gerät, kurz wählbar über einen Schalter (15.3), **seit der Entscheidung vom 09.12.2026 immer die Serverfarbe** (15.4): Jede Wahl geht an den Server (PROPPATCH), offline bleibt die Farbe unverändert und der Dialog aus KA-06 erscheint. Bei Freigaben und Abonnements gilt das ebenso; bei Freigaben gilt die Farbe je Nutzer (am Testserver bestätigt, auch für Gruppenfreigaben). Systemkalender ohne Schreibrechte haben keinen Farbabschnitt (ob `write-properties` dort fehlt, ist offen). |
| 4 | Was passiert mit Änderungen, die der Server endgültig ablehnt? | Nichts wird still verworfen. Kalender gelöscht oder Schreibrecht entzogen: Die betroffenen wartenden Änderungen werden aus der Warteschlange entfernt, eine einmalige Meldung nennt die Anzahl, die Sync-Details zeigen sie bis zur Bestätigung. Einzelnes Objekt abgewiesen: Die lokale Fassung bleibt, gilt als nicht hochgeladen, steht als Fehler in den Sync-Details (mit "Erneut versuchen" und "Server-Fassung übernehmen"), der Rest synchronisiert weiter. |
| 5 | GE-03: Die App geht in den Hintergrund, während ein Serientermin per Geste geändert ist. | Einzeltermine werden gespeichert, wie GE-03 sagt. Bei Serienterminen bleiben Auswahl und ungespeicherte Änderung erhalten und die Serienfrage (WH-05) erscheint bei der Rückkehr; wurde der Prozess beendet, ist die ungespeicherte Gestenänderung verloren (es war nichts gespeichert). |
| 6 | "Rückgängig" nach einer Änderung, die schon hochgeladen ist? | Funktioniert, solange die Snackbar sichtbar ist, auch nach dem Hochladen: Es ist eine neue Änderung, die die vorige Fassung wiederherstellt (bei Löschen: neu anlegen mit gleicher UID). |
| 7 | Einladungen, bei denen man Teilnehmer, aber nicht Organisator ist: im MVP bearbeitbar? | Nein, schon im MVP nur lesbar (kein Bearbeiten, keine Gesten, kein Löschen), wie `docs/DESIGN.md` 6.8 es für Einladungen beschreibt (TN-04). Antworten kommt mit Stufe 2. Erkannt über die Adressen des Nutzers (`calendar-user-address-set`). |
| 8 | IM-04: Gibt es denselben Termin (gleiche UID) in mehreren Kalendern, welche Kopie wird aktualisiert? | Die Kopie im Kalender, der im Import-Bildschirm gewählt ist, wenn es sie dort gibt, sonst die erste beschreibbare Kopie. Gibt es keine beschreibbare Kopie, wird er im gewählten Kalender neu angelegt. Eigene Erinnerungen bleiben, wenn die Datei keine enthält. |
| 9 | Verpasste Erinnerungen (Gerät aus oder App beendet zur Auslösezeit): nachholen? | Nachholen, aber nur, solange der Termin noch nicht vorbei ist; ohne Kennzeichen "verspätet". |
| 10 | KO-04: Verlangt der Nextcloud-Admin einen Remote-Wipe, soll die App ihn befolgen (auch mit wartenden Änderungen)? Anmeldung mit einem anderen Nutzer bei "erneut anmelden"? | Wipe wird befolgt (der Admin ist der Projektinhaber), danach ein Hinweis bei der Einrichtung. Ein anderer Nutzer wird abgelehnt mit dem Hinweis, sich zum Wechseln abzumelden. |
| 11 | E-Mail-Erinnerungen und andere Arten aus anderen Programmen: anzeigen? | Bleiben unverändert erhalten, erscheinen nicht im Formular, keine Benachrichtigung auf dem Handy. Hinweis-Erinnerungen, die das Formular nicht abbilden kann, erscheinen als entfernbarer Chip "Benutzerdefinierte Erinnerung". |
| 12 | KO-06: Welche Einstellungen bleiben nach dem Abmelden? | Geräte-Einstellungen (Darstellung, Wochenbeginn, KW, Standarddauer, Standarderinnerungen, Sync-Intervall) bleiben; alles Kontobezogene wird gelöscht. |
| 13 | WH-05: Tagesverschiebung "Alle Termine" bei Regeln, die das Formular nicht abbilden kann | "Alle Termine" wird dann nicht angeboten (nur "Nur dieser" und "Dieser und alle folgenden"). |
| 14 | ER-02/ER-11: Bekommt ein Termin aus "Zum Kalender hinzufügen" (IM-03) die Standarderinnerung? Und ein importierter? | IM-03 ja (im Formular sichtbar, entfernbar), Import nein. |
| 15 | Leisten ohne Unschärfe im Energiesparmodus? | Ja, im Energiesparmodus deckend. |
| 16 | SY-09: Anzahl wartender Änderungen auch online sofort zeigen? | Nur offline, nach 60 s Wartezeit oder nach einem gescheiterten Upload (kein Aufblinken bei jedem Speichern). |
| 17 | Inhalt der Erinnerung auf dem Sperrbildschirm | Folgt der Systemeinstellung für sensible Inhalte; öffentliche Fassung "Termin-Erinnerung". |
| 18 | Verteilung ab 2027: Googles Entwicklerverifizierung betrifft Installationen außerhalb des Play Store (`prototyp-ergebnisse.md` 9.2). Paketnamen registrieren? | Keine Annahme möglich, Entscheidung des Projektinhabers vor der ersten Veröffentlichung. Architektur unberührt. |
| 19 | Heute am Wochenende in der Arbeitswoche: Die Arbeitswoche zeigt Mo bis Fr. Was ist "heute" an einem Samstag oder Sonntag (GE-11, Hervorhebung von "Heute")? | Die Mo-bis-Fr-Woche der aktuellen ISO-Woche gilt als Zeitraum von heute (`TodayState`). "Heute" ist dann nicht hervorgehoben. |
| 20 | 24:00 Ende: Letzter Tag eines mehrtägigen Termins, der genau um Mitternacht endet (AN-19). | Die Tagesliste zeigt "24:00" über "Ende" (`endsAtMidnight` im Agenda-Modell, die Oberfläche druckt "24:00"). |
| 21 | Serveradresse als IPv6-Literal bei der Einrichtung | Wird akzeptiert (Klammern und Port bleiben erhalten, `ServerAddress`). |
| 22 | Transparenz (DA-01, `docs/DESIGN.md` 2.4): Welche Deckkraft für Seitenleiste und Sheets? | Ohne Sättigungsverstärkung, 94 % bzw. 92 % statt 90 % bzw. 88 %, sonst scheinen farbige Wolken der Termine durch. Abweichung vom damaligen Designkonzept, in `docs/DESIGN.md` so übernommen. |
| 23 | Termintexte in der Woche: ab welcher Blockbreite die Uhrzeit? | Ab 44 dp (`docs/DESIGN.md` 6.3) statt ab 63 dp wie im Dummy, einzeilig mit "...". Kein Umbruch mitten im Wort. |
| 24 | Wie weit reichen die Ansichten? | Zehn Jahre zurück und zehn Jahre voraus (Grenze der vorberechneten Vorkommen). |
| 25 | Serien, die zu viele Vorkommen erzeugen (z. B. stündlich) | Markierung "unvollständig" (`occurrences_incomplete`); die Detailansicht soll darauf hinweisen. |
| 26 | Drehen des Geräts bei Auswahl oder Entwurf | Beendet weder Auswahl noch Entwurf. Der blasse Platzhalter bleibt bis zum Speichern an der alten Stelle. Menü und Plus-Button warten, bis die Serienfrage beantwortet ist. |
| 27 | Monat: Tippen auf einen blassen Tag des Nachbarmonats, "Heute", Querformat | Tippen wählt den Tag aus, ohne den Monat zu wechseln. "Heute" wählt im Monat heute aus, wenn heute schon sichtbar ist. Im Querformat zeigen zu niedrige Zeilen nur "+N". |
| 28 | Verlust der Schreibrechte, verschwundene Kalender, nicht lesbare Termine | Neue, noch nie hochgeladene Termine werden als "abgewiesen" behalten, nicht gelöscht. Ein verschwundener Kalender wird frühestens nach 24 Stunden lokal entfernt. Nicht lesbare Termine vom Server erscheinen als Hinweis in den Sync-Details. |
| 29 | Rückgängig, Teilen und Verschieben (Präzisierung zu Nr. 6) | 10 Sekunden, nur solange der Termin unverändert ist. Teilen einer Serie und Verschieben in einen anderen Kalender gehen erst, wenn ein Konflikt gelöst ist. |
| 30 | Import: ältere Fassungen; Benachrichtigung durch den Server bei Import und Kalenderwechsel eigener Termine mit Teilnehmern (`x-nc-scheduling`) | Ältere Fassungen werden nicht übernommen und in der Vorschau gezählt. Die Benachrichtigung wird nur bei fremden Einladungen unterdrückt, nicht bei eigenen Terminen. |
| 31 | Importierte fremde Einladungen: bleiben sie im MVP nur lesbar? | Ja, entfernen im Webkalender. Frage an den Projektinhaber, ob das so bleiben soll. |
| 32 | Erinnerungen: spät bekannte Termine, Einzeltermine einer Serie, Karenz, Menge | Termine, die das Handy erst nach der Erinnerungszeit erfährt, erinnern noch, solange sie laufen, wenn sie vorher angelegt wurden (`CREATED`, `DTSTAMP`, `LAST-MODIFIED`). Geänderte Einzeltermine ohne eigene Erinnerung erben die der Serie nicht (RFC; Frage, ob doch gewünscht). Verpasste Erinnerungen bei Terminen ohne Dauer erscheinen bis 30 Minuten danach. Höchstens 10 einzeln, der Rest als eine Sammelmeldung. Erinnerungen vibrieren. |
| 33 | Updates: Prüfungen und Bestätigung | Vor der Installation prüft die App Paket, höhere Versionsnummer und gleiche Signatur. Ist die App beim Download im Hintergrund, kommt die Bestätigung als Benachrichtigung "Update bereit". Eine gefundene neue Version bleibt über einen Neustart sichtbar. |
| 34 | Abmelden und Fern-Wipe | Die App startet ihren Prozess neu. |

Weiter offen aus `PROJEKTSTAND.md` 5 (unberührt von der Architektur): schmale Spuren bei drei Überlappungen in der Woche (`LaneLayout` bleibt umschaltbar), Kennzeichen für nur lesbare Termine in der Tagesliste (ein zusätzliches Feld in `AgendaRow` genügt).

### 14.2 Offen (Server)

Stand nach dem Servercheck vom 09.12.2026 (Testserver: Nextcloud 35.0.3 hinter einem Reverse-Proxy, zwei Testkonten, Befunde in 15.1): Je Punkt steht, was beantwortet ist und was offen bleibt.

1. Nextcloud-Version (Funktionen je Version, `prototyp-ergebnisse.md`). **Beantwortet für den Testserver:** Nextcloud 35.0.3. Der Server des Projektinhabers (AIO) ist ein anderer und bleibt zu prüfen.
2. Login Flow hinter dem AIO-Proxy: kommen `login`/`endpoint` mit `https` und richtigem Host (sonst greift die Umschreibung auf die Basis, 7.2)? Leitet `status.php` weiter? Ablauf im Heimnetz und per VPN. **Offen:** Der Servercheck nutzt App-Passwörter, `status.php` (a1) und die Capabilities (a2) funktionieren hinter dem Proxy des Testservers; Login Flow v2 prüft nur die Handprüfung auf dem Telefon.
3. Widerrufenes App-Passwort: 401 (erwartet) oder 403? Verhalten des Wipe-Endpunkts. **Offen:** nicht Teil des Servercheck, Handprüfung Nr. 14 und 15 (`servertest-plan.md` 4).
4. Echte `PROPFIND`-Antworten: `current-user-privilege-set`, `oc:read-only`, `calendar-user-address-set`, Geburtstags-, Deck- und gelöschte Kalender; gibt es beim Empfänger ein Merkmal für Gruppenfreigaben (14.1 Nr. 1)? **Weitgehend beantwortet:** Rechte und `oc:read-only` stimmen (nur lesen: kein Schreiben, Binden, Entbinden, `oc:read-only` = 1; Lesen und Schreiben: leeres `oc:read-only`, App liest `false`); gelöschte Kalender stehen mit `nc:deleted-at` in der Home-Liste (die App filtert sie); geteilte Kopien tragen den Anhang "(Besitzer)" im Namen und die Adresse `<Slug>_shared_by_<Besitzer>`. Ein Merkmal für Gruppenfreigaben beim Empfänger wurde nicht gefunden (Mitglieder sehen sie nur lesend wie eine Einzelfreigabe). Offen: Geburtstags- und Deck-Kalender (am Testserver nicht vorhanden).
5. `sync-collection`: Token-Formate, Löschungen als 404, Antwort auf erfundene Token, Dauer und Größe des ersten Abgleichs mit echten Daten, Aufbewahrungsfrist der Token. **Beantwortet:** Erstabgleich und Delta mit Löschungen funktionieren (b7, b8). **Offen:** erfundene Token, Dauer und Größe mit echten Daten, Aufbewahrungsfrist der Token.
6. `PUT`: ETag-Header vorhanden (auch bei Terminen mit Teilnehmern)? Verändert der Proxy ETags? Welche Statuscodes kommen bei fehlerhaften Objekten (400, 415, 422)? **Beantwortet:** `PUT` mit `If-None-Match: *` gibt 201 mit sauberem ETag-Header, ein zweites Anlegen 412, falscher `If-Match` 412. Der Proxy komprimiert GET-Antworten und hängt `-gzip` oder `-zstd` an den ETag-Header (15.1). **Offen:** Statuscodes bei fehlerhaften Objekten, ETag-Header bei Terminen mit Teilnehmern (b15 nicht gelaufen).
7. Erinnerungen in geteilten Kalendern mit drei Nutzern (ER-11, ER-12), `sendEventRemindersToSharedUsers`. **Offen:** nicht geprüft (Servercheck kennt zwei Konten). Zwei VALARMs eines Termins kommen verlustfrei zurück (b10).
8. Wie schreibt der Webkalender `UNTIL` beim Teilen ganztägiger und schwebender Serien? Stimmt die Serienteilung der App mit dem Webkalender überein? **Offen.**
9. Wirkung von `x-nc-scheduling: false` beim Import fremder Einladungen. **Offen** (Planung beim Servercheck nicht erlaubt, Testkonten ohne Mailadresse).
10. Anonymisierte echte ICS-Dateien (Webkalender, Outlook mit Windows-Zone, Serien mit Ausnahmen, Einladungen) als zusätzliche Testdaten. **Offen:** Die Aufzeichnungen des Servercheck (`servercheck/recorded/`, git-ignoriert) sind frei von Host, Konten, Abo-Adresse, Theming-Name und Instanz-ID, enthalten aber keine fremden Termine.
11. Optional später, nur mit Zustimmung des Projektinhabers: ein lokaler Nextcloud-Container für Ende-zu-Ende-Tests (wie `KeyPass Mobile-e2e`), wenn Docker und Speicher es erlauben.
12. Neu, Stufe 2: Abo-Termine aus dem Server-Zwischenspeicher (FR-04). **Beantwortet:** Der Server füllt den Zwischenspeicher (Probe 57 Termine sofort, Endlauf 58 Objekte aufgelistet und gelesen); `sync-collection` liefert für Abonnements keine Objekte, die App liest sie über `calendar-query` und `multiget` (15.1, 15.2). Der Modus der Hintergrundjobs war nicht die Ursache.
13. Neu, Stufe 2: Einladungen und Antworten (TN-01, TN-03, ER-09 für Einladungen), Servercheck b15. **Offen:** nicht gelaufen.

### 14.3 Offen (Gerät)

1. Pünktlichkeit genauer Alarme über Nacht, `canScheduleExactAlarms()` mit `USE_EXACT_ALARM`, Samsung "Schlafende Apps", Neustart (Nachholen verpasster Erinnerungen), Uhrzeit- und Zonenwechsel, App-Update, "Beenden erzwingen".
2. Ablauf der Benachrichtigungs-Berechtigung.
3. Flüssigkeit von Scrollen, Pinch (auch mit Auswahl), Ziehen und Wischen zusammen; Greifbarkeit der Ziehpunkte bei kurzen Terminen und schmalen Spalten; Vibration.
4. Haze: Bildrate mit und ohne Unschärfe, Aussehen im Vergleich zum früheren Dummy; danach Entscheidung über die Vorgabe `Translucent`/`Opaque`.
5. Akzentfarbe auf One UI.
6. ICU-Zuordnung der Windows-Zonennamen auf dem Gerät.
7. Custom Tab und Prozessende während der Anmeldung.
8. Welche Apps .ics liefern und ob `ACTION_INSERT` bei NC Kalender ankommt.
9. Update per PackageInstaller über eine installierte Version.
10. WorkManager-Takt über Nacht.
11. Datenbank auf SQLite 3.32 (Android 13): Auf dem Rechner ist kein API-33-Abbild installiert; das eigene AVD (API 36) hat neueres SQLite. Abhilfe: Dialekt 3.30, Prüfung auf dem Zielgerät.
12. Querformat auf dem echten Gerät, Ausschluss aus der Datensicherung (SE-04), Startbildschirm bei Hell/Dunkel-Übersteuerung.
13. `SystemEventsReceiver` als exportierter Empfänger für geschützte Systemaktionen: Zustellung auf dem Zielgerät.

### 14.4 Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Gesten (GE-01 bis GE-15) greifen auf dem Gerät nicht sauber ineinander | Kernbedienung hakt | Entscheidungen in einer getesteten reinen Zustandsmaschine, dünner Adapter; frühe Prüfung am Gerät, sobald erlaubt |
| Haze ruckelt über der Zeitachse | DA-01 nicht flüssig | `BarSurface` schaltet auf deckend, eine Zeile |
| Eigener ICS-Parser trifft auf fremde, fehlerhafte Daten | Anzeige- oder Schreibfehler | toleranter Parser, Rundlauf-Tests, echte (anonymisierte) Daten nachliefern (14.2); Entfaltung notfalls mit ical4j; vom Server abgewiesene Objekte blockieren nichts (M6) |
| lib-recur 0.x unbetreut | Fehler ohne Korrektur | nur hinter `RecurrenceExpander`, Quelltext kann übernommen werden |
| Stille Lücken durch Token-Bereinigung am Server | gelöschte Termine bleiben lokal | Vollabgleich nach 30 Tagen ohne Erfolg und ETag-Abgleich alle 14 Tage |
| Unvollständige Antwort des Servers bei der Kalenderliste | lokale Kalender verschwinden | Plausibilitätsprüfung und zwei Bestätigungen (M7) |
| Neue Werkzeugkette (compileSdk 37, Compose 1.12, AGP 9.5.3, Haze 2.2.0) ist auch in KeyPass noch nicht abgenommen | Build- oder Laufzeitprobleme | AP-01 baut sie, AP-06 bindet Haze früh ein; Rückfall compileSdk 36 mit BOM 2026.06.01 und deckenden Leisten ohne Haze (Haze 2.x braucht Compose 1.12) |
| SQLDelight-Plugin mit Gradle 9.9 und Kotlin 2.4.21 noch nicht im Projekt erprobt | Build-Fehler | Changelog nennt AGP-9- und Gradle-Unterstützung; AP-04 prüft früh; Rückfall wäre Room in einem Android-Modul (mit Gerätetests) |
| Unterschiede zwischen sqlite-jdbc (3.53) und Android 13 (3.32) | Abfrage verhält sich auf dem Gerät anders | Dialekt 3.30, Gerätetest |
| Exakte Alarme unter One UI | ER-03 verspätet | Nachholen bei jedem Start und Systemereignis (8.4), Prüfung am Gerät, ggf. Akku-Hinweis (14.1 Nr. 2) |
| Wenig Parallelität (nur Wellen 2 und 3) | lange Gesamtlaufzeit | bewusst: Sicherheit vor Tempo (B1); Pakete so geschnitten, dass jedes in einem Durchgang fertig wird |
| Kein GitHub-Repository, keine Schlüssel, Entwicklerverifizierung ab 2027 | Update-Weg ungeprüft | Repository einstellbar, Signaturprüfung vor der Installation, Entscheidung 14.1 Nr. 18 |
| Große Objekte über dem `CursorWindow`-Limit (etwa 2 MB) | Absturz beim Lesen | Objekte über 1 MB als Datei (5.2), Listenabfragen ohne `ics` (5.4) |
| Login-Antwort geht verloren (einmalig) | Anmeldung scheitert | sofort speichern, sonst Ablauf neu starten |
| Knapper Arbeitsspeicher | abgebrochene Läufe | 2.5 und 2.8: ein Gradle-Lauf über die Sperre, Kotlin im Daemon, Tests mit 512 MB, kein Emulator parallel |
| KMP-Varianten (OkHttp `-jvm`/`-android`) in reinen Modulen, die eine App verwendet | Auflösungsfehler | üblicher Gradle-Weg; falls nötig OkHttp zusätzlich in `:platform` deklarieren |
| Ein Proxy vor dem Server verändert ETag-Header (Kompressions-Suffix `-gzip`, `-zstd`) | `If-Match` mit solchem ETag gibt 412, Änderungen lassen sich nicht hochladen | GET mit `Accept-Encoding: identity`, `EtagRules` lehnt Suffixe ab, ETags sonst aus PROPFIND, `sync-collection` und Multiget (15.1, 15.2) |
| Die XML-Namensraum-Konstanten in `:remote` (`DavNs` in `remote/xml/XmlNames.kt`) werden zur Laufzeit zusammengesetzt, weil die Quelltextregel des Repositories unverschlüsselte Adressen im Quelltext verbietet | Umweg im Code, leicht zu übersehen | Ersetzen durch eine Ausnahme der Quelltextprüfung für die bekannten DAV-Namensraum-Adressen (calendarserver.org, owncloud.org, nextcloud.com, apple.com, sabredav.org), danach die Konstanten im Klartext schreiben |

## 15. Stand der Umsetzung: Stufe 2 (09.12.2026, nach der Server-Prüfung)

Kurze Notizen zu den Teilen, die der Plan oben noch nicht kennt. Gebaut gegen Mocks und am Abend des 09.12.2026 einmal gegen einen echten Nextcloud-Testserver geprüft (Nextcloud 35.0.3 hinter einem Reverse-Proxy, 15.1); die Änderungen daraus stehen in 15.2. Stand je Anforderung und offene Prüfungen: `PROJEKTSTAND.md` Abschnitt 12. Die folgenden Aufzählungspunkte beschreiben die Bausteine; wo die Prüfung etwas geändert hat, ist es dort vermerkt.

- **Kalender verwalten (KA-04 bis KA-08):** `CalendarAdminService` in `:core` ruft `DavClient` mit MKCALENDAR (anlegen), PROPPATCH (Name, Farbe) und DELETE. Der Kalenderpfad kommt aus `CalendarSlug` (Name zu Pfadteil). Jede Aktion läuft über `SyncGate` und wartet höchstens 10 Sekunden auf einen laufenden Abgleich, damit kein Abgleich den Kalender unter der Aktion verändert. Server: Ein gelöschter Kalender bleibt im Papierkorb, der die Adresse hält; ein neuer Kalender mit demselben Namen gibt dann 405. Gelöschte Kalender stehen weiter in der Home-Liste mit `nc:deleted-at` und werden in `CalendarParsing` herausgefiltert. Ohne Verbindung sagt die App das (`OnlineActions`), es wird nichts vorgemerkt. Systemkalender (Geburtstage, von Apps erzeugte) sind nicht verwaltbar. Der öffentliche Link (FR-03) ist nicht gebaut.
- **Freigaben (FR-01, FR-02):** Ändern der Freigaben per POST mit `oc:share` auf den Kalender; gelesen wird die Liste aus `oc:invite` (`CalendarParsing`). Nutzer und Gruppen werden per `principal-property-search` gesucht (`DavRequests`); `SharePrincipals` (in `:model`) hält die Principal-Adressen mit `+` und `%20` richtig maskiert. Neue Freigaben sind nur lesend, bestehende Empfänger werden nie herabgestuft, andere Freigabearten werden nur aufgelistet. Geprüft: Freigabe, Rechte beim Empfänger, Entfernen und Principal-Suche (Nutzer und Gruppen) funktionieren wie gebaut (15.1). Geteilte Kalender tragen beim Empfänger den Namen mit Anhang "(Besitzer)"; die App entfernt ihn beim Speichern der Kalenderliste (15.2).
- **Abonnements (FR-04, FR-05):** `SubscriptionPolicy.STRATEGY` (`SERVER_CACHE`; ein Rückfall `LIST_ONLY` ist nicht nötig) schaltet um, wie die Termine kommen. Bei `SERVER_CACHE` trägt jede Anfrage den Header `X-NC-CalDAV-Webcal-Caching: On`, der Server liefert dann seine zwischengespeicherte Kopie als lesbaren Kalender. Gelesen wird **nicht** mit `sync-collection`, sondern immer über den vollen Abgleich: `calendar-query` mit ETag-Liste, `multiget` in Stapeln zu 50, Entfernen nicht mehr gelisteter Objekte (15.2). Die App ruft die Abo-Adresse nie selbst ab (SE-03). Die Adresse (`cs:source`) steht in `calendar.subscription_source`. Nur `https` und `webcal`. Geprüft: Anlegen, Auflisten, Lesen der Termine (58 Objekte im Servercheck). Abonnements melden keine Änderungen (nur Kalender der Art `SHARED`, `CalendarRepository.setNotifyChanges` lehnt `OWN` und `SUBSCRIPTION` ab).
- **Teilnehmer und Einladungen (TN-01 bis TN-04):** `AttendeeLines` in `:ical` schreibt ORGANIZER und ATTENDEE. Regel: Organisator ist die erste Adresse des Kontos, die Zeilen stehen so, wie der Server sie für Einladungen braucht. Bei eigenen Terminen wird kein `x-nc-scheduling: false` gesendet, damit der Server einlädt (CANCEL beim Entfernen); das Kopfzeilen-Unterdrücken bleibt auf importierte fremde Einladungen beschränkt. Antworten (PARTSTAT) gelten für die ganze Serie. Nutzer kommen aus der Principal-Suche, Kontakte aus der CardDAV-Suche (`ContactSearch`), Adressen auch frei eingetippt. Teilnehmer nur in eigenen Kalendern.
- **Änderungsbenachrichtigungen (ER-08, ER-09):** `ChangeNotificationService` in `:core` liest nach einem Abgleich die Activity-API (`ActivityEntry`) und meldet nur für Kalender mit `calendar.notify_changes` (Standard aus, nur geteilte Kalender). Mehr als 5 Änderungen je Kalender werden zu einer Sammelmeldung. Eigene Änderungen erkennt die Sync-Engine am ETag-Echo (bekannte ETag, wird vor dem Anwenden übersprungen), Änderungen vom Webkalender oder von anderen Geräten über das Feld `user` der Activity-API, verglichen mit der eigenen Benutzer-ID aus dem `current-user-principal` (nicht dem Login-Namen). Der Parser liest die nummerierten Rich-Parameter (`event1`, `calendar1`) als Listen und gleicht den Kalender über den Namen des Besitzers ab; Felder, die der Server nie sendet (`affecteduser`, `subject_id`, Kalenderadresse), sind entfernt (15.1, 15.2). Ausgabe über `AndroidChangeNotifier` in `:platform`.
- **Suche (SU-01, SU-02):** `EventSearch` in `:core` sucht pro Objekt (Titel, Ort, Beschreibung), auch in alten Terminen, ohne Serverzugriff. Die Trefferliste sortiert nach Datum.
- **Widgets (WI-01 bis WI-04):** Monats- und Wochen-Widget mit Glance in `:app` (`MonthWidget`, `WeekWidget`, Daten in `WidgetBuilders`). `WidgetRefresher` beobachtet die Datenbank nur, solange ein Widget platziert ist, und über ein leichtes Änderungssignal; ein Alarm um Mitternacht ist der zweite Auslöser. Tippen führt über `WidgetIntents` und `WidgetTargets` zur Detail- oder Tagesansicht; bei offenem Formular wartet der Tipp.
- **Englisch (DA-04):** `AppLocale` wählt die Sprache nach Gerät oder Sprache pro App; `generateLocaleConfig = true` in `app/build.gradle.kts` erzeugt die Liste für die Systemeinstellung. `TranslationCompletenessTest` prüft, dass jeder deutsche Text eine englische Fassung hat.
- **Schema 2 und Migrationsregel:** Migration `store/src/main/sqldelight/migrations/1.sqm` (Schema 1 auf 2) mit `occurrence.event_color`, `calendar.notify_changes` und `calendar.subscription_source`, getestet mit `MigrationEventColorTest` und `MigrationNotifyChangesTest`. `1.sqm` bleibt für weitere, voneinander unabhängige Ergänzungen offen, bis ein Stand mit Schema 2 auf einem Gerät installiert ist; danach ist er eingefroren und jede Schemaänderung kommt in `2.sqm` (Schema 3).
- **Server-Prüflauf (S2-0):** Das Modul `servercheck/` prüft die App-Bausteine gegen einen echten Testserver (Lesen immer, Schreiben mit `allowWrite=true`, Einladungen mit `allowScheduling=true`), Zugangsdaten nur aus einer Datei außerhalb des Repos, Ausgaben maskiert. `gradlew test` startet die Live-Prüfungen nie (dort laufen nur 19 Offline-Tests). Aufruf, Prüfliste und Ergebnis des ersten Laufs: `docs/servertest-plan.md`. Die Konfiguration kennt genau zwei Konten (`user1`, `user2`) und eine Abo-Adresse; Gruppenfreigaben wurden von Hand geprüft. Der Lauf vom 09.12.2026: 24 OK, b15 übersprungen (Planung nicht erlaubt, Testkonten ohne Mailadresse), Aufräumen OK. Aufzeichnungen liegen in `servercheck/recorded/` (git-ignoriert); der Sanitizer maskiert Host, Konten und Abo-Adresse auch in base64- und prozentkodierter Form, entfernt den Capabilities-Block "theming" und die link-Felder und schreibt einen Text mit verbliebenem Treffer gar nicht. `SourceRulesTest` überspringt die git-ignorierten Aufzeichnungen und prüft, dass jeder übersprungene Ordner in `.gitignore` steht.

### 15.1 Befunde des Servercheck (09.12.2026)

Quelle: ein Lauf der Suite `:servercheck` gegen den Testserver (Nextcloud 35.0.3 hinter einem Reverse-Proxy, openresty), zwei Testkonten, Schreiben erlaubt, Planung nicht erlaubt, ein öffentlicher Feiertags-Feed als Abo. Endlauf: 24 OK, b15 übersprungen, Aufräumen OK, keine Reste. Ohne Konfigurationsdatei werden alle Prüfungen sauber mit einem Hinweis übersprungen. Ausführlich mit Statuscodes: `docs/servertest-plan.md` Abschnitt 6.

- **Kalender und Papierkorb:** MKCALENDAR 201, PROPPATCH 207. Gleicher Name nach dem Löschen gibt 405, weil der Papierkorb die Adresse behält. Gelöschte Kalender bleiben in der Home-Liste (`nc:deleted-at`). Endgültiges Löschen: `DELETE` mit dem Header `X-NC-CalDAV-No-Trashbin: 1` gibt 204 (nur die Prüfung nutzt es zum Aufräumen, die App löscht in den Papierkorb).
- **Bedingte Schreibzugriffe:** `PUT` mit `If-None-Match: *` gibt 201 mit sauberem ETag-Header, ein zweites Anlegen 412; falscher `If-Match` 412, `If-Match: ""` 412. **Ein leerer `If-Match`-Header wird vom Server ignoriert und überschreibt ohne Prüfung.** Die App sendet ihn nie (`sendable()`-Wächter).
- **ETag hinter dem Proxy:** Der Proxy komprimiert GET-Antworten und hängt `-gzip` oder `-zstd` an den ETag-Header. `EtagRules` lehnt solche ETags ab, als `If-Match` geben sie 412. In `getetag` (PROPFIND), `sync-collection` und `calendar-multiget` sind die ETags immer sauber.
- **Sync und Rundlauf:** `sync-collection` Erstabgleich und Delta mit Löschungen funktionieren. Eine Serie mit Ausnahme und zwei VALARMs kommt verlustfrei zurück (TE-13).
- **Freigaben:** POST der Freigabe gibt 200; `oc:invite` nennt Principal, `common-name` und `oc:read` oder `oc:read-write`. Empfänger mit Lesen: kein Schreiben, Binden, Entbinden, `oc:read-only` = 1. Mit Lesen und Schreiben: Schreiben, Binden, Entbinden, ein leeres `oc:read-only`-Element (App: `false`). Die geteilte Kopie heißt beim Empfänger "<Name> (<Anzeigename des Besitzers>)" und hat die Adresse `<Slug>_shared_by_<Besitzer>`. Entfernen funktioniert; eine Freigabe an einen unbekannten Nutzer gibt 200 und wird still übergangen. Gruppenfreigabe (`principal:principals/groups/<Gruppe>`) von Hand geprüft: erscheint in `oc:invite` mit `common-name`, Mitglieder sehen sie nur lesend; direkte Freigabe mit Lesen und Schreiben plus Gruppenfreigabe ergibt Lesen und Schreiben. Die Principal-Suche findet Nutzer und Gruppen (`calendar-user-type` GROUP), `email-address` ist leer. `nc:owner-displayname` im Namensraum der Nextcloud stimmt.
- **Activity-API** (OCS v2, Filter `calendar`): Felder `activity_id`, `app`, `type` (`calendar` oder `calendar_event`), `user` (Urheber), `subject`, `subject_rich`, `message(_rich)`, `object_type`, `object_id`, `objects`, `link`, `icon`, `datetime`. Nicht vorhanden: `affecteduser`, `subject_id`, `*_self`, Kalenderadresse. Rich-Parameter `event` und `calendar`, in zusammengefassten Einträgen nummeriert (`event1`, `calendar1` ...); `event` = {id = UID, name, link}, `calendar` = {id numerisch, name = Name des Besitzers}. Beim Empfänger eines geteilten Kalenders erscheinen die Änderungen des Besitzers und umgekehrt. Zusammengefasste Einträge kann der Server abschneiden (UIDs hinter der Grenze fehlen); clientseitig nicht behebbar, die App meldet dann im Zweifel (fail-open). Der Servertext "Sie haben hat den Kalender ... aktualisiert" ist ein Fehler von Nextcloud, nicht der App.
- **Abonnements:** MKCOL mit `cs:subscribed` gibt 201, das Abo steht mit `cs:source` in der Liste. Mit dem Header `X-NC-CalDAV-Webcal-Caching: On` füllt der Server den Zwischenspeicher (Probe: 57 Termine sofort; Endlauf: 58 Objekte aufgelistet, 58 Termine über den App-Weg gelesen); `PROPFIND` Tiefe 1 und `calendar-query` listen alle Objekte mit normalen ETags. **`sync-collection` taugt für Abonnements nicht:** 207 mit 0 Objekten und dem Token `http://sabre.io/ns/sync/1` in einer Probe, `InvalidSyncToken` im Servercheck-Lauf, weil Nextcloud für Abonnements kein Änderungsprotokoll führt. Das war die Ursache der früheren "0 Termine", nicht der Modus der Hintergrundjobs des Testservers (AJAX oder Webcron, `cron.php` antwortet mit success). Entscheidung: `SubscriptionPolicy.STRATEGY = SERVER_CACHE` bestätigt, `LIST_ONLY` nicht nötig; die App liest Abonnements über `calendar-query` und `multiget` (15.2).
- **Ratenbegrenzung:** Der Server antwortet nach etwa 10 angelegten Kalendern oder Abos je Stunde mit 429. Der Servercheck sollte höchstens ein- bis zweimal je Stunde laufen.
- **Nicht geprüft:** Einladungen und Planung (b15; keine Mails erlaubt, Testkonten ohne Mailadresse); Widerruf des App-Passworts (KO-03, KO-04, KO-06, 14.2 Nr. 3; Handprüfung Nr. 14 und 15 im Servertest-Plan); Login Flow v2 und Zwei-Faktor (Handprüfung); Erinnerungen pro Nutzer in geteilten Kalendern mit drei Nutzern.

### 15.2 Änderungen aus der Server-Prüfung

Alle Änderungen kamen nach dem Muster der Stufe 1: Build, Tests, unabhängige Durchsicht. Commits seit `7dc0962`:

| Commit | Änderung |
|---|---|
| `bcb47fc` | Testfix `EventModelTest`: erwartete Reihenfolge `ATTENDEES_NOT_ALLOWED` nach `SCOPE_NOT_ALLOWED` (der veraltete Test aus dem Endlauf von Stufe 2) |
| `af1d975` | Server-ETag: GET mit `Accept-Encoding: identity`, damit der ETag-Header keinen Kompressions-Suffix des Proxys trägt; gzip-Antworten werden selbst entpackt, andere Kodierungen abgelehnt |
| `6cc642b` | Activity-Parser nach Server-Befund: nummerierte Rich-Parameter (`event1`, `calendar1`) als Listen; "eigen" nur über die Benutzer-ID aus dem `current-user-principal`; Kalenderabgleich über den Namen des Besitzers; nie gesendete Felder (`affecteduser`, `subject_id`, Kalenderadresse) entfernt |
| `08dd3d1` | Geteilte Kalender: Namensanhang des Besitzers ("Name (Besitzer)") wird beim Speichern der Kalenderliste entfernt, eigene Kalender bleiben unverändert. Entscheidung des Projektinhabers: Gleiche Namen eigener und geteilter Kalender bleiben in Benachrichtigungen und Konfliktliste mehrdeutig (akzeptiert) |
| `290663a`, `4eae4a8` | Löschen ohne ETag (Grabstein): ein Multiget der Adresse statt Vollauflistung, die Antwort bindet UID und ETag, DELETE mit genau diesem ETag (`If-Match`). Fehler sind durch `MAX_UPLOAD_ATTEMPTS` (5) begrenzt, danach `REJECTED` mit Hinweis; Protokollfehler brechen den Hochladelauf nicht mehr ab. Bei unlesbarer Antwort bleibt der Grabstein für den nächsten Lauf. |
| `dd11890` | `SourceRulesTest` überspringt die git-ignorierten Aufzeichnungen (`servercheck/recorded`); ein Test stellt sicher, dass jeder übersprungene Ordner git-ignoriert ist |
| `58aa547`, `d08939f` | Sanitizer der Aufzeichnungen: Serveradresse über den URL-Parser, JSON- und XML-Escapes, base64- und prozentkodierte Formen, Namensteil des Hosts, Capabilities-Block "theming" und link-Felder entfernt, kurze Werte, Adressen der Namensräume bleiben heil; ein Text mit verbliebenem Treffer wird gar nicht geschrieben |
| `e82e66a`, `3e6f854`, `8bff877` | Servercheck `WriteChecks`: ETag aus der ETag-Liste, wenn der GET-Header fehlt (b4, b5, b9); geteilte Kopie über "<Slug>_shared_by_" (b11, b12); Papierkorb-Bereinigung und Abo-Aufräumen mit `X-NC-CalDAV-No-Trashbin`, Prüfung über die Home-Liste; b16 mit den echten Activity-Feldern und dem App-Parser; eigene Einträge nur nach dem Slug des aktuellen Laufs; kein Warten nach dem letzten Versuch; b14 prüft den Abo-Cache bis zu 30 s auf Termine, einzelne Lesefehler des Servers (z. B. 502) sind ein Befund statt Abbruch, ehrlicher Hinweis bei 0 Terminen |
| `3d0e174` | Beispieladressen im Scrub-Test auf erlaubte Hosts (`example.org`) umgestellt |
| `25f8dcb` | Review-Korrekturen zu ETag und Activity: `x-gzip`, Grenztests, exakter Abgleich des Kalendernamens, `event` vor `object` |
| `6cc3947` | Kaputtes oder leeres gzip gibt `ProtocolIssue.ENCODING` je Objekt, nicht "offline" |
| `98d1d7b` | Lesepfad der Grabstein-Löschung: gemeinsamer Klassifizierer; `NotFound` entfernt nur, wenn das Objekt bestätigt weg ist; `Forbidden`, `Rejected`, `ServerError` und Protokollfehler sind begrenzt; ein Lesen löst nie `WriteRevocation` aus; nicht lesbarer Text oder leere UID ist begrenzt statt still verworfen |
| `b9c193a` | Sanitizer: eigene Platzhalter zählen im Leck-Test nicht, Anführungszeichen und Backslash im JSON, `webcal://`-Teile, Userinfo |
| `e111cea`, `397c004` | Alle Rücklesevorgänge beim Hochladen (`reloadAfterStore`, `preconditionFailed`, `uidConflict`) sind über den gemeinsamen Lese-Klassifizierer begrenzt, keine ungezählten Schleifen, Lesen löst nie `WriteRevocation` aus; eigener Inhalt ohne ETag nach 412 ist kein falscher Konflikt; REPORT 404 nur bei bestätigt fehlendem Kalender |
| `e09b6ac` | GET mit gzip liest zuerst die komprimierten Bytes (Netzwerkfehler bleiben Netzwerkfehler) und entpackt dann aus dem Speicher |
| `0a814cd` | Neuanlage mit 412 ohne Objekt beim Rücklesen ist begrenzt, Tests geschärft |
| `97a9804` | REPORT 404 auf einem Grabstein: Ist der Kalender noch nicht als weg bestätigt, zählt `missing_count` hoch und der Versuch wird gezählt; der nächste Lauf entfernt den Grabstein, wenn der Kalender weiter nicht gelistet ist (deckt "nur der Kalender wurde am Server gelöscht" und eine leere Liste) |
| `361b19e` | Der Zeitstempel "zuerst fehlend" im Speicher wird bei jeder Auflistung für jeden gelisteten Kalender gelöscht, damit die 24 Stunden bis zum lokalen Entfernen nie verkürzt werden (Review abgeschlossen) |
| `c005168` | Abonnements immer über den vollen Abgleich lesen: `calendar-query` (ETag-Liste), `multiget` in Stapeln zu 50, Entfernen nicht gelisteter Objekte, immer mit dem Caching-Header, nie `sync-collection`; kein Sync-Token gespeichert (altes `sync/1` mit null überschrieben); die ctag-Abkürzung gilt für Abonnements nicht; Kosten: ein `calendar-query` je Abonnement und Abgleich. Abgeschnittene oder zu große Liste: gespeicherte Termine bleiben, Lauf `PARTIAL` (Review in Ordnung, kein Blocker) |
| `f215479` | Servercheck b14 zählt Abo-Termine über ETag-Liste und `multiget`; `sync-collection` wird als Befund festgehalten (Review in Ordnung, kein Blocker) |
| `0bcf45b` | Schutz vor leerer Liste; Änderungsbenachrichtigungen nur für Kalender der Art `SHARED` (auch Gruppenfreigaben, die als `SHARED` gelten), Abonnements melden nie; `CalendarRepository.setNotifyChanges` lehnt `OWN` und `SUBSCRIPTION` ab (Review in Ordnung, kein Blocker) |
| `0ca224e` | Schutz mit Zeitanteil: Die Termine eines Abonnements werden nach einer leeren Liste nur entfernt, wenn eine zweite leere Liste mindestens 10 Minuten nach der ersten kommt (`SyncPolicy.EMPTY_LISTING_MIN_SPAN`); Tests für Benachrichtigungen bei Gruppenfreigaben und alten Sync-Token; b14 hält den Fehler von `sync-collection` getrennt (Review abgeschlossen: freigegeben, kein Blocker) |

Durchsichten: Jede Änderung hatte Build, Tests (nach jeder die ganze Suite grün) und eine unabhängige Durchsicht. Review abgeschlossen für `bcb47fc`, `af1d975`, `6cc642b`, `08dd3d1`, `290663a`, `dd11890`, `58aa547`, `e82e66a`, `8bff877` und `3d0e174`. Die abschließende Durchsicht von `25f8dcb`, `4eae4a8`, `d08939f` und `3e6f854` ist abgeschlossen, ohne Blocker; ihre Befunde sind in `6cc3947`, `98d1d7b` und `b9c193a` behoben. Deren Durchsicht: keine Blocker, Befunde in `e111cea`; danach `397c004` und `e09b6ac`; deren Durchsicht: in Ordnung, kleine Nachbesserungen `0a814cd` und `97a9804`; deren Durchsicht: in Ordnung, eine kleine Korrektur `361b19e`. Die Durchsichten von `c005168`, `f215479` und `0bcf45b`: in Ordnung, kein Blocker. Die Durchsicht von `0ca224e`: freigegeben, kein Blocker, nichts Wichtiges. Die Durchsicht von `361b19e`: freigegeben, kein Blocker, nur ein kleiner Hinweis (der neue `SyncUploadTest` ist eine Absicherung gegen Rückfälle, kein Beweis der Korrektur; akzeptiert). Alle Durchsichten sind damit abgeschlossen (Review abgeschlossen).

Das Schema der Datenbank ist unverändert (Schema 2, `1.sqm`); sobald ein Stand von Stufe 2 auf dem Gerät des Projektinhabers installiert ist, ist `1.sqm` eingefroren und neue Änderungen kommen nur in `2.sqm` (Schema 3) mit Migrationstest.

**Teststand (Gesamtlauf nach `0ca224e`, 09.12.2026):** 3349 Tests, 0 fehlgeschlagen, 0 übersprungen (zuvor 3337 nach `361b19e`, 3302 nach `25f8dcb`). Je Modul: `:app` 938, `:core` 910, `:ical` 481, `:model` 47, `:platform` 199, `:remote` 357, `:servercheck` 19 (Offline-Tests), `:store` 106, `:viewlogic` 292. Frühere Zahlen (Stufe 1: 2967; Zwischenstände) sind überholt.

**Servercheck mehrfach gelaufen (09.12.2026):** Der letzte Lauf nach `0bcf45b`: 24 OK (a1 bis a6, b1 bis b14, b16, b17, b1b), b15 übersprungen (`allowScheduling` nicht gesetzt), Aufräumen OK, kein 429, Aufzeichnungen sauber (0 Treffer für Host, Konten, Abo-Adresse). b4 (GET-ETag) funktioniert mit dem neuen gzip- und Leseablauf; b14: 58 Objekte aufgelistet, 58 Termine gelesen. Vor der nächsten serverrelevanten Änderung erneut laufen lassen, höchstens 1 bis 2 Läufe je Stunde (429).

**Bekannte Einschränkungen (akzeptiert, nicht behoben):**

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

**Einrichtung auf einem neuen Rechner:** In `local.properties` muss `sdk.dir` mit Schrägstrichen stehen (`C:/Users/<Name>/AppData/Local/Android/Sdk`); die Schreibweise mit maskierten Rückwärtsstrichen ließ Gradle scheitern.

### 15.3 Rückmeldungsrunde zur App (09.12.2026)

Der Projektinhaber hat die App auf dem Emulator-Stand angesehen und Änderungen verlangt. Sie sind umgesetzt (Commits `d569aa4`, `8a428d9`, `13b347f`, `f5ff42d`, `606c0cf`, `d35c849`, `f3382ae`, `cb4d665`, `c9b62ee`, `912cfaa`, `3502f62`, `044c6bd`, `0d5e6dd`, `4a20f41`, `1399efa`, `eb1721d`, `b47d778`; 17 Commits), jeweils mit Tests und Durchsicht, Befunde behoben. Review abgeschlossen auch für `1399efa` und `eb1721d`: kein Blocker, der eine wichtige Befund (der zugängliche Name des Zurücksetzen-Knopfs muss die sichtbare Beschriftung enthalten, WCAG 2.5.3) und die kleinen Befunde sind in `b47d778` behoben. Die Design-Folgen stehen in `docs/DESIGN.md` (der HTML-Dummy wurde nicht nachgezogen und am 10.12.2026 entfernt).

- **Navigation (AN-18):** Neue Zurück-Regel 7 in 9.2: Wurde Einstellungen > Konto über die Kontenauswahl aus dem Kalender geöffnet (`accountFromCalendar`, vormals `accountFromDrawer`), führt Zurück direkt zum Kalender; über den Tab Einstellungen bleibt es bei der Einstellungs-Wurzel. `BackDispatchTest` und `AppControllerTest` decken beide Wege ab.
- **Kalenderfarbe (KA-03, KA-08, KA-06), überholt durch 15.4:** In den Kalender-Einstellungen gab es für eigene, beschreibbare Kalender den Schalter "Farbe auch auf dem Server ändern", bei jedem Öffnen an (nicht gespeichert). An: Die Farbe wird per PROPPATCH am Server gesetzt und die Geräte-Farbe (`calendar.color_override`) verworfen. Offline oder bei Fehler: Die Farbe bleibt auf dem Gerät, dazu der Hinweis aus KA-06. Die zuletzt gewählte Farbe gilt, je Kalender gibt es eine Warteschlange. "Zurücksetzen" ist ein kleiner Textknopf. Der Knopf behält die sichtbare Beschriftung "Zurücksetzen" (englisch "Reset") als zugänglichen Namen (WCAG 2.5.3, Beschriftung im Namen); "Ursprüngliche Farbe wiederherstellen" ist die Klick-Beschreibung (`NcTextButton` hat dafür `onClickLabel`). Ein kleiner Drehkreis am Titelende, an der ersten Titelzeile ausgerichtet und mit Fortschrittssemantik, zeigt das Speichern. Der Speicher-Job startet erst, nachdem die Farbe abgelegt ist; eine wartende Änderung für einen gelöschten Kalender verwirft ihre Farbe.
- **Zeile der Seitenleiste (KA-07):** [Farbpunkt][Name][Stift][Schalter]. Tippen auf die Zeile schaltet die Sichtbarkeit, der Stift öffnet die Kalender-Einstellungen (auch bei nur lesbaren, geteilten und Abo-Kalendern). Das Farb-Sheet (Tippen auf den Farbpunkt) ist entfernt; die Glocke ist aus der Seitenleiste entfernt, Änderungsbenachrichtigungen (ER-08) werden in den Kalender-Einstellungen geschaltet. Bedienhilfe: ein Schalter-Knoten "<Name> anzeigen, <Hinweis>" plus getrennt der Stift (`DrawerRowInstrumentedTest`).
- **Rückmeldung beim Drücken:** Material-Ripple statt grauer Zustandsfläche (9.3, `docs/DESIGN.md` 1, Punkt 4); `RippleConventionTest` prüft die Konvention. Im Emulator nicht per Screenshot festhaltbar, Handprüfung.
- **Weniger Text (606c0cf, 3502f62):** Rund 21 Hinweistexte entfernt (z. B. "Wird beim Verlassen des Feldes gespeichert", die Erklärungen zur Sichtbarkeit, der Hinweis der Seitenleiste zu ausgeblendeten Kalendern, der Hinweis "Tippen zum Anlegen" samt Logik und der Einstellung `draftHintDone`, GE-02), rund 60 Texte gekürzt. Wortwahl: "Sync" statt "Abgleich", "Version" statt "Fassung". `draftHintDone` ist aus `AppSettings` entfernt, ohne Schemaänderung (die Einstellung lag nicht in der Datenbank-Migration `1.sqm`).
- **Fehlerbehebung API-Stufe:** Zwei Aufrufe der API-Stufe 34 (`LocalDate.ofInstant`, `LocalDate.EPOCH`) wären auf Android 13 (minSdk 33) abgestürzt und sind ersetzt. `ApiLevelRulesTest` sperrt solche Aufrufe, die reinen JVM-Module werden mit `-Xjdk-release=17` übersetzt.
- **Teststand (nach `b47d778`):** 3384 Tests, 0 fehlgeschlagen, 0 übersprungen. Je Modul: `:model` 47, `:ical` 481, `:remote` 357, `:store` 106, `:viewlogic` 292, `:core` 910, `:platform` 199, `:app` 973, `:servercheck` 19.
- **Emulator und Lint:** Screenshots der Debug-Galerie auf dem eigenen AVD `nck_api36` (API 36, Pixel 8, 2048 MB, am 09.12.2026 angelegt): keine Layoutprobleme, das Ripple ist nicht aufnehmbar. Lint: 0 Fehler der Art NewApi (zuletzt vor `4a20f41` gelaufen, danach nicht erneut). Bestehende Lint-Fehler (nicht aus dieser Runde): 3 in `:app` (Maskierung in `local.properties`, Übersetzung der Debug-Galerie, `exported` im Debug-Manifest) und 4 falsche MissingPermission-Meldungen in `:platform`.

### 15.4 Kalenderfarbe ist immer die Serverfarbe (09.12.2026)

Entscheidung des Projektinhabers (09.12.2026), sie ersetzt den Schalter aus 15.3: Es gibt keine reine Geräte-Farbe mehr, der Schalter "Farbe auch auf dem Server ändern" und "Zurücksetzen" sind entfernt. Jede Wahl geht an den Server; ist er nicht erreichbar, bleibt die Farbe unverändert und der Dialog aus KA-06 erscheint. Wo der Server die Farbe nicht ändern lässt (Systemkalender wie Geburtstage, also eigene Kalender ohne Schreibrechte), fehlt der Abschnitt "Farbe". Geteilte Kalender (Nutzer- und Gruppenfreigaben, auch nur lesend) und Abonnements können die Farbe ändern; bei Freigaben gilt sie je Nutzer, wie im Webkalender von Nextcloud. Geräte-Farben aus älteren Ständen werden ignoriert. Die Spalte `calendar.color_override` bleibt, weil das Schema eingefroren ist, und wird nie gelesen; es gibt keine Schemaänderung. `AppPlatform` hat nur noch `setCalendarServerColor` (kein `setCalendarColor`).

- **Eigene Farbe:** Kreis "Eigene Farbe" nach den 8 Palettenkreisen, gewählt, wenn die Serverfarbe keine Palettenfarbe ist; auch in "Neuer Kalender" und "Abonnement hinzufügen". Dialog mit Vorschau "Termin" (Schriftfarbe automatisch), Reglern Farbton (0 bis 360), Sättigung und Helligkeit (0 bis 100, Fokusring bei Tastaturfokus), Hex-Feld #RRGGBB (Fehler erst beim Verlassen oder bei "Fertig", beim Einfügen von #RRGGBBAA bleiben die ersten 6 Ziffern), "Abbrechen" und "OK" (nur bei gültiger Farbe); der Dialog rückt über die Tastatur. Die Umrechnung (HSV, Hex lesen und schreiben) liegt als reine Funktionen in `:viewlogic`.
- **Lesbarkeit:** `ColorMath.inkFor` garantiert für jede Farbe mindestens 4,5 zu 1 (schwarz als Rückfall im Mittelton). Sehr helle Farben bekommen an Farbkreisen, am Punkt der Seitenleiste und an der Vorschau eine dünne Kontur; das ist eine Sehhilfe, kein WCAG-Nachweis.
- **Commits** (`df6ee18..92747ea`, 16, alle durchgesehen, Befunde behoben): `54b2194`, `5c49675`, `cceb23d`, `97bcc33`, `3d4f626`, `776780d`, `f985ace`, `f9c48da`, `d887bae`, `a9231e1`, `6343631`, `378ddf2`, `8c61717`, `5d3c201`, `94cfcb7`, `92747ea`.
- **Servercheck (Lauf vom 09.12.2026):** b11 (Nutzerfreigabe nur lesend) und b12 (Lesen und Schreiben): Das Testkonto 2 setzt die Farbe der geteilten Kopie und liest sie aus seiner eigenen Liste zurück, die Farbe des Besitzers bleibt unverändert; das Entfernen der Eigenschaft (PROPPATCH `remove`) stellt die Farbe des Besitzers wieder her. b13 (Gruppenfreigabe, nur lesend): dasselbe für ein Mitglied der Gruppe; die Gruppe muss mit dem Konfigurationsschlüssel `shareGroup` angegeben und mit der Principal-Suche genau und eindeutig gefunden werden, sonst wird die Prüfung übersprungen. b14: Die Farbe eines Abonnements wird gesetzt und zurückgelesen. Die Farbe gilt damit je Nutzer, auch bei Gruppenfreigaben. Andere Freigabearten (z. B. Teams) sind nicht geprüft. a4: Das Testkonto hat keine Systemkalender, ob dort `write-properties` fehlt, bleibt offen; Systemkalender gelten deshalb als nicht änderbar.
- **Teststand (nach `92747ea`):** 3406 Tests, 0 fehlgeschlagen, 0 übersprungen. Je Modul: `:model` 48, `:ical` 481, `:remote` 357, `:store` 106, `:viewlogic` 299, `:core` 913, `:platform` 199, `:app` 979, `:servercheck` 24.
- **Emulator und Lint:** Screenshots der Einstellungen, des Farbwählers (hell, dunkel, Englisch), des Systemkalenders ohne Farbabschnitt und des Bildschirms "Neuer Kalender": keine Layoutprobleme. Lint: 0 Fehler der Art NewApi.

---

## 16. Mehrere Konten (Stufe 3, KO-01, KO-06 bis KO-11)

Stand 14.12.2026. Entwurf für AP-28 bis AP-34 (13.3). Entscheidungen des Projektinhabers: Es läuft nur das **aktive** Konto (Abgleich, Erinnerungen, Änderungsbenachrichtigungen, Widgets). Die lokalen Daten der Einzelkonto-Version dürfen beim Update verloren gehen (neu anmelden), es gibt keine Übernahme und nur eine einmalige Bereinigung. **D1:** Wechseln und Hinzufügen laufen über einen kurzen Neustart des App-Prozesses (vorhandenes `ProcessRestart`, 7.11). **D3:** Geräte-Einstellungen gelten für alle Konten.

### 16.1 Grundgedanke

Ein App-Prozess bedient genau **einen Speicherplatz (Slot)**. Welcher, steht beim Bau von `NcPlatform` fest (16.5) und ändert sich im Prozess nie. Damit bleibt alles, was in 5 bis 10 beschrieben ist, unverändert: eine Datenbank, ein Satz Zugangsdaten, ein Koordinator, ein Alarm. Mehrere Konten bedeuten mehrere Slots nebeneinander auf dem Gerät und ein Verzeichnis, das sagt, welcher Slot beim nächsten Start gilt. Daten- und Tabellenschema (5.2) bleiben unverändert, `account` hat weiter `CHECK (id = 1)` (eine Zeile je Datenbankdatei), es gibt keine Migration `2.sqm`.

### 16.2 Slots und Namen

Der Schlüssel `k` eines Slots ist eine Zahl (1, 2, 3 ...) und wird **nie wiederverwendet**. Alle Namen entstehen an einer Stelle, `AccountSlotNames.of(k)` in `:platform`:

| Was | Name |
|---|---|
| Datenbank | `nckalender_a<k>.db` (mit `-wal`, `-shm`) |
| Ordner der großen Objekte | `noBackupFilesDir/a<k>_objects/` |
| Datei der Zugangsdaten | `a<k>_credentials.bin` |
| Keystore-Schlüssel der Zugangsdaten | `nck_a<k>_credentials` (zweiter Platz `_b`) |
| Datei des laufenden Logins | `a<k>_pending_login.bin` |
| Keystore-Schlüssel des laufenden Logins | `nck_a<k>_pending_login` (zweiter Platz `_b`) |
| Marker der Terminfarben-Nachtragung | `a<k>_event_color_backfill.done` |
| Sync-Stand (`SharedPreferences`) | `nck_sync_state_a<k>` |
| Profilbild (nur ein eigenes Bild, KO-12, 16.16) | `noBackupFilesDir/a<k>_avatar.png` (256 x 256, beim Schreiben `.tmp` und Umbenennen) |
| Profilbild-Meta (ETag, `custom`) | `noBackupFilesDir/a<k>_avatar.json` (`{"etag": "...", "custom": true}`) |

Die Namen überschneiden sich nicht mit denen der Einzelkonto-Version (`nckalender.db`, `objects/`, `credentials.bin`, `nck_credentials`, `nck_sync_state`, `event_color_backfill.done`). `keyOfFile` und `keyOfAlias` lesen den Schlüssel aus einem Namen zurück (für 16.10). **Pro Konto** liegen nur Datenbank, Objekte, Zugangsdaten, laufender Login, Marker, Sync-Stand und Profilbild (mit Meta-Datei). Das Muster in `FILE_PATTERNS` lautet `a(\d+)_avatar\.(png|json)(\.tmp)?` und trifft keine fremden Namen (`a1_avatar.pngx`, `a01_avatar.png` werden von `keyOfFile` abgelehnt). Alles andere ist global: Geräte-Einstellungen (16.13), Update-Zwischenspeicher, Kartenzwischenspeicher.

### 16.3 Konten-Verzeichnis

`SharedPreferences` `nck_accounts`: ein JSON-Wert plus eine Versionszahl, geschrieben mit `commit()` (synchron, Fehler werden gemeldet). Beispiel mit Beispielwerten:

```json
{
  "version": 1,
  "activeKey": 2,
  "returnToKey": null,
  "nextKey": 3,
  "accounts": [
    {"key": 1, "server": "https://nextcloud.example.org", "loginName": "anna", "userId": "anna",
     "displayName": "Anna Muster", "authInvalid": false, "lastActiveAt": 1797000000000, "teardown": null},
    {"key": 2, "server": "https://nextcloud.example.org", "loginName": "ben", "userId": "ben",
     "displayName": null, "authInvalid": true, "lastActiveAt": 1797003600000, "teardown": null}
  ]
}
```

- Je Konto: `key`, `server`, `loginName`, `userId`, `displayName`, `authInvalid`, `lastActiveAt`, `teardown` (`null`, `LOGOUT` oder `REMOTE_WIPE`, 16.9) und ab AP-38 `serverColor` (ARGB oder `null`, Akzentfarbe aus Nextcloud, 9.5; ältere Einträge ohne das Feld gelten als `null`). Global: `activeKey` (kann fehlen), `returnToKey` (nur während "Konto hinzufügen"), `nextKey` (der nächste freie Schlüssel).
- **Quelle der Wahrheit** eines Kontos ist seine Zeile `account` in der eigenen Datenbank. `RegistryMirror` kopiert sie bei jeder Änderung ins Verzeichnis. So kommt auch ein frisch eingerichtetes Konto ins Verzeichnis (und `returnToKey` wird gelöscht, 16.7). Das Verzeichnis ist damit ein Abbild für Anzeige und Auswahl, nie die einzige Kopie der Kontodaten.
- Port in `:core`: `AccountRegistryStore` (`state: StateFlow<AccountRegistryState?>`, `update(transform)` schreibt dauerhaft und seriell und wirft bei Fehlschlag, `initialise(state)`). Umsetzung `PrefsAccountRegistryStore` in `:platform` über den vorhandenen `KeyValueStore` und `kotlinx.serialization` `JsonElement`. Ein beschädigter Wert liest sich wie ein leeres Verzeichnis (Folge: 16.12, Zeile "Verzeichnis beschädigt"). Alle Regeln (Wechseln, Hinzufügen, Abbrechen, Spiegeln, Markieren, Dubletten, Verwaiste) sind reine Funktionen in `AccountRegistryRules` (`:core`), mit Tests auf der JVM.
- Das Feld `serverColor` (AP-38) ist im Beispiel oben nicht gezeigt. Es ist ein Zwischenspeicher der Serverfarbe des Kontos (9.5), keine Quelle der Wahrheit: `RegistryMirror` lässt es unberührt, `ServerThemeService` schreibt es, es verschwindet mit dem Eintrag. `ServerThemeStore.write` meldet über den Rückgabewert, ob der Eintrag bereit ist und die Farbe danach hält (`false` bei fehlendem Eintrag oder laufender Abmeldung); `ServerThemeService` zählt nur dann "gespeichert". Es hat keinen Einfluss auf die Invarianten in 16.4.

### 16.4 Invarianten

Diese Eigenschaften prüft `AccountRegistryRulesTest` nach jedem Übergang:

1. `nextKey` ist größer als jeder vorhandene Schlüssel und größer als jeder je vergebene (ein Schlüssel wird nie wiederverwendet, auch nicht nach Abmelden oder Abbruch).
2. Der gebundene Slot hat nach `markTeardown` nie eine offene Abmeldung (`activeKey` wechselt im selben Schreibvorgang zu einem Konto ohne offene Abmeldung oder entfällt).
3. `returnToKey` zeigt immer auf einen fertig eingerichteten Eintrag (kein Kandidat, keine offene Abmeldung) und ist nur gesetzt, solange `activeKey` ein noch nicht eingetragener Schlüssel ist (Hinzufügen).
4. Beim Abmelden des aktiven Kontos wird im selben Schreibvorgang das zuletzt benutzte andere Konto (größtes `lastActiveAt`, ohne offene Abmeldung) aktiv, oder keines.
5. Zwei Einträge haben nie denselben `server` (normalisiert) und `userId` (`isDuplicate`).
6. Jedes Konto kommt nur über `RegistryMirror` ins Verzeichnis, nie durch einen direkten Schreibvorgang der Oberfläche.

### 16.5 Bindung beim Bau

`NcPlatform` wählt den Slot einmal und rein lesend beim Bau: `activeKey ?: nextKey`, **`1`**, solange das Verzeichnis fehlt. Alles, was pro Konto ist, wird für diesen Schlüssel gebaut: Zugangsdaten, laufender Login, SQL-Treiber, Löscher, Objektordner, Sync-Stand, Marker der Terminfarben, `TeardownMarker`, Teardown. Danach gibt es im Prozess keine Umschaltung. Schutz:

- `hooks.available` und die Sperre beim Öffnen der Datenbank (`ClosableSqlDriver`) lehnen ab, solange das Verzeichnis fehlt (Bereinigung läuft, 16.11), eine Abmeldung des Slots offen ist oder der Prozess den Slot gerade verlässt (Flag "leaving", 16.6).
- Ist `activeKey` leer (z. B. nach dem Abmelden des letzten Kontos oder beim Hinzufügen), wird `nextKey` gebunden: ein leerer Slot, in dem die Einrichtung läuft.
- Widgets, Erinnerungen, Alarm und Hintergrund-Sync gehören damit automatisch zum gebundenen Slot. Ohne Konto im gebundenen Slot gibt es keine Alarme und keine Arbeit im `WorkManager`.

### 16.6 Wechseln (KO-07)

Alter Prozess, in dieser Reihenfolge (`AccountSwitcher.switchTo(key)`, ein Mutex gemeinsam mit dem Abmelden):

0. Den Ablauf der Einrichtung anhalten (`SetupFlow.abortForLeave()`, 16.15): ein Login, der gerade fertig wird, kann danach keine Zugangsdaten und keine Konto-Zeile mehr in den Slot schreiben und löst `unblock` und den Abgleich nicht mehr aus.
1. Flag "leaving" setzen (16.5: ab jetzt keine neue Datenbankarbeit).
2. `syncControl.stopAndBlock()` mit 10 s Frist, danach `block()`.
3. Alle Arbeiten und den Alarm abbrechen.
4. `lastUpdateCheckAt = null` (die Update-Prüfung läuft im neuen Prozess wieder beim Start).
5. Verzeichnis schreiben: `activeKey = key`, `lastActiveAt` des Ziels.
6. Erinnerungen und Änderungsbenachrichtigungen entfernen (`AndroidChangeNotifier.cancelAll()`, eine neue Methode der Klasse, die Schnittstelle `ChangeNotifier` in `:core` bleibt). Erst **nach** dem Schreiben: eine Rücknahme kann bereits entfernte Benachrichtigungen nicht zurückholen.
7. `restartProcess()` (7.11).

Schlägt ein Schritt vor 5 fehl, wird zurückgenommen: Flag löschen, Sperre aufheben (`unblock`), `refreshAndSchedule`, `applySyncInterval`, den Ablauf der Einrichtung wieder freigeben (`resumeAfterLeave`); das Ergebnis ist `FAILED`. Hat der Slot dieses Prozesses inzwischen eine offene Abmeldung (ein Sync-Lauf fand einen Remote-Wipe), bleiben Sperre, Erinnerungen und Einrichtung aus: der Slot wird entfernt und darf nicht wieder aufleben. Nach Schritt 5 gibt es kein Zurück, das Ergebnis ist `RESTARTING`; ein Fehler in Schritt 6 ändert daran nichts. Neuer Prozess: öffnet die Datenbank des Ziels, plant Alarme, setzt das Sync-Intervall, stößt einen Abgleich an; die Widgets zeichnen sich beim Start neu. Läuft gerade ein Abmelden, ist das Ergebnis `BUSY`.

### 16.7 Hinzufügen und Abbrechen (KO-08)

**Hinzufügen** (`beginAdd`): Schritte 0 bis 4 wie beim Wechseln, dann ein Verzeichnis-Schreibvorgang: `activeKey = nextKey`, `returnToKey = bisheriger activeKey`, `nextKey + 1`; dann Neustart. Der neue Prozess bindet den leeren Slot (16.5), die Oberfläche zeigt die Einrichtung im Hinzufügen-Modus (`docs/DESIGN.md` 6.19). Der Ablauf ist die normale Einrichtung (7.2), mit `isDuplicate` (16.8). Nach Abschluss legt `RegistryMirror` den Eintrag an und löscht `returnToKey`. Die Berechtigungsseite erscheint nur, wenn eine Berechtigung fehlt. Solange man hinzufügt, gibt es kein aktives Konto: keine Erinnerungen, kein Abgleich (Risiko 14.4).

**Abbrechen** (`cancelAdd`, Zurück im Hinzufügen-Modus): Zuerst wird der Ablauf der Einrichtung angehalten (Schritt 0 aus 16.6), dann Schritte 1 bis 4. Liegt ein laufender Login im Slot und wurde das App-Passwort des Kandidaten schon geholt, wird es bestmöglich widerrufen (5 s); ist der Login inzwischen fertig geworden (der Kandidat ist das App-Passwort der Zugangsdaten des Slots), wird dieses widerrufen. Dann Verzeichnis: `activeKey = returnToKey`, `returnToKey` löschen, und Neustart. Der verlassene Slot hat keinen Eintrag und ist nicht gebunden; die Aufräumroutine (16.10) löscht seine Dateien und Schlüssel beim nächsten Start.

### 16.8 Dublettenschutz (KO-08)

`SetupFlow.promote` bekommt `isDuplicate: suspend (String, String) -> Boolean` (Vorgabe: immer `false`). Es wird nur gefragt, wenn der Slot noch kein Konto hat (`existing == null`): Dann vergleicht `AccountRegistryRules.isDuplicate(boundKey, serverUrl, userId)` mit allen **anderen** Einträgen des Verzeichnisses. Bei einer Dublette wird der Kandidat verworfen, sein App-Passwort widerrufen und `SetupError.ACCOUNT_EXISTS` gemeldet ("Konto bereits vorhanden"). Keine Konto-Zeile entsteht. Die erneute Anmeldung (`existing != null`, KO-04) prüft nicht.

### 16.9 Abmelden je Konto und Wipe (KO-06, KO-09, KO-10)

`AccountTeardown` (`:core`) bekommt statt `settings.teardownPending` einen Port `TeardownMarker` (`pendingKind()`, `mark(kind)`, `complete()`); Umsetzung `RegistryTeardownMarker(store, key)`. `mark(kind)` setzt `teardown` am Eintrag und macht, falls das Konto aktiv ist, im selben Schreibvorgang das zuletzt benutzte andere Konto aktiv (oder keines). `complete()` entfernt den Eintrag. Kann die Marke nicht geschrieben werden, endet der Teardown sofort mit einem unvollständigen Ergebnis, **bevor** irgendein Schritt etwas ändert (kein Anhalten des Abgleichs, kein Widerruf, kein Löschen): ein Abmelden ohne dauerhafte Marke bliebe nach einem Absturz halb gelöscht und niemand schlösse es ab. Das Konto bleibt wie es war (beim Remote-Wipe fragt der nächste Start erneut, solange das Konto ungültig ist); `InactiveAccounts` meldet dann `FAILED`. Ein Slot ohne Eintrag im Verzeichnis (Konto noch nie gespiegelt, 16.12) hat nichts, was eine Marke schützen könnte: `mark` und `complete` tun dann ohne Fehler nichts und der Teardown läuft ohne Marke durch (Entscheidung: kein Mini-Eintrag, ein frischer Slot ohne Spiegel hat nichts Schützenswertes, und ein Eintrag würde das Konto in der Liste zeigen). Bei `REMOTE_WIPE` setzt `settings.setWipeNoticePending(true)` nach `mark()` und noch einmal, wenn der Start eine solche Abmeldung abschließt (der Hinweis geht so auch bei einem Absturz dazwischen nicht verloren). `AppSettings.teardownPending` wird nur noch von der Bereinigung alter Daten gelesen (Feld bleibt, KDoc "legacy").

- **Beim Start** (Startablauf Schritt 2, 9.10a): Jeder Eintrag mit offener Abmeldung wird mit den Ports **seines** Slots zu Ende geführt (Datenbank, Objekte, Zugangsdaten, laufender Login, Sync-Stand, Marker, Profilbild `a<k>_avatar.png` und `a<k>_avatar.json`, 16.16) und mit Ports ohne Wirkung für Sync, Alarm und Benachrichtigung. Wurde mindestens eine abgeschlossen, werden einmal alle Benachrichtigungen der App entfernt. **Nur** eine Abmeldung, die im Slot dieses Prozesses (gebundener Slot) unvollständig bleibt, hält den Start an ("Abmelden nicht abgeschlossen"). Bleibt die Abmeldung eines **anderen** Slots hängen, startet die App trotzdem: der Eintrag ist aus der Kontenliste ausgeblendet (`listItems` zeigt nur fertige Einträge), seine Marke bleibt, `SlotHousekeeping` merkt sich ihn (`deferredKeys`) und versucht es nach dem Start noch einmal im Hintergrund (`retryDeferredTeardowns`, ohne Benachrichtigungen zu entfernen) und bei jedem weiteren Start.
- **Aktives Konto abmelden:** wie bisher (`logoutAndRestart`, 7.11). Der Neustart kommt im nächsten Konto oder in der Einrichtung hoch.
- **Inaktives Konto abmelden:** ohne Neustart über `InactiveAccounts`. Es entsteht ein **vorübergehender** SQL-Treiber auf der Datenbank dieses Slots, darauf `LocalStore`, `AccountRepository` und der vorhandene `LogoutService`, mit Teardown und Ports ohne Wirkung dieses Slots. Die Zahl der ungesendeten Änderungen kommt aus `LogoutService.pendingChangesForLogout()` auf diesem Treiber (`pendingChanges(key)`), die Warnung wie in 7.11. Das Ergebnis des Widerrufs entscheidet über den Hinweis (`revokeFailedNoticePending`, global). Der Mutex von 16.6 verhindert Wechseln und Abmelden gleichzeitig.
- **Inaktive Konten werden nicht geprüft:** Ein widerrufenes App-Passwort (`AUTH_INVALID`) oder ein Remote-Wipe fällt erst beim Wechsel auf. Die Liste zeigt den zuletzt bekannten Zustand (`authInvalid` im Verzeichnis, vom Spiegel nachgeführt, solange das Konto aktiv war).

### 16.10 Verwaiste Slots

Bei **jedem** Start (nach den offenen Abmeldungen, vor dem Öffnen der Datenbank) löscht `SlotHousekeeping.sweepOrphans()` leise alle Slot-Dateien (Datenbankordner und `noBackupFilesDir`, Muster aus 16.2 über `keyOfFile`) und Keystore-Schlüssel (Muster `nck_a(\d+)_(credentials|pending_login)(_b)?` über `keyOfAlias`), deren Schlüssel **keinen Eintrag** im Verzeichnis hat und **nicht der gebundene Slot** ist. So verschwinden abgebrochene Hinzufügen-Slots, Reste nach einem Absturz mitten im Abmelden und Dateien eines kaputten Verzeichnisses. Die Profilbild-Dateien (`a<k>_avatar.png`, `a<k>_avatar.json`, auch mit `.tmp`) gehören zu den Slot-Dateien (16.2) und fallen unter dieselbe Regel; die Bereinigung der alten Daten (16.11, `includeBound = true`) räumt auch verirrte Profilbild-Dateien ab. Das Löschen beim Abmelden und beim Wipe erledigt `AndroidLocalDataWiper.forSlot` (16.16).

### 16.11 Bereinigung der alten Daten (KO-11)

`LegacyDataCleanup` läuft im Startablauf (Schritt 0), **solange das Verzeichnis nicht existiert**:

1. `AndroidLocalDataWiper(context)` mit den alten Standardnamen (`nckalender.db`, `-wal`, `-shm`, `objects/`, Kartenzwischenspeicher, Update-Zwischenspeicher).
2. `KeystorePendingLoginStore(context).clear()` und `KeystoreCredentialStore(context).clear()` (entfernt Dateien und beide alten Schlüssel).
3. Preferences `nck_sync_state` und Datei `event_color_backfill.done` löschen.
4. Alarm, Arbeiten und beide Benachrichtigungskanäle abbrechen; die Einstellungsmerker `teardownPending` und `wipeNoticePending` zurücksetzen. Geräte-Einstellungen bleiben.
5. **Erst wenn alle Schritte gelungen sind**, wird das (leere) Verzeichnis geschrieben. So ist die Bereinigung absturzsicher und wiederholbar.
6. Danach widerruft die App das alte App-Passwort im Hintergrund mit den **im Speicher gehaltenen** Zugangsdaten (vor Schritt 2 gelesen, bestmöglich, 5 s). Misslingt das, setzt sie `revokeFailedNoticePending` (einmaliger Hinweis). Damit der Hinweis auch dann kommt, wenn der Prozess in diesen 5 Sekunden endet, setzt die Bereinigung ihn **vor** dem Löschen der alten Zugangsdaten (Schritt 2, nach allen anderen Schritten) und nimmt ihn nach einem bestätigten Widerruf wieder zurück, außer er war schon vorher gesetzt. Lassen sich die alten Zugangsdaten nur vorübergehend nicht lesen (`CredentialsUnavailableException`, z. B. Keystore kurz nach dem Start), werden sie ungelesen gelöscht: der Widerruf ist dann nicht mehr möglich und der Hinweis bleibt gesetzt. Restrisiko: ein falscher Hinweis, wenn der Prozess endet, obwohl der Widerruf gelungen wäre; scheitert ein Schritt zwischen dem Setzen des Hinweises und dem Schreiben des Verzeichnisses, wiederholt sich die Bereinigung ohne lesbares Passwort und der Hinweis bleibt ebenfalls stehen.
7. **Keine Abgleichung vorher (KO-11):** Die Bereinigung gleicht vor dem Löschen **nicht** ab. Noch nicht gesendete lokale Änderungen der alten Version gehen verloren (vom Projektinhaber akzeptiert). Die Handprüfung (`docs/servertest-plan.md` Nr. 35) empfiehlt, vor dem Installieren in der alten Version abzugleichen.

Scheitert ein Schritt, zeigt die App den vorhandenen Bildschirm "Abmelden nicht abgeschlossen" mit "Erneut versuchen". Ohne Altdaten (frische Installation) legt der erste Start nur das leere Verzeichnis an.

### 16.12 Absturztabelle

| Zeitpunkt des Abbruchs | Zustand danach | Nächster Start |
|---|---|---|
| Wechseln vor dem Schreiben des Verzeichnisses (16.6 Schritte 0 bis 4) | Verzeichnis unverändert, Sperren und Flag lebten nur im Prozess, Benachrichtigungen sind noch da (sie gehen erst nach dem Schreiben) | alter Slot, nichts zurückgeblieben |
| Wechseln nach dem Schreiben, vor dem Neustart | `activeKey` zeigt auf das Ziel | Ziel (gewollt) |
| Wechseln nach dem Schreiben, vor dem Entfernen der Benachrichtigungen (wenige Millisekunden) | `activeKey` zeigt auf das Ziel, Erinnerungen und Änderungsbenachrichtigungen des alten Kontos stehen noch | Ziel; die alten Benachrichtigungen bleiben bis zum Wegwischen, Antippen öffnet die App im neuen Konto (hingenommen, 16.15) |
| Wechseln, während ein Sync-Lauf einen Remote-Wipe des Slots findet | Eintrag mit `teardown`; Wechseln scheitert (`FAILED`) oder wird zurückgenommen, ohne den Abgleich oder die Erinnerungen des Slots wieder zu beleben | offene Abmeldung wird am Start abgeschlossen |
| Abmelden: die Marke lässt sich nicht schreiben | nichts verändert (kein Löschen, kein Widerruf), Ergebnis unvollständig bzw. `FAILED` | Konto wie zuvor; ein Remote-Wipe wird beim Start erneut erfragt |
| Abmeldung eines **anderen** Slots bleibt am Start hängen | Eintrag mit `teardown`, aus der Liste ausgeblendet | die App startet; Wiederholung im Hintergrund und bei jedem Start; nur eine offene Abmeldung des gebundenen Slots hält den Start an |
| Verzeichnis von einer **neueren** Version geschrieben (Downgrade, `version` über 1) | liest sich als nicht vorhanden, wird aber nicht als leer oder beschädigt behandelt | Start endet mit `StartupState.UnsupportedRegistry` und dem Hinweis, die aktuelle Version zu installieren; nichts wird gelöscht oder geschrieben |
| Prozess endet im Hintergrund-Widerruf des alten App-Passworts (16.11, 5-Sekunden-Fenster) | Hinweis `revokeFailedNoticePending` ist schon vor dem Löschen der Zugangsdaten gesetzt | Hinweis erscheint einmal (evtl. unnötig, wenn der Widerruf gelungen wäre) |
| Hinzufügen nach dem Schreiben, vor Abschluss der Einrichtung | `activeKey` ist der neue Schlüssel, `returnToKey` gesetzt, Slot leer oder mit laufendem Login | leerer Slot, Einrichtung fortsetzbar oder abbrechbar |
| Einrichtung fertig, Spiegel noch nicht geschrieben | Zeile `account` in der Datenbank des gebundenen Slots, kein Eintrag | der Slot bleibt gebunden (`activeKey`), der Spiegel legt den Eintrag an, die Aufräumroutine lässt ihn stehen |
| Abbrechen vor dem Schreiben des Verzeichnisses | Ablauf der Einrichtung angehalten (nur im Prozess), Kandidat evtl. widerrufen, Verzeichnis unverändert | Slot des Kandidaten, Einrichtung läuft weiter oder Abbrechen wieder möglich |
| Abbrechen, während der Login gerade fertig wird (`promote`) | der Ablauf ist zuerst angehalten: ein Schritt, der die Zugangsdaten schreibt, nimmt sie zurück und schreibt keine Konto-Zeile; war er schon fertig, widerruft der Abbruch das App-Passwort der Zugangsdaten, der Slot hat keinen Eintrag | voriges Konto, die Aufräumroutine löscht den Slot (Zeile und Zugangsdaten mit ihm) |
| Abbrechen nach dem Schreiben, vor dem Neustart | `activeKey = returnToKey`, Slot des Kandidaten ohne Eintrag | voriges Konto, die Aufräumroutine löscht den Kandidaten-Slot |
| Abmelden nach `mark`, vor dem Löschen | Eintrag mit `teardown`, Wipe-Hinweis gesetzt | Start schließt es mit den Ports des Slots ab, Hinweis wird erneut gesetzt, Löschschritte sind wiederholbar |
| Abmelden nach den Löschschritten, vor `complete` | Slot leer, Eintrag mit `teardown` | `complete` am Start, Eintrag verschwindet |
| Bereinigung (16.11) mitten in den Schritten | Verzeichnis fehlt weiter | Bereinigung wiederholt sich, alle Schritte sind wiederholbar |
| Verzeichnis beschädigt (nicht lesbar) | liest sich wie leer | Bereinigung der alten Daten läuft (nur alte Namen), danach löscht die Aufräumroutine alle Slots ohne Eintrag: **alle Konten müssen neu angemeldet werden**, Daten gehen verloren, es mischt sich nie ein Slot unter einen anderen Schlüssel. Praktisch nur bei einem Defekt des Speichers |
| Verzeichnis-Schreibvorgang scheitert | Zustand unverändert, `update` wirft | Vorgang wird zurückgenommen (16.6) bzw. Fehler in der Oberfläche |
| Aufrufer wird während des Verzeichnis-Schreibvorgangs abgebrochen | Schreiben und Veröffentlichen des Zustands laufen in einem Abschnitt, den der Abbruch nicht unterbricht (`NonCancellable`): Datenträger und `StateFlow` stimmen überein | wie nach einem gelungenen Schreibvorgang |

### 16.13 Einstellungen

Alle Geräte-Einstellungen gelten für alle Konten (D3): Design, Wochenbeginn, Kalenderwochen, Standarddauer, Standarderinnerungen, Sync-Intervall, letzte Ansicht, Update-Stand. Pro Konto sind nur der Sync-Stand (`nck_sync_state_a<k>`), der Marker der Terminfarben-Nachtragung und die kontobezogenen Werte in der Datenbank (ausgeblendet, zuletzt benutzter Kalender, 5.1). `wipeNoticePending` und `revokeFailedNoticePending` sind global und werden beim nächsten Start mit einem vorhandenen Konto als einmaliger Dialog gezeigt (`docs/DESIGN.md` 8).

### 16.14 Zuordnung zu den Paketen

| Teil | Paket |
|---|---|
| Typen, Regeln, Port, Marker, Dublettenschutz | AP-30 (`:model`, `:core`) |
| Slots, Verzeichnis-Speicher, Bereinigung, Aufräumen, Start | AP-31 (`:platform`) |
| Wechseln, Hinzufügen, Abbrechen, inaktives Abmelden | AP-32 (`:platform`) |
| Konten-Seite, Einrichtung im Hinzufügen-Modus, Hinweise | AP-33 (`:app`) |
| Prüfung und Abgleich dieses Abschnitts mit dem Code | AP-34 |

### 16.15 Abweichungen der Umsetzung vom Entwurf (AP-34)

Der Code gilt. Diese Punkte weichen vom Entwurf in 16.1 bis 16.14 ab oder präzisieren ihn:

- **`SlotGuard` (zu 16.5):** Die Sperre ist ein eigener Baustein `SlotGuard`. Er lehnt ab, solange das Verzeichnis fehlt, eine Abmeldung des Slots offen ist (`teardown` am Eintrag) oder der Prozess den Slot verlässt (Flag "leaving"). "Leaving" wird bei einer Rücknahme des Wechselns (16.6) zurückgesetzt, ein erfolgreicher Verzeichnis-Schreibvorgang lässt es stehen (der Prozess endet ohnehin).
- **Strengere Bereinigung (zu 16.11 und 16.10):** Die Bereinigung der alten Daten (16.11) hat einen zusätzlichen Schritt `sweepSlots` (`SlotHousekeeping.sweepOrphans(includeBound = true)`): Solange das Verzeichnis fehlt, wird jeder Slot im neuen Namensschema gelöscht, auch der gebundene (Schlüssel `1`). Ohne Verzeichnis ist kein Slot vertrauenswürdig (z. B. nach einem beschädigten Verzeichnis, 16.12). Die Aufräumroutine bei jedem Start (16.10) schont den gebundenen Slot weiterhin.
- **Benachrichtigungen beim Wechseln (zu 16.6 Schritt 6):** `AndroidChangeNotifier.cancelAll()` nimmt die aktiven Änderungsbenachrichtigungen (Kanal `CHANNEL_CHANGES`) einzeln zurück, andere Kanäle (Erinnerungen) fasst die Methode nicht an (die Erinnerungen werden über Alarm und Arbeiten abgebrochen). Die Kanäle bleiben bestehen, anders als in der Bereinigung 16.11, die beide Kanäle entfernt. Die Benachrichtigungen (Erinnerungen und Änderungen) werden erst **nach** dem erfolgreichen Verzeichnis-Schreibvorgang entfernt, kurz vor dem Neustart; Arbeiten und Alarm gehen weiter vor dem Schreiben. Stirbt der Prozess in den wenigen Millisekunden dazwischen, bleiben die Benachrichtigungen des alten Kontos bis zum Wegwischen stehen (Antippen öffnet die App im neuen Konto). Das ist hingenommen: eine Marke "welcher Slot hat die Benachrichtigungen gesetzt" würde bei jedem Start einen Schreibvorgang kosten, um ein Fenster von Millisekunden zu schließen. Ein Fehler beim Entfernen nach dem Schreiben ändert das Ergebnis `RESTARTING` nicht.
- **Einrichtung beim Verlassen des Slots (zu 16.6 und 16.7):** Wechseln, Hinzufügen und Abbrechen halten als allerersten Schritt den Ablauf der Einrichtung an (`AccountSwitcher.abortSetup` = `SetupFlow.abortForLeave()`), noch vor dem Widerruf. Er wartet auf den laufenden Auftrag; ein Schritt von `promote`, der Zugangsdaten und Konto-Zeile schreibt, prüft das Flag im gesperrten Abschnitt und nach dem Schreiben der Zugangsdaten (dann nimmt er sie zurück und schreibt keine Zeile); nach `abortForLeave` laufen weder `unblock` noch der Abgleich der Einrichtung. Anders als `abortForTeardown` widerruft er nichts, löscht nichts und lässt die Ansicht stehen; scheitert das Verlassen, gibt `resumeAfterLeave` den Ablauf wieder frei (ein laufender Auftrag setzt aus dem gespeicherten Login fort). Nach `abortForTeardown` gibt es kein Zurück.
- **Verzeichnis einer neueren Version (zu 16.12):** `PrefsAccountRegistryStore` unterscheidet "fehlt" und "beschädigt" (beides: kein Verzeichnis, Bereinigung läuft) von "von einer neueren Version geschrieben" (`version` über `RegistryJson.VERSION`, `isNewerVersion`): dann liest sich `state` als `null`, `update` und `initialise` werfen `UnsupportedRegistryVersionException`, der Wert auf dem Datenträger bleibt unberührt, und der Start endet mit dem eigenen Zustand `StartupState.UnsupportedRegistry` (Bildschirm "App-Version zu alt", Texte in `strings_start.xml` deutsch und englisch, ohne "Erneut versuchen": das Verzeichnis ist im Prozess einmal gelesen, nur eine neuere App-Version hilft). Eine ältere oder nicht lesbare `version` bleibt "beschädigt" wie in 16.12.
- **Schreiben des Verzeichnisses nicht abbrechbar (zu 16.3):** `PrefsAccountRegistryStore.persist` schreibt und veröffentlicht den Zustand in einem Abschnitt mit `NonCancellable + writeDispatcher`. Wird der Aufrufer währenddessen abgebrochen, laufen Datenträger und `StateFlow` nicht mehr auseinander; der Aufrufer bekommt seine Abbruch-Ausnahme erst danach.
- **Hängende Abmeldung eines anderen Slots (zu 16.9):** nur der gebundene Slot hält den Start an, siehe 16.9. `SlotHousekeeping.completePendingTeardowns` liefert nur dafür `STILL_INCOMPLETE`; die übrigen merkt es sich (`deferredKeys`), `StartupSequence` wiederholt sie einmal im Hintergrund (`retryDeferredTeardowns`, quiet).
- **Abmelden ohne dauerhafte Marke (zu 16.9):** `AccountTeardown` bricht ab, bevor irgendetwas verändert wird, wenn `marker.mark` wirft (vorher lief es weiter). Das gilt auch für den Abschluss am Start (`STILL_INCOMPLETE`). Ein Slot ohne Eintrag im Verzeichnis braucht keine Marke (siehe 16.9). Ein Remote-Wipe, dessen Marke nicht geschrieben werden kann, wird deshalb aufgeschoben: das Konto bleibt ungültig und der nächste Start erfragt ihn erneut (`recheckRemoteWipe`).
- **Widerruf des alten App-Passworts (zu 16.11 Schritt 6):** siehe 16.11; der Hinweis wird vor dem Löschen gesetzt und nach bestätigtem Widerruf zurückgenommen (`LegacyDataCleanup.markRevokeUncertain`). Vor der Bereinigung wird **nicht** abgeglichen (KO-11, `ANFORDERUNGEN.md`).
- **Rücknahme des Wechselns (zu 16.6):** Schlägt ein Schritt vor dem Verzeichnis-Schreibvorgang fehl, stellt die Rücknahme auch `lastUpdateCheckAt` auf den vorigen Wert zurück. Der Wert wird in Schritt 4 nur dann endgültig gelöscht, wenn der Schreibvorgang gelungen ist. Hat der Slot dieses Prozesses währenddessen eine offene Abmeldung bekommen (Remote-Wipe durch einen Sync-Lauf), lässt die Rücknahme `unblock`, `refreshAndSchedule`, `applySyncInterval` und die Freigabe der Einrichtung aus (der Slot wird entfernt); das Flag "leaving" und `lastUpdateCheckAt` werden trotzdem zurückgestellt.
- **Sperre der Konto-Vorgänge:** Die Sperre (Mutex) von Wechseln, Hinzufügen, Abbrechen und Abmelden wird nach einem **erfolgreichen** Verzeichnis-Schreibvorgang nie wieder freigegeben. Der Prozess endet, jeder weitere Aufruf liefert `BUSY`. So kann in der Zeitspanne bis zum Neustart kein zweiter Vorgang den Zustand verändern.
- **Rückgabetyp:** `addAccount` und `cancelAddAccount` liefern wie `switchAccount` ein `AccountActionResult` (`RESTARTING`, `DONE`, `BUSY`, `FAILED`), nicht `Unit`. Bei `FAILED` bleibt die Oberfläche auf der Seite.
- **Abbrechen und Widerruf (zu 16.7):** Scheitert der Widerruf des Kandidaten-App-Passworts beim Abbrechen des Hinzufügens, setzt `cancelAdd` `revokeFailedNoticePending` (einmaliger Hinweis wie bei 16.11 Schritt 6), der Abbruch läuft trotzdem weiter.
- **Inaktives Konto mit unvollständigem Abmelden (zu 16.9):** Bleibt beim Abmelden eines inaktiven Kontos ein Löschschritt offen, liefert `logoutAccount` `DONE`. Der Eintrag behält `teardown`, der nächste Start führt das Abmelden zu Ende (16.9, "Beim Start"). Eine eigene Fehlermeldung gibt es dafür nicht. Konnte dagegen schon die Marke nicht geschrieben werden, ist nichts verändert und `logoutAccount` liefert `FAILED` (der Eintrag ist weiter ready und in der Liste).
- **Einmalige Hinweise (zu 16.13 und `docs/DESIGN.md` 8):** Der Hinweisdialog (Remote-Wipe) schließt auch durch Zurück oder Tippen auf die Abdunklung. Wurde er nicht mit "OK" bestätigt, kommt er beim nächsten Start wieder, bis er bestätigt ist (`wipeNoticePending` wird erst mit "OK" gelöscht). Der Hinweis auf einen gescheiterten Widerruf (`revokeFailedNoticePending`) nutzt denselben Dialog mit eigenem Text.
- **Oberfläche (zu `docs/DESIGN.md` 6.13; ab AP-47 überholt: die Seite heißt "Konten verwalten", ohne Kopfzeile "Aktives Konto", Näheres in 16.16):** Der Avatar der Konto-Zeile ist dekorativ, die Zeile ist ein einziger Knoten für TalkBack (Name, Server, "Anmeldung abgelaufen"). Die Kopfzeile "Aktives Konto" steht immer, auch wenn es keine weiteren Konten gibt. Beim Hinzufügen zeigt die App kein Overlay "Wechsle zu ...", der Neustart geschieht aus der Seite heraus; das Overlay gibt es nur beim Wechseln.
- **Serverfarbe eines noch nie aktiven Kontos (zu 9.5 und 16.6):** Beim Hinzufügen oder Wechseln endet der Prozess, ohne dass die Farbe des Zielkontos gelesen wird (kein Netz mehr im verlassenden Prozess, `serverColor` fehlt bis dahin). Das erste Bild nach dem ersten Wechsel auf ein solches Konto ist Standardblau, bis der Auslöser "Konto erscheint" in dessen Prozess die Farbe gelesen und im Verzeichnis gespeichert hat; danach ist sie beim Start sofort da. Angenommen, kein Code dafür. Ebenfalls angenommen: der kurze blaue Moment, wenn ein Konto im Abbau seine Farbe verliert (`colorOf` liest sie dann als `null`).
- **Frist und Zeitgrenze der Themenabfrage (zu 9.5):** höchstens eine Anfrage je 10 Minuten nach gespeicherter Antwort, `write` liefert `Boolean`, das Profil `HttpTimeouts.THEMING` hat 60 s für den ganzen Aufruf; Einzelheiten in 9.5.
- **Prüfung auf dem Gerät:** Auf dem Emulator geprüft (Gerätetests, Galerie). Nicht ohne Server prüfbar bleiben die Abläufe mit Login Flow v2, Widerruf und Remote-Wipe: `docs/servertest-plan.md` Nr. 35 bis 46.

### 16.16 Profilbild (KO-12, AP-41 bis AP-48)

Stand 15.12.2026, umgesetzt (AP-41 bis AP-48; Abweichungen vom Entwurf am Ende dieses Abschnitts). Entscheidungen des Projektinhabers: **D-A1** Kontenauswahl als Bottom Sheet (`docs/DESIGN.md` 6.13a), **D-A2** einmalige Nachtragung für nicht aktive Konten, **D-A3** kein Online-Status. Vorlage im Aufbau ist `ServerThemeService` mit seinen Auslösern (9.5).

**Abruf (`:remote`, AP-42).** `AvatarApi.avatar(userId: String, etag: String?): DavResult<AvatarAnswer>` über `RemoteApiFactory.avatarApi(baseUrl, credentials, timeouts = THEMING)`. Anfrage: `GET {Server}/index.php/avatar/{userId}/512` (die Benutzer-ID kommt aus dem Konten-Verzeichnis, nicht aus dem Anmeldenamen, und wird mit `addPathSegment` kodiert), nur die helle Variante, `Accept: image/png, image/jpeg`, `If-None-Match` mit dem gespeicherten ETag genau so, wie ihn der Server schickte (Anführungszeichen und `W/` bleiben). Der Client läuft über `http.nextcloud` (Basic nur zum eigenen Ursprung, nur https, keine automatischen Weiterleitungen, keine Cookies, kein Zwischenspeicher). Antworten: `Image(bytes, mime, etag, custom)` (200 und 201), `Generated(etag)` (Kopfzeile `X-NC-IsCustomAvatar: 0`), `NotModified` (304), `NotFound` (404), sonst ein Fehler der bekannten Klassen (401 `AuthInvalid`, Weiterleitung `UNEXPECTED_REDIRECT`). `custom` ist wahr bei Kopfzeile 1 und bei fehlender Kopfzeile. Prüfungen: Content-Type `image/png` oder `image/jpeg` (Parameter ignoriert) **und** Dateikopf (PNG `89 50 4E 47 0D 0A 1A 0A`, JPEG `FF D8 FF`), nie SVG, sonst `Protocol`; Rumpf höchstens 2 MB über einen begrenzenden Strom (`LimitedInputStream`, `AnswerTooLargeException`). `:remote` ist reine JVM, das Dekodieren des Bildes liegt in `:platform`.

**Dienst (`:core`, AP-43).** `AccountAvatarService` mit den Ports `AvatarApiFactory`, `AvatarStore` (`meta(key)`, `write(key, answer): Boolean`), den Zugangsdaten eines Slots (`credentialsOf(key)`) und einer Uhr. Er hat einen Mutex und schreibt nie ins Protokoll (keine Benutzer-ID, keine Adresse, kein ETag, keine Bytes). `toString` der neuen Typen nennt nur Schlüssel und Version. In `:model`: `AccountAvatar(key: Int, path: String, version: Long)` (`toString` ohne Pfad) und `AccountListItem.userId` (nicht in `toString`, gefüllt in `AccountRegistryRules.listItems`).
- `refreshBound()` (aktives Konto): eine **Frist von 1 Stunde** im Arbeitsspeicher nach einer gespeicherten Antwort (200, 304 und 404 zählen, ein Fehler nicht; nach einem Neustart des Prozesses gilt sie nicht mehr, daher "oder beim App-Start"). Bedingter Abruf mit dem gespeicherten ETag, **nur wenn** die Meta-Datei bekannt ist und, bei eigenem Bild, die Bilddatei noch existiert (`AvatarStore.hasImage`; ein 304 kann eine fehlende Datei nicht reparieren, der Abruf läuft dann unbedingt). Ein Bild, das beantwortet, aber nicht gespeichert werden konnte (`write` liefert `false`, der Eintrag ist noch fertig), wird mit seinem ETag im Arbeitsspeicher gemerkt und wie eine normale Antwort um 1 Stunde gedrosselt (Ergebnis `KEPT`); danach geht der gemerkte ETag als `If-None-Match` mit, solange nichts gespeichert ist. Zugangsdaten eines anderen Servers als dem des Eintrags werden nicht benutzt (7.12, Ergebnis `KEPT`). Ein 401 behandelt der Dienst nicht (das macht der Abgleich, KO-04), `authInvalid` wird übersprungen. Ergebnisse: `STORED`, `KEPT` (304, Bild bleibt), `FRESH` (Frist läuft noch).
- `backfillInactive(keys)` (D-A2): für jeden fertigen Eintrag außer dem gebundenen Slot, der **keine** `a<k>_avatar.json` hat und nicht `authInvalid` ist, **ein** Abruf mit den Zugangsdaten dieses Slots (`SlotPorts.credentials(k).read()`), nacheinander, bestmöglich, mit `THEMING`-Zeitgrenzen. Bestehende Zwischenspeicher werden nicht aktualisiert. Fehler und 401 bleiben still (keine Marke, kein Wipe-Test, KO-09 bleibt wahr). Zugangsdaten und Anfrage laufen **ohne Sperre**; nur der abschließende `store.write` läuft unter `accountOperations.tryLock()` je Konto (bei Besetzung übersprungen, die nächste Auslösung holt es nach; kein Wettlauf mit Wechseln und Entfernen, 16.6). Unter der Sperre wird der Eintrag erneut geprüft (fertig, nicht `authInvalid`, keine Meta-Datei, gleicher Server und gleiche Benutzer-ID wie bei der Anfrage). Jede fehlgeschlagene Anfrage (auch eine Ausnahme) und jede Antwort, die der Speicher nicht nahm, wird je Slot mit Server und Benutzer-ID im Arbeitsspeicher gemerkt: **Zurückhaltung von 1 Stunde** (Uhr eingespeist, wie die Frist), damit ein nicht erreichbarer Server nicht bei jedem Öffnen der Kontenauswahl angefragt wird. Fehlende oder nicht lesbare Zugangsdaten und eine besetzte Sperre lösen keine Zurückhaltung aus. Zugangsdaten eines anderen Servers als dem des Eintrags werden nicht benutzt (7.12).

**Speicher (`:platform`, AP-44).** Pro Slot in `noBackupFilesDir`: `a<k>_avatar.png` (nur bei eigenem Bild) und `a<k>_avatar.json` (`{"etag": "...", "custom": true|false}`). Beim Schreiben entstehen zuerst `.tmp`-Dateien, dann atomares Umbenennen; danach wird erneut geprüft, ob der Eintrag `k` im Verzeichnis noch fertig ist, sonst werden beide Dateien wieder gelöscht (Wettlauf mit dem Entfernen). Ein erzeugtes Bild (`custom = false`) legt nur die Meta-Datei an, kein Bild: die Oberfläche zeigt eigene Initialen.
- `AvatarImageNormalizer` (beim Schreiben): erst `inJustDecodeBounds`, Breite oder Höhe 0 oder über 4096 wird abgelehnt, `inSampleSize` so, dass die kurze Seite mindestens 256 bleibt, `ARGB_8888`, quadratischer Zuschnitt aus der Mitte, Skalierung auf 256 Pixel, PNG, `recycle`. `OutOfMemoryError` und Ausnahmen werden gefangen und lassen das alte Bild stehen.
- `SlotAvatarStore` hält `StateFlow<Map<Int, AccountAvatar>>`. Die Karte ist beim Bau **leer** (die Oberfläche zeigt zuerst Initialen) und wird von **einem** Durchlauf über die Dateien auf `Dispatchers.IO` gefüllt, der beim Bau startet, unter dem Schreib-Mutex läuft und in die Karte mischt, ohne einen schon veröffentlichten Eintrag zu ändern (Entscheidung nach der Prüfung: kein Plattenzugriff im Hauptthread beim ersten Zugriff auf `accountAvatars`; der Durchlauf braucht wenige Millisekunden, das Bild erscheint kurz nach dem ersten Frame). Die Prüfung "Eintrag noch fertig" läuft beim Veröffentlichen **innerhalb** des atomaren `update` der Karte; so kann ein Wettlauf mit dem Filter des Registers keinen Eintrag eines gegangenen Slots stehen lassen (die Dateien werden dann gelöscht, `write` liefert `false`). Ein 304 wird für ein eigenes Bild ohne Bilddatei nicht gespeichert (`false`). `NcPlatform` bekommt `avatarService`, `watchAvatars` und die Auslöser, `AppPlatform` bekommt `accountAvatars: StateFlow<Map<Int, AccountAvatar>>` (Vorgabe leer) und `refreshAccountAvatars()` (Vorgabe leer), `NcPlatformAdapter` bildet beides ab.

**Auslöser.** Eine zweite Instanz neben `ServerThemeTriggers` (`:platform`, erlaubt nur im gebundenen Slot): wenn das Konto erscheint (Einrichtung, erneute Anmeldung, einmal je Prozessstart), nach jedem Abgleich mit Ergebnis `SUCCESS` oder `PARTIAL`, und beim Öffnen der Kontenauswahl (`refreshAccountAvatars()`, ebenfalls durch die Frist begrenzt). Beim Erscheinen des Kontos und beim Öffnen der Kontenauswahl läuft zusätzlich die Nachtragung für nicht aktive Konten. Ein Abruf läuft nie in einem Konto-Vorgang (Wechseln, Hinzufügen, Entfernen), siehe Sperre.

**Löschen und Wettläufe.** `AndroidLocalDataWiper.forSlot` löscht die Profilbild-Dateien eines Slots (Entfernen des aktiven und eines nicht aktiven Kontos, Abschluss eines offenen Abbaus, Remote-Wipe, `SlotPorts.erase`). Zweites Netz: die Aufräumroutine über `keyOfFile` (16.10) und die strenge Bereinigung der alten Daten (`includeBound = true`, 16.11). Das Muster `a<k>_avatar.(png|json)(.tmp)?` darf keine fremden Dateien treffen. Regeln gegen Wettläufe: `.tmp` und Umbenennen, erneute Prüfung des Eintrags nach dem Schreiben, `tryLock` der Konto-Vorgänge um den abschließenden Schreibvorgang der Nachtragung, Aufräumroutine beim nächsten Start.

**Oberfläche (`:app`, AP-45 bis AP-47).** `NcAvatar(initials, image: ImageBitmap? = null, seed: String? = null, size, badge: Boolean = false)`: mit Bild ein Kreisausschnitt, sonst Initialen auf einer Farbe der Nextcloud-Palette (`docs/DESIGN.md` 5). `rememberAvatarImage(avatar)` dekodiert auf `Dispatchers.IO` mit `BitmapFactory`, ein kleiner LRU-Zwischenspeicher (`PathVersionCache`, ohne Android-Klassen, auf der JVM getestet) mit Schlüssel aus Pfad und Version; `AppRoot` sammelt `accountAvatars` und entfernt mit `AvatarImageCache.retain` die Einträge, deren Pfad nicht mehr in der Karte steht (Konto entfernt, Bild gelöscht). Kontenauswahl, Einstiege und Verwaltungsseite: `docs/DESIGN.md` 6.2, 6.6, 6.13 und 6.13a.

**Datenschutz.** Nie ins Protokoll: Benutzer-ID, Adresse, ETag, Bytes. Alles liegt in `noBackupFilesDir` (nicht gesichert), geht nur an den eigenen Server des Kontos, ist an die Lebensdauer des Kontos gebunden (Wipe). Es gibt keinen Online-Status (D-A3).

**Bekannte Abweichungen und Festlegungen der Umsetzung (Stand AP-48, gegen den Entwurf oben abgeglichen).**
- **Abruf:** `AvatarClient` weist eine leere, `.` oder `..` als Benutzer-ID mit `INVALID_REQUEST` ab (OkHttp würde diese Segmente auflösen und den Pfad verlassen). Die Typprüfung gilt auch für die erzeugte Antwort (`X-NC-IsCustomAvatar: 0`): Content-Type PNG oder JPEG ist Pflicht, der Rumpf wird dort aber verworfen. Ein zu großer Rumpf ist `TOO_LARGE` (nicht `UNREADABLE`).
- **Reihenfolge im Dienst:** Die Frist (Drosselung) wird vor den Zugangsdaten geprüft, ein Aufruf innerhalb der Frist liest also keine Zugangsdaten. Bei der Nachtragung läuft die Vorprüfung (keine Meta-Datei, nicht `authInvalid`) **vor** `tryLock`.
- **Normalizer:** Zusätzlich zum Entwurf prüft er die Vollständigkeit des Bildes (PNG bis `IEND`, JPEG bis `FF D9`); ein abgeschnittenes Bild lässt das alte stehen.
- **Eigenes Bild:** Ein Bild zählt nur, wenn die Meta-Datei `custom=true` trägt; ohne diese Angabe oder bei `custom=false` zeigt die Oberfläche Initialen.
- **Schreibreihenfolge und Version:** Erst Bild, dann Meta-Datei (jeweils `.tmp`, dann Umbenennen), danach die Prüfung des Eintrags. Die Version eines Bildes ist `max(Änderungszeit, vorige Version + 1)`, damit der `LruCache` der Oberfläche auch bei gleicher Sekunde ein neues Bild lädt. Ein 304 berührt nur die Meta-Datei (json), nie das Bild.
- **Auslöser:** Es gibt zwei Instanzen von `ServerThemeTriggers` (Farbe und Profilbild). Die zweite aktualisiert nach jedem Abgleich; die Nachtragung läuft nur, wenn das Konto erscheint, und zusätzlich beim Öffnen der Kontenauswahl und der Seite "Konten verwalten" (diese ruft ebenfalls `refreshAccountAvatars`).
- **`AccountLock`:** Das ist dieselbe Sperre `accountOperations` per `tryLock`, aber (nach der unabhängigen Prüfung geändert) nur um den abschließenden Schreibvorgang, nicht um die Anfrage: eine langsame oder nicht erreichbare Gegenstelle blockiert Wechseln, Hinzufügen und Entfernen nicht mehr (früher `BUSY` bis zu 38 s). Ist die Sperre beim Schreiben besetzt, ist die Anfrage vergeblich gewesen und die nächste Auslösung wiederholt sie (keine Zurückhaltung).
- **Zurückhaltung und Fehlerspeicher:** Alles im Arbeitsspeicher des Prozesses (Schlüssel Slot, Server, Benutzer-ID, ETag), nichts davon wird geschrieben oder protokolliert. Fehler des aktiven Kontos starten weiter keine Frist und keine Zurückhaltung (ein Fehler wird bei der nächsten Auslösung neu versucht); die Zurückhaltung von 1 Stunde gilt für Fehler bei der Nachtragung und für nicht speicherbare Bilder (aktiv und nicht aktiv).
- **Prüfung der Zugangsdaten:** `AccountAvatarService` vergleicht `credentials.server` mit `entry.server` (genau wie `AccountService.askForWipe`, 7.12) und fragt bei Abweichung nichts an.
- **Erste Befüllung:** siehe `SlotAvatarStore` oben (leer beim Bau, Durchlauf auf IO).
- **Farbe der Initialen:** `avatarInkFor` nimmt `ColorMath.inkFor` (Weiß, `#1C1C1E` oder Schwarz nach Kontrast). Die Rundung der Palette (Mischung der drei Eckfarben in je 6 Schritten) ist **nicht gegen die offizielle Nextcloud-App geprüft**; Abweichungen um einen Farbwert sind möglich (Handprüfung 53 bis 57).
- **TalkBack:** Die Initialen in `NcAvatar` sind überall für TalkBack verborgen; die Zeilen tragen Name, Server und Zustand.
- **Seite "Konten verwalten":** Sortierung: das aktive Konto zuerst, danach wie im Verzeichnis. Seitentitel "Konten verwalten", der Zeilentext in den Einstellungen bleibt "Konten". Titel des Hinweises bei offenem Abbau: `start_teardown_title` "Entfernen des Kontos nicht abgeschlossen".
- **Kopfzeile:** Der Profilbild-Knopf passt auch bei Schriftgröße 2,0 in die Kopfzeile (Gerätetest geprüft); der geplante Rückfall ("Heute" als Symbol) ist nicht nötig und nicht gebaut. Die Seitenleiste nutzt `accountInitials` (wie Kopfzeile, Sheet und Seite), nicht mehr die Initialen aus erstem und letztem Wort.
- **Prüfung:** Servercheck a2c ist gebaut und offline getestet (`AvatarSummaryTest`); der Lauf gegen den echten Server steht aus (Entscheidung des Projektinhabers). Handprüfungen 53 bis 60 in `docs/servertest-plan.md`.

**Zuordnung zu den Paketen.** AP-42 `:remote`, AP-43 `:model` und `:core`, AP-44 `:platform`, AP-45 bis AP-47 `:app`, AP-48 Prüfung (13.2).
