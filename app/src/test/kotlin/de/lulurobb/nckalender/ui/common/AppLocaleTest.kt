package de.lulurobb.nckalender.ui.common

import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.ui.settings.formatClock
import de.lulurobb.nckalender.ui.settings.formatLongDate
import de.lulurobb.nckalender.ui.settings.formatShortDate
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Formatting follows the app language (DA-04): German 24 h, English with the system 12/24 h setting, Latin digits always. */
class AppLocaleTest {

    private val wednesday = LocalDate.of(2026, 12, 9)

    @AfterEach
    fun back() {
        AppLocale.provider = { Locale.GERMAN }
        AppLocale.systemIs24Hour = { true }
    }

    private fun english(is24Hour: Boolean = true, tag: String = "en-US") {
        AppLocale.provider = { Locale.forLanguageTag(tag) }
        AppLocale.systemIs24Hour = { is24Hour }
    }

    @Test
    fun `German dates and clock`() {
        assertEquals("09:05", formatClock(LocalTime.of(9, 5)))
        assertEquals("Mi., 9. Dez.", formatShortDate(wednesday))
        assertEquals("9. Dez. 2026", formatLongDate(wednesday))
        assertEquals("1,5", "%.1f".formatDe(1.5))
        assertEquals("24:00", AppLocale.minute(1440))
    }

    @Test
    fun `English dates, with the clock following the system setting`() {
        english(is24Hour = false)
        assertEquals("Wed, Dec 9", formatShortDate(wednesday))
        assertEquals("Dec 9, 2026", formatLongDate(wednesday))
        assertEquals("9:05 AM", formatClock(LocalTime.of(9, 5)))
        assertEquals("6:30 PM", formatClock(LocalTime.of(18, 30)))
        assertEquals("12:00 AM", AppLocale.minute(1440))
        assertEquals("1.5", "%.1f".formatDe(1.5))
        english(is24Hour = true)
        assertEquals("18:30", formatClock(LocalTime.of(18, 30)))
        assertEquals("24:00", AppLocale.minute(1440))
    }

    @Test
    fun `German stays 24 hours even when the system clock is 12 hours`() {
        AppLocale.systemIs24Hour = { false }
        assertEquals("18:30", formatClock(LocalTime.of(18, 30)))
        assertTrue(AppLocale.is24Hour())
    }

    @Test
    fun `other device languages fall back to German, and digits stay Latin`() {
        AppLocale.provider = { Locale.forLanguageTag("ar-EG") }
        assertFalse(AppLocale.isEnglish)
        assertEquals("Kalenderwoche 50", "Kalenderwoche %1\$d".formatDe(50))
        AppLocale.provider = { Locale.forLanguageTag("en-GB") }
        assertEquals("Week 1,234", "Week %,d".formatDe(1234))
        assertEquals("latn", AppLocale.current().getUnicodeLocaleType("nu"))
    }
}
