package de.lulurobb.nckalender.remote.http

/**
 * Login name and app password for the Basic authentication of the Nextcloud client (KO-02, KO-03).
 *
 * [toString] hides both values (SE-02): the object may end up in a log line or an exception text by accident.
 * Equality compares the content, so [hashCode] and [equals] stay value based.
 */
class RemoteCredentials(val loginName: String, val appPassword: String) {

    override fun equals(other: Any?): Boolean =
        other is RemoteCredentials && other.loginName == loginName && other.appPassword == appPassword

    override fun hashCode(): Int = 31 * loginName.hashCode() + appPassword.hashCode()

    override fun toString(): String = "RemoteCredentials(redacted)"
}
