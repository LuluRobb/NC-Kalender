package de.lulurobb.nckalender.core.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Version comparison of the update check (UP-01, UP-04, docs/architektur.md 10.3). */
class AppVersionTest {

    private fun tag(text: String) = assertNotNull(AppVersion.parseTag(text), text)

    private fun installed(text: String) = assertNotNull(AppVersion.parseInstalled(text), text)

    @Test
    fun `UP-01 versions compare numerically part by part`() {
        assertTrue(tag("v0.2.0") > installed("0.1.0"))
        assertTrue(tag("v1.10.0") > installed("1.9.0"), "10 is more than 9, not text order")
        assertTrue(tag("v1.0.1") > installed("1.0.0"))
        assertTrue(tag("v2.0.0") > installed("1.99.99"))
        assertTrue(tag("v0.1.0") < installed("0.1.1"))
        assertTrue(tag("v0.9.0") < installed("0.10.0"))
    }

    @Test
    fun `UP-01 missing parts count as zero and the same version is not newer`() {
        assertEquals(tag("v1.2"), installed("1.2.0"))
        assertEquals(tag("v1.2").hashCode(), installed("1.2.0").hashCode())
        assertTrue(tag("v1.2.0") <= installed("1.2"))
        assertTrue(tag("1.2.0.1") > installed("1.2.0"))
    }

    @Test
    fun `the tag may have a v or not, and is shown as three numbers`() {
        assertEquals("0.2.0", tag("v0.2.0").toString())
        assertEquals("0.2.0", tag("V0.2.0").toString())
        assertEquals("1.2.0", tag("1.2").toString())
        assertEquals("3.0.0", tag("3").toString())
    }

    @Test
    fun `UP-04 a tag with a suffix or text is no final release`() {
        for (text in listOf("v1.2.0-beta1", "v1.2.0-rc.1", "v1.2.0+build5", "nightly", "v", "", "v1..2", "v1.2.x", "v1.2.3.4.5", "version-1.2")) {
            assertNull(AppVersion.parseTag(text), text)
        }
        assertNull(AppVersion.parseTag("v99999999999.0.0"), "no overflow")
    }

    @Test
    fun `the installed version ignores a build suffix`() {
        assertEquals(installed("0.1.0"), installed("0.1.0-debug"))
        assertEquals(installed("0.1.0"), installed("0.1.0+7"))
        assertEquals(installed("1.2.3"), installed("v1.2.3-release"))
        assertNull(AppVersion.parseInstalled("debug"))
        assertNull(AppVersion.parseInstalled(""))
    }

    @Test
    fun `an installed pre-release is lower than the final release of the same number, but not lower than the version before`() {
        for (suffix in listOf("beta1", "BETA.2", "rc1", "alpha", "pre", "dev-3", "SNAPSHOT")) {
            assertTrue(installed("1.2.0-$suffix") < tag("v1.2.0"), suffix)
            assertTrue(installed("1.2.0-$suffix") > tag("v1.1.9"), suffix)
        }
        assertTrue(installed("1.2.0-beta1") < installed("1.2.0"))
        assertEquals(installed("1.2.0-beta1"), installed("1.2.0-beta2"), "both are pre-releases of the same number")
        assertEquals(tag("v1.2.0"), installed("1.2.0-debug"), "a build type is no pre-release")
    }
}
