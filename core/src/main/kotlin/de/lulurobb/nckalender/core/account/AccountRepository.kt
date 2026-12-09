package de.lulurobb.nckalender.core.account

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.sync.SyncProblem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import de.lulurobb.nckalender.store.db.Account as AccountRow

/**
 * What the discovery found out about the user (7.3 steps 1 and 2).
 *
 * @property userId from the `current-user-principal`, never built from the login name (KO-01).
 * @property userAddresses `mailto:` addresses, lower case, for invitations (6.4) and the import (6.11).
 */
class AccountDiscovery(
    val userId: String,
    val principalHref: String,
    val calendarHomeHref: String,
    val displayName: String?,
    val defaultCalendarHref: String?,
    val userAddresses: List<String>,
) {
    /** Hides the names and addresses (SE-02). */
    override fun toString(): String = "AccountDiscovery(hidden)"
}

/**
 * The one account row (KO-01) with everything the sync needs (7.3). The password is not here, it lives in the
 * `CredentialStore`. [toString] hides all values (the server address and user name are private, SE-02).
 */
class AccountRecord(
    val serverUrl: String,
    val loginName: String,
    val userId: String,
    val displayName: String?,
    val principalHref: String,
    val calendarHomeHref: String,
    val userAddresses: List<String>,
    val defaultCalendarHref: String?,
    val lastUsedCalendarHref: String?,
    val serverVersion: String?,
    val state: AccountState,
    val createdAt: Instant,
) {
    override fun toString(): String = "AccountRecord(state=$state)"
}

/**
 * Reads and writes the `account` table (KO-01, KO-04, 5.2). All calls run on the IO dispatcher of the [LocalStore].
 *
 * @param isDatabaseClosed true once the account teardown closed the database (pass `teardown::databaseClosed`). From
 *   then on nothing here touches the database (B1): reads answer "no account", writes throw [IllegalStateException].
 *   The default (never closed) is for tests and the UI-only phase; the final wiring must pass the teardown's flag.
 */
class AccountRepository(
    private val store: LocalStore,
    private val isDatabaseClosed: () -> Boolean = { false },
) {
    private val queries get() = store.database.accountQueries
    private val exclusive = Mutex()

    /**
     * Runs [block] while no other [exclusively] block runs. The account state, the credentials of the account and the
     * promotion of a login are changed only inside it, so a stale failure and a finishing re-login cannot interleave.
     * [block] must not call [exclusively] again.
     */
    suspend fun <T> exclusively(block: suspend () -> T): T = exclusive.withLock { block() }

    /** The account, or null before the setup is done (and after the teardown closed the database). */
    suspend fun account(): AccountRecord? {
        if (isDatabaseClosed()) return null
        return withContext(store.ioDispatcher) { queries.selectAccount().executeAsOneOrNull()?.toRecord() }
    }

    /**
     * The account as the UI shows it (KA-07, KO-04), null before the setup. Emits again after every change, but only
     * when the view really changed. After the teardown closed the database it emits null and ends.
     */
    fun observe(): Flow<AccountView?> =
        flow {
            if (isDatabaseClosed()) {
                emit(null)
            } else {
                emitAll(queries.selectAccount().asFlow().mapToOneOrNull(store.ioDispatcher).map { it?.toView() })
            }
        }.distinctUntilChanged()

    /**
     * Creates the account row or, for a re-login of the same user, refreshes it (keeps `created_at` and the last used
     * calendar). The state becomes ACTIVE (7.2 step 8, KO-04). With [clearAuthProblem] the stored sync problem
     * AUTH_INVALID is reset in the same transaction, so the "login rejected" hint does not outlive the re-login.
     */
    suspend fun saveDiscovered(
        serverUrl: String,
        loginName: String,
        discovery: AccountDiscovery,
        serverVersion: String?,
        now: Instant,
        clearAuthProblem: Boolean = false,
    ) {
        checkOpen()
        withContext(store.ioDispatcher) {
            store.transaction {
                queries.upsertAccount(
                    serverUrl = serverUrl,
                    loginName = loginName,
                    userId = discovery.userId,
                    displayName = discovery.displayName,
                    principalHref = discovery.principalHref,
                    calendarHomeHref = discovery.calendarHomeHref,
                    userAddresses = discovery.userAddresses.joinToString("\n") { it.lowercase() },
                    defaultCalendarHref = discovery.defaultCalendarHref,
                    serverVersion = serverVersion,
                    state = AccountState.ACTIVE.name,
                    createdAt = now.toEpochMilli(),
                )
                if (clearAuthProblem) clearAuthProblemRow()
            }
        }
    }

    private fun clearAuthProblemRow() {
        val sync = store.database.syncStateQueries
        val row = sync.selectSyncState().executeAsOneOrNull() ?: return
        if (row.problem != SyncProblem.AUTH_INVALID.name) return
        sync.recordSyncAttempt(
            attemptAt = row.last_attempt_at,
            offline = row.offline,
            lastUploadFailed = row.last_upload_failed,
            problem = null,
            problemSince = null,
        )
    }

    /** Refreshes the principal data (7.3 step 2: once a day and on "sync now"). */
    suspend fun updateDiscovery(discovery: AccountDiscovery) {
        checkOpen()
        withContext(store.ioDispatcher) {
            queries.updateAccountDiscovery(
                displayName = discovery.displayName,
                principalHref = discovery.principalHref,
                calendarHomeHref = discovery.calendarHomeHref,
                userAddresses = discovery.userAddresses.joinToString("\n") { it.lowercase() },
                defaultCalendarHref = discovery.defaultCalendarHref,
            )
        }
    }

    /** Sets ACTIVE or AUTH_INVALID (KO-04). Local data and queue stay untouched. */
    suspend fun setState(state: AccountState) {
        checkOpen()
        withContext(store.ioDispatcher) { queries.updateAccountState(state.name) }
    }

    private fun checkOpen() {
        check(!isDatabaseClosed()) { "The database was closed by the account teardown" }
    }

    private fun AccountRow.toRecord(): AccountRecord =
        AccountRecord(
            serverUrl = server_url,
            loginName = login_name,
            userId = user_id,
            displayName = display_name,
            principalHref = principal_href,
            calendarHomeHref = calendar_home_href,
            userAddresses = user_addresses.lines().filter { it.isNotBlank() },
            defaultCalendarHref = default_calendar_href,
            lastUsedCalendarHref = last_used_calendar_href,
            serverVersion = server_version,
            state = AccountState.entries.firstOrNull { it.name == state } ?: AccountState.AUTH_INVALID,
            createdAt = Instant.ofEpochMilli(created_at),
        )
}

private fun AccountRow.toView(): AccountView =
    AccountView(
        server = server_url,
        loginName = login_name,
        displayName = display_name,
        state = AccountState.entries.firstOrNull { it.name == state } ?: AccountState.AUTH_INVALID,
    )
