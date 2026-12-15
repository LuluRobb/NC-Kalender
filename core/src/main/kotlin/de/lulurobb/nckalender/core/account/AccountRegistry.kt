package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import java.time.Instant

/**
 * The key of an account slot (KO-01, KO-06): 1, 2, 3, ... Handed out once from [AccountRegistryState.nextKey] and never
 * reused, so a leftover file or Keystore alias of a removed account can never be mistaken for a new account's data.
 */
typealias AccountKey = Int

/**
 * One account as the registry knows it (KO-01, KO-07). The source of truth for an account is the account row in its own
 * database; the registry holds a copy ([AccountRegistryRules.mirror]) so that the list, the duplicate check and the
 * choice of the active account need no open database of another slot.
 *
 * @property userId from the principal of the server, never built from the login name (KO-08 duplicate check).
 * @property authInvalid cached "login rejected" (KO-04). Noticed only for the active account; others show the cache (KO-09).
 * @property lastActiveAt when the account was last the active one; chooses the most recently used account (KO-06, KO-10).
 * @property teardown a logout or remote wipe of this account was started and is not finished (KO-06, KO-10, 7.11);
 *   such an entry is never active, never the return target, not in the list and not a duplicate.
 * @property serverColor the cached accent color of the server as ARGB, null = none (DA-01, written by the `ServerThemeService`, kept by [AccountRegistryRules.mirror], gone with the entry).
 *
 * [toString] hides server, login name, user id and display name (SE-02).
 */
data class RegisteredAccount(
    val key: AccountKey,
    val server: String,
    val loginName: String,
    val userId: String,
    val displayName: String?,
    val authInvalid: Boolean,
    val lastActiveAt: Instant,
    val teardown: TeardownKind? = null,
    val serverColor: Int? = null,
) {
    /** The entry is a usable account: no teardown pending. */
    val ready: Boolean get() = teardown == null

    override fun toString(): String = "RegisteredAccount(key=$key, authInvalid=$authInvalid, teardown=$teardown)"
}

/**
 * The whole registry (KO-01, KO-06 to KO-10): the known accounts and which slot the app uses.
 *
 * Invariants (kept by [AccountRegistryRules], checked by its tests):
 * - [nextKey] is above every key of [accounts] and above [activeKey] and [returnToKey]; keys are never reused.
 * - [activeKey] is the slot the app opens at the next start. It is null (no account, the setup screen shows) or the key of a
 *   ready entry, or - while an account is being added (KO-08) - the key of a slot that has no entry yet.
 * - [returnToKey] is null or the key of a ready entry, and is set only while the slot of [activeKey] has no entry yet
 *   (an add is in progress): cancelling the add returns there.
 * - at most one entry per key.
 */
data class AccountRegistryState(
    val accounts: List<RegisteredAccount> = emptyList(),
    val activeKey: AccountKey? = null,
    val returnToKey: AccountKey? = null,
    val nextKey: AccountKey = 1,
)

/**
 * The transitions of the registry as pure functions (KO-01, KO-06 to KO-10). Every function returns the new state; an
 * impossible request (unknown or not ready account, ...) returns the given state unchanged, so a caller sees "nothing
 * to write" with an equality check. Nothing here does I/O or reads a clock; times are passed in.
 */
object AccountRegistryRules {
    /** The slot used when no registry exists yet (fresh install, before the one-time cleanup, KO-11). */
    const val FIRST_KEY: AccountKey = 1

    /**
     * The slot this process binds to at construction (KO-01): the active key, else the next free key (an empty slot for the
     * setup), and [FIRST_KEY] while the registry is missing. A pure read.
     */
    fun boundKey(state: AccountRegistryState?): AccountKey = state?.let { it.activeKey ?: it.nextKey } ?: FIRST_KEY

    /**
     * Starts adding an account (KO-08): the next free key becomes active (an empty slot, no entry yet) and the key counter
     * moves on. [AccountRegistryState.returnToKey] is the account that was active, so that cancelling returns there. When an
     * add is already running (the active slot has no entry), the earlier return target is kept and the abandoned slot is left
     * to the orphan sweep ([orphanKeys]).
     */
    fun beginAdd(state: AccountRegistryState): AccountRegistryState {
        val active = state.activeKey
        val activeEntry = active?.let { state.entry(it) }
        val returnTo = when {
            activeEntry != null && activeEntry.ready -> activeEntry.key
            else -> state.returnToKey?.takeIf { state.entry(it)?.ready == true }
        }
        return state.copy(activeKey = state.nextKey, returnToKey = returnTo, nextKey = state.nextKey + 1)
    }

    /**
     * Cancels an add (KO-08): back to the account that was active before; when it is gone, to the most recently used ready
     * account, else to none. The abandoned slot stays without an entry and is removed by the orphan sweep ([orphanKeys]).
     * Does nothing unless an add is in progress (the active slot has no entry).
     */
    fun cancelAdd(state: AccountRegistryState): AccountRegistryState {
        if (!state.addInProgress()) return state
        val target = state.returnToKey?.let { state.entry(it) }?.takeIf { it.ready } ?: state.mostRecentlyUsed(excluding = null)
        return state.copy(activeKey = target?.key, returnToKey = null)
    }

    /**
     * Switches to [target] (KO-07): it becomes active and gets [now] as last use; the account that was active gets [now] too.
     * Refused (unchanged) for an unknown account, an account in teardown, or the account that is active already.
     */
    fun switchTo(state: AccountRegistryState, target: AccountKey, now: Instant): AccountRegistryState {
        val entry = state.entry(target) ?: return state
        if (!entry.ready || state.activeKey == target) return state
        val leaving = state.activeKey
        val accounts = state.accounts.map {
            when (it.key) {
                target -> it.copy(lastActiveAt = now)
                leaving -> it.copy(lastActiveAt = now)
                else -> it
            }
        }
        return state.copy(accounts = accounts, activeKey = target, returnToKey = null)
    }

    /**
     * Copies the account row of slot [key] into the registry (KO-01, source of truth is the row). [record] null (no row yet or
     * not readable) changes nothing: an entry is removed only by [completeTeardown].
     *
     * - A known ready entry gets the new server, login name, user id, display name and state ([AccountRecord.state] AUTH_INVALID
     *   = [RegisteredAccount.authInvalid]); its last use and server color stay. An entry in teardown is left alone.
     * - A new entry is created only for the slot the app is bound to: the active slot ([beginAdd]) or, with no active account, the
     *   next free key. It is active then, [AccountRegistryState.returnToKey] is cleared (the add is finished, KO-08) and the key
     *   counter moves above it. Its last use is the creation time of the account. A mirror of any other new key is ignored.
     */
    fun mirror(state: AccountRegistryState, key: AccountKey, record: AccountRecord?): AccountRegistryState {
        if (record == null) return state
        val existing = state.entry(key)
        if (existing != null) {
            if (!existing.ready) return state
            val updated = existing.copy(
                server = record.serverUrl,
                loginName = record.loginName,
                userId = record.userId,
                displayName = record.displayName,
                authInvalid = record.state == AccountState.AUTH_INVALID,
            )
            val accounts = state.accounts.map { if (it.key == key) updated else it }
            return state.copy(accounts = accounts, returnToKey = if (state.activeKey == key) null else state.returnToKey)
        }
        val bound = boundKey(state)
        if (key != bound) return state
        val created = RegisteredAccount(
            key = key,
            server = record.serverUrl,
            loginName = record.loginName,
            userId = record.userId,
            displayName = record.displayName,
            authInvalid = record.state == AccountState.AUTH_INVALID,
            lastActiveAt = record.createdAt,
        )
        return state.copy(
            accounts = state.accounts + created,
            activeKey = key,
            returnToKey = null,
            nextKey = maxOf(state.nextKey, key + 1),
        )
    }

    /**
     * Stores the cached accent color of the server on the entry of [key] (DA-01, architektur 9.5, 16.3); [color] null deletes it.
     * Only a known ready entry changes: an unknown key (the row was not mirrored yet) and an entry in teardown stay as they are,
     * and so does a state that has the color already (the same instance comes back, so the caller sees "nothing to write").
     */
    fun setServerColor(state: AccountRegistryState, key: AccountKey, color: Int?): AccountRegistryState {
        val entry = state.entry(key) ?: return state
        if (!entry.ready || entry.serverColor == color) return state
        return state.copy(accounts = state.accounts.map { if (it.key == key) it.copy(serverColor = color) else it })
    }

    /**
     * Marks the account [key] for a logout or remote wipe (KO-06, KO-10, 7.11); a remote wipe is never downgraded to a logout.
     * When it is the active account, the most recently used other ready account becomes active in the same state (it gets [now]
     * as last use), or none. A return target on it is dropped. Afterwards the active key never has a pending teardown. An
     * unknown key changes nothing.
     */
    fun markTeardown(state: AccountRegistryState, key: AccountKey, kind: TeardownKind, now: Instant): AccountRegistryState {
        val entry = state.entry(key) ?: return state
        val marked = if (entry.teardown == TeardownKind.REMOTE_WIPE || kind == TeardownKind.REMOTE_WIPE) TeardownKind.REMOTE_WIPE else TeardownKind.LOGOUT
        var next = state.copy(
            accounts = state.accounts.map { if (it.key == key) it.copy(teardown = marked) else it },
            returnToKey = state.returnToKey?.takeIf { it != key },
        )
        if (state.activeKey == key) next = next.withSuccessorOf(key, now)
        return next
    }

    /**
     * Removes the entry of [key] after its teardown finished (KO-06). Removes it also when it was not marked (a teardown whose
     * marker write failed). The key is not reused ([AccountRegistryState.nextKey] stays). If it was still the active or return
     * account, the most recently used other ready account takes over, or none.
     */
    fun completeTeardown(state: AccountRegistryState, key: AccountKey): AccountRegistryState {
        if (state.entry(key) == null) return state
        var next = state.copy(
            accounts = state.accounts.filter { it.key != key },
            returnToKey = state.returnToKey?.takeIf { it != key },
        )
        if (state.activeKey == key) next = next.withSuccessorOf(key, now = null)
        return next
    }

    /**
     * True when another account of the registry (not the slot [boundKey] being set up, not one in teardown) has the same server
     * and user id (KO-08). The server is compared without case and trailing slashes, the user id exactly.
     */
    fun isDuplicate(state: AccountRegistryState, boundKey: AccountKey, serverUrl: String, userId: String): Boolean {
        val server = normalizedServer(serverUrl)
        return state.accounts.any { it.key != boundKey && it.ready && it.userId == userId && normalizedServer(it.server) == server }
    }

    /** The entries with a logout or remote wipe that is not finished, by key. Finished at the next start (KO-06, 7.11). */
    fun pendingTeardowns(state: AccountRegistryState): List<RegisteredAccount> =
        state.accounts.filter { it.teardown != null }.sortedBy { it.key }

    /**
     * The slots found on the device ([found]: keys of slot files and Keystore aliases) that belong to nobody: no entry, and
     * not the slot [boundKey] this process uses (it may be an empty slot for a setup). Their data is deleted at the start (KO-08, KO-11).
     */
    fun orphanKeys(state: AccountRegistryState, boundKey: AccountKey, found: Set<AccountKey>): Set<AccountKey> =
        found.filter { it != boundKey && state.entry(it) == null }.toSortedSet()

    /**
     * The account list (KO-07): the ready entries by key, [boundKey] marked active. Entries in teardown are not listed.
     */
    fun listItems(state: AccountRegistryState, boundKey: AccountKey): List<AccountListItem> =
        state.accounts.filter { it.ready }.sortedBy { it.key }.map {
            AccountListItem(
                key = it.key,
                serverUrl = it.server,
                loginName = it.loginName,
                displayName = it.displayName,
                active = it.key == boundKey,
                authInvalid = it.authInvalid,
                userId = it.userId,
            )
        }

    private fun normalizedServer(url: String): String = url.trim().trimEnd('/').lowercase()

    private fun AccountRegistryState.entry(key: AccountKey): RegisteredAccount? = accounts.firstOrNull { it.key == key }

    /** An add is running: there is an active slot (or the registry points to the next free one) with no entry. */
    private fun AccountRegistryState.addInProgress(): Boolean = activeKey != null && entry(activeKey) == null

    /** The most recently used ready entry (ties: the higher key), optionally without [excluding]. */
    private fun AccountRegistryState.mostRecentlyUsed(excluding: AccountKey?): RegisteredAccount? =
        accounts.filter { it.ready && it.key != excluding }.maxWithOrNull(compareBy<RegisteredAccount> { it.lastActiveAt }.thenBy { it.key })

    /** Makes the most recently used other ready account active (with [now] as last use when given), or none. */
    private fun AccountRegistryState.withSuccessorOf(key: AccountKey, now: Instant?): AccountRegistryState {
        val successor = mostRecentlyUsed(excluding = key)
        val accounts = if (successor != null && now != null) accounts.map { if (it.key == successor.key) it.copy(lastActiveAt = now) else it } else accounts
        return copy(accounts = accounts, activeKey = successor?.key, returnToKey = null)
    }
}
