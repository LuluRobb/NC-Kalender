package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.AddressCheck

/** The error of an address that failed the local check (7.2 step 1, SE-01), or null for a valid one. */
internal fun AddressCheck.toSetupError(): SetupError? =
    when (this) {
        is AddressCheck.Valid -> null
        AddressCheck.Empty -> SetupError.EMPTY_ADDRESS
        AddressCheck.HttpsRequired -> SetupError.HTTPS_REQUIRED
        AddressCheck.Invalid -> SetupError.INVALID_ADDRESS
    }

/**
 * Failure of the `status.php` check (7.2 step 2): not a Nextcloud for 404 and unreadable answers, maintenance for 503
 * (KO-05 covers [SetupError.UNREACHABLE]).
 */
internal fun RemoteFailure.toStatusSetupError(): SetupError =
    when (this) {
        RemoteFailure.NotFound -> SetupError.NOT_NEXTCLOUD
        is RemoteFailure.Protocol ->
            if (issue == ProtocolIssue.NOT_NEXTCLOUD || issue == ProtocolIssue.UNREADABLE) {
                SetupError.NOT_NEXTCLOUD
            } else {
                SetupError.UNEXPECTED_RESPONSE
            }
        else -> toSetupError()
    }

/**
 * Failure of any other setup call (login start, discovery): the classes of 7.8 as far as the setup can tell them
 * apart. Everything the user cannot act on is [SetupError.UNEXPECTED_RESPONSE]; no text of the answer is kept (SE-02).
 */
internal fun RemoteFailure.toSetupError(): SetupError =
    when (this) {
        RemoteFailure.Unreachable -> SetupError.UNREACHABLE
        RemoteFailure.Certificate -> SetupError.CERTIFICATE
        is RemoteFailure.ServerError -> if (status == 503) SetupError.MAINTENANCE else SetupError.SERVER_ERROR
        is RemoteFailure.Throttled, RemoteFailure.InsufficientStorage -> SetupError.SERVER_ERROR
        RemoteFailure.NotFound -> SetupError.NOT_NEXTCLOUD
        else -> SetupError.UNEXPECTED_RESPONSE
    }

/**
 * A poll ended with an answer that was received but is lost or unusable: the one-time credentials are gone and the
 * user must start again (and may find an orphaned device entry in the Nextcloud security settings): [SetupError.LOGIN_ANSWER_LOST].
 */
internal fun RemoteFailure.isLostLoginAnswer(): Boolean =
    this is RemoteFailure.Protocol &&
        (issue == ProtocolIssue.ANSWER_LOST || issue == ProtocolIssue.UNREADABLE || issue == ProtocolIssue.MISSING_FIELD)

/**
 * Failure of the discovery with the new credentials (7.3 steps 1 and 2): 401 and 403 right after the login was granted
 * mean the server did not accept it ([SetupError.LOGIN_NOT_ACCEPTED]); everything else as [toSetupError].
 */
internal fun RemoteFailure.toDiscoverySetupError(): SetupError =
    when (this) {
        RemoteFailure.AuthInvalid, RemoteFailure.Forbidden -> SetupError.LOGIN_NOT_ACCEPTED
        else -> toSetupError()
    }

/** True for 401 and 403 of the discovery: the fresh credentials are useless and are forgotten. */
internal fun RemoteFailure.isLoginRefusal(): Boolean = this == RemoteFailure.AuthInvalid || this == RemoteFailure.Forbidden
