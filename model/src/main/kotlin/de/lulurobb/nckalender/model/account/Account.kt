package de.lulurobb.nckalender.model.account

import java.time.Instant

/** State of the one account (KO-01, KO-04). */
enum class AccountState { ACTIVE, AUTH_INVALID }

/** The account as the UI shows it. Never contains the password. */
data class AccountView(val server: String, val loginName: String, val displayName: String?, val state: AccountState)

/** Why a setup step failed (KO-02 to KO-05). */
enum class SetupError {
    EMPTY_ADDRESS,
    HTTPS_REQUIRED,
    INVALID_ADDRESS,
    UNREACHABLE,
    CERTIFICATE,
    NOT_NEXTCLOUD,
    MAINTENANCE,
    SERVER_ERROR,
    UNEXPECTED_RESPONSE,
    EXPIRED,
    OTHER_ACCOUNT,
}

/** Where the setup or re-login flow is. */
sealed interface SetupView {
    data class EnterServer(val prefill: String, val error: SetupError?, val relogin: Boolean) : SetupView
    data object CheckingServer : SetupView
    data class WaitingForBrowser(val loginUrl: String, val expiresAt: Instant, val relogin: Boolean) : SetupView
    data object Discovering : SetupView
    data object Done : SetupView
}
