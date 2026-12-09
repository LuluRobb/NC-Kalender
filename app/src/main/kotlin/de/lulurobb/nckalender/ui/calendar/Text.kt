package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.ui.common.AppLocale

/**
 * Fills the placeholders of a string resource with the numbers and texts of the calendar views: with the app locale (German or
 * English, DA-04) and Latin digits, see [AppLocale].
 */
internal fun String.formatDe(vararg args: Any?): String = String.format(AppLocale.current(), this, *args)
