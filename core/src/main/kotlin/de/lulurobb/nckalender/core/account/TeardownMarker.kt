package de.lulurobb.nckalender.core.account

import java.time.Instant

/**
 * Port for the durable marker of a started and not finished logout or remote wipe of ONE account (KO-06, KO-10, 7.11). The
 * [AccountTeardown] of that account sets it first, removes it last, and at the next start finishes every account that still
 * has one, before any database is opened.
 *
 * Every call may suspend (the registry write is serialized). The marker must be durable when [mark] returns.
 */
interface TeardownMarker {
    /** What is pending for the account, or null when nothing is. */
    suspend fun pendingKind(): TeardownKind?

    /**
     * Marks the teardown as started. Idempotent; a remote wipe is never downgraded to a logout. Throws when the marker could not be
     * written.
     */
    suspend fun mark(kind: TeardownKind)

    /** The teardown is finished: removes the marker, and with it the account itself (it is gone). Idempotent. Throws when it could not be written. */
    suspend fun complete()
}

/**
 * The marker of the account slot [key] in the [AccountRegistryStore] (KO-06, KO-10).
 *
 * [mark] sets the teardown of the entry and, when the account is the active one, makes the most recently used other ready
 * account active (or none) in the same write ([AccountRegistryRules.markTeardown]), so a crash right after it never starts
 * the app in the account that is being removed. [complete] removes the entry ([AccountRegistryRules.completeTeardown]).
 *
 * @param now clock for the last-use time of the account that becomes active.
 */
class RegistryTeardownMarker(
    private val store: AccountRegistryStore,
    private val key: AccountKey,
    private val now: () -> Instant = { Instant.now() },
) : TeardownMarker {
    override suspend fun pendingKind(): TeardownKind? = store.state.value?.accounts?.firstOrNull { it.key == key }?.teardown

    override suspend fun mark(kind: TeardownKind) {
        val at = now()
        store.update { AccountRegistryRules.markTeardown(it, key, kind, at) }
    }

    override suspend fun complete() {
        store.update { AccountRegistryRules.completeTeardown(it, key) }
    }
}
