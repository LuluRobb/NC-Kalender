package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.toMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the logout of another account (KO-10) is. The logout of the active account is [LogoutModel]. */
sealed interface OtherLogoutState {
    /** Nothing happens. */
    data object Idle : OtherLogoutState

    /** The number of changes that were not uploaded is being counted. */
    data class Counting(val key: Int) : OtherLogoutState

    /** The confirmation dialog is due; [pendingChanges] is null when counting failed (the dialog then warns without a number). */
    data class Confirming(val key: Int, val pendingChanges: Int?) : OtherLogoutState

    /** The platform deletes the data of the account. */
    data class LoggingOut(val key: Int) : OtherLogoutState
}

/**
 * Everything the account sheet and the page "Konten verwalten" show (KO-07, KO-08, KO-10, DESIGN 6.13, 6.13a). [active] is the active
 * account (null when the platform lists none), [others] the accounts that are not active, ordered by key, [switching] the one the app
 * switches to (the overlay "Wechsle zu <Name> ..."), [adding] a started add, [logout] the logout of another account. While one of them
 * runs the rows are locked ([busy]). [all] is the order of the page "Konten verwalten": the active account first, then the others.
 */
data class AccountsState(
    val others: List<AccountListItem>,
    val switching: AccountListItem?,
    val adding: Boolean,
    val logout: OtherLogoutState,
    val active: AccountListItem? = null,
) {
    /** An account operation of this page runs: the rows and "Konto hinzufügen" cannot be used. */
    val busy: Boolean get() = switching != null || adding || logout != OtherLogoutState.Idle

    /** Every account: the active one first, then the others by key. */
    val all: List<AccountListItem> get() = listOfNotNull(active) + others
}

/**
 * State holder of the account sheet and the page "Konten verwalten" (9.1, KO-07, KO-08, KO-10): [switchTo] makes another account the active one,
 * [addAccount] starts the setup for one more, [requestLogout], [confirmLogout] and [cancelLogout] log out another account after the
 * warning about changes that were not uploaded. The platform restarts the process for a switch or an add ([AccountActionResult.RESTARTING]),
 * so the state then stays as it is (the overlay stays) until the process ends; every other result ends the operation, [AccountActionResult.BUSY]
 * and a failure post a short snackbar message and change nothing. One operation at a time: a call while another runs is ignored. The
 * platform calls run non-cancellable (the screen may leave while a restart is under way). The logout and the dialog of the active account
 * stay with [LogoutModel]. The scope must outlive the screen.
 */
class AccountsModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val messages: AppMessages = AppMessages(),
) {

    private data class Local(
        val switching: AccountListItem? = null,
        val adding: Boolean = false,
        val logout: OtherLogoutState = OtherLogoutState.Idle,
    ) {
        val idle: Boolean get() = switching == null && !adding && logout == OtherLogoutState.Idle
    }

    private val local = MutableStateFlow(Local())

    val state: StateFlow<AccountsState> = combine(platform.accounts, local) { accounts, local ->
        stateOf(accounts, local)
    }.stateIn(scope, SharingStarted.Eagerly, stateOf(platform.accounts.value, local.value))

    private fun stateOf(accounts: List<AccountListItem>, local: Local) =
        AccountsState(accounts.filter { !it.active }.sortedBy { it.key }, local.switching, local.adding, local.logout, accounts.firstOrNull { it.active })

    /** Claims the page for one operation: true when none ran and [change] is applied. */
    private fun claim(change: (Local) -> Local): Boolean {
        while (true) {
            val current = local.value
            if (!current.idle) return false
            if (local.compareAndSet(current, change(current))) return true
        }
    }

    /** A platform call that runs to its end and gives null when it threw (counts as a failure). */
    private suspend fun call(block: suspend () -> AccountActionResult): AccountActionResult? = try {
        withContext(NonCancellable) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * Ends the operation with [result] (null = the call threw, counts as FAILED): the page is free again and a refusal or failure posts its
     * message. After RESTARTING nothing is reset: the process ends, and until then the page stays locked (the overlay stays).
     */
    private fun finish(result: AccountActionResult?) {
        val outcome = result ?: AccountActionResult.FAILED
        if (outcome == AccountActionResult.RESTARTING) return
        local.value = Local()
        outcome.toMessage()?.let { messages.post(it) }
    }

    /** Tap on a row of another account in the sheet or on the page (KO-07): the overlay "Wechsle zu <Name> ..." shows and the platform switches (short restart). */
    fun switchTo(key: Int) {
        val item = state.value.others.firstOrNull { it.key == key } ?: return
        if (!claim { it.copy(switching = item) }) return
        scope.launch { finish(call { platform.switchAccount(key) }) }
    }

    /** "Konto hinzufügen" (KO-08): the platform restarts into the setup of one more account. */
    fun addAccount() {
        if (!claim { it.copy(adding = true) }) return
        scope.launch { finish(call { platform.addAccount() }) }
    }

    /** "Konto entfernen" in the menu of another account (KO-10): counts the changes that would be lost, then the state becomes [OtherLogoutState.Confirming]. */
    fun requestLogout(key: Int) {
        if (state.value.others.none { it.key == key }) return
        if (!claim { it.copy(logout = OtherLogoutState.Counting(key)) }) return
        scope.launch {
            val pending = try {
                platform.pendingChangesForLogout(key)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // A cancel during counting wins.
            local.compareAndSet(Local(logout = OtherLogoutState.Counting(key)), Local(logout = OtherLogoutState.Confirming(key, pending)))
        }
    }

    /** "Entfernen" in the dialog: the platform deletes the data of the account, no restart (the list shortens). */
    fun confirmLogout() {
        val from = local.value
        val confirming = from.logout as? OtherLogoutState.Confirming ?: return
        if (!local.compareAndSet(from, from.copy(logout = OtherLogoutState.LoggingOut(confirming.key)))) return
        scope.launch { finish(call { platform.logoutAccount(confirming.key) }) }
    }

    /** "Abbrechen", back or a tap outside the dialog. Leaves the flow before the logout started. */
    fun cancelLogout() {
        val from = local.value
        if (from.logout is OtherLogoutState.Counting || from.logout is OtherLogoutState.Confirming) local.compareAndSet(from, Local())
    }
}
