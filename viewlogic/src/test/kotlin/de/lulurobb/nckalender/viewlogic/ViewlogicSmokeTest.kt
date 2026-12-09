package de.lulurobb.nckalender.viewlogic

import de.lulurobb.nckalender.model.settings.CalendarView
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewlogicSmokeTest {

    @Test
    fun `module is wired`() {
        assertEquals("viewlogic", ViewlogicModule.NAME)
    }

    @Test
    fun `viewlogic sees the model`() {
        assertEquals(3, CalendarView.entries.size)
    }
}
