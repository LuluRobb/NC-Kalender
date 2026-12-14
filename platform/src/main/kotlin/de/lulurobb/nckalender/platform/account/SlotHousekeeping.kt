package de.lulurobb.nckalender.platform.account

import android.content.Context
import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import java.io.File
import java.security.KeyStore
import kotlin.coroutines.cancellation.CancellationException

/**
 * Where slot data can be found on the device (architektur 16.10): the names of files and folders and the aliases of
 * Keystore keys. The real one is [AndroidSlotInventory]; tests give lists.
 */
internal interface SlotInventory {
    /** The plain names of the entries in the database folder, in `noBackupFilesDir` and in the preferences folder. */
    fun fileNames(): List<String>

    /** The aliases of the Android Keystore of this app. */
    fun keystoreAliases(): List<String>
}

/** [SlotInventory] over the folders of the app and the AndroidKeyStore. */
internal class AndroidSlotInventory(private val context: Context) : SlotInventory {
    override fun fileNames(): List<String> {
        val folders = listOf(
            // The folder of the databases is where `getDatabasePath` puts any name.
            context.getDatabasePath("x").parentFile,
            context.noBackupFilesDir,
            File(context.applicationInfo.dataDir, "shared_prefs"),
        )
        return folders.flatMap { folder -> folder?.list()?.toList().orEmpty() }
    }

    override fun keystoreAliases(): List<String> =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.aliases().toList()
}

/**
 * The housekeeping of the slots at every start (architektur 16.9, 16.10), before the database is opened:
 *
 * - [completePendingTeardowns]: every registry entry with a logout or remote wipe that is not finished is finished with the
 *   ports of its own slot (`inertTeardown` of [SlotPorts]: no effect on sync, alarm, notification). Each one is tried; a
 *   failure of one does not stop the others. If at least one was finished, all notifications of the app are removed once.
 * - [sweepOrphans]: slot files and Keystore keys whose key has no registry entry and is not the slot [boundKey] this process
 *   uses are deleted (abandoned add slots, leftovers of a crash in the middle of a logout, files of a damaged registry).
 *
 * Both are idempotent and safe to repeat after a crash at any point.
 *
 * @param teardownOf the teardown of one slot with inert ports.
 * @param erase deletes all data of one slot, throws when something remains ([SlotPorts.erase]).
 * @param cancelNotifications removes all notifications of the app.
 */
internal class SlotHousekeeping(
    private val registry: AccountRegistryStore,
    private val boundKey: AccountKey,
    private val inventory: SlotInventory,
    private val teardownOf: (AccountKey) -> AccountTeardown,
    private val erase: (AccountKey) -> Unit,
    private val cancelNotifications: () -> Unit,
) {
    /**
     * Finishes all pending teardowns of the registry. [PendingTeardownResult.NONE_PENDING] when there was none (or no registry),
     * [PendingTeardownResult.COMPLETED] when all that were pending are finished, [PendingTeardownResult.STILL_INCOMPLETE] when
     * at least one could not be finished (its marker stays, the next call or start tries again).
     */
    suspend fun completePendingTeardowns(): PendingTeardownResult {
        val state = registry.state.value ?: return PendingTeardownResult.NONE_PENDING
        val pending = AccountRegistryRules.pendingTeardowns(state)
        if (pending.isEmpty()) return PendingTeardownResult.NONE_PENDING
        var incomplete = false
        var finished = false
        for (entry in pending) {
            val result = try {
                teardownOf(entry.key).completePendingTeardown()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PendingTeardownResult.STILL_INCOMPLETE
            }
            when (result) {
                PendingTeardownResult.STILL_INCOMPLETE -> incomplete = true
                PendingTeardownResult.COMPLETED -> finished = true
                PendingTeardownResult.NONE_PENDING -> Unit
            }
        }
        if (finished) {
            try {
                cancelNotifications()
            } catch (_: Exception) {
                // Best effort: a stale notification is harmless.
            }
        }
        return if (incomplete) PendingTeardownResult.STILL_INCOMPLETE else PendingTeardownResult.COMPLETED
    }

    /**
     * Deletes the slots that belong to nobody and returns their keys. With [includeBound] false (the normal start) the slot of
     * this process is kept even when it has no entry yet (an empty slot of the setup, or a finished setup whose registry entry
     * is still to be written, 16.12). With [includeBound] true (no registry existed, the keys of the slots are not trustworthy)
     * every slot on the device goes. Every slot is tried; the first failure is thrown after the last one.
     */
    fun sweepOrphans(includeBound: Boolean = false): Set<AccountKey> {
        val state = registry.state.value ?: AccountRegistryState()
        val found = foundKeys()
        val orphans = AccountRegistryRules.orphanKeys(state, if (includeBound) NO_SLOT else boundKey, found)
        var failure: Exception? = null
        for (key in orphans) {
            try {
                erase(key)
            } catch (e: Exception) {
                val first = failure
                if (first == null) failure = e else first.addSuppressed(e)
            }
        }
        failure?.let { throw it }
        return orphans
    }

    /** The keys of all slots that leave files or Keystore keys on the device. */
    internal fun foundKeys(): Set<AccountKey> =
        (inventory.fileNames().mapNotNull(AccountSlotNames::keyOfFile) + inventory.keystoreAliases().mapNotNull(AccountSlotNames::keyOfAlias)).toSet()

    private companion object {
        /** No slot is the bound one: used for the sweep of everything. Keys start at 1. */
        const val NO_SLOT: AccountKey = 0
    }
}
