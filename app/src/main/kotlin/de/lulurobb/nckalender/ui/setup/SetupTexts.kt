package de.lulurobb.nckalender.ui.setup

import androidx.annotation.StringRes
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.SetupError

/**
 * The text of a setup error (KO-05, SE-01, 7.2). Every [SetupError] has its own text; [relogin] only matters for
 * [SetupError.HOST_CHANGED], which means "confirm the new address" at the first setup and "log out first" at a
 * re-login (KO-04).
 */
@StringRes
fun SetupError.messageRes(relogin: Boolean): Int = when (this) {
    SetupError.EMPTY_ADDRESS -> R.string.setup_error_empty_address
    SetupError.HTTPS_REQUIRED -> R.string.setup_error_https_required
    SetupError.INVALID_ADDRESS -> R.string.setup_error_invalid_address
    SetupError.UNREACHABLE -> R.string.setup_error_unreachable
    SetupError.CERTIFICATE -> R.string.setup_error_certificate
    SetupError.NOT_NEXTCLOUD -> R.string.setup_error_not_nextcloud
    SetupError.MAINTENANCE -> R.string.setup_error_maintenance
    SetupError.SERVER_ERROR -> R.string.setup_error_server_error
    SetupError.UNEXPECTED_RESPONSE -> R.string.setup_error_unexpected_response
    SetupError.EXPIRED -> R.string.setup_error_expired
    SetupError.OTHER_ACCOUNT -> R.string.setup_error_other_account
    SetupError.LOGIN_ANSWER_LOST -> R.string.setup_error_login_answer_lost
    SetupError.LOCAL_STORAGE_FAILED -> R.string.setup_error_local_storage_failed
    SetupError.HOST_CHANGED -> if (relogin) R.string.setup_error_host_changed_relogin else R.string.setup_error_host_changed
    SetupError.LOGIN_NOT_ACCEPTED -> R.string.setup_error_login_not_accepted
    SetupError.ACCOUNT_EXISTS -> R.string.setup_error_account_exists
}

/**
 * True when the error is a request to confirm the prefilled address and not a failure: a redirect to another host at
 * the first setup (KO-02). The screen shows it as a hint and not in the error colour.
 */
fun SetupError.isAddressConfirmation(relogin: Boolean): Boolean = this == SetupError.HOST_CHANGED && !relogin

/** One-time hints above the server entry (7.2 remote wipe, 7.11 failed revoke). */
enum class SetupNotice(@StringRes val textRes: Int) {
    /** The data was removed at the administrator's request (7.2). */
    REMOTE_WIPE(R.string.setup_notice_wipe),

    /** The log out could not end the app password on the server; the device entry can be removed there (KO-06). */
    REVOKE_FAILED(R.string.setup_notice_revoke_failed),
}
