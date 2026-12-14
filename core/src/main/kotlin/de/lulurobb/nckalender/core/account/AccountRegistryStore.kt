package de.lulurobb.nckalender.core.account

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Port for the account registry (KO-01, KO-06 to KO-10). `:platform` implements it over one durable value in the device
 * preferences; [InMemoryAccountRegistryStore] is for tests and the UI-only phase.
 *
 * The registry is the one place that says which accounts exist, which one is active and which teardowns are pending. It
 * must be written durably (commit, not a lazy apply), because the process may be restarted right after a write (switch,
 * add, logout, KO-07).
 */
interface AccountRegistryStore {
    /** The current registry, or null while none exists (fresh install, or the single-account version before the one-time cleanup, KO-11). */
    val state: StateFlow<AccountRegistryState?>

    /**
     * Applies [transform] to the current registry and writes the result durably. Calls are serialized: [transform] always sees the
     * result of the previous call and must be a pure function (it may run once per call, but never concurrently). [state] changes
     * only after the write succeeded. Throws when the write fails (the registry stays as it was), and throws
     * [IllegalStateException] when no registry exists (use [initialise] first).
     */
    suspend fun update(transform: (AccountRegistryState) -> AccountRegistryState)

    /**
     * Creates the registry with [state] when none exists, durably. An existing registry is kept unchanged (so a second start-up
     * path cannot reset it). Throws when the write fails (then no registry exists, the caller retries at the next start).
     */
    suspend fun initialise(state: AccountRegistryState)
}

/**
 * Keeps the registry in memory only. [writeFailure] makes the next writes throw it, to test the failure paths: the state
 * stays unchanged then, like a failed durable write.
 */
class InMemoryAccountRegistryStore(initial: AccountRegistryState? = null) : AccountRegistryStore {
    private val current = MutableStateFlow(initial)
    private val writeLock = Mutex()

    @Volatile
    var writeFailure: Throwable? = null

    /** How many writes succeeded (initialise and update). */
    @Volatile
    var writeCount: Int = 0
        private set

    override val state: StateFlow<AccountRegistryState?> = current.asStateFlow()

    override suspend fun update(transform: (AccountRegistryState) -> AccountRegistryState) {
        writeLock.withLock {
            val before = checkNotNull(current.value) { "No account registry exists" }
            val after = transform(before)
            writeFailure?.let { throw it }
            current.value = after
            writeCount++
        }
    }

    override suspend fun initialise(state: AccountRegistryState) {
        writeLock.withLock {
            if (current.value != null) return
            writeFailure?.let { throw it }
            current.value = state
            writeCount++
        }
    }
}
