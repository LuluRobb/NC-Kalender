package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.sync.SyncScheduler

/**
 * The steps that logout (7.11) and remote wipe (7.2) have in common: stop everything that works in the background,
 * then remove everything local. Device settings stay (7.11 step 6).
 */
class AccountTeardown(
    private val syncControl: SyncControl,
    private val syncScheduler: SyncScheduler,
    private val alarms: AlarmScheduler,
    private val notifier: ReminderNotifier,
    private val credentials: CredentialStore,
    private val pendingLogins: PendingLoginStore,
    private val databaseCloser: DatabaseCloser,
    private val wiper: LocalDataWiper,
) {
    /**
     * Stops the sync (7.11 step 2). [awaitRun] true cancels a running run and waits for it (logout); false only blocks
     * new runs (a wipe found by the run itself).
     */
    suspend fun stopBackgroundWork(awaitRun: Boolean) {
        if (awaitRun) syncControl.stopAndBlock() else syncControl.block()
        syncScheduler.cancelAll()
    }

    /**
     * Removes the alarm and notifications, the credentials and the running login, closes the database and deletes the
     * files (7.11 steps 4 and 5). Each step is tried even if an earlier one threw; the first exception is rethrown at
     * the end so the caller knows the wipe was incomplete.
     */
    fun eraseLocalData() {
        var failure: Throwable? = null
        val steps = listOf<() -> Unit>(
            { alarms.scheduleNext(null) },
            { notifier.cancelAll() },
            { credentials.clear() },
            { pendingLogins.clear() },
            { databaseCloser.close() },
            { wiper.wipeFiles() },
        )
        for (step in steps) {
            try {
                step()
            } catch (e: Exception) {
                if (failure == null) failure = e else failure.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }
}
