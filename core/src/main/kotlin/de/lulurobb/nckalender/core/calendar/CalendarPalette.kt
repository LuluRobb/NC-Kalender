package de.lulurobb.nckalender.core.calendar

/**
 * The calendar colour palette (design 3.1, `PAL`) as opaque ARGB, for calendars without a server colour
 * (7.3 step 5). The same list lives in `:viewlogic`, which `:core` must not depend on.
 */
object CalendarPalette {
    val COLORS: List<Int> = listOf(
        0xFF2D6FD6.toInt(),
        0xFF23824A.toInt(),
        0xFFE07A1F.toInt(),
        0xFF7E57C2.toInt(),
        0xFFD6336C.toInt(),
        0xFF0F7C84.toInt(),
        0xFF9A6B4A.toInt(),
        0xFF66707A.toInt(),
    )

    /**
     * The palette colour of the calendar with the local [calendarId]. Calendars are numbered in the order they
     * were discovered, so this is "by order" and stays stable when other calendars come and go.
     */
    fun colorFor(calendarId: Long): Int = COLORS[Math.floorMod(calendarId - 1, COLORS.size.toLong()).toInt()]
}
