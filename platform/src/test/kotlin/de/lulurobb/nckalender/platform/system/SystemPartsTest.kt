package de.lulurobb.nckalender.platform.system

import com.ibm.icu.util.TimeZone
import de.lulurobb.nckalender.remote.http.UserAgent
import de.lulurobb.nckalender.platform.NcPlatform
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SystemPartsTest {

    // ---- Windows zones (TE-12): ICU4J has the same getIDForWindowsID as android.icu ----

    private val mapper = IcuWindowsZoneMapper { name, region -> TimeZone.getIDForWindowsID(name, region) }

    @Test
    fun `TE-12 common Windows zone names map to their primary IANA zone`() {
        assertEquals("Europe/Berlin", mapper.ianaId("W. Europe Standard Time"))
        assertEquals("Europe/Paris", mapper.ianaId("Romance Standard Time"))
        assertEquals("America/New_York", mapper.ianaId("Eastern Standard Time"))
        assertEquals("Europe/London", mapper.ianaId("GMT Standard Time"))
    }

    @Test
    fun `TE-12 unknown and blank names give null`() {
        assertNull(mapper.ianaId("Nowhere Standard Time"))
        assertNull(mapper.ianaId(""))
        assertNull(mapper.ianaId("   "))
    }

    @Test
    fun `surrounding blanks of a Windows name are ignored`() {
        assertEquals("Europe/Berlin", mapper.ianaId("  W. Europe Standard Time "))
    }

    @Test
    fun `the ICU lookup is asked for the primary region 001`() {
        var asked: Pair<String, String>? = null
        IcuWindowsZoneMapper { name, region -> asked = name to region; "Europe/Berlin" }.ianaId("W. Europe Standard Time")

        assertEquals("W. Europe Standard Time" to "001", asked)
    }

    @Test
    fun `an empty ICU answer or an ICU exception gives null`() {
        assertNull(IcuWindowsZoneMapper { _, _ -> "" }.ianaId("X"))
        assertNull(IcuWindowsZoneMapper { _, _ -> "  " }.ianaId("X"))
        assertNull(IcuWindowsZoneMapper { _, _ -> throw IllegalArgumentException("bad") }.ianaId("X"))
    }

    // ---- User-Agent (7.1) ----

    @Test
    fun `the User-Agent has the documented form`() {
        assertEquals("NC Kalender/0.1.0-dev (Android 14; Pixel 8)", PlatformUserAgent.compose("0.1.0-dev", "14", "Pixel 8"))
    }

    @Test
    fun `the User-Agent replaces characters outside printable ASCII`() {
        val text = PlatformUserAgent.compose("0.1.0", "14", "Ger\u00e4t \u00dc-1 \uD83D\uDE00")

        assertTrue(UserAgent.isValid(text), text)
        assertTrue(text.contains("Ger_t"), text)
    }

    @Test
    fun `a missing value becomes unknown and the text is cut to 128 characters`() {
        assertEquals("NC Kalender/unknown (Android unknown; unknown)", PlatformUserAgent.compose(null, null, ""))
        val long = PlatformUserAgent.compose("1", "14", "M".repeat(500))

        assertEquals(UserAgent.MAX_LENGTH, long.length)
        assertTrue(UserAgent.isValid(long))
    }

    // ---- Custom Tabs (KO-02, SE-01): only the address check runs on the JVM ----

    @Test
    fun `SE-01 only https addresses with a host are opened`() {
        assertTrue(CustomTabsLauncher.isOpenable("https://cloud.example.org/login/v2/flow/abc"))
        assertTrue(CustomTabsLauncher.isOpenable("HTTPS://Cloud.Example.org/index.php/login/v2/flow/abc"))
        assertTrue(CustomTabsLauncher.isOpenable("https://cloud.example.org:8443/nextcloud/login"))
    }

    @Test
    fun `SE-01 other schemes, user info and broken addresses are not opened`() {
        for (bad in listOf(
            "http://cloud.example.org/login",
            "ftp://cloud.example.org/",
            "intent://cloud.example.org#Intent;end",
            "javascript:alert(1)",
            "https:///nohost",
            "https://user:pass@cloud.example.org/",
            "https://cloud.example.org:99999/",
            "https://cloud.example.org/a b",
            "cloud.example.org/login",
            "",
        )) {
            assertFalse(CustomTabsLauncher.isOpenable(bad), bad)
        }
    }

    // ---- System accent (DA-01) ----

    @Test
    fun `DA-01 opaque system colours are taken as they are`() {
        val colors = SystemAccent.fromColors(0xFF0B57D0.toInt(), 0xFFA8C7FA.toInt())

        assertEquals(SystemAccentColors(0xFF0B57D0.toInt(), 0xFFA8C7FA.toInt()), colors)
    }

    @Test
    fun `DA-01 a transparent or missing colour gives null`() {
        assertNull(SystemAccent.fromColors(0x000B57D0, 0xFFA8C7FA.toInt()))
        assertNull(SystemAccent.fromColors(0xFF0B57D0.toInt(), 0x80A8C7FA.toInt()))
        assertNull(SystemAccent.fromColors(0, 0))
    }

    // ---- process restart (B1) ----

    @Test
    fun `B1 the app restarts through the restart activity in the foreground and is killed in the background`() {
        assertEquals(ProcessRestart.Plan.RESTART_ACTIVITY, ProcessRestart.plan(appInForeground = true))
        assertEquals(ProcessRestart.Plan.KILL_ONLY, ProcessRestart.plan(appInForeground = false))
    }

    @Test
    fun `M2 only the foreground importance restarts through the activity, and a fallback kill is always posted`() {
        assertTrue(ProcessRestart.isForeground(android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND))
        for (importance in listOf(
            android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE,
            android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE,
            android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED,
        )) {
            assertFalse(ProcessRestart.isForeground(importance), "importance $importance")
        }
        assertTrue(ProcessRestart.FALLBACK_KILL_MILLIS in 1_000..3_000)
    }

    @Test
    fun `M1 the main process is the one named like the package`() {
        assertTrue(NcPlatform.isMainProcessName("de.example.app", "de.example.app"))
        assertFalse(NcPlatform.isMainProcessName("de.example.app:restart", "de.example.app"))
        assertFalse(NcPlatform.isMainProcessName(null, "de.example.app"))
    }
}
