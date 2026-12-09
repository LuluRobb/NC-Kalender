package de.lulurobb.nckalender.ui.calendar

import java.util.Locale

/**
 * Fills the placeholders of a string resource with the numbers and texts of the calendar views: always with the German locale
 * (DA-03, the app is German only), so the output does not depend on the device language (digits, separators).
 */
internal fun String.formatDe(vararg args: Any?): String = String.format(Locale.GERMAN, this, *args)
