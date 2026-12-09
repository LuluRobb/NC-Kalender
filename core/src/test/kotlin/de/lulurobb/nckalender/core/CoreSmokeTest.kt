package de.lulurobb.nckalender.core

import de.lulurobb.nckalender.ical.IcalModule
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.remote.RemoteModule
import de.lulurobb.nckalender.store.StoreModule
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreSmokeTest {

    @Test
    fun `module is wired`() {
        assertEquals("core", CoreModule.NAME)
    }

    @Test
    fun `core sees the modules it builds on`() {
        assertEquals(listOf("ical", "remote", "store"), listOf(IcalModule.NAME, RemoteModule.NAME, StoreModule.NAME))
        assertEquals(1L, CalendarId(1).value)
    }
}
