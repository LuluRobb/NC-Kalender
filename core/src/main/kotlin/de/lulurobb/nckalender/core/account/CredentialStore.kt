package de.lulurobb.nckalender.core.account

/**
 * What the server gave at login (7.2 step 7): the base address, the Basic auth user and the app password.
 * Never shown, logged or stored in the database (KO-03, SE-02): [toString] hides all three values.
 */
class Credentials(val server: String, val loginName: String, val appPassword: String) {
    override fun equals(other: Any?): Boolean =
        other is Credentials && server == other.server && loginName == other.loginName && appPassword == other.appPassword

    override fun hashCode(): Int = 31 * (31 * server.hashCode() + loginName.hashCode()) + appPassword.hashCode()

    override fun toString(): String = "Credentials(hidden)"
}

/**
 * Port for the secret credentials (KO-03). `:platform` implements it with an Android Keystore key
 * (`KeystoreCredentialStore`, 7.2).
 */
interface CredentialStore {
    /** The stored credentials, or null when none are stored (or they cannot be decrypted any more). */
    fun load(): Credentials?

    /** Stores [credentials] immediately and durably, replacing older ones. */
    fun save(credentials: Credentials)

    /** Removes the stored credentials (logout, remote wipe). */
    fun clear()
}

/** Stores nothing: [load] is always null. For tests and for the time until the real store exists. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpCredentialStore : CredentialStore {
    override fun load(): Credentials? = null

    override fun save(credentials: Credentials) = Unit

    override fun clear() = Unit
}

/** Keeps the credentials in memory only. */
class InMemoryCredentialStore(private var stored: Credentials? = null) : CredentialStore {
    override fun load(): Credentials? = stored

    override fun save(credentials: Credentials) {
        stored = credentials
    }

    override fun clear() {
        stored = null
    }
}
