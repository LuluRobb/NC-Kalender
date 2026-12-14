package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Copies the account row of the slot [key] into the registry (KO-01, architektur 16.3, invariant 6): the row in the database
 * of the slot is the source of truth, the registry entry is its image for the account list, the duplicate check and the
 * choice of the active account. This is also how a newly set up account enters the registry
 * ([AccountRegistryRules.mirror] creates an entry only for the slot the process is bound to) and how the `returnToKey` of
 * an add is cleared (16.7).
 *
 * [start] reads the row once at once and again after every change of it ([changes]). A failing registry write is tried again
 * after a pause (a few times); a later change or the next start copies the row anyway, because the whole row is copied each
 * time and the registry rules do nothing when it is already there.
 *
 * @param changes emits whenever the account row may have changed (also once at the start); the value is not used.
 * @param readRecord reads the account row; null when there is none (before the setup, after a teardown).
 * @param retryDelaysMillis pauses before the retries of a failed registry write.
 */
internal class RegistryMirror(
    private val key: AccountKey,
    private val registry: AccountRegistryStore,
    private val changes: Flow<*>,
    private val readRecord: suspend () -> AccountRecord?,
    private val retryDelaysMillis: List<Long> = listOf(1_000L, 5_000L, 30_000L),
) {
    private var job: Job? = null

    /** Starts mirroring in [scope]; a second call does nothing. */
    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            try {
                changes.collectLatest { mirrorOnce() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The database went away (logout or wipe): there is nothing left to mirror in this process.
            }
        }
    }

    /** Copies the row now, with the retries; used by [start] and by tests. */
    suspend fun mirrorOnce() {
        for (attempt in 0..retryDelaysMillis.size) {
            try {
                val record = readRecord() ?: return
                registry.update { AccountRegistryRules.mirror(it, key, record) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (attempt == retryDelaysMillis.size) return
                delay(retryDelaysMillis[attempt])
            }
        }
    }
}
