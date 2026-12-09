package de.lulurobb.nckalender.platform

import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Documents the debt of the wiring (AP-17): `NcPlatform` still uses two stand-ins for services that do not exist yet.
 * The test lists them by name and fails once the marker says the wiring is complete while they are still there.
 */
class NcPlatformStandInsTest {

    @Test
    fun `the stand-ins are listed by name and still used in NcPlatform`() {
        val source = File("src/main/kotlin/de/lulurobb/nckalender/platform/NcPlatform.kt").readText()
        for (name in NcPlatform.STAND_INS) {
            // Once in the list STAND_INS, at least once where it is used.
            assertTrue(Regex(Regex.escape(name)).findAll(source).count() >= 2, "$name is listed but not used (remove it from STAND_INS)")
        }
    }

    @Test
    fun `the wiring uses no no-op stand-in of the core ports and no placeholder`() {
        val source = File("src/main/kotlin/de/lulurobb/nckalender/platform/NcPlatform.kt").readText()
        val code = source.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/**") }.joinToString("\n")

        for (forbidden in listOf("NoOp", "ObjectWriteListener.None", "InMemory", "UnavailableApkDownloader")) {
            assertTrue(!code.contains(forbidden), "$forbidden is still used in NcPlatform: replace the stand-ins in NcPlatform (AP-21)")
        }
    }

    @Test
    fun `the wiring is not marked complete while stand-ins are left`() {
        if (NcPlatform.WIRING_COMPLETE && NcPlatform.STAND_INS.isNotEmpty()) {
            fail("replace the stand-ins in NcPlatform (AP-21): ${NcPlatform.STAND_INS.joinToString()}")
        }
    }
}
