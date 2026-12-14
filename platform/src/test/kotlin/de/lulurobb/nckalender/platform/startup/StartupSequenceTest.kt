package de.lulurobb.nckalender.platform.startup

import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import de.lulurobb.nckalender.platform.account.UnsupportedRegistryVersionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StartupSequenceTest {

    private val calls = mutableListOf<String>()

    private fun sequence(
        prepare: suspend () -> Unit = { calls += "prepare" },
        teardown: PendingTeardownResult = PendingTeardownResult.NONE_PENDING,
        sweep: suspend () -> Unit = { calls += "sweep" },
        recheck: suspend () -> AuthRejectionOutcome = { AuthRejectionOutcome.NOT_INVALID },
        open: suspend () -> Unit = { calls += "open" },
        mirror: () -> Unit = { calls += "mirror" },
        refresh: suspend () -> Unit = { calls += "refresh" },
        interval: () -> Unit = { calls += "interval" },
        update: suspend () -> Unit = { calls += "update" },
    ) = StartupSequence(
        prepareStorage = prepare,
        cleanUpUpdateCache = { calls += "cleanup" },
        completePendingTeardowns = { calls += "teardowns"; teardown },
        sweepOrphans = sweep,
        openDatabase = open,
        startMirror = mirror,
        refreshReminders = refresh,
        applySyncInterval = { interval() },
        recheckRemoteWipe = { calls += "recheck"; recheck() },
        checkForUpdate = update,
        restart = { calls += "restart" },
    )

    @Test
    fun `the documented order - prepare, cleanup, teardowns, sweep, open, mirror, ready, reminders, interval, recheck, update`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence().run { calls += "ready"; ready += it }

        assertEquals(
            listOf("prepare", "cleanup", "teardowns", "sweep", "open", "mirror", "ready", "refresh", "interval", "recheck", "update"),
            calls,
        )
        assertEquals(listOf<StartupState>(StartupState.Running), ready)
        assertEquals(StartupState.Running, end)
    }

    @Test
    fun `KO-11 a failing storage preparation ends in teardown incomplete and nothing else runs`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence(prepare = { calls += "prepare"; throw java.io.IOException("cleanup") }).run { ready += it }

        assertEquals(listOf("prepare"), calls)
        assertEquals(listOf<StartupState>(StartupState.TeardownIncomplete), ready)
        assertEquals(StartupState.TeardownIncomplete, end)
    }

    @Test
    fun `cancellation passes through the storage preparation`() = runTest {
        assertFailsWith<CancellationException> { sequence(prepare = { throw CancellationException("stop") }).run { } }
    }

    @Test
    fun `KO-06 a teardown that is still incomplete stops the sequence before the sweep and before the database is opened`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence(teardown = PendingTeardownResult.STILL_INCOMPLETE).run { ready += it }

        assertEquals(listOf("prepare", "cleanup", "teardowns"), calls)
        assertEquals(listOf<StartupState>(StartupState.TeardownIncomplete), ready)
        assertEquals(StartupState.TeardownIncomplete, end)
    }

    @Test
    fun `a completed pending teardown goes on to sweep and open the database`() = runTest {
        val end = sequence(teardown = PendingTeardownResult.COMPLETED).run { }

        assertEquals(StartupState.Running, end)
        assertEquals(listOf("sweep", "open", "mirror"), calls.filter { it in setOf("sweep", "open", "mirror") })
    }

    @Test
    fun `16-10 a failing orphan sweep is quiet and the database is opened`() = runTest {
        val end = sequence(sweep = { throw java.io.IOException("sweep") }).run { }

        assertEquals(StartupState.Running, end)
        assertEquals(true, "open" in calls)
    }

    @Test
    fun `a failing mirror start is quiet`() = runTest {
        val end = sequence(mirror = { throw IllegalStateException("mirror") }).run { }

        assertEquals(StartupState.Running, end)
        assertEquals("update", calls.last())
    }

    @Test
    fun `7-2 after a wipe found at start the process is restarted and nothing else runs`() = runTest {
        for (outcome in listOf(AuthRejectionOutcome.WIPED, AuthRejectionOutcome.WIPE_INCOMPLETE)) {
            calls.clear()

            val end = sequence(recheck = { outcome }).run { }

            assertEquals(StartupState.Restarting, end)
            assertEquals(
                listOf("prepare", "cleanup", "teardowns", "sweep", "open", "mirror", "refresh", "interval", "recheck", "restart"),
                calls,
            )
        }
    }

    @Test
    fun `other outcomes of the wipe check go on with the update check`() = runTest {
        for (outcome in listOf(AuthRejectionOutcome.NO_ACCOUNT, AuthRejectionOutcome.MARKED_INVALID, AuthRejectionOutcome.TRY_LATER)) {
            calls.clear()

            assertEquals(StartupState.Running, sequence(recheck = { outcome }).run { })

            assertEquals("update", calls.last())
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
        assertEquals(listOf("prepare", "cleanup", "teardowns", "sweep", "open", "mirror", "recheck"), calls)
    }

    @Test
    fun `a failing database open is thrown and the app is not reported ready`() = runTest {
        val ready = mutableListOf<StartupState>()

        assertFailsWith<IllegalStateException> { sequence(open = { throw IllegalStateException("open") }).run { ready += it } }

        assertEquals(emptyList(), ready)
        assertEquals(listOf("prepare", "cleanup", "teardowns", "sweep"), calls)
    }

    @Test
    fun `cancellation passes through an optional step`() = runTest {
        assertFailsWith<CancellationException> { sequence(refresh = { throw CancellationException("stop") }).run { } }
    }

    @Test
    fun `16-12 a registry of a newer version ends the start in its own state, before anything is cleaned up, swept or opened`() = runTest {
        val ready = mutableListOf<StartupState>()

        val end = sequence(prepare = { calls += "prepare"; throw UnsupportedRegistryVersionException() }).run { ready += it }

        assertEquals(StartupState.UnsupportedRegistry, end)
        assertEquals(listOf<StartupState>(StartupState.UnsupportedRegistry), ready)
        assertEquals(listOf("prepare"), calls)
    }

    @Test
    fun `the deferred teardowns are retried after the reminders and before the update check, and a failure is quiet`() = runTest {
        val sequence = StartupSequence(
            prepareStorage = {},
            cleanUpUpdateCache = {},
            completePendingTeardowns = { PendingTeardownResult.NONE_PENDING },
            sweepOrphans = {},
            openDatabase = {},
            startMirror = {},
            refreshReminders = { calls += "refresh" },
            applySyncInterval = {},
            recheckRemoteWipe = { AuthRejectionOutcome.NOT_INVALID },
            checkForUpdate = { calls += "update" },
            restart = {},
            retryDeferredTeardowns = { calls += "retry"; throw java.io.IOException("locked") },
        )

        assertEquals(StartupState.Running, sequence.run { })

        assertEquals(listOf("refresh", "retry", "update"), calls)
    }
}
