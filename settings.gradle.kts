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
// :servercheck - JVM only: live checks against a real Nextcloud test server, run by task serverCheck, never by test
include(":app", ":platform", ":core", ":store", ":ical", ":remote", ":viewlogic", ":model", ":servercheck")
