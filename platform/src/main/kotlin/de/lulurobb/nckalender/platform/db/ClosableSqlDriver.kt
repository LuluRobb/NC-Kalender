package de.lulurobb.nckalender.platform.db

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

/**
 * A [SqlDriver] that opens the real driver on first use and, once [close]d, stays unusable for good (KO-06, 7.11 step 5).
 *
 * After a logout or remote wipe the app process is restarted, because nothing can replace the closed database in the
 * objects that hold it. So [close] makes the database unusable for everyone, including a reminder refresh or sync run
 * that is still in flight: every execute, query and transaction then throws
 * `IllegalStateException("database closed, process restart pending")`. Query listeners become no-ops, so observing
 * flows simply never fire again.
 *
 * [close] is idempotent. It must not race a running transaction: the teardown stops the sync first (7.11 step 2); a
 * transaction that is still running when the driver is closed fails with the exception of the underlying driver.
 *
 * [open] creates the underlying driver, once. It may refuse by throwing (the database must not be opened while a
 * teardown is pending); a refusal is not remembered, the next use asks again.
 */
internal class ClosableSqlDriver(private val open: () -> SqlDriver) : SqlDriver {
    private val lock = Any()

    @Volatile
    private var closed = false
    private var delegate: SqlDriver? = null

    /** True once [close] was called. */
    val isClosed: Boolean get() = closed

    private fun current(): SqlDriver {
        checkOpen()
        synchronized(lock) {
            checkOpen()
            return delegate ?: open().also { delegate = it }
        }
    }

    private fun checkOpen() {
        check(!closed) { CLOSED_MESSAGE }
    }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> = current().executeQuery(identifier, sql, mapper, parameters, binders)

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> = current().execute(identifier, sql, parameters, binders)

    override fun newTransaction(): QueryResult<Transacter.Transaction> = current().newTransaction()

    override fun currentTransaction(): Transacter.Transaction? = current().currentTransaction()

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        if (!closed) current().addListener(*queryKeys, listener = listener)
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        synchronized(lock) { if (!closed) delegate?.removeListener(*queryKeys, listener = listener) }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        if (!closed) current().notifyListeners(*queryKeys)
    }

    /** Closes the underlying driver, if it was opened, and makes the driver unusable for good. */
    override fun close() {
        synchronized(lock) {
            closed = true
            delegate?.close()
            delegate = null
        }
    }

    internal companion object {
        const val CLOSED_MESSAGE = "database closed, process restart pending"
    }
}

/**
 * The guard in front of the database open path (KO-06, 7.11): while a logout or wipe is pending (the marker
 * `teardownPending` of the device settings) the files may be half deleted, so the database must not be opened at all.
 */
internal fun requireNoPendingTeardown(teardownPending: Boolean) {
    check(!teardownPending) {
        "teardown pending: finish the pending logout or wipe (AccountTeardown.completePendingTeardown) before the database is opened"
    }
}
