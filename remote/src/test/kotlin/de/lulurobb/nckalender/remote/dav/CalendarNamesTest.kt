package de.lulurobb.nckalender.remote.dav

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarNamesTest {

    @Test
    fun `a calendar is the same by name, also when the local copy still carries the owner suffix`() {
        assertTrue(CalendarNames.sameCalendar("Family", "Family"))
        assertTrue(CalendarNames.sameCalendar("Family (Anna Example)", "Family"))
        assertTrue(CalendarNames.sameCalendar("Family (Owner) (Anna Example)", "Family (Owner)"))
    }

    @Test
    fun `other names and a longer name without brackets are not the same`() {
        assertFalse(CalendarNames.sameCalendar("Family", "Work"))
        assertFalse(CalendarNames.sameCalendar("Family tree", "Family"))
        assertFalse(CalendarNames.sameCalendar("Family (", "Family"))
        assertFalse(CalendarNames.sameCalendar("Family", "Family (Anna Example)"))
    }
}
