package de.lulurobb.nckalender.platform.startup

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.PendingTeardownResult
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
     * A logout or wipe that was started earlier could not be finished. The database stays closed and must not be used.
     * The app shows a "try again" screen and calls `NcPlatform.retryTeardown()`.
     */
    data object TeardownIncomplete : StartupState

    /** A remote wipe was found at start; the process is being restarted. Show nothing that needs data. */
    data object Restarting : StartupState
}

/**
 * The start-up order as one testable unit (KO-06, 7.2, 7.9, 8.5, 10.3). The steps are passed in, so the order and the
 * branches run on the JVM with fakes; `NcPlatform` passes the real ones.
 *
 * 1. [cleanUpUpdateCache]: leftover update APKs (no database).
 * 2. [completePendingTeardown], before any database is opened. `STILL_INCOMPLETE` ends the sequence with
 *    [StartupState.TeardownIncomplete]: nothing else runs, the database is never opened.
 * 3. [openDatabase]; then [onReady] gets [StartupState.Running], so the app can show data at once.
 * 4. [refreshReminders] (`ReminderService.refreshAndSchedule`), [applySyncInterval] (only when an account exists, the
 *    wiring decides), [recheckRemoteWipe] while the account
 *    is invalid: after `WIPED` or `WIPE_INCOMPLETE` the process is restarted ([restart]) and the sequence ends with
 *    [StartupState.Restarting].
 * 5. [checkForUpdate] (throttled to 24 hours by the update service). The sync of the app start is not here: spec 7.9 wants
 *    it only if the last attempt is older than 5 minutes or changes are waiting, and the app asks for it with
 *    `NcPlatform.onAppForeground()` from `MainActivity.onStart`.
 *
 * A failing step of 4 and 5 does not stop the following ones (the first three of them are repaired by the next start or
 * trigger); cancellation passes through. A failing step 2 or 3 is thrown: the app cannot run without them.
 */
internal class StartupSequence(
    private val cleanUpUpdateCache: () -> Unit,
    private val completePendingTeardown: suspend () -> PendingTeardownResult,
    private val openDatabase: suspend () -> Unit,
    private val refreshReminders: suspend () -> Unit,
    private val applySyncInterval: suspend () -> Unit,
    private val recheckRemoteWipe: suspend () -> AuthRejectionOutcome,
    private val checkForUpdate: suspend () -> Unit,
    private val restart: () -> Unit,
) {
    /** Runs the sequence; [onReady] is called with the first state the app can act on. Returns the final state. */
    suspend fun run(onReady: (StartupState) -> Unit): StartupState {
        quietly { cleanUpUpdateCache() }
        if (completePendingTeardown() == PendingTeardownResult.STILL_INCOMPLETE) {
            onReady(StartupState.TeardownIncomplete)
            return StartupState.TeardownIncomplete
        }
        openDatabase()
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
