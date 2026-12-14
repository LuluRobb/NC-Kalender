package de.lulurobb.nckalender.platform

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.startup.StartupState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The facade on a real device (13.3 AP-17). It runs in the library test APK (its own package, not an app), so the
 * database of its slot and the settings file it opens belong to that test package and no installed app is touched; it never
 * closes the database. The closing and
 * the wipe are tested in `DatabaseDeviceTest` with test-only names, because a closed `NcPlatform` stays closed.
 */
@RunWith(AndroidJUnit4::class)
class NcPlatformDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theFacadeIsASingletonAndTheDatabaseOpensAfterTheStartUp() = runBlocking<Unit> {
        val platform = NcPlatform.init(context)

        assertSame(platform, NcPlatform.get(context))
        // The start-up creates the account registry (and cleans up old data once) before the database may be opened.
        assertEquals(StartupState.Running, platform.start())
        assertNotNull(platform.accountRegistry.state.value)
        assertFalse(platform.isDatabaseClosed())
        platform.store.calendars()
        assertFalse(platform.isDatabaseClosed())
    }

    @Test
    fun theFacadeBindsToTheSlotOfTheRegistryAndOpensItsDatabase() = runBlocking<Unit> {
        val platform = NcPlatform.init(context)
        platform.start()

        // The slot was decided at construction by the pure read of the registry; the database file carries its name.
        assertTrue(platform.slotKey >= AccountRegistryRules.FIRST_KEY)
        platform.store.calendars()
        assertTrue(context.getDatabasePath(AccountSlotNames.of(platform.slotKey).databaseName).exists())
        // Nothing of the single-account version is left or created.
        assertFalse(context.getDatabasePath("nckalender.db").exists())
        assertTrue(platform.slotGuard.available())
    }
}
