package de.lulurobb.nckalender.platform.theme

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.theme.ServerThemeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * [ServerThemeStore] on the entry of the account slot [key] in the account registry (DA-01, architektur 9.5, 16.3): the cached
 * accent color of the server is the field `serverColor` of [de.lulurobb.nckalender.core.account.RegisteredAccount]. The registry
 * store is the single instance of the app (the same one that the account list and the mirror use), so writes are serialized with
 * every other registry change and are durable when [write] returns.
 *
 * [color] is derived from the registry state and is therefore known synchronously at construction: the first frame of the app
 * can already use the cached color (no start flash). The color of an account in teardown reads as none; it disappears for good
 * with the entry (logout, remote wipe). Writing while the entry does not exist yet (the account row was not mirrored yet) or
 * while it is in teardown does nothing and returns false, see [AccountRegistryRules.setServerColor].
 *
 * @param scope the scope that keeps [color] up to date; the flow is eager, so no collector is needed for the value to be current.
 */
internal class RegistryServerThemeStore(
    private val registry: AccountRegistryStore,
    private val key: AccountKey,
    scope: CoroutineScope,
) : ServerThemeStore {

    override val color: StateFlow<Int?> =
        registry.state.map { colorOf(it, key) }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, colorOf(registry.state.value, key))

    override suspend fun write(color: Int?): Boolean {
        var hasPlace = false
        registry.update {
            // Pure and run once per call: whether the ready entry exists in the state that this write saw.
            hasPlace = it.accounts.any { entry -> entry.key == key && entry.ready }
            AccountRegistryRules.setServerColor(it, key, color)
        }
        return hasPlace
    }

    companion object {
        /** The cached color of the ready entry [key] in [state]; null when there is no registry, no such entry, a teardown or no color. */
        fun colorOf(state: AccountRegistryState?, key: AccountKey): Int? =
            state?.accounts?.firstOrNull { it.key == key && it.ready }?.serverColor
    }
}
