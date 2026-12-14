package de.lulurobb.nckalender.platform.startup

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import de.lulurobb.nckalender.platform.account.UnsupportedRegistryVersionException
import kotlin.coroutines.cancellation.CancellationException

/** Where the start-up of the app is (see `NcPlatform` for the order). */
sealed interface StartupState {
    /** [NcPlatform.start] has not run yet. */
    data object NotStarted : StartupState

    /** The start-up is running and the database is not open yet. */
    data object Starting : StartupState

    /** The database is open and the services may be used. The remaining start-up steps run in the background. */
    data object Running : StartupState

    /**
     * A logout or wipe that was started earlier could not be finished, or the one-time cleanup of the old data of the
     * single-account version could not be finished (KO-11). The database stays closed and must not be used.
     * The app shows a "try again" screen and calls `NcPlatform.retryTeardown()`.
     */
    data object TeardownIncomplete : StartupState

    /** A remote wipe was found at start; the process is being restarted. Show nothing that needs data. */
    data object Restarting : StartupState

    /**
     * The account registry on the device was written by a newer version of the app (a downgrade or a sideloaded older build,
     * architektur 16.12). Nothing is deleted or written, the database stays closed and the app shows a hint to install the
     * current version; a "try again" cannot help, the registry stays as it is.
     */
    data object UnsupportedRegistry : StartupState
}

/**
 * The start-up order as one testable unit (KO-06, KO-11, 7.2, 7.9, 8.5, 10.3, architektur 16). The steps are passed in, so
 * the order and the branches run on the JVM with fakes; `NcPlatform` passes the real ones.
 *
 * 0. [prepareStorage]: makes sure the account registry exists. While it is missing, the data of the single-account version
 *    (or of a damaged registry) is removed once and the registry is created (`LegacyDataCleanup`, KO-11). A failing step
 *    ends the sequence with [StartupState.TeardownIncomplete] ("try again"); the registry stays missing and the cleanup
 *    runs again. A repeated run with an existing registry does nothing. A registry of a NEWER version of the app is neither
 *    missing nor damaged: [UnsupportedRegistryVersionException] ends the sequence with [StartupState.UnsupportedRegistry]
 *    and nothing is deleted or written (16.12).
 * 1. [cleanUpUpdateCache]: leftover update APKs (no database).
 * 2. [completePendingTeardowns]: every account with a logout or wipe that was started and not finished is finished with the
 *    ports of its own slot, before any database is opened. `STILL_INCOMPLETE` (reported only for the slot this process is bound
 *    to; a stuck teardown of another slot is hidden from the account list and does not block the start, it is retried in the
 *    background by [retryDeferredTeardowns] and at the next start) ends the sequence with
 *    [StartupState.TeardownIncomplete]: nothing else runs, the database is never opened. Then [sweepOrphans] quietly deletes
 *    the slot data that belongs to nobody (a failure does not matter, the next start tries again).
 * 3. [openDatabase]; [startMirror] starts the copy of the account row into the registry; then [onReady] gets
 *    [StartupState.Running], so the app can show data at once.
 * 4. [refreshReminders] (`ReminderService.refreshAndSchedule`), [applySyncInterval] (only when an account exists, the
 *    wiring decides), [recheckRemoteWipe] while the account
 *    is invalid: after `WIPED` or `WIPE_INCOMPLETE` the process is restarted ([restart]) and the sequence ends with
 *    [StartupState.Restarting].
 *    Then [retryDeferredTeardowns] tries the teardowns of other slots once more that step 2 could not finish (quietly).
 * 5. [checkForUpdate] (throttled to 24 hours by the update service). The sync of the app start is not here: spec 7.9 wants
 *    it only if the last attempt is older than 5 minutes or changes are waiting, and the app asks for it with
 *    `NcPlatform.onAppForeground()` from `MainActivity.onStart`.
 *
 * A failing step of 4 and 5 does not stop the following ones (the first three of them are repaired by the next start or
 * trigger); cancellation passes through. A failing step 2 (teardowns) or 3 is thrown: the app cannot run without them.
 */
internal class StartupSequence(
    private val prepareStorage: suspend () -> Unit,
    private val cleanUpUpdateCache: () -> Unit,
    private val completePendingTeardowns: suspend () -> PendingTeardownResult,
    private val sweepOrphans: suspend () -> Unit,
    private val openDatabase: suspend () -> Unit,
    private val startMirror: () -> Unit,
    private val refreshReminders: suspend () -> Unit,
    private val applySyncInterval: suspend () -> Unit,
    private val recheckRemoteWipe: suspend () -> AuthRejectionOutcome,
    private val checkForUpdate: suspend () -> Unit,
    private val restart: () -> Unit,
    private val retryDeferredTeardowns: suspend () -> Unit = {},
) {
    /** Runs the sequence; [onReady] is called with the first state the app can act on. Returns the final state. */
    suspend fun run(onReady: (StartupState) -> Unit): StartupState {
        try {
            prepareStorage()
        } catch (e: CancellationException) {
            throw e
        } catch (_: UnsupportedRegistryVersionException) {
            onReady(StartupState.UnsupportedRegistry)
            return StartupState.UnsupportedRegistry
        } catch (_: Exception) {
            onReady(StartupState.TeardownIncomplete)
            return StartupState.TeardownIncomplete
        }
        quietly { cleanUpUpdateCache() }
        if (completePendingTeardowns() == PendingTeardownResult.STILL_INCOMPLETE) {
            onReady(StartupState.TeardownIncomplete)
            return StartupState.TeardownIncomplete
        }
        quietly { sweepOrphans() }
        openDatabase()
        quietly { startMirror() }
        onReady(StartupState.Running)
        quietly { refreshReminders() }
        quietly { applySyncInterval() }
        val outcome = try {
            recheckRemoteWipe()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AuthRejectionOutcome.TRY_LATER
        }
        if (outcome == AuthRejectionOutcome.WIPED || outcome == AuthRejectionOutcome.WIPE_INCOMPLETE) {
            restart()
            return StartupState.Restarting
        }
        quietly { retryDeferredTeardowns() }
        quietly { checkForUpdate() }
        return StartupState.Running
    }

    private suspend fun quietly(step: suspend () -> Unit) {
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failing optional step is repaired by the next start or trigger (see the class comment).
        }
    }
}
