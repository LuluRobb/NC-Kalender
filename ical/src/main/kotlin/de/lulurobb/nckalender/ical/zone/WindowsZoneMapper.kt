package de.lulurobb.nckalender.ical.zone

/**
 * Port for the mapping of Windows time zone names (as used in Outlook invitations, for example
 * "W. Europe Standard Time") to IANA zone ids (TE-12, docs/architektur.md 6.3).
 *
 * Android: `android.icu.util.TimeZone.getIDForWindowsID(name, "001")` in `:platform`. JVM tests: the same
 * method from ICU4J (test dependency only). Pure code in this module must not depend on either.
 */
fun interface WindowsZoneMapper {

    /** The IANA id for the Windows zone name, or null if the name is not a known Windows zone. */
    fun ianaId(windowsName: String): String?

    companion object {
        /** A mapper that knows no Windows names (Windows names then fall through to the VTIMEZONE). */
        val NONE: WindowsZoneMapper = WindowsZoneMapper { null }
    }
}
