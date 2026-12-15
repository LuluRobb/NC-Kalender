package de.lulurobb.nckalender.viewlogic.color

import java.security.MessageDigest

/**
 * The placeholder colours of the profile picture (KO-12, DESIGN 5 "Avatar"): the Nextcloud palette of 18 colours, chosen by a name.
 * Pure functions on ARGB integers, tested on the JVM.
 *
 * The palette is the one of the official apps: the colour rows red to yellow, yellow to blue and blue to red with 6 steps each. A
 * row starts at its first colour and stops one step before its last, because that colour starts the next row. The name picks one
 * colour: md5 of the lower-case name, the sum of its hex digits modulo 18.
 */
object AvatarPalette {

    private const val STEPS = 6

    private const val RED = 0xFFB6469D.toInt()
    private const val YELLOW = 0xFFDDCB55.toInt()
    private const val BLUE = 0xFF0082C9.toInt()

    /** The 18 colours in palette order (opaque ARGB). */
    val COLORS: List<Int> = mixRow(RED, YELLOW) + mixRow(YELLOW, BLUE) + mixRow(BLUE, RED)

    /** The palette index 0..17 of [seed]: the hex digit sum of the md5 of its lower-case text, modulo 18. */
    fun indexFor(seed: String): Int {
        val digest = MessageDigest.getInstance("MD5").digest(seed.lowercase(java.util.Locale.ROOT).toByteArray(Charsets.UTF_8))
        var sum = 0
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            sum += (value shr 4) + (value and 0x0F)
        }
        return sum % COLORS.size
    }

    private fun mixRow(from: Int, to: Int): List<Int> = List(STEPS) { step ->
        var color = 0xFF shl 24
        for (shift in intArrayOf(16, 8, 0)) {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            // Truncated like the official implementation: a + (b - a) / steps * step, never negative.
            val value = Math.floorDiv(a * STEPS + (b - a) * step, STEPS)
            color = color or (value shl shift)
        }
        color
    }
}

/** The placeholder colour (opaque ARGB) of the avatar for [seed], the display name or else the user id (KO-12). */
fun avatarPaletteColor(seed: String): Int = AvatarPalette.COLORS[AvatarPalette.indexFor(seed)]

/** The initials colour on [background]: white or black by WCAG contrast, at least 4,5:1 (a deliberate deviation from the always-white official app). */
fun avatarInkFor(background: Int): Int = ColorMath.inkFor(background)
