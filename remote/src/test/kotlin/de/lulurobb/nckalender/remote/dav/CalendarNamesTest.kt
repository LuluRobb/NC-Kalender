package de.lulurobb.nckalender.remote.dav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalendarNamesTest {

    @Test
    fun `a calendar is the same only by exact name`() {
        assertTrue(CalendarNames.sameCalendar("Family", "Family"))
        assertTrue(CalendarNames.sameCalendar("Family (Owner)", "Family (Owner)"))
    }

    @Test
    fun `an own calendar with a bracket group is not mistaken for another calendar`() {
        assertFalse(CalendarNames.sameCalendar("Work (Other)", "Work"))
        assertFalse(CalendarNames.sameCalendar("Family (Anna Example)", "Family"))
    }

    @Test
    fun `other names and a longer name without brackets are not the same`() {
        assertFalse(CalendarNames.sameCalendar("Family", "Work"))
        assertFalse(CalendarNames.sameCalendar("Family tree", "Family"))
        assertFalse(CalendarNames.sameCalendar("Family (", "Family"))
        assertFalse(CalendarNames.sameCalendar("Family", "Family (Anna Example)"))
    }

    @Test
    fun `the owner suffix is removed only when it is exactly the owner and something is left`() {
        assertEquals("Family", CalendarNames.stripOwnerSuffix("Family (Anna Example)", "Anna Example"))
        assertEquals("Family (Anna Example)", CalendarNames.stripOwnerSuffix("Family (Anna Example)", "Bob Example"))
        assertEquals("Family (Anna Example)", CalendarNames.stripOwnerSuffix("Family (Anna Example)", null))
        assertEquals("Family (Anna Example)", CalendarNames.stripOwnerSuffix("Family (Anna Example)", " "))
        assertEquals("Family (Anna Example) x", CalendarNames.stripOwnerSuffix("Family (Anna Example) x", "Anna Example"))
        assertEquals(" (Anna Example)", CalendarNames.stripOwnerSuffix(" (Anna Example)", "Anna Example"))
        assertEquals("A (Anna Example)", CalendarNames.stripOwnerSuffix("A (Anna Example) (Anna Example)", "Anna Example"))
    }
}
