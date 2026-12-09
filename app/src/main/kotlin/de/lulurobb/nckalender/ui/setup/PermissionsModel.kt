package de.lulurobb.nckalender.ui.setup

import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.state.AppPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * What the permission page "Fast geschafft" shows (ER-07, 8.6): the two permissions and the name of the account.
 * [userName] is the display name, else the login name; null without an account.
 */
data class PermissionsUiState(
    val notificationsAllowed: Boolean,
    val exactAlarmsAllowed: Boolean,
    val userName: String?,
) {
    /** True while one of the two is missing: the page shows the hint that reminders may not arrive. */
    val missing: Boolean get() = !notificationsAllowed || !exactAlarmsAllowed

    /** The user name stays out of logs (SE-02). */
    override fun toString(): String =
        "PermissionsUiState(notificationsAllowed=$notificationsAllowed, exactAlarmsAllowed=$exactAlarmsAllowed, userName=${if (userName != null) "present" else "none"})"
}

/** Builds the page state from the platform values. */
fun permissionsUiState(permissions: PermissionState, account: AccountView?): PermissionsUiState = PermissionsUiState(
    notificationsAllowed = permissions.notificationsAllowed,
    exactAlarmsAllowed = permissions.exactAlarmsAllowed,
    userName = account?.let { it.displayName?.takeIf(String::isNotBlank) ?: it.loginName },
)

/**
 * State holder of the permission page (ER-07, 8.6). It reads [AppPlatform.permissions] and asks the platform to read
 * them again ([refresh]): on every `onResume` of the page and after the system dialog or the system settings closed.
 * Asking for a permission needs the activity and is done by the screen ([PermissionActions]); the model only follows
 * the result through the platform state.
 */
class PermissionsModel(private val platform: AppPlatform, scope: CoroutineScope) {

    val state: StateFlow<PermissionsUiState> = combine(platform.permissions, platform.account, ::permissionsUiState)
        .stateIn(scope, SharingStarted.Eagerly, permissionsUiState(platform.permissions.value, platform.account.value))

    /** Reads the permissions again (8.6: at every `onResume`). */
    fun refresh() = platform.refreshPermissions()
}
