package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.platform.db.SlotRefusal

/**
 * Says whether the process may work on its slot [key] right now (architektur 16.5): not while the registry is missing (the
 * start-up still has to create it and clean up old data), not while a logout or wipe of the slot is pending, and not once
 * the process is leaving the slot ([leaving], set by the account switch, 16.6). The database open path and the hooks of
 * workers and receivers ask it, so no stray worker can open a half deleted database or work against a slot that is being
 * left. Reads the registry state only; never blocks.
 */
internal class SlotGuard(private val registry: AccountRegistryStore, private val key: AccountKey) {

    /**
     * Set once the process starts to leave the slot (`AccountSwitcher`, step 1). It stays set when the registry write succeeded
     * (the process restarts). Only the undo of a failed switch, add or cancel resets it.
     */
    @Volatile
    var leaving: Boolean = false

    /** The reason the slot must not be used now, or null. */
    fun refusal(): SlotRefusal? = refusalOf(registry.state.value, key, leaving)

    /** True when the slot may be used. */
    fun available(): Boolean = refusal() == null

    companion object {
        /** The rule as a pure function: see the class comment. */
        fun refusalOf(state: AccountRegistryState?, key: AccountKey, leaving: Boolean): SlotRefusal? = when {
            state == null -> SlotRefusal.REGISTRY_MISSING
            leaving -> SlotRefusal.LEAVING
            state.accounts.any { it.key == key && it.teardown != null } -> SlotRefusal.TEARDOWN_PENDING
            else -> null
        }
    }
}
