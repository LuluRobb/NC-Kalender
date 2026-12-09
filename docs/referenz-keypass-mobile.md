# Referenz: KeyPass Mobile als Vorlage für den Nextcloud-Kalender

Stand der Analyse: 08.12.2026. Quelle: `C:\Users\rel\Downloads\privat\KeyPass Mobile` (nur gelesen, Branch `development`, Commit `6a20343`, Release 0.4.0). Zweck: Ein Planungs-Agent soll das Kalender-Projekt (eigener CalDAV-Sync, eigene lokale Datenbank, kein DAVx5, kein System-Kalenderanbieter, später Aufgaben/VTODO) mit demselben Stack, denselben Konventionen, derselben CI und demselben Prozess aufsetzen können.

Wichtig vorweg, damit nichts falsch vorausgesetzt wird: KeyPass Mobile hat **keine** Dependency-Injection-Bibliothek, **keine** Datenbank, **kein** Navigationspaket, **kein** Netzwerk-Framework und **keine** Serialisierungsbibliothek. Es hat auch **kein** Lint-/detekt-/ktlint-Setup und **kein** `build-logic`/Convention-Plugin. Wo der Kalender mehr braucht (Datenbank, HTTP, XML/iCalendar), steht in Abschnitt 11 eine Empfehlung, die ausdrücklich **nicht** aus KeyPass stammt und vom Nutzer entschieden werden muss.

---

## 1. Verwandte Ordner

| Ordner | Was es ist | Beziehung |
|---|---|---|
| `KeyPass Mobile` | Hauptprojekt, Git-Repo (`origin` = GitHub, Repo `Keypass-Mobile`), Branch `development` ausgecheckt | Quelle der Analyse |
| `KeyPass Mobile-deps` | **Git-Worktree** desselben Repos auf Branch `deps-update` (`.git` ist eine Datei mit `gitdir: .../.git/worktrees/KeyPass-Mobile-deps`) | Zweite Arbeitskopie für die Abhängigkeits-Aktualisierung, damit `development` unberührt bleibt. Enthält uncommittete Änderungen: AGP 9.5.1, Compose BOM 2026.09.00, compileSdk 37, Gradle 9.9.1, AboutLibraries 15.3.0, okio 3.18.2, slf4j 2.0.20, `baseVersion` 0.4.1, Bouncy-Castle-Constraint 1.87. Das sind die nächsten Versionen, nicht der aktuelle Stand. |
| `KeyPass Mobile-e2e` | **Kein Git, kein Worktree.** Reine Testumgebung für den Emulator-Ende-zu-Ende-Test: `README.txt`, `smb.conf`, `data/kpm/e2e.kdbx` (Testdatenbank). Startet per Docker einen Samba-Container (Image `dockurr/samba`, Host-Port 14460, im Emulator `10.0.2.2:14460`). | Liegt bewusst außerhalb des Repos. Für den Kalender analog: ein Ordner mit einem Nextcloud-Docker-Container und Testdaten (Abschnitt 8). |

---

## 2. Technik-Stack mit exakten Versionen

Quelle: `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `app/build.gradle.kts`, `gradle.properties`.

| Bereich | Wert |
|---|---|
| Sprache | Kotlin **2.4.21** (`kotlin = "2.4.21"`) |
| Android Gradle Plugin | **9.5.0**. AGP 9 hat eingebautes Kotlin: das App-Modul wendet **nicht** `org.jetbrains.kotlin.android` an, nur das Compose-Compiler-Plugin `org.jetbrains.kotlin.plugin.compose` (gleiche Version wie Kotlin) |
| Gradle Wrapper | **9.8.2** (`gradle-9.8.2-bin.zip`), mit `distributionSha256Sum` gepinnt, `validateDistributionUrl=true` |
| JDK zum Bauen | **25** (Temurin in CI, lokal `C:\Program Files\Java\jdk-25.0.2` bzw. Android Studio JBR 25.0.3). `org.gradle.java.home` ist bewusst **nicht** gesetzt, `JAVA_HOME` wird pro Befehl übergeben. Keine Gradle-Toolchain-Konfiguration |
| Java/Kotlin-Zielversion | `sourceCompatibility`/`targetCompatibility` = `JavaVersion.VERSION_17`, in den reinen Kotlin-Modulen zusätzlich `jvmTarget = JVM_17` |
| compileSdk / targetSdk | **36** / **36** |
| minSdk | **33** (Android 13), nur ein aktuelles Gerät (Samsung Galaxy A55) unterstützt |
| Compose | `androidx.compose:compose-bom` **2026.06.01** (neueste BOM für compileSdk 36; ab 2026.08.00 ist compileSdk 37 nötig). Genutzt: `ui`, `ui-tooling-preview`, `material3`, `ui-tooling` (debug), `ui-test-junit4`, `ui-test-manifest` (debug) |
| Activity | `androidx.activity:activity-compose` **1.13.0** |
| Coroutines/Flow | `kotlinx-coroutines-android` **1.11.0** (`api` in `:platform`), `kotlinx-coroutines-test` 1.11.0 |
| Hintergrundarbeit | `androidx.work:work-runtime` **2.12.0** (periodischer Sync alle 4 Stunden) |
| Persistenz | **Keine Datenbank.** `SharedPreferences` (`PrefsSettingsRepository`), Dateien im App-Speicher (Offline-Kopie als Datei), Android Keystore für Schlüssel. Kein Room, kein DataStore |
| Dependency Injection | **Keine Bibliothek.** Handverdrahtung: `KpmApplication.onCreate` ruft `KpmPlatform.init(this)` (Fassade/Singleton in `:platform`), `AppViewModel` baut `AppController` selbst. Konstruktor-Injection von Interfaces und Zeitquellen für Tests |
| Navigation | **Kein Navigationspaket.** Eigene Route-Ableitung: `sealed interface AppRoute` plus reine Funktion `computeRoute(...)` in `state/AppRoute.kt`, ein Stapel `InAppScreen` von Hand, `BackHandler` in `AppRoot` |
| Serialisierung | Keine Bibliothek. Parser für `org.json` nur in Tests (`org.json:json` **20250517**, weil der Android-Stub auf der JVM nicht läuft) und für die Lizenzseite |
| Netzwerk | Kein HTTP. Nur SMB über `com.hierynomus:smbj` **0.15.0** (passwortmanager-spezifisch, nicht übernehmen). `slf4j-nop` **2.0.18** hält smbj-Logs aus Logcat |
| Logging | Praktisch keines: `android.util.Log` nur an 3 Stellen (Autofill-Dienst, Debug-Hook), nie mit Geheimnissen. Keine Logging-Bibliothek |
| Test (JVM) | JUnit **Jupiter** über `org.junit:junit-bom` **6.1.3**, `kotlin-test` 2.4.21, `junit-platform-launcher` als `testRuntimeOnly`, `useJUnitPlatform()` |
| Test (Gerät) | JUnit **4.13.2**, `androidx.test:runner` 1.7.0, `androidx.test.ext:junit` 1.3.0, `compose.ui:ui-test-junit4` |
| Statische Analyse | **Keine.** Kein detekt, kein ktlint, keine `lint`-Konfiguration, keine `.editorconfig`. Es gilt nur `kotlin.code.style=official`. Der Compiler und die Tests sind das einzige Gate |
| Lizenzseite | AboutLibraries-Gradle-Plugin **14.2.1** (`com.mikepenz.aboutlibraries.plugin.android`) im `offlineMode`, nur `aboutlibraries-core` zur Laufzeit |
| Sonstige | `androidx.autofill` 1.3.0, `kotpass` 0.13.0, `okio` 3.15.0, `argon2kt` 1.6.0 (alle passwortmanager-spezifisch) |

`gradle.properties` (komplett, keine Geheimnisse):

```properties
org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8
org.gradle.parallel=true
android.useAndroidX=true
kotlin.code.style=official
```

Repositories (`settings.gradle.kts`): `google()` (eingeschränkt auf `com.android.*`, `com.google.*`, `androidx.*`), `mavenCentral()`, `gradlePluginPortal()` nur für Plugins; `repositoriesMode = FAIL_ON_PROJECT_REPOS` (Module dürfen keine eigenen Repos eintragen).

Versionskatalog-Konventionen (`gradle/libs.versions.toml`): Abschnitte `[versions]`, `[libraries]`, `[plugins]`; Versionen camelCase (`kotlinxCoroutines`), Bibliotheken kebab-case mit Gruppenpräfix (`androidx-compose-material3`), Kommentarzeilen auf Englisch erklären jede Besonderheit (z. B. warum eine Version nicht höher geht). Modulspezifische Einträge stehen unter einem Kommentar mit dem Modulnamen (`# :platform`). Der Root-Build deklariert alle Plugins einmal mit `apply false`, Module nutzen `alias(libs.plugins....)`.

---

## 3. Modulstruktur

Aus `settings.gradle.kts`: `include(":app", ":platform", ":autofill", ":model", ":core", ":kdbx", ":smb")`. Der Ordner `prototype/` ist ein **eigener, getrennter Gradle-Build** (eigenes `settings.gradle.kts`, eigener Wrapper, Paket `de.reitano.keypassmobile.prototype`) und gehört nicht zum Build.

| Modul | Typ | Zweck | Abhängigkeiten |
|---|---|---|---|
| `:model` | Kotlin-JVM-Bibliothek | Gemeinsame Datentypen (`Vault`, `VaultEntry`, ...), **keine Logik, keine Abhängigkeiten** | keine |
| `:core` | Kotlin-JVM | Reine Fachlogik ohne Android: Eintragsindex/Suche, Matching, Einstellungswerte, **`SyncEngine`** (Offline-Kopie, Kandidat, Quellenwechsel) mit Interfaces `RemoteSource`, `LocalStore` | `api(:model)` |
| `:kdbx` | Kotlin-JVM | KDBX lesen (kotpass), mappt auf `:model` | `api(:model)`, kotpass, okio |
| `:smb` | Kotlin-JVM | SMB-Zugriff (smbj) | smbj |
| `:autofill` | Android-Library | Autofill-Dienst, Formularerkennung | `api(:model)`, `implementation(:core)` |
| `:platform` | Android-Library | Android-Klebstoff: Keystore, Biometrie, Sitzung, Vordergrunddienst, Einstellungen, SAF, Sync-Worker, Adapter (`KpmPlatform`-Fassade) | `api(:core)`, `implementation(:kdbx, :smb)`, WorkManager, Coroutines (api) |
| `:app` | Android-Anwendung | Alle Bildschirme (Compose), Navigation, ViewModel/Controller, Theme, Manifeste, Debug-Galerie | `implementation(:model, :platform, :autofill)`, Compose, activity-compose |

Abhängigkeitsrichtung (nur nach unten): `:app` → `:platform` / `:autofill` → `:core` → `:model`; `:kdbx` und `:smb` sind blattnah und werden nur von `:platform` benutzt. Reine Kotlin-Module (`model`, `core`, `kdbx`, `smb`) haben keine Android-Abhängigkeit und laufen als schnelle JVM-Tests.

Durchgesetzt wird das **nur durch die Gradle-Abhängigkeiten selbst** (ein Modul kann nur importieren, was es deklariert), nicht durch Convention-Plugins, `build-logic`, Import-Regeln oder Dependency-Checks. Jede `build.gradle.kts` wiederholt dieselben Blöcke (Java 17, JUnit-Platform, Test-Abhängigkeiten); das ist Kopieraufwand, aber bewusst einfach.

Prinzip, das sich zu übernehmen lohnt: **Interface im reinen Modul, Implementierung im Android-Modul.** `:core` definiert `RemoteSource`, `LocalStore`, `VaultOpener`; `:platform` liefert die Android-Implementierungen (SMB, SAF-Datei). Dadurch ist die Sync-Logik auf der JVM mit Fakes testbar (`core/src/test/.../sync/SyncFakes.kt`). Dieselbe Idee in `:app`: Interface `AppPlatform` (in `state/AppPlatform.kt`), eine echte Implementierung `KpmPlatformAdapter`, im Test `FakeAppPlatform`.

Wiederverwendbarkeit für den Kalender:

| Teil | Übernehmen? |
|---|---|
| Root-/Modul-Gradle-Gerüst, `settings.gradle.kts`, Katalog-Aufbau, Wrapper, `gradle.properties` | Ja, 1:1 als Grundlage |
| `app/build.gradle.kts`: Signing-, Versions-, Build-Info-Logik, Build-Typ `dev` | Ja, mit Umbenennung (`KPM_*` zu eigenem Präfix) |
| `:app` Theme, Komponenten (Abschnitt 5), `UiMessage`/`AppMessages`, `AboutScreen`, Lizenzseite | Ja, kopieren und anpassen |
| `:core`-Muster `SyncEngine`/`RemoteSource`/`LocalStore`/`SyncResults` | Als **Muster** (Statusmodell Offline-Kopie, Sync-Bericht mit steigender Id, Fehlerarten `UNREACHABLE`/`AUTH_FAILED`/...); inhaltlich ist der Kalender-Sync (ETag/CTag/sync-token, Konflikte, Schreiben) ein anderes Problem |
| `:platform`: `SyncWorker` (WorkManager), `PrefsSettingsRepository`, Einstellungsmuster | Als Muster |
| `:model` mit reinen Datentypen | Muster: Kalender-Domänenmodell dort ablegen |
| `:kdbx`, `:smb`, `:autofill`, Keystore-Hash/Biometrie/Argon2, `SourceSwitch`/`SwitchJournal`, SAF-Dateiquelle | **Nicht** übernehmen (Abschnitt 10) |

---

## 4. Architektur und Code-Konventionen

**UI-Muster:** Einseitiger Datenfluss (UDF) mit Compose, aber ohne MVI-Bibliothek und ohne Hilt. Pro Bildschirm eine Dreiteilung im Paket `ui/<bereich>/`:

- `<Bereich>Model.kt` - **Zustandshalter** (kein `ViewModel`), Konstruktor mit `platform: AppPlatform`, `scope: CoroutineScope`, `time: TimeSource`, `messages: AppMessages`, optional `computeDispatcher`. Exponiert `StateFlow`s (`query`, `view`). Rein JVM-testbar. Beispiel `ui/list/EntryListModel.kt`.
- `<Bereich>Route.kt` - Compose-Funktion, die Model und Flows sammelt (`collectAsState`) und `Screen` aufruft.
- `<Bereich>Screen.kt` - **zustandslose** Compose-Funktion (bekommt State und Lambdas), auch in der Galerie nutzbar.

Genau **ein** Android-`ViewModel`: `state/AppViewModel.kt` hält `KpmPlatformAdapter` und `AppController` (überlebt Konfigurationswechsel, `onCleared` ruft `controller.close()`). `AppController` hält die Modelle aller Bildschirme.

**Navigation aus dem Zustand abgeleitet:** `computeRoute(unlocked, hasSource, setupCompleted, flow, stack, changeScreen)` liefert die `AppRoute` (sealed interface mit `data class`/`data object`); die Route wird **nie gespeichert**, nur der In-App-Stapel (`InAppScreen`). Erste passende Regel gewinnt (dokumentiert im KDoc). `AppRoot.kt` macht ein `when` über `controller.screen` und ruft die Routes auf. Scrollpositionen bleiben über `SaveableStateHolder` erhalten (`rememberScreenStateHolder`).

**Fehler- und Statusbehandlung:**
- Fachliche Ergebnisse als **sealed/enum-Ergebnistypen**, nicht als Exceptions: `SyncResult`, `UnlockOutcome`, `ConnectResult`, `ChooseResult`, `SyncProblem` (Enum), `RemoteError` (Enum). Exceptions nur an Grenzen (`RemoteException` in `:core`, `KdbxOpenException`); alles Unerwartete wird als `REMOTE_ERROR`/`UNREACHABLE` abgebildet.
- Rückmeldungen an den Nutzer über **einen Snackbar-Slot** pro Activity: `AppMessages` (`StateFlow<UiMessage?>`, `post`, `dismiss`), `UiMessage` als `sealed interface` (`ui/common/UiMessage.kt`), Abbildung von Fachergebnissen auf Meldungen in `state/MessageMapping.kt`, `SyncMapping.kt`, `SettingsMapping.kt`. Jede Meldung hat einen Text-Schlüssel in `strings.xml`.
- Banner in der Liste (`ListBanner`) für Dauerzustände, höchstens einer gleichzeitig, mit definierter Rangfolge.

**Zeit und Nebenläufigkeit:** `TimeSource`-Interface (`state/TimeSource.kt`) statt direktem `Instant.now()`, Dispatcher als Konstruktorparameter (`computeDispatcher = Dispatchers.Default`), `StateFlow`/`combine`/`stateIn`/`conflate`. Tests nutzen `kotlinx-coroutines-test`.

**Paket- und Dateikonventionen:**
- Namespace/ApplicationId: `de.lulurobb.keypassmobile` (Muster: `de.lulurobb.<appname>`), Bibliotheken `...platform`, `...core`, `...model`, `...kdbx`, `...smb`, `...autofill` (Namespace gleich Paket).
- Quellordner: `src/main/java/...` in Android-Modulen (`:app`, `:autofill`), `src/main/kotlin/...` in `:core`, `:model`, `:platform`, `:kdbx`, `:smb`. Uneinheitlich, aber stabil; für den Kalender einheitlich `kotlin/` wäre sauberer (Entscheidung offen, Abschnitt 12).
- Eine Hauptklasse pro Datei, Dateiname = Klassenname; Gruppen zusammengehöriger kleiner Typen in einer Datei (`Bars.kt`, `Blocks.kt`, `Inputs.kt`, `Dialogs.kt`).
- Paketstruktur `:app`: `state/` (Controller, Mapping, Plattform-Interface), `ui/<bereich>/` (Model/Route/Screen), `ui/components/`, `ui/common/`, `ui/theme/`, `ui/icons/`, `ui/dialogs/`. `:platform`: `session/`, `settings/`, `setup/`, `sync/`, `keystore/`, `service/`, `saf/`, `smb/`, ...
- Tests spiegeln Paketstruktur. Hilfsdateien `Fake*.kt`, `TestSupport.kt`, `TestVaults.kt`, `SyncFakes.kt`. Testklassen `<Klasse>Test` (Gerätetests teils `...DeviceTest`).
- Zeilenenden **LF**, im Repo vereinheitlicht (MVP-STAND: "Zeilenenden sind auf LF vereinheitlicht"). `.gitignore`: `build/`, `.gradle/`, `.kotlin/`, `.idea/`, `*.iml`, `local.properties`, `*.jks`, `*.keystore`, `keystore.properties`.
- Die Anforderungs-ID steht im KDoc/Kommentar (`(SE-03)`, `(DS-04)`): Code ist rückverfolgbar zur Anforderung.

**Sprache:** Code, Bezeichner, **Code-Kommentare und KDoc auf Englisch**; UI-Texte, Anforderungen, Prozessdokumente und Commit-Messages auf **Deutsch**. (Nutzerregel dazu: in Code-Kommentaren nur ASCII und Umlaute, regulärer Bindestrich statt Gedankenstrich.)

**Lokalisierung:** Nur Deutsch (Anforderung UI-04). Alle sichtbaren Texte in `app/src/main/res/values/strings.xml` (kein `values-de`, weil es die einzige Sprache ist), gruppiert durch XML-Kommentare (`<!-- Search -->`, `<!-- Setup, step 1 ... (UI-07) -->`), Schlüssel `bereich_zweck` (`action_back`, `setup_choose_heading`, `pick_error_not_kdbx`, `msg_...`, `unlock_...`, `banner_...`). Platzhalter `%1$s`/`%1$d`. Die Datei beginnt mit Kommentar `All user-visible texts of ... German only (UI-04).` Texte duzen den Nutzer ("Wähl die Datei neu"), kurz und sachlich. Bibliotheksmodule haben eigene Strings mit Modulpräfix (`kpm_autofill_...`, `platform_...`).

Eine Besonderheit, die man **nicht** nachbauen muss, aber kennen sollte: Die Dev-App überschreibt alle Strings mit dem App-Namen in `app/src/dev/res/values/strings.xml`; `DevStringsTest` prüft, dass keine Überschreibung fehlt. Für den Kalender nur nötig, wenn dieselbe Dev-App-Variante gewünscht ist (Abschnitt 7).

---

## 5. Design-System

**Wichtig:** Es gibt **kein Gradle-Modul `design`**. Der Ordner `design/` enthält nur `design/logo/` (`README.md`, `logo.svg`, `logo-mono.svg`). Das eigentliche Design-System liegt im Modul `:app`:

- `ui/theme/Theme.kt`: `KeyPassTheme(darkTheme = isSystemInDarkTheme(), content)` baut `MaterialTheme(colorScheme = ...)` aus zwei vollständig ausgeschriebenen `lightColorScheme`/`darkColorScheme` (alle Material-3-Rollen inkl. `surfaceContainer*`, `surfaceBright`, `surfaceDim`). Primärfarbe Petrol/Teal: hell `primary 0xFF1D6A62`, dunkel `0xFF8AD5C9`, Hintergrund hell `0xFFF5FAF8`, dunkel `0xFF0E1513`.
- **Hell/Dunkel:** folgt dem System. **Dynamic Color: bewusst aus** ("the app keeps its own teal identity on every wallpaper").
- **Typografie und Shapes:** Material-Standard, **keine eigenen** (`MaterialTheme` ohne `typography`/`shapes`). Schriften: Systemschriften.
- **Fenster-Theme** `Theme.KeyPassMobile` (`res/values/themes.xml`, Eltern `android:Theme.Material.Light.NoActionBar`) mit `windowBackground` = Surface-Farbe aus `colors.xml`/`values-night/colors.xml`, damit vor dem ersten Compose-Frame nichts blitzt. Die Hex-Werte stehen deshalb doppelt (Kommentar verweist aufeinander).
- **Wiederverwendbare Komponenten** in `ui/components/`: `Bars.kt` (Top-/Statusleisten), `Blocks.kt` (u. a. `ScreenPadding = 16.dp`, Karten/Blöcke, Buttons, segmentierte Auswahl, Fortschritt, Zeilen mit Chevron/Schalter), `Entries.kt` (Listenzeilen), `Inputs.kt` (Textfelder), `SecretField.kt` (Passwortfeld, passwortmanager-spezifisch), `ui/dialogs/Dialogs.kt`, `ui/common/UiMessage.kt` (Snackbar-Host mit Animation), `ui/common/Format.kt` (Datumsformate: "von heute, 00:33" / "vom 28.10., 08:12").
- **Icons:** Material-Symbols als Vector-Drawables `ic_<name>.xml` in `app/src/main/res/drawable/` (ca. 90 Stück), Zugriff über `ui/icons/KpmIcons.kt` (`KpmIcon`). Wegen minSdk 33 keine PNGs. `KeePassIcons.kt`/`EntryIcons.kt` sind passwortmanager-spezifisch.
- **App-Icon:** Adaptive Icon (`mipmap-anydpi/ic_launcher.xml`, `..._round`, `monochrome` für Themed Icon), Vordergrund/Hintergrund als Vector-Drawables, Verlaufsfarben in `values/colors.xml` (`ic_launcher_gradient_start/_end`: `#12384F` → `#26968A`). `design/logo/README.md` beschreibt die Regeln für die SVG (nur Pfade, flache Farben/lineare Verläufe, Farben als `fill`-Attribut, Safe Zone 66 dp von 108 dp, Motiv muss als einfarbige Silhouette bei 24 dp funktionieren). Dev-App: eigener grüner Verlauf (`app/src/dev/res/values/colors.xml`, `#1B4D2E` → `#4A9A3F`).
- **Debug-Galerie:** `app/src/debug/.../ui/gallery/` (`GalleryActivity`, `Scenarios.kt`, `FakeData.kt`) zeigt **jeden Bildschirm und jeden Zustand mit Fake-Daten**, startbar per `adb shell am start -n <paket>/.ui.gallery.GalleryActivity -e scenario list -e theme dark`. Nur im Debug-Build (Quellsatz `debug`). Das ist ein sehr nützliches Muster: UI-Entscheidungen werden dort geprüft, ohne Server/Daten.
- **UI-Entwurf vor der Implementierung:** ein klickbarer Entwurf (HTML, als claude.ai-Artifact, privat) mit allen Bildschirmen und Texten; Entscheidungen daraus stehen in den Anforderungen (Abschnitt 9).
- Eigenheit: Compose-Textfelder werden per `clearAndSetSemantics` (`withoutAutofill` in `Inputs.kt`) vom Autofill ausgeschlossen. **Für den Kalender nicht übernehmen** (Passwortmanager-Thema).

---

## 6. Build, Signierung, Versionierung, Verteilung

**Build-Typen** (`app/build.gradle.kts`):
- `debug` (Standard, mit Galerie/E2E-Hooks aus `src/debug`).
- `release`: `isMinifyEnabled = true`, `isShrinkResources = true`, R8 **ohne Umbenennen** (`-dontobfuscate` in `app/proguard-rules.pro`; Begründung: Open Source, lesbare Stacktraces). Keep-Regeln liegen beim Modul, das sie braucht: `platform/consumer-rules.pro`, `kdbx/src/main/resources/META-INF/proguard/kdbx.pro`, `smb/.../smb.pro`. APK schrumpfte dadurch von 34,5 auf 6,1 MB. Unit-Tests laufen ohne R8, daher nach Bibliotheks-Updates die Release-APK im Emulator prüfen.
- `dev`: `initWith(release)`, `applicationIdSuffix = ".dev"` (Paket `de.lulurobb.keypassmobile.dev`, Name "KeyPass Dev"), `matchingFallbacks += "release"`, ohne `debug`-Quellsatz. Läuft **neben** der normalen App. Unit-Tests für `dev` per `androidComponents.beforeVariants` abgeschaltet (wären Wiederholung).

**Signierung:** Zwei getrennte Schlüssel, beide PKCS12 mit gleichem Store- und Key-Passwort.
- Release: `release.jks`, Alias `keypass-mobile`; Werte aus Umgebungsvariablen `KPM_KEYSTORE_FILE`, `KPM_KEYSTORE_PASSWORD`, `KPM_KEY_ALIAS`, `KPM_KEY_PASSWORD` **oder** lokal aus `keystore.properties` im Repo-Root (Schlüssel `storeFile`, `storePassword`, `keyAlias`, `keyPassword`; nie eingecheckt, in `.gitignore`). Ohne Werte bleibt die Release-APK **unsigniert**; sind nur einige gesetzt, bricht der Build mit "Release signing is incomplete" ab.
- Dev: `dev.jks`, Alias `keypass-mobile-dev`; Variablen `KPM_DEV_*`, `devStoreFile` usw. in `keystore.properties`. Fällt **nie** auf Release-Werte zurück; ohne Werte lokal Debug-Schlüssel; `KPM_REQUIRE_DEV_SIGNING=true` (setzt der CI-Workflow) macht fehlende Werte fatal.
- Aufbewahrung: Release-Schlüssel als GitHub-Secrets `KPM_KEYSTORE_BASE64` (Datei als Base64) und `KPM_KEYSTORE_PASSWORD` im GitHub-**Environment** `release` (nur Branch `main`); Sicherung von Datei und Passwort liegt in KeePass (Nutzer). Dev-Schlüssel nur als Secrets `KPM_DEV_KEYSTORE_BASE64`/`KPM_DEV_KEYSTORE_PASSWORD` im Environment `dev` (nur `development`), bewusst nicht gesichert (bei Verlust neu erzeugen, Fingerabdruck in `dev.yml` ersetzen, Tester installieren neu). Geht der Release-Schlüssel verloren, muss die App neu installiert werden.

**Versionierung:**
- Von Hand: `val baseVersion = "0.4.0"` in `app/build.gradle.kts` (exakt diese Zeilenform, das Skript `check-release-version.sh` liest sie per Regex).
- `versionCode` = Laufnummer der GitHub-Action (`KPM_BUILD_NUMBER`, muss steigen, zählt über Versionen hinweg weiter); lokal 1.
- Release: `versionName = <baseVersion>` ohne Build-Nummer, Tag `v<x.y.z>`, Titel "Keypass Mobile x.y.z", Datei `Keypass-Mobile-x-y-z.apk` (Punkte zu Bindestrichen). Tag und versionName stimmen überein, damit Updater wie Obtainium vergleichen können. Alte Tags `v0.1.0.3` bis `v0.3.0.7` haben 4 Teile und zählen für ihr x.y.z als veröffentlicht.
- Dev: `versionName = <base>-dev.N`, Datei `Keypass-Mobile-0-4-0-dev-N.apk`; lokal `<base>-dev`.
- Versionsregel (laut MVP-STAND, vom Nutzer bestätigt): MAJOR nur mit Freigabe des Nutzers, MINOR pro neuem Feature, PATCH pro Fehlerbehebung/Kleinigkeit; **einmal pro Release-Zyklus** angehoben, auf `development` zusammen mit der Änderung; reine Doku-/Workflow-Änderungen heben nie an, außer der Release-Lauf bräuchte sonst eine neue Version (dann PATCH).
- Build-Info in die App: `GITHUB_SHA` und `KPM_BUILD_TIME` (UTC ISO-8601, setzt ein Workflow-Schritt) werden `BuildConfig`-Felder `COMMIT`, `BUILD_TIME`; lokal leer ("Lokaler Build"). Bewusst kein Git-Aufruf und keine Uhr im Gradle-Skript (stabile Task-Inputs). Die "Über"-Seite zeigt Version, Build-Nummer, Variante, Paket, Commit (antippbar), Build-Datum, Android-Version, Modell und hat "Infos kopieren" für Fehlermeldungen.

**Branch-Modell und Verteilung:**
- `development` = Arbeitsbranch (ein Push startet `dev.yml`), `main` = Release (Änderungen **nur per Pull Request von `development`**, Merge-Commit, kein Force-Push, kein Löschen, kein Bypass; jeder Push auf `main` = Release). Rulesets auf GitHub, `PR source` ist Pflicht-Check. Zusätzlicher Branch `deps-update` (Worktree) für Updates.
- **Verteilung ohne Play Store:** signierte APK als **GitHub Release**. Releases: `releases/latest` (Release als "Latest"). Testversion: rollendes Pre-Release mit festem Tag `dev` (stabiler Link `.../releases/tag/dev`), das einzige Asset ist die neueste Dev-APK; nie "Latest". Der Nutzer installiert die APK manuell oder über einen Updater wie Obtainium (Tag = versionName). **Keine In-App-Update-Funktion.** Android-Updates über dieselbe Signatur.
- `android:allowBackup="false"` plus `dataExtractionRules` (Passwortmanager-Anforderung, beim Kalender zu entscheiden).

---

## 7. CI (GitHub Actions)

Alle Aktionen sind auf **Commit-SHA gepinnt** (mit Versionskommentar): `actions/checkout` v7.0.1, `actions/setup-java` v6.1.0 (Temurin, Java 25), `gradle/actions/setup-gradle` v6.4.1 mit `cache-provider: basic` (Open-Source-Cache, nicht der kommerzielle), `actions/upload-artifact` v7.0.2, `actions/download-artifact` v8.0.2, `gradle/actions/dependency-submission` v6.4.1. Runner `ubuntu-latest`, Timeouts an jedem Job. Berechtigungen minimal (`permissions: contents: read`, nur der Veröffentlichen-Job `contents: write`). Workflow-Kommentare und Job-/Schrittnamen auf Englisch.

| Workflow | Trigger | Jobs / Befehle |
|---|---|---|
| `.github/workflows/dev.yml` ("Dev") | Push auf `development` | `Test` (`./gradlew test`, bei Fehler Upload `**/build/reports/tests/`), `Build APK` (parallel, Environment `dev`: Keystore aus Secret nach `$RUNNER_TEMP/dev.jks` dekodieren, `KPM_BUILD_TIME` setzen, `./gradlew :app:assembleDev`, Schlüssel löschen (`if: always()`), **`apksigner verify --print-certs`** und Vergleich des Zertifikat-SHA-256 mit fest eingetragenem `DEV_CERT_SHA256` (öffentlich, kein Geheimnis), **`aapt2 dump badging`** prüft Paketname, "nicht debuggable", `versionCode == Laufnummer`, `versionName` endet auf `-dev.N`; APK umbenennen, als Artifact ablegen), `Publish dev build` (braucht beide; aktualisiert das rollende Release `dev` in definierter Reihenfolge: neue APK hochladen, alte Assets löschen, Titel/Notizen, Tag verschieben; überspringt veraltete Läufe, wenn `development` nicht mehr auf `GITHUB_SHA` steht; Concurrency-Gruppen: Test/Build mit `cancel-in-progress: true`, Publish ohne). Commit-Messages nur als Daten über `env:`, nie im Skripttext (Injektionsschutz). |
| `.github/workflows/release.yml` ("Release") | Push auf `main` | `Check version` (`git ls-remote --tags origin \| bash .github/scripts/check-release-version.sh app/build.gradle.kts`, bricht vor Test/Build ab), `Test` und `Build APK` (parallel, Environment `release`, `./gradlew :app:assembleRelease`, `apksigner verify`, Badging-Prüfung `versionName == Basisversion` und `versionCode == Laufnummer`), `Publish release` (`gh release create v<version> ... --generate-notes --latest`, vorher `gh release delete --cleanup-tag` für einen Re-Run desselben Commits), `Submit dependencies` (Dependency-Graph an GitHub, nur `:app` und `releaseRuntimeClasspath`, damit Dependabot-Alarme den Versionskatalog abdecken). `concurrency: release`, `cancel-in-progress: false`. |
| `.github/workflows/pr-source.yml` ("PR source") | `pull_request_target` nach `main` (opened, reopened, synchronize, edited) | Ein Job, kein Checkout, `permissions: {}`: schlägt fehl, wenn der PR nicht aus `development` **desselben** Repos kommt. Pflicht-Check im Ruleset von `main`. |
| `.github/scripts/check-release-version.sh` | vom Release-Workflow | Bash, `set -euo pipefail`; liest `val baseVersion = "x.y.z"` streng, vergleicht gegen Tags `v<x>.<y>.<z>(.<n>)?` (numerisch, nicht als String), lehnt bereits veröffentlichte oder niedrigere Versionen ab, erlaubt Re-Run desselben Commits, ignoriert Tag `dev`, schreibt `version=` nach `GITHUB_OUTPUT`. |

Es gibt **keinen** PR-Build/Test-Workflow (nur die Quellprüfung), **keine** Gerätetests in der CI, **keine** `dependabot.yml` im Repo (Dependabot-Alarme laufen über die Dependency-Submission).
---

## 8. Tests

**Unit-Tests (JVM)**, in der CI: `./gradlew test`. Alle Module haben `src/test`. Umfang laut MVP-STAND (Stand 07.11.2026): `:core` 93, `:kdbx` 62, `:smb` 33 (24 ohne Docker, 9 gegen Samba), `:autofill` 53, `:platform` 181, `:app` 331; insgesamt gut 800 JVM-Tests. Stil: Fakes statt Mocks (kein Mockito/MockK im Katalog), `FakeAppPlatform`, `FakeNodes`, `SyncFakes`, `TestVaults`; `Model`-Klassen, Mapping-Funktionen und `computeRoute` sind reine Funktionen bzw. mit Fake-Plattform testbar. Gezielte Sicherungstests, z. B. `DevStringsTest` (Konsistenz der Dev-Texte), `AutofillSemanticsTest`.

**UI-/Gerätetests (Instrumented)**, **nicht** in der CI, nur lokal im Emulator: `app/src/androidTest` (Compose-Tests mit `createComposeRule`, 9 Testklassen, z. B. `AboutScreenTest`, `ListBannerTest`, `SourceScreensTest`) und `platform/src/androidTest` (Keystore, Session, SAF mit `TestDocumentsProvider`). Laut MVP-STAND zuletzt 104 Gerätetests auf AVD `kpm_api36`. Randbedingungen aus dem Stand: Emulator muss entsperrt und im Touch-Modus sein, sonst scheitern Tests.

**Ende-zu-Ende (manuell, geskriptet):** Emulator **AVD `kpm_test_api36`** (`system-images;android-36;google_apis;x86_64`, Gerät `pixel_8`, Display-PIN, ein eingelernter Fingerabdruck per `adb -e emu finger touch 1`, `adb shell svc power stayon true`), Server in Docker (Samba), Ordner `KeyPass Mobile-e2e` (Testdatenbank, `smb.conf`, `README.txt` mit Start- und Aufräumbefehlen). Szenarien 1 bis 12 plus Nachtest-Runden stehen in `MVP-STAND.md`; ein **Debug-Hook** (`E2eHooks.kt`, Broadcast-Empfänger mit `android:permission="android.permission.DUMP"`, nur im Debug-Manifest) stellt Zustände nach, die sich sonst nicht erzeugen lassen. Danach Test mit echter Hardware (Samsung A55) per Dev-APK; Rückmeldung des Nutzers wird in `MVP-STAND.md` festgehalten. Langzeitprüfungen (z. B. 4-Stunden-Job unter One-UI-Akkuoptimierung) bleiben als "Offene Punkte" stehen, bis der Nutzer sie bestätigt.

**Test-Testdaten:** Die Passwörter in `KeyPass Mobile-e2e/README.txt` sind Testwerte für einen lokalen Container, keine Produktivgeheimnisse (siehe Abschnitt "Geheimnisse" im Bericht).

**Für den Kalender übertragbar:** Der Ordner `<Projekt>-e2e` mit Docker-**Nextcloud**-Container (CalDAV), vorbereiteten Testkonto-/Kalenderdaten, README mit Startbefehlen; eigener AVD; Galerie-Szenarien für leere Liste, Konflikt, Offline, Sync-Fehler; Debug-Hooks nur falls nötig.

---

## 9. Prozessdokumente

Alles in Deutsch, Markdown, im Repo-Root, mit "-" statt Gedankenstrichen.

### `ANFORDERUNGEN.md` ("Entwurf 2"), `ANFORDERUNGEN.entwurf1.md` ("Entwurf")
Aufbau von `ANFORDERUNGEN.md`:
1. Kopf: Titel, ein Satz Zweck, **Schwerpunkte** (nummeriert), Prioritätenlegende **MUSS = MVP, SOLL = zweite Ausbaustufe, KANN = später/optional**, "Festgelegte Rahmenbedingungen" als Liste (Plattform, Technik, Verteilung, harte Grundsätze).
2. Fachabschnitte `## 1. Datenquelle`, `## 2. Offline-Kopie und Synchronisation`, `## 3. KDBX-Kompatibilität`, `## 4. Entsperren`, `## 5. Ausfüllen ohne Zwischenablage (Kernfunktion)`, `## 6. Bedienung`, `## 7. Sicherheit` (mit "Wovor die App schützt / nicht schützt"), jeweils **Tabelle** `| ID | Anforderung | Prio |`.
3. `## 8. Nicht-funktionale Anforderungen` (Liste: Plattform, Zielgerät, Leistung mit Zahl, Verteilung, Lizenz).
4. `## 9. Technische Hinweise und Risiken` (Fettdruck-Stichwort, dann Erklärung; Bibliothek, Version, Lizenz, geprüfte/ungeprüfte Annahmen).
5. `## 10. Ausbaustufen` (0 Prototypen, 1 MVP = alle MUSS, 2 Stufe 2 = SOLL, 3 Später).
6. `## 11. Nicht im Umfang` (explizite Ausschlussliste).
7. `## 12. Änderungen gegenüber Entwurf 1` (Entscheidungen mit Begründung).
8. `## 13. Offene Fragen` (mit Antworten aus Prototypen, **Datum der Entscheidung**, Geräte-/Emulator-Ergebnis getrennt).

**Nummerierung:** ID = 2 Buchstaben Bereich + zweistellige Zahl: `DS` Datenquelle, `SY` Sync, `KX` Kompatibilität, `EN` Entsperren, `AF` Ausfüllen, `UI` Bedienung, `SE` Sicherheit. IDs werden nie neu vergeben, im Code und in Commits referenziert, neue am Ende angehängt (DS-08 bis DS-15 für die Datei-Quelle). **Formulierung:** vollständige Sätze, präskriptiv ("Die App ...", "Der Dienst ..."), **verbindliche Zahlen** (Standard 7 Tage, 2 Minuten, 300 ms, 4 Stunden), Begründung im selben Eintrag ("Grund: ..."), Querverweise auf andere IDs, wörtliche UI-Texte in Anführungszeichen, bei Detailentscheidungen "Für die Umsetzung zu prüfen: ...". Entwurf 1 ist der eingefrorene erste Stand (zum Vergleich, andere Annahmen: Flutter, mehrere Datenbanken, kein Fingerabdruck); Abschnitt 12 begründet jede Abweichung.

### `MVP-STAND.md`
Fortlaufender Statusbericht ("MVP - Zwischenstand vom 07.11.2026"), **kein** Backlog-Tool. Aufbau: (1) Fließtextabsätze zum Stand mit Datum je Entscheidung/Test, (2) Nummerierte Entscheidungen **D1 bis D12** "ohne Vorlage im UI-Entwurf, vom Projektinhaber bestätigt", (3) `## Aufbau` (Build-Umgebung pro PC, Branch-Modell, Release/CI, Versionsregel, Dev-Builds, "Über"-Seite, Lizenzseite, PR-Prüfungen), (4) **Modultabelle** `| Modul | Inhalt | Stand |` mit "fertig, N Tests grün", (5) `## Nächste Schritte`, (6) `## Offene Punkte` (jeder mit Begründung, bewusst Zurückgestelltes, "Idee, bewusst nicht umgesetzt"). Es ist Gedächtnis des Projekts: Wer weiter arbeitet, liest es zuerst. Der MVP-Scope wird dadurch verfolgt, dass die **MUSS-Liste** aus Abschnitt 10 der Anforderungen gegen die Modultabelle und die Szenarien abgehakt wird; fertig heißt dort "alle Module fertig + Emulator-E2E + Gerätetest vom Nutzer bestätigt".

### Der Ordner `prototype/`
Eigener Gradle-Build (Wrapper, `libs.versions.toml` mit denselben Versionen, Paket `de.reitano.keypassmobile.prototype`) mit den Modulen `app`, `kdbx`, `smb`, `testpages/login.html`. Zweck: **Risiken klären, bevor die App geplant wird** (Anforderungen Abschnitt 10, Stufe 0): Funktioniert Autofill in Brave/Samsung-Tastatur, wie schnell ist die KDBX-Entsperrung mit nativem Argon2, laufen smbj/BouncyCastle unter Android, welche GUID liefert das NAS. Die Test-App hat "rein zweckmäßige Oberfläche (Eingabefelder, Buttons, Textausgabe)"; die UI wird erst **nach** den Tests gemeinsam entworfen. Ergebnisse (Zeiten, Verhalten auf dem A55) wurden in `ANFORDERUNGEN.md` Abschnitt 13 zurückgeschrieben. Die Prototyp-Module haben dieselben Namen wie spätere echte Module (`kdbx`, `smb`, Autofill-Code), der Code wurde offenbar als Grundlage übernommen (Paketname geändert von `de.reitano...` zu `de.lulurobb...`); das ist aus dem Verlauf abgeleitet, nicht dokumentiert. Das Verzeichnis `prototype/` bleibt unverändert im Repo.

**Kalender-Übertragung:** Prototyp-Fragen wären z. B. CalDAV-Anmeldung gegen Nextcloud mit App-Passwort, `sync-collection`/ETag-Verhalten, Parsen von iCalendar inkl. Zeitzonen und Wiederholungen (RRULE), Dauer eines Voll-Syncs, Speicherung in der lokalen DB.

---

## 10. Git-Verlauf (`git log --oneline -30`)

Neueste zuerst (Auszug der Muster): `Release 0.4.0 veröffentlicht`, `Open-Source-Lizenzen auf der Info-Seite, Version 0.4.0`, `Release-Version ohne Build-Nummer, Prüfung auf neue Version`, `Release 0.3.0 veröffentlicht, Build-Info der Release-APK geprüft, Versionsregel präzisiert`, `Dev-APK mit Versionsnummer im Dateinamen`, `Info-Seite in den Einstellungen, Version 0.3.0`, `A55-Test der Release 0.2.0.6 bestanden`, `Datei auf dem Handy als zweite Quelle (SAF)`, `R8 für den Release-Build: APK von 34,5 auf 6,1 MB`, `GitHub Actions: signierte Release-APK bei jedem Push auf main, PR-Prüfung`, `MVP: platform fertig, app verdrahtet, Autofill-Auswahl`, `Anforderungen (Entwurf 2) und Prototyp-Test-App`.

Konventionen:
- **Deutsch**, kein Conventional-Commits-Präfix (kein `feat:`/`fix:`), **ein Satz bzw. Satzfragmente mit Komma**, ohne Schlusspunkt, Imperativ nicht erforderlich (meist Substantiv/Partizip: "... veröffentlicht", "... bestanden", "... entfernt").
- Ein Commit pro **Thema**, oft inklusive nötiger Doku (`MVP-STAND.md`), Version und Code zusammen ("Info-Seite in den Einstellungen, Version 0.3.0"). Ergebnisse stehen im Betreff ("APK von 34,5 auf 6,1 MB").
- Release-Commits heißen "Release x.y.z veröffentlicht" und tragen die Doku-Aktualisierung zum Release.
- Nur ein Merge-Commit-Muster: `Merge pull request #N from <user>/<branch>` (PRs nach `main`, GitHub-Standard).
- Insgesamt nur 30 Commits seit Projektstart (die jüngsten acht alle am 07.11.2026, laut Anforderungen Prototypen ab 31.10.2026). Tags: `v0.1.0.3`, `v0.1.0.4`, `v0.1.0.5`, `v0.2.0.6`, `v0.3.0.7`, `v0.4.0`, rollend `dev`.
- Die vorgegebene Zusatzzeile für Commits (`Co-Authored-By: ...`) kommt aus den Claude-Code-Einstellungen, nicht aus dem Repo; Repo-Dateien wie `CLAUDE.md` oder `.claude/` gibt es in KeyPass Mobile **nicht**.

---

## 11. Was für den Kalender fehlt bzw. Empfehlungen (nicht aus KeyPass, Entscheidung nötig)

KeyPass liefert für diese Punkte kein Vorbild:

| Bedarf | Vorschlag | Anmerkung |
|---|---|---|
| Lokale Datenbank | **Room** (AndroidX, SQLite) mit KSP, im Modul `:platform` oder neuem `:data`; Datenklassen für Events/Tasks in `:model`, DAO-Zugriff über Interface in `:core` | Offline-first, Abfragen nach Zeitraum. Alternative ohne Room: reines SQLite, nicht empfohlen. Room braucht das KSP-Plugin im Katalog (neue Zeile in `[plugins]`) |
| HTTP/CalDAV | **OkHttp** (reiner Java-Client, JVM-testbar mit `MockWebServer`), eigener schlanker PROPFIND/REPORT-Client (`sync-collection`, ETag/CTag) in einem **reinen Kotlin-Modul** (Vorbild `:smb`: "No Android dependencies") | Nextcloud: Basic Auth mit App-Passwort, Login Flow v2 optional. Zertifikats-/Self-Signed-Frage klären |
| iCalendar/VTODO | Bibliothek (z. B. ical4j) oder eigener Parser, ebenfalls reines Kotlin-Modul `:ical` | RRULE, VTIMEZONE, VALARM, Konflikte beim Schreiben. Aufwand und Lizenz zuerst im **Prototyp** prüfen |
| Sync-Logik | Muster `SyncEngine` + `RemoteSource`/`LocalStore`-Interfaces + `SyncResult`/`SyncProblem` aus `:core`, `SyncWorker` (WorkManager) aus `:platform` | Kalender schreibt auch zurück: Änderungsjournal und Konfliktstrategie fehlen im Vorbild komplett |
| Geheimnisse (App-Passwort) | Android Keystore wie `SmbPasswordStore` (AES, Schlüssel ohne Biometrie-Pflicht für Hintergrund-Sync, `DS-03`-Muster) | Nur das Muster, nicht den Biometrie-/RSA-Teil |
| Statische Analyse | KeyPass hat keine. Entscheidung: **nichts** (wie Vorbild), oder detekt/ktlint/Android-Lint ergänzen | Nutzer ist kein Kotlin-Entwickler: ein automatischer Stilprüfer wäre hilfreicher als im Vorbild |
| Serialisierung | Nur falls nötig `kotlinx-serialization` | iCalendar/XML brauchen es nicht |
| Widgets, Benachrichtigungen (Termin-Erinnerungen), Alarme | Neu: `AlarmManager`/WorkManager, `POST_NOTIFICATIONS`, ggf. `SCHEDULE_EXACT_ALARM` | `POST_NOTIFICATIONS`-Muster in `:platform` und `UI-06`-Hinweis als Vorlage |

---

## 12. Passwortmanager-spezifisch, **nicht** für den Kalender übernehmen

- Module `:kdbx`, `:smb`, `:autofill` komplett samt `kotpass`, `okio`, `smbj`, `slf4j-nop`, `argon2kt`, `androidx.autofill`, `bouncycastle`-Constraint (in `-deps`), zugehörige Keep-Regeln und Testdaten (`kdbx/testdata/*.ps1`, `.kdbx`-Dateien).
- Sicherheitsmodell: `FLAG_SECURE`/Screenshot-Sperre (SE-05), Sperrbildschirm, Auto-Sperre, Vordergrunddienst `UnlockedService` mit Notification "entsperrt" (`specialUse`), `UnlockedNotification`, Sitzung/`Session`, Fingerabdruck (`FingerprintPrompt`, Keystore-RSA/AES mit `setUserAuthenticationRequired`, `HashStore`), Master-Passwort-Frist (`PasswordExpiry`), Zwischenablage-Sensibel-Markierung (`SensitiveClipboard`), `SecretField`, `CharArray`-Überschreiben, `withoutAutofill`.
- Quellenwechsel-Logik (`SourceSwitch`, `SwitchJournal`, `FilePickController`, SAF-Dateiquelle `saf/`, Dialog "Ältere Version", Setup-Flows `SourceFlow*`, Server-GUID-Prüfung): sehr aufwendig und an die Zwei-Quellen-Idee gebunden. Beim Kalender gibt es ein Konto (Server-URL, Benutzer, App-Passwort), kein Datei-Setup.
- Domain-/Phishing-Matching (`Domains`, `EntryMatcher`, Public Suffix List samt MPL-2.0-Eintrag), `KeePassIcons`, `EntryIcons`.
- Anforderungen "nur lesen", "Genau eine Datenbank", "keine Netzwerkzugriffe außer SMB" (SE-06), "Offline-Kopie ist nur die verschlüsselte Datei" (SY-01), `allowBackup=false` und Datenextraktionsregeln: Der Kalender **darf und muss** lokal entschlüsselt/strukturiert speichern (eigene DB) und braucht Internetzugriff zum Nextcloud-Server; Backup-Politik neu entscheiden.
- Keine Passwortfeld-/Autofill-Barrierefreiheitsworkarounds (`OnFillData`).
- Die Texte, Namen, Farben und das Icon (Schlüssel, Petrol-Verlauf) sind markenbezogen: Kalender braucht eigenes Logo und eigene Primärfarbe (Struktur der Farbrollen aber übernehmbar).
- Der Release-Schlüssel und alle Secrets sind **projektspezifisch**: für den Kalender neue Schlüssel (Release und Dev) erzeugen, nie die von KeyPass wiederverwenden.

---

## 13. Konkrete Checkliste zum Aufsetzen (Reihenfolge)

1. Repo anlegen; `.gitignore` wie oben; `gradle/wrapper` (Gradle 9.8.2, SHA-256 prüfen), `gradle.properties` (4 Zeilen), `settings.gradle.kts` (Repos wie in Abschnitt 2, `FAIL_ON_PROJECT_REPOS`), Root-`build.gradle.kts` (Plugins `apply false`), `gradle/libs.versions.toml` mit den **gleichen Versionen** wie in Abschnitt 2 (AGP 9.5.0, Kotlin 2.4.21, Compose BOM 2026.06.01 bei compileSdk 36; oder bewusst die neueren Versionen aus `-deps`: AGP 9.5.1, BOM 2026.09.00, compileSdk 37, Gradle 9.9.1).
2. Module anlegen: `:model`, `:core`, `:app`, `:platform` (Reihenfolge nach Bedarf); Abhängigkeitsrichtung wie Abschnitt 3.
3. `:app`: Theme + Komponenten aus Abschnitt 5 kopieren, eigene Farben; `AppRoot`/`AppController`/`AppViewModel`/`computeRoute`-Gerüst, `UiMessage`/`AppMessages`, `AboutScreen` und Lizenzseite (AboutLibraries 14.2.1 offline) kopieren; Galerie im Quellsatz `debug`.
4. Build-Logik der App: Signierblöcke, `baseVersion`-Zeile exakt, Build-Typ `dev`, BuildConfig-Felder, R8 mit `-dontobfuscate`; Umgebungsvariablen-Präfix umbenennen (z. B. `NCC_*`).
5. CI: `dev.yml`, `release.yml`, `pr-source.yml`, `check-release-version.sh` kopieren und Namen/Pakete/Secrets/Fingerabdruck anpassen; GitHub-Environments `dev` und `release`, Rulesets für `main`/`development`, Pflicht-Check `PR source`; Schlüssel erzeugen (`keytool`, PKCS12), als Base64-Secret hinterlegen und separat sichern.
6. Prozessdokumente: `ANFORDERUNGEN.md` (Abschnittsgerüst und ID-System aus Abschnitt 9, Bereichskürzel z. B. `KO` Konto, `SY` Sync, `KA` Kalender, `TE` Termine, `AU` Aufgaben, `UI`, `SE`), `MVP-STAND.md` ab dem ersten Tag führen, Prototyp-Ordner für die Risikofragen aus Abschnitt 9.
7. Testumgebung: Ordner `<Projekt>-e2e` mit Nextcloud-Container und README, AVD anlegen, Debug-Galerie mit Szenarien.

---

## 14. Offene Entscheidungen für den Nutzer

1. **Versionsstand:** Mit den Versionen von `development` (compileSdk 36, AGP 9.5.0) starten oder direkt mit denen aus `-deps` (compileSdk 37, AGP 9.5.1, Gradle 9.9.1, BOM 2026.09.00, AboutLibraries 15.3.0)? Letzteres sind uncommittete Änderungen, noch nicht im Gerät/E2E bestätigt.
2. **Datenbank und HTTP-Stack** (Abschnitt 11): Room + OkHttp + ical4j (Vorschlag) oder andere Wahl.
3. **Statische Analyse** einführen (detekt/ktlint/Android Lint) oder wie KeyPass ohne.
4. **Quellordner-Konvention** einheitlich `src/main/kotlin` (Vorschlag) oder gemischt wie KeyPass.
5. **Namens-/Paketschema.** Paket/applicationId **entschieden: `de.lulurobb.nckalender`** (Projektinhaber, 08.12.2026). Offen bleiben (Präfix für Umgebungsvariablen und Secrets, App-Name, Dev-App "... Dev") und GitHub-Repo-Name.
6. **Dev-App-Variante** (zweite App `.dev` neben der normalen, mit Dev-String-Überschreibung und `DevStringsTest`) wirklich übernehmen oder nur Dev-Build mit anderem Paketnamen ohne String-Duplizierung.
7. **App-Lizenz:** KeyPass hat selbst noch keine `LICENSE`; beim Kalender vorab klären, sonst Nutzungsrechte offen.
8. **Mehrere Konten/Kalender, Schreibzugriff, Aufgaben (VTODO)** im MVP oder später: im Vorbild "nur lesen, eine Quelle"; Kalender-Schreiben verändert Sync- und Konfliktdesign grundlegend.
9. **Zielgerät/minSdk:** minSdk 33 stammt vom Einzelgerät (A55); beim Kalender bewusst bestätigen.
10. **Gerätetests in der CI:** KeyPass führt sie nie in CI aus; bei einer Kalender-App mit mehr UI-Logik eventuell ergänzen (z. B. Emulator-Runner), sonst weiter nur lokal.
