package de.lulurobb.nckalender.platform

import de.lulurobb.nckalender.core.CoreModule
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PlatformSmokeTest {

    @Test
    fun `platform lives in its own package`() {
        assertEquals("de.lulurobb.nckalender.platform", NcPlatform::class.java.packageName)
    }

    @Test
    fun `platform sees core through its api dependency`() {
        assertEquals("core", CoreModule.NAME)
    }
}
