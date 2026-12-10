package de.lulurobb.nckalender.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.system.AndroidConnectivityMonitor
import de.lulurobb.nckalender.platform.system.AndroidPermissionReader
import de.lulurobb.nckalender.platform.system.AndroidXmlParserFactory
import de.lulurobb.nckalender.platform.system.IcuWindowsZoneMapper
import de.lulurobb.nckalender.platform.system.PlatformUserAgent
import de.lulurobb.nckalender.platform.system.SystemAccent
import de.lulurobb.nckalender.remote.http.UserAgent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.StringReader

/** Platform parts that need real Android classes: XML parser, ICU, accent colour, connectivity, permissions, settings file. */
@RunWith(AndroidJUnit4::class)
class SystemDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun xmlParserReadsNamespacedDavAnswers() {
        val parser = AndroidXmlParserFactory().newParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(
            StringReader(
                "<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>/x</d:href></d:response></d:multistatus>",
            ),
        )
        var href: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "href" && parser.namespace == "DAV:") {
                href = parser.nextText()
            }
        }
        assertEquals("/x", href)
    }

    @Test
    fun xmlParserDoesNotExpandDeclaredEntitiesAndTheFeaturesAreOffFromTheStart() {
        val parser = AndroidXmlParserFactory().newParser()
        assertEquals(false, parser.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL))
        // Switching relaxed parsing off again must not throw.
        parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", false)

        parser.setInput(StringReader("<!DOCTYPE a [<!ENTITY x \"expanded-value\">]><a>&x;</a>"))
        val text = StringBuilder()
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.TEXT || parser.eventType == XmlPullParser.ENTITY_REF) {
                    text.append(parser.text.orEmpty())
                }
            }
        } catch (expected: XmlPullParserException) {
            // An undeclared entity is an error: fine, nothing was expanded.
        }
        assertFalse("entity was expanded: $text", text.contains("expanded-value"))
    }

    @Test
    fun eachCallGivesAFreshParser() {
        val factory = AndroidXmlParserFactory()
        assertTrue(factory.newParser() !== factory.newParser())
    }

    @Test
    fun icuMapsWindowsZoneNames() {
        val mapper = IcuWindowsZoneMapper()

        assertEquals("Europe/Berlin", mapper.ianaId("W. Europe Standard Time"))
        assertEquals("America/New_York", mapper.ianaId("Eastern Standard Time"))
        assertNull(mapper.ianaId("Nowhere Standard Time"))
    }

    @Test
    fun systemAccentIsNullOrOpaque() {
        val accent = SystemAccent.read(context)

        if (accent != null) {
            assertEquals(0xFF, accent.tone40 ushr 24)
            assertEquals(0xFF, accent.tone80 ushr 24)
        }
    }

    @Test
    fun connectivityStartsWithTheStateOfTheActiveNetwork() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
        val expected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        assertEquals(expected, AndroidConnectivityMonitor(context).online.value)
    }

    @Test
    fun permissionReaderMatchesTheSystem() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        val state = AndroidPermissionReader(context).read()

        assertEquals(granted && notifications.areNotificationsEnabled(), state.notificationsAllowed)
        assertEquals(alarms.canScheduleExactAlarms(), state.exactAlarmsAllowed)
        // A channel id that does not exist changes nothing.
        assertEquals(state, AndroidPermissionReader(context, reminderChannelId = "nck_test_missing_channel").read())
    }

    @Test
    fun userAgentOfTheDeviceIsValid() {
        val text = PlatformUserAgent.create(context)

        assertTrue(text, UserAgent.isValid(text))
        assertTrue(text, text.startsWith("NC Kalender/"))
    }

    @Test
    fun settingsAreCommittedToTheirPreferencesFileAndReadBackByANewStore() {
        // Test-only file name: the real nck_settings of an installed app is never touched.
        val fileName = "nck_test_settings"
        try {
            PrefsSettingsStore(context, fileName).update { it.copy(themeMode = ThemeMode.DARK, hourHeightDp = 90, teardownPending = true) }

            val prefs = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            assertEquals("DARK", prefs.getString("theme_mode", null))
            assertEquals(true, prefs.getBoolean("teardown_pending", false))
            val reread = PrefsSettingsStore(context, fileName).settings.value
            assertEquals(ThemeMode.DARK, reread.themeMode)
            assertEquals(90, reread.hourHeightDp)
            assertTrue(reread.teardownPending)
        } finally {
            context.deleteSharedPreferences(fileName)
        }
    }
}
