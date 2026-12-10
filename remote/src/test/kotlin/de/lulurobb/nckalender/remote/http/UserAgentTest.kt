package de.lulurobb.nckalender.remote.http

import okhttp3.Headers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserAgentTest {

    @Test
    fun `plain values give the documented form`() {
        assertEquals(
            "NC Kalender/0.1.0-dev (Android 15; SM-S921B)",
            UserAgent.build("0.1.0-dev", "15", "SM-S921B"),
        )
    }

    @Test
    fun `non ASCII characters of the device name become underscores`() {
        val agent = UserAgent.build("0.1.0", "15", "Gerät Größe \u00e9\u4e2d")
        assertEquals("NC Kalender/0.1.0 (Android 15; Ger_t Gr__e __)", agent)
        assertTrue(agent.all { it.code in 0x20..0x7E })
    }

    @Test
    fun `control characters are replaced`() {
        val agent = UserAgent.build("1", "15", "A\r\nB\tC\u0000")
        assertEquals("NC Kalender/1 (Android 15; A__B_C_)", agent)
    }

    @Test
    fun `the result is cut to 128 characters`() {
        val agent = UserAgent.build("0.1.0", "15", "M".repeat(500))
        assertEquals(UserAgent.MAX_LENGTH, agent.length)
        assertTrue(agent.startsWith("NC Kalender/0.1.0 (Android 15; MMM"))
    }

    @Test
    fun `blank parts become unknown`() {
        assertEquals("NC Kalender/unknown (Android unknown; unknown)", UserAgent.build("", "  ", ""))
    }

    @Test
    fun `OkHttp accepts the cleaned value as a header`() {
        val agent = UserAgent.build("0.1.0", "15", "Ger\u00e4t \u2603 \u0001")
        // Headers.Builder.add throws for characters outside 0x20..0x7E (except tab), so this proves the cleaning.
        assertEquals(agent, Headers.Builder().add("User-Agent", agent).build()["User-Agent"])
    }

    @Test
    fun `TE-03 the OpenStreetMap form has the app and version and the project address but no device data`() {
        val agent = UserAgent.openStreetMap(UserAgent.build("0.1.0", "15", "SM-S921B"))

        assertEquals("NC Kalender/0.1.0 (+https://github.com/LuluRobb/NC-Kalender)", agent)
        assertTrue(UserAgent.isValid(agent))
        assertEquals(agent, Headers.Builder().add("User-Agent", agent).build()["User-Agent"])
    }
}
