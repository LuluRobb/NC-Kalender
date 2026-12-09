package de.lulurobb.nckalender.core.update

/**
 * A version number of the form `X.Y.Z` (one to four numeric parts) for the update check (UP-01, UP-04, 10.3).
 *
 * Versions compare numerically part by part, missing parts count as 0 (`1.2` equals `1.2.0`, `1.10.0` is newer than `1.9.0`).
 */
class AppVersion private constructor(private val parts: List<Int>) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(parts.size, other.parts.size)) {
            val c = (parts.getOrElse(i) { 0 }).compareTo(other.parts.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is AppVersion && compareTo(other) == 0

    override fun hashCode(): Int = parts.dropLastWhile { it == 0 }.hashCode()

    /** The version as `X.Y.Z` (at least three parts), without a leading `v`. */
    override fun toString(): String = (parts + List(maxOf(0, 3 - parts.size)) { 0 }).joinToString(".")

    companion object {
        private const val MAX_PARTS = 4
        private const val MAX_DIGITS = 9

        /**
         * The version of a release tag: `vX.Y.Z` or `X.Y.Z`. Null for anything else, in particular for a tag with a suffix such
         * as `v1.2.0-beta1` (a pre-release, UP-04): only final releases are offered.
         */
        fun parseTag(tag: String): AppVersion? = parse(tag.trim().removePrefix("v").removePrefix("V"))

        /**
         * The base version of the installed app (`BuildConfig.VERSION_NAME`): a suffix after `-` or `+` such as `0.1.0-debug` is
         * ignored. Null if no numeric version is left.
         */
        fun parseInstalled(versionName: String): AppVersion? {
            val base = versionName.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            return parse(base)
        }

        private fun parse(text: String): AppVersion? {
            if (text.isEmpty()) return null
            val pieces = text.split('.')
            if (pieces.size > MAX_PARTS) return null
            val numbers = pieces.map { piece ->
                if (piece.isEmpty() || piece.length > MAX_DIGITS || !piece.all { it in '0'..'9' }) return null
                piece.toInt()
            }
            return AppVersion(numbers)
        }
    }
}
