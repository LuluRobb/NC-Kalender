package de.lulurobb.nckalender.platform.account

import android.content.Context
import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.DatabaseCloser
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.NoOpDatabaseCloser
import de.lulurobb.nckalender.core.account.NoOpSyncControl
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.account.RegistryTeardownMarker
import de.lulurobb.nckalender.core.account.TeardownMarker
import de.lulurobb.nckalender.core.reminder.NoOpAlarmScheduler
import de.lulurobb.nckalender.core.reminder.NoOpReminderNotifier
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.core.sync.SyncVersionStore
import de.lulurobb.nckalender.platform.keystore.KeystoreCredentialStore
import de.lulurobb.nckalender.platform.keystore.KeystorePendingLoginStore
import de.lulurobb.nckalender.platform.sync.PrefsSyncVersionStore
import de.lulurobb.nckalender.platform.wipe.AndroidLocalDataWiper
import java.io.File
import java.time.Instant

/**
 * The factory of everything that belongs to ONE account slot (architektur 16.2, 16.5): the stores and ports of the slot [key]
 * over the names of [AccountSlotNames]. `NcPlatform` builds the ports of the slot it is bound to with it, the start-up
 * (`SlotHousekeeping`) builds those of the other slots. Nothing is cached; every call builds a small object that holds no
 * state of its own (the files and Keystore keys are the state).
 *
 * @param registry the account registry that holds the teardown marker of every slot.
 * @param now clock of the marker (the last use of the account that becomes active when the active one is marked).
 */
internal class SlotPorts(
    private val context: Context,
    private val registry: AccountRegistryStore,
    private val now: () -> Instant = { Instant.now() },
) {
    /** The app password of the slot, in `a<k>_credentials.bin` under the Keystore key `nck_a<k>_credentials` (KO-03). */
    fun credentials(key: AccountKey): CredentialStore {
        val names = AccountSlotNames.of(key)
        return KeystoreCredentialStore(context, names.credentialsFileName, names.credentialsAlias)
    }

    /** The running login of the slot, in `a<k>_pending_login.bin` under the Keystore key `nck_a<k>_pending_login` (7.2 step 4). */
    fun pendingLogin(key: AccountKey): PendingLoginStore {
        val names = AccountSlotNames.of(key)
        return KeystorePendingLoginStore(context, names.pendingLoginFileName, names.pendingLoginAlias)
    }

    /**
     * The wiper of the slot: database, objects, sync state and marker. [wipeSharedCaches] false (every slot that is not the one
     * in use) leaves the update and map caches, which belong to all accounts, alone.
     */
    fun wiper(key: AccountKey, wipeSharedCaches: Boolean = true): LocalDataWiper =
        AndroidLocalDataWiper.forSlot(context, AccountSlotNames.of(key), wipeSharedCaches)

    /** The sync version store of the slot, on the preferences file `nck_sync_state_a<k>`. */
    fun syncVersionStore(key: AccountKey): SyncVersionStore = PrefsSyncVersionStore(context, AccountSlotNames.of(key).syncStateFileName)

    /** The teardown marker of the slot: its entry in the registry (KO-06). */
    fun marker(key: AccountKey): TeardownMarker = RegistryTeardownMarker(registry, key, now)

    /** The folder of the large objects of the slot. */
    fun objectsDirectory(key: AccountKey): File = File(context.noBackupFilesDir, AccountSlotNames.of(key).objectsDirectoryName)

    /** The marker file of the event colour backfill of the slot (it lives as long as the database of the slot). */
    fun backfillMarker(key: AccountKey): File = File(context.noBackupFilesDir, AccountSlotNames.of(key).backfillMarkerName)

    /** The name of the database file of the slot. */
    fun databaseName(key: AccountKey): String = AccountSlotNames.of(key).databaseName

    /**
     * A teardown over the ports of the slot [key] that has no effect on the running process: no sync, no alarm, no
     * notification and, by default, no database to close (nothing of the slot is open). The start-up uses it to finish the logout or
     * wipe of a slot that was started earlier (16.9); the slot never is the one in use, so the shared caches stay.
     *
     * [databaseCloser] closes the database of the slot when one was opened on purpose: the logout of an inactive account
     * (`InactiveAccounts`) opens a temporary driver on the slot and hands its close here. The start-up opens nothing and
     * keeps the default.
     */
    fun inertTeardown(
        key: AccountKey,
        settings: SettingsService,
        remote: AccountRemote,
        databaseCloser: DatabaseCloser = NoOpDatabaseCloser,
    ): AccountTeardown =
        AccountTeardown(
            syncControl = NoOpSyncControl,
            syncScheduler = NoOpSyncScheduler,
            alarms = NoOpAlarmScheduler,
            notifier = NoOpReminderNotifier,
            credentials = credentials(key),
            pendingLogins = pendingLogin(key),
            databaseCloser = databaseCloser,
            wiper = wiper(key, wipeSharedCaches = false),
            settings = settings,
            marker = marker(key),
            remote = remote,
        )

    /**
     * Deletes all data of the slot [key]: files, folders and Keystore keys (credentials and pending login with both key
     * slots), but not its registry entry. Every step is tried; the first failure is thrown at the end. Idempotent. Used for
     * slots that belong to nobody (orphan sweep, 16.10).
     */
    fun erase(key: AccountKey) {
        var failure: Exception? = null
        for (step in listOf<() -> Unit>({ wiper(key, wipeSharedCaches = false).wipeFiles() }, { pendingLogin(key).clear() }, { credentials(key).clear() })) {
            try {
                step()
            } catch (e: Exception) {
                val first = failure
                if (first == null) failure = e else first.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }
}
