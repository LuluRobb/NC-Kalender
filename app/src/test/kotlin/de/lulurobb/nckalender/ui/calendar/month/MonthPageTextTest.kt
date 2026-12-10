package de.lulurobb.nckalender.ui.calendar.month

import de.lulurobb.nckalender.ui.calendar.formatDe
import org.junit.jupiter.api.Test
import java.util.Locale
import kotlin.test.assertEquals

class MonthPageTextTest {

    @Test
    fun `the description of a month cell lists the parts that exist`() {
        assertEquals("Mittwoch, 9. Dezember", monthCellDescription("Mittwoch, 9. Dezember", null, null))
        assertEquals("Heute, Mittwoch, 9. Dezember, ausgewählt, 3 Termine", monthCellDescription("Heute, Mittwoch, 9. Dezember", "ausgewählt", "3 Termine"))
    }

    @Test
    fun `numbers in texts are formatted the German way whatever the device language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("Kalenderwoche 50", "Kalenderwoche %1\$d".formatDe(50))
            assertEquals("+12", "+%1\$d".formatDe(12))
            assertEquals("1.234", "%,d".formatDe(1234))
        } finally {
            Locale.setDefault(before)
        }
    }
}
