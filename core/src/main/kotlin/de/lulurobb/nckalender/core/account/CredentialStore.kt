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
 * A secret store (credentials or running login) cannot be read right now, but the data may well be fine: a transient
 * Android Keystore error, for example right after boot. It is "try again later", not "gone". The text carries no
 * content (SE-02). Everything in `:core` that loads secrets treats it so: no change of the account state to invalid, no
 * new login flow, no wipe decision, and no step of a teardown is skipped for good (the teardown marker stays pending).
 */
class CredentialsUnavailableException(cause: Throwable? = null) : RuntimeException("Stored secrets are temporarily unavailable", cause)

/**
 * Port for the secret credentials (KO-03). `:platform` implements it with an Android Keystore key
 * (`KeystoreCredentialStore`, 7.2).
 */
interface CredentialStore {
    /**
     * The stored credentials. Null only when there are none or they are permanently unreadable (missing file, key
     * permanently invalidated or missing, authentication tag mismatch under a working key): that is "gone" and the
     * app asks for a new login (KO-04). A transient failure (the Keystore is not ready, an I/O error that may pass)
     * throws [CredentialsUnavailableException]; the callers then try again later and decide nothing.
     */
    fun load(): Credentials?

    /** Stores [credentials] immediately and durably, replacing older ones. */
    fun save(credentials: Credentials)

    /**
     * Removes the stored credentials and also deletes the key material (the Keystore key) they were encrypted with
     * (logout, remote wipe, KO-06). Idempotent: nothing stored is not an error. The account teardown calls it as its
     * last step, so that a teardown that was interrupted can still be finished and, for a remote wipe, confirmed.
     */
    fun clear()
}

/** Stores nothing: [load] is always null. For tests and for the time until the real store exists. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpCredentialStore : CredentialStore {
    override fun load(): Credentials? = null

    override fun save(credentials: Credentials) = Unit

    override fun clear() = Unit
}

/** Keeps the credentials in memory only. */
class InMemoryCredentialStore(initial: Credentials? = null) : CredentialStore {
    @Volatile
    private var stored: Credentials? = initial

    override fun load(): Credentials? = stored

    override fun save(credentials: Credentials) {
        stored = credentials
    }

    override fun clear() {
        stored = null
    }
}
