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
 *   Only a teardown of the slot [boundKey] that stays incomplete blocks the start; one of another slot is hidden, stays
 *   pending and is retried ([retryDeferredTeardowns], and at every start).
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
    /** The slots whose teardown could not be finished at the last start and which do not block it (see [completePendingTeardowns]). */
    @Volatile
    private var deferred: Set<AccountKey> = emptySet()

    /** The keys of the other slots whose teardown is still pending after the last [completePendingTeardowns] or [retryDeferredTeardowns]. */
    internal val deferredKeys: Set<AccountKey> get() = deferred

    /**
     * Finishes all pending teardowns of the registry, each with the ports of its own slot. Only the teardown of the slot [boundKey]
     * that this process uses blocks the start: [PendingTeardownResult.STILL_INCOMPLETE] when it could not be finished (the database
     * of that slot must not be opened before). A teardown of any other slot that could not be finished does not block anything:
     * its entry is hidden from the account list anyway ([AccountRegistryRules.listItems] lists ready entries only), its marker
     * stays, it is remembered in [deferredKeys] and finished by [retryDeferredTeardowns] and by the next start.
     *
     * [PendingTeardownResult.NONE_PENDING] when nothing was pending or finished (or no registry), [PendingTeardownResult.COMPLETED]
     * when at least one was finished and none of the bound slot is left.
     */
    suspend fun completePendingTeardowns(): PendingTeardownResult {
        val state = registry.state.value ?: return PendingTeardownResult.NONE_PENDING
        val pending = AccountRegistryRules.pendingTeardowns(state)
        if (pending.isEmpty()) return PendingTeardownResult.NONE_PENDING
        var boundIncomplete = false
        var finished = false
        val stuck = mutableSetOf<AccountKey>()
        for (entry in pending) {
            when (finish(entry.key)) {
                PendingTeardownResult.STILL_INCOMPLETE -> if (entry.key == boundKey) boundIncomplete = true else stuck += entry.key
                PendingTeardownResult.COMPLETED -> finished = true
                PendingTeardownResult.NONE_PENDING -> Unit
            }
        }
        deferred = stuck
        if (finished) quietlyCancelNotifications()
        return when {
            boundIncomplete -> PendingTeardownResult.STILL_INCOMPLETE
            finished -> PendingTeardownResult.COMPLETED
            else -> PendingTeardownResult.NONE_PENDING
        }
    }

    /**
     * One more try for the teardowns that [completePendingTeardowns] left pending (other slots only), for the background after the
     * start. Never touches the bound slot, never removes notifications (the app is running), never throws except for cancellation.
     */
    suspend fun retryDeferredTeardowns() {
        val stillStuck = mutableSetOf<AccountKey>()
        for (key in deferred.sorted()) {
            if (key == boundKey) continue
            if (finish(key) == PendingTeardownResult.STILL_INCOMPLETE) stillStuck += key
        }
        deferred = stillStuck
    }

    /** The teardown of one slot with its own ports; an exception counts as "still incomplete", cancellation passes through. */
    private suspend fun finish(key: AccountKey): PendingTeardownResult =
        try {
            teardownOf(key).completePendingTeardown()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PendingTeardownResult.STILL_INCOMPLETE
        }

    private fun quietlyCancelNotifications() {
        try {
            cancelNotifications()
        } catch (_: Exception) {
            // Best effort: a stale notification is harmless.
        }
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
