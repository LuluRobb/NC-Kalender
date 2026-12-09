package de.lulurobb.nckalender.platform.system

import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper

/**
 * [WindowsZoneMapper] over the ICU of the platform (TE-12, 6.3): `android.icu.util.TimeZone.getIDForWindowsID(name, "001")`
 * gives the IANA id of the primary ("001") region of a Windows zone name such as `W. Europe Standard Time`.
 *
 * [lookup] is the ICU call; it is a parameter so the rules around it run on the JVM (tests pass ICU4J, which has the
 * same method).
 */
class IcuWindowsZoneMapper internal constructor(
    private val lookup: (windowsName: String, region: String) -> String?,
) : WindowsZoneMapper {

    /** The mapper of the device, backed by `android.icu`. */
    constructor() : this({ name, region -> android.icu.util.TimeZone.getIDForWindowsID(name, region) })

    override fun ianaId(windowsName: String): String? {
        val name = windowsName.trim()
        if (name.isEmpty()) return null
        val id = try {
            lookup(name, PRIMARY_REGION)
        } catch (_: RuntimeException) {
            null
        }
        return id?.takeIf { it.isNotBlank() }
    }

    private companion object {
        /** ICU region code of the default ("territory 001") mapping of a Windows zone. */
        const val PRIMARY_REGION = "001"
    }
}
