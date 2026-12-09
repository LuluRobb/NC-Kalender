package de.lulurobb.nckalender.platform.startup

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StartupSequenceTest {

    private val calls = mutableListOf<String>()

    private fun sequence(
        teardown: PendingTeardownResult = PendingTeardownResult.NONE_PENDING,
        recheck: suspend () -> AuthRejectionOutcome = { AuthRejectionOutcome.NOT_INVALID },
        open: suspend () -> Unit = { calls += "open" },
        refresh: suspend () -> Unit = { calls += "refresh" },
        interval: () -> Unit = { calls += "interval" },
        update: suspend () -> Unit = { calls += "update" },
    ) = StartupSequence(
        cleanUpUpdateCache = { calls += "cleanup" },
        completePendingTeardown = { calls += "teardown"; teardown },
        openDatabase = open,
        refreshReminders = refresh,
        applySyncInterval = interval,
        recheckRemoteWipe = { calls += "recheck"; recheck() },
        requestSync = { calls += "sync" },
        checkForUpdate = update,
        restart = { calls += "restart" },
    )

    @Test
    fun `the documented order - cleanup, teardown, open, ready, reminders, interval, recheck, sync, update`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence().run { calls += "ready"; ready += it }

        assertEquals(listOf("cleanup", "teardown", "open", "ready", "refresh", "interval", "recheck", "sync", "update"), calls)
        assertEquals(listOf<StartupState>(StartupState.Running), ready)
        assertEquals(StartupState.Running, end)
    }

    @Test
    fun `KO-06 a teardown that is still incomplete stops the sequence before the database is opened`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence(teardown = PendingTeardownResult.STILL_INCOMPLETE).run { ready += it }

        assertEquals(listOf("cleanup", "teardown"), calls)
        assertEquals(listOf<StartupState>(StartupState.TeardownIncomplete), ready)
        assertEquals(StartupState.TeardownIncomplete, end)
    }

    @Test
    fun `a completed pending teardown goes on to open the database`() = runTest {
        val end = sequence(teardown = PendingTeardownResult.COMPLETED).run { }

        assertEquals(StartupState.Running, end)
        assertEquals(true, "open" in calls)
    }

    @Test
    fun `7-2 after a wipe found at start the process is restarted and nothing else runs`() = runTest {
        for (outcome in listOf(AuthRejectionOutcome.WIPED, AuthRejectionOutcome.WIPE_INCOMPLETE)) {
            calls.clear()

            val end = sequence(recheck = { outcome }).run { }

            assertEquals(StartupState.Restarting, end)
            assertEquals(listOf("cleanup", "teardown", "open", "refresh", "interval", "recheck", "restart"), calls)
        }
    }

    @Test
    fun `other outcomes of the wipe check go on with sync and update`() = runTest {
        for (outcome in listOf(AuthRejectionOutcome.NO_ACCOUNT, AuthRejectionOutcome.MARKED_INVALID, AuthRejectionOutcome.TRY_LATER)) {
            calls.clear()

            assertEquals(StartupState.Running, sequence(recheck = { outcome }).run { })

            assertEquals(listOf("sync", "update"), calls.takeLast(2))
        }
    }

    @Test
    fun `a failing optional step does not stop the following ones`() = runTest {
        val end = sequence(
            refresh = { throw IllegalStateException("x") },
            interval = { throw IllegalStateException("y") },
            recheck = { throw IllegalStateException("z") },
            update = { throw IllegalStateException("u") },
        ).run { }

        assertEquals(StartupState.Running, end)
        assertEquals(listOf("cleanup", "teardown", "open", "recheck", "sync"), calls)
    }

    @Test
    fun `a failing database open is thrown and the app is not reported ready`() = runTest {
        val ready = mutableListOf<StartupState>()

        assertFailsWith<IllegalStateException> { sequence(open = { throw IllegalStateException("open") }).run { ready += it } }

        assertEquals(emptyList(), ready)
        assertEquals(listOf("cleanup", "teardown"), calls)
    }

    @Test
    fun `cancellation passes through an optional step`() = runTest {
        assertFailsWith<CancellationException> { sequence(refresh = { throw CancellationException("stop") }).run { } }
    }
}
