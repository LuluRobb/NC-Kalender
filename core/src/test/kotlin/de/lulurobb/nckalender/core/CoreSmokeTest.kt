package de.lulurobb.nckalender.core

import de.lulurobb.nckalender.model.CalendarId
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreSmokeTest {

    @Test
    fun `module is wired`() {
        assertEquals("core", CoreModule.NAME)
    }

    @Test
    fun `core sees the model through its api dependency`() {
        assertEquals(1L, CalendarId(1).value)
    }
}
