package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.account.SyncControl
import de.lulurobb.nckalender.model.account.AccountActionResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/**
 * Leaves the slot of this process for another one (KO-07, KO-08, architektur 16.6 and 16.7): [switchTo] another account,
 * [beginAdd] a new account (an empty slot) and [cancelAdd] (back to the account that was active). All three share one
 * sequence in the OLD process, in this order:
 *
 * 1. set the "leaving" flag ([leaving]: from now on the slot refuses new database work, `SlotGuard`);
 * 2. [SyncControl.stopAndBlock] with [stopTimeout] (10 s), then [SyncControl.block] if that took too long or failed;
 * 3. cancel all background work, the alarm, the reminder notifications and the change notifications;
 * 4. forget the time of the last update check (the new process checks again at its start);
 * 5. write the registry once ([AccountRegistryRules.switchTo], `beginAdd` or `cancelAdd`); a cancel of an add first revokes the
 *    candidate app password of the running login, best effort, 5 s;
 * 6. [restart] the process.
 *
 * Crash safety. Until the registry write (5) nothing durable changed except the cleared time of the last update check, so a
 * crash or kill anywhere before it leaves the registry as it was: the next start binds the old slot again and sets up alarms,
 * work and the sync interval (the locks and the flag lived in the process only). A failure of a step before the write is
 * undone: the flag is cleared, the sync is unblocked, the reminders are planned again, the sync interval is set again, the
 * time of the last update check is restored, and the result is [AccountActionResult.FAILED]. The write is all-or-nothing
 * ([AccountRegistryStore.update]); when it fails the same undo runs. After a successful write there is no way back: a crash
 * before or during the restart ends in the new state (the target slot, the empty add slot, or the previous account), which
 * is what the user asked for; the slot left behind by an add that was cancelled has no registry entry and the orphan sweep of
 * the next start deletes it. The revoke happens before the write, so a crash after it leaves the old state with a candidate
 * that was revoked already (the running login stays and the user can cancel again).
 *
 * The whole operation is shielded from cancellation of the caller: a half done leave would be worse than a finished one.
 * [lock] is the one lock of the account operations of this process, shared with the logout of the active account and of
 * inactive accounts (`InactiveAccounts`): an operation that finds it taken answers [AccountActionResult.BUSY] and changes
 * nothing. After a successful write the lock is NOT released: the process is about to end, and no other operation may start
 * in between ([restart] runs exactly once).
 *
 * Everything the sequence touches is passed in as a port, so the order and the undo run on the JVM with fakes
 * (`NcPlatform` passes the real ones).
 *
 * @param boundKey the slot of this process.
 * @param leaving sets or clears the "leaving" flag of the slot guard.
 * @param cancelWork cancels the periodic and one-time background work.
 * @param cancelAlarm cancels the one exact alarm of the next reminder.
 * @param cancelReminderNotifications removes the reminder notifications.
 * @param cancelChangeNotifications removes the change notifications.
 * @param readLastUpdateCheck the time of the last update check, to restore it on an undo.
 * @param writeLastUpdateCheck stores the time of the last update check (null = never).
 * @param rescheduleReminders plans the reminders and the alarm again (undo).
 * @param applySyncInterval sets the background sync interval again (undo); the caller decides whether an account exists.
 * @param pendingLogin the running login of the slot, source of the candidate app password of a cancelled add.
 * @param revokeCandidate revokes an app password on the server, true when the server confirmed.
 * @param onRevokeFailed called when a candidate app password could not be revoked (the user is told once, KO-06).
 * @param restart restarts the process ([de.lulurobb.nckalender.platform.system.ProcessRestart]); called once, after the write.
 */
internal class AccountSwitcher(
    private val registry: AccountRegistryStore,
    private val boundKey: AccountKey,
    private val lock: Mutex,
    private val leaving: (Boolean) -> Unit,
    private val syncControl: SyncControl,
    private val cancelWork: () -> Unit,
    private val cancelAlarm: () -> Unit,
    private val cancelReminderNotifications: () -> Unit,
    private val cancelChangeNotifications: () -> Unit,
    private val readLastUpdateCheck: () -> Long?,
    private val writeLastUpdateCheck: (Long?) -> Unit,
    private val rescheduleReminders: suspend () -> Unit,
    private val applySyncInterval: suspend () -> Unit,
    private val pendingLogin: PendingLoginStore,
    private val revokeCandidate: suspend (baseUrl: String, credentials: Credentials) -> Boolean,
    private val onRevokeFailed: () -> Unit,
    private val restart: () -> Unit,
    private val now: () -> Instant = { Instant.now() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stopTimeout: Duration = Duration.ofSeconds(10),
    private val revokeTimeout: Duration = Duration.ofSeconds(5),
) {
    /**
     * Makes the account [key] the active one and restarts into it (KO-07). [AccountActionResult.DONE] when it is the account of
     * this process already (nothing to do), [AccountActionResult.FAILED] for an unknown account, an account in teardown, and
     * while an add is running (use [cancelAdd]); [AccountActionResult.BUSY] while another account operation runs.
     */
    suspend fun switchTo(key: AccountKey): AccountActionResult =
        run(
            precondition = { state ->
                val target = state.accounts.firstOrNull { it.key == key }
                when {
                    target == null || !target.ready -> AccountActionResult.FAILED
                    !hasEntry(state, boundKey) -> AccountActionResult.FAILED
                    key == boundKey -> AccountActionResult.DONE
                    else -> null
                }
            },
            beforeWrite = {},
            transform = { state -> AccountRegistryRules.switchTo(state, key, now()) },
        )

    /**
     * Starts adding an account (KO-08): the next free slot becomes active, the account of this process the return target, and the
     * process restarts into the empty slot. Refused ([AccountActionResult.FAILED]) while the slot of this process has no account
     * (an add or the first setup is running already).
     */
    suspend fun beginAdd(): AccountActionResult =
        run(
            precondition = { state -> if (hasReadyEntry(state, boundKey)) null else AccountActionResult.FAILED },
            beforeWrite = {},
            transform = { state -> AccountRegistryRules.beginAdd(state) },
        )

    /**
     * Cancels an add (KO-08): revokes the candidate app password of the running login (best effort), makes the account that was
     * active before active again and restarts into it. Refused ([AccountActionResult.FAILED]) unless an add is running.
     */
    suspend fun cancelAdd(): AccountActionResult =
        run(
            precondition = { state ->
                if (!hasEntry(state, boundKey) && AccountRegistryRules.cancelAdd(state) != state) null else AccountActionResult.FAILED
            },
            beforeWrite = { revokeCandidateOfPendingLogin() },
            transform = { state -> AccountRegistryRules.cancelAdd(state) },
        )

    private suspend fun run(
        precondition: (AccountRegistryState) -> AccountActionResult?,
        beforeWrite: suspend () -> Unit,
        transform: (AccountRegistryState) -> AccountRegistryState,
    ): AccountActionResult {
        if (!lock.tryLock()) return AccountActionResult.BUSY
        var keepLocked = false
        try {
            return withContext(NonCancellable + ioDispatcher) {
                val state = registry.state.value ?: return@withContext AccountActionResult.FAILED
                precondition(state)?.let { return@withContext it }
                leave(beforeWrite, transform).also {
                    // Decided inside the shielded block: a caller that was cancelled meanwhile must not release the lock of a leave that restarts.
                    keepLocked = it == AccountActionResult.RESTARTING
                }
            }
        } finally {
            if (!keepLocked) lock.unlock()
        }
    }

    private suspend fun leave(beforeWrite: suspend () -> Unit, transform: (AccountRegistryState) -> AccountRegistryState): AccountActionResult {
        var previousUpdateCheck: Long? = null
        var updateCheckRead = false
        try {
            leaving(true)
            stopSync()
            cancelWork()
            cancelAlarm()
            cancelReminderNotifications()
            cancelChangeNotifications()
            previousUpdateCheck = readLastUpdateCheck()
            updateCheckRead = true
            writeLastUpdateCheck(null)
            beforeWrite()
            var changed = false
            registry.update { current -> transform(current).also { changed = it != current } }
            // The registry did not change (it moved on since the check): nothing to restart into.
            check(changed) { "The account registry did not change" }
        } catch (_: Exception) {
            undo(previousUpdateCheck, updateCheckRead)
            return AccountActionResult.FAILED
        }
        try {
            restart()
        } catch (_: Exception) {
            // The registry is written. The restart posts its own fallback kill first; the next start comes up in the new slot.
        }
        return AccountActionResult.RESTARTING
    }

    private suspend fun stopSync() {
        try {
            val stopped = withTimeoutOrNull(stopTimeout.toMillis()) { syncControl.stopAndBlock() }
            if (stopped == null) syncControl.block()
        } catch (_: Exception) {
            // A failing stop is not fatal as long as new runs are refused; if that fails too the exception ends the leave (undo).
            syncControl.block()
        }
    }

    /** Takes back everything that was done before the registry write. Every step is tried; none stops the others. */
    private suspend fun undo(previousUpdateCheck: Long?, updateCheckRead: Boolean) {
        attempt { leaving(false) }
        attempt { syncControl.unblock() }
        attempt { rescheduleReminders() }
        attempt { applySyncInterval() }
        if (updateCheckRead) attempt { writeLastUpdateCheck(previousUpdateCheck) }
    }

    private inline fun attempt(step: () -> Unit) {
        try {
            step()
        } catch (_: Exception) {
            // Best effort: the next start repairs alarms, work and the interval anyway.
        }
    }

    /** Revokes the candidate of the running login, when there is one; a failure sets the notice and never stops the cancel. */
    private suspend fun revokeCandidateOfPendingLogin() {
        val login = try {
            pendingLogin.load()
        } catch (_: Exception) {
            // Not readable right now: the abandoned slot is deleted at the next start; the device entry may remain.
            return
        } ?: return
        val candidate = login.candidate ?: return
        val revoked = try {
            withTimeoutOrNull(revokeTimeout.toMillis()) { revokeCandidate(login.baseUrl, candidate) } ?: false
        } catch (_: Exception) {
            false
        }
        if (!revoked) attempt { onRevokeFailed() }
    }

    private fun hasEntry(state: AccountRegistryState, key: AccountKey): Boolean = state.accounts.any { it.key == key }

    private fun hasReadyEntry(state: AccountRegistryState, key: AccountKey): Boolean = state.accounts.any { it.key == key && it.ready }
}
