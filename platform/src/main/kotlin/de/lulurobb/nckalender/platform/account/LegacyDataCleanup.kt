package de.lulurobb.nckalender.platform.account

import android.app.NotificationManager
import android.content.Context
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.platform.keystore.KeystoreCredentialStore
import de.lulurobb.nckalender.platform.keystore.KeystorePendingLoginStore
import de.lulurobb.nckalender.platform.sync.PrefsSyncVersionStore
import de.lulurobb.nckalender.platform.wipe.AndroidLocalDataWiper
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * What a run of [LegacyDataCleanup] gives back. [oldCredentials] are the app password and address of the single-account
 * version, read BEFORE they were deleted and kept in memory only: the caller revokes the app password with them in the
 * background ([LegacyDataCleanup.revokeOldPassword]). Null when the old installation had none (fresh install), or when they
 * could not be read ([oldPasswordUnreadable]).
 *
 * @property oldPasswordUnreadable the old credentials could not be read right now (a transient Keystore failure) and were
 *   deleted unread: the old app password cannot be revoked any more. The notice "revoke failed" was set before they were deleted.
 * @property noticeWasPending the notice `revokeFailedNoticePending` was already set before the cleanup set it (see
 *   [LegacyDataCleanup] step 7): a confirmed revoke must then leave it set.
 */
internal class LegacyCleanupResult(
    val oldCredentials: Credentials?,
    val oldPasswordUnreadable: Boolean = false,
    val noticeWasPending: Boolean = false,
) {
    override fun toString(): String =
        "LegacyCleanupResult(credentials=${if (oldCredentials == null) "none" else "hidden"}, unreadable=$oldPasswordUnreadable)"
}

/**
 * The one-time removal of the data of the single-account version (KO-11, architektur 16.11). The owner decided that the old
 * local data is NOT adopted: the data goes, the user logs in again. It runs at the start while the account registry does not
 * exist (also when it is damaged, 16.12), and ends by writing the empty registry, which says "done".
 *
 * Steps (each one is idempotent; every one is tried even if an earlier one failed, the first failure is thrown at the end):
 * 1. Read the old credentials into memory (for the revoke afterwards). A failure only means "no revoke"; when the credentials
 *    are only temporarily unreadable ([CredentialsUnavailableException]) they are deleted unread later, so the old app password
 *    stays on the server: the notice "revoke failed" is set for that (step 7).
 * 2. [wiper] with the old default names: `nckalender.db` with side files, `objects/`, the caches, the map cache.
 * 3. [pendingLogin] clear (the file and both old Keystore keys).
 * 4. The old sync state preferences and the old backfill marker file ([deleteSyncState], [deleteBackfillMarker]).
 * 5. Alarm, background work and notifications are cancelled ([cancelAlarm], [cancelWork], [cancelNotifications]); the setting
 *    flags `teardownPending` and `wipeNoticePending` of the old version are reset ([resetFlags]). Device settings stay.
 * 6. [sweepSlots]: any slot data that is on the device without a registry (a damaged registry): no slot of such a state can be
 *    trusted, all accounts must log in again (16.12).
 * 7. [credentials] clear (file and both old Keystore keys), LAST and only when all steps before succeeded, so a repeated run
 *    can still read the old app password for the revoke. Just BEFORE it, when there is an old app password (read, or unreadable),
 *    [markRevokeUncertain] sets the notice "revoke failed" (`revokeFailedNoticePending`) and tells whether it was set already. The
 *    revoke itself runs in the background after the start-up went on and needs up to 5 seconds; if the process dies in that window
 *    the password is gone and the user is told by the notice anyway (the cost is a notice that was not needed when the revoke
 *    would have worked). After a confirmed revoke the caller takes the notice back, unless [LegacyCleanupResult.noticeWasPending].
 *    Residual risk: a failure between this step and the registry write repeats the cleanup; the old password cannot be read then
 *    and the notice stays, which is correct.
 * 8. Only when every step succeeded, [registry] gets the empty registry (`initialise`). A crash or failure before leaves it
 *    missing and the whole cleanup runs again at the next start.
 *
 * A failure is thrown as the first exception with the others attached as suppressed; the registry stays missing and
 * [de.lulurobb.nckalender.platform.startup.StartupSequence] reports "teardown incomplete" with a retry.
 */
internal class LegacyDataCleanup(
    private val registry: AccountRegistryStore,
    private val credentials: CredentialStore,
    private val pendingLogin: PendingLoginStore,
    private val wiper: LocalDataWiper,
    private val deleteSyncState: () -> Unit,
    private val deleteBackfillMarker: () -> Unit,
    private val cancelAlarm: () -> Unit,
    private val cancelWork: () -> Unit,
    private val cancelNotifications: () -> Unit,
    private val resetFlags: () -> Unit,
    private val sweepSlots: () -> Unit,
    private val markRevokeUncertain: () -> Boolean = { false },
) {
    /** True while the cleanup is still to be done: the registry does not exist. */
    fun needed(): Boolean = registry.state.value == null

    /** Runs the cleanup (see the class comment). Throws when a step failed; nothing is written to the registry then. */
    suspend fun run(): LegacyCleanupResult {
        var unreadable = false
        val old = try {
            credentials.load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: CredentialsUnavailableException) {
            // The old password may well exist; it is deleted below and cannot be revoked any more.
            unreadable = true
            null
        } catch (_: Exception) {
            null
        }
        var failure: Exception? = null
        var noticeWasPending = false
        fun attempt(step: () -> Unit) {
            try {
                step()
            } catch (e: Exception) {
                val first = failure
                if (first == null) failure = e else first.addSuppressed(e)
            }
        }
        attempt { wiper.wipeFiles() }
        attempt { pendingLogin.clear() }
        attempt { deleteSyncState() }
        attempt { deleteBackfillMarker() }
        attempt { cancelAlarm() }
        attempt { cancelWork() }
        attempt { cancelNotifications() }
        attempt { resetFlags() }
        attempt { sweepSlots() }
        if (failure == null && (old != null || unreadable)) attempt { noticeWasPending = markRevokeUncertain() }
        if (failure == null) attempt { credentials.clear() }
        failure?.let { throw it }
        registry.initialise(AccountRegistryState())
        return LegacyCleanupResult(old, unreadable, noticeWasPending)
    }

    companion object {
        /** The longest time the revoke of the old app password may take. */
        const val REVOKE_TIMEOUT_MILLIS = 5_000L

        /**
         * Builds the cleanup of the app over the real stores and ports with the old default names of the single-account
         * version. [sweepSlots] removes every slot of the new layout that exists without a registry.
         */
        fun forApp(
            context: Context,
            registry: AccountRegistryStore,
            settings: SettingsService,
            alarms: AlarmScheduler,
            work: SyncScheduler,
            sweepSlots: () -> Unit,
        ): LegacyDataCleanup =
            LegacyDataCleanup(
                registry = registry,
                credentials = KeystoreCredentialStore(context),
                pendingLogin = KeystorePendingLoginStore(context),
                wiper = AndroidLocalDataWiper(context),
                deleteSyncState = { AndroidLocalDataWiper.deletePreferences(context, PrefsSyncVersionStore.FILE_NAME) },
                deleteBackfillMarker = { AndroidLocalDataWiper.deleteFiles(listOf(File(context.noBackupFilesDir, LEGACY_BACKFILL_MARKER))) },
                cancelAlarm = { alarms.scheduleNext(null) },
                cancelWork = { work.cancelAll() },
                cancelNotifications = { context.getSystemService(NotificationManager::class.java)?.cancelAll() },
                resetFlags = { settings.update { it.copy(teardownPending = false, wipeNoticePending = false) } },
                sweepSlots = sweepSlots,
                markRevokeUncertain = {
                    val wasPending = settings.settings.value.revokeFailedNoticePending
                    settings.setRevokeFailedNoticePending(true)
                    wasPending
                },
            )

        /** The marker file of the event colour backfill of the single-account version. */
        const val LEGACY_BACKFILL_MARKER = "event_color_backfill.done"

        /** The revoke of the app password of [remote]: true when the server confirmed it. For [revokeOldPassword]. */
        fun revokerOf(remote: AccountRemote): suspend (Credentials) -> Boolean =
            { creds -> remote.appPassword(creds.server, creds).revoke() is DavResult.Ok }

        /**
         * Revokes the old app password with the credentials that were read before the cleanup (best effort, KO-11): [revoke]
         * has [timeoutMillis] and its failure, a timeout and an exception all mean `false`. Returns true only when the
         * server confirmed the revoke; the caller sets the notice "revoke failed" (`revokeFailedNoticePending`) on false.
         * Cancellation passes through.
         */
        suspend fun revokeOldPassword(
            credentials: Credentials,
            revoke: suspend (Credentials) -> Boolean,
            timeoutMillis: Long = REVOKE_TIMEOUT_MILLIS,
        ): Boolean =
            try {
                withTimeoutOrNull(timeoutMillis) { revoke(credentials) } ?: false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
    }
}
