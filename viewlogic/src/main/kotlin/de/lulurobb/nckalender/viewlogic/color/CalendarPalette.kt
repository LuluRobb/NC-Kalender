package de.lulurobb.nckalender.viewlogic.color

/**
 * The calendar colour palette of the design (DESIGN 3.1, `PAL`), as opaque ARGB. Used for calendars without a
 * server colour and for the contrast tests of [ColorMath.inkFor].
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

    /** The palette colour for the calendar at [index], repeating after the last. */
    fun colorAt(index: Int): Int = COLORS[Math.floorMod(index, COLORS.size)]
}
