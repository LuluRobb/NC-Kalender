package de.lulurobb.nckalender.platform

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The facade on a real device (13.3 AP-17). It runs in the library test APK (its own package, not an app), so the
 * `nckalender.db` and the settings file it opens belong to that test package and no installed app is touched; it never
 * closes the database. The closing and
 * the wipe are tested in `DatabaseDeviceTest` with test-only names, because a closed `NcPlatform` stays closed.
 */
@RunWith(AndroidJUnit4::class)
class NcPlatformDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theFacadeIsASingletonAndTheDatabaseOpens() {
        val platform = NcPlatform.init(context)

        assertSame(platform, NcPlatform.get(context))
        assertFalse(platform.isDatabaseClosed())
        platform.store.calendars()
        assertFalse(platform.isDatabaseClosed())
    }
}
