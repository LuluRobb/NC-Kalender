package de.lulurobb.nckalender.ical

import com.ibm.icu.util.TimeZone
import org.dmfs.rfc5545.recur.Freq
import org.dmfs.rfc5545.recur.RecurrenceRule
import kotlin.test.Test
import kotlin.test.assertEquals

class IcalSmokeTest {

    @Test
    fun `module is wired`() {
        assertEquals("ical", IcalModule.NAME)
    }

    @Test
    fun `lib-recur parses a rule`() {
        val rule = RecurrenceRule("FREQ=WEEKLY;COUNT=3")
        assertEquals(Freq.WEEKLY, rule.freq)
    }

    @Test
    fun `icu4j maps a Windows zone name like android icu does`() {
        assertEquals("Europe/Berlin", TimeZone.getIDForWindowsID("W. Europe Standard Time", "DE"))
    }
}
