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

    /**
     * The one-time answer of the login was received but is lost or unusable: the user must start again, and an unused
     * device entry may remain in the Nextcloud security settings (KO-02).
     */
    LOGIN_ANSWER_LOST,

    /** Saving or reading local data failed (keystore, files, database). After an approved login a device entry may remain on the server. */
    LOCAL_STORAGE_FAILED,

    /** The address led to another host (or, at a re-login, to another base address than the stored one); the user confirms it or logs out first (KO-02, KO-04). */
    HOST_CHANGED,

    /** The server did not accept the new login (401 or 403 right after it was granted); the user logs in again (KO-02). */
    LOGIN_NOT_ACCEPTED,
}

/** Where the setup or re-login flow is. */
sealed interface SetupView {
    /** [prefill] is a server address and stays out of [toString] like it does in the account record (SE-02). */
    data class EnterServer(val prefill: String, val error: SetupError?, val relogin: Boolean) : SetupView {
        override fun toString(): String = "EnterServer(error=$error, relogin=$relogin)"
    }
    data object CheckingServer : SetupView
    /**
     * [loginUrl] is a one-time login address and must not reach logs or crash reports, so toString leaves it out (SE-02).
     * [serverUnreachable] is true while the last polls found no connection to the server (KO-05); polling goes on.
     */
    data class WaitingForBrowser(
        val loginUrl: String,
        val expiresAt: Instant,
        val relogin: Boolean,
        val serverUnreachable: Boolean = false,
    ) : SetupView {
        override fun toString(): String = "WaitingForBrowser(expiresAt=$expiresAt, relogin=$relogin, serverUnreachable=$serverUnreachable)"
    }
    data object Discovering : SetupView
    data object Done : SetupView
}
