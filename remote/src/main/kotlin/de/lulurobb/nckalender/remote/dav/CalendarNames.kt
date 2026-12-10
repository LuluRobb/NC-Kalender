package de.lulurobb.nckalender.remote.dav

/**
 * Calendar names as the server shows them. A calendar that is shared with the user carries the owner's display name in
 * brackets after the name (`Family (Anna Example)`); the owner and the Activity stream know the plain name (`Family`).
 */
object CalendarNames {

    /**
     * [name] without a trailing ` (<ownerDisplayName>)`. Only that exact suffix is removed, and never down to an empty name;
     * everything else (no owner known, other brackets) stays as it is. Call it for the copy of a shared calendar only: the server
     * adds the suffix there, while an own calendar may well be called `Trip (Anna Example)` by its owner.
     */
    fun stripOwnerSuffix(name: String, ownerDisplayName: String?): String {
        val owner = ownerDisplayName?.trim()?.takeIf { it.isNotEmpty() } ?: return name
        val suffix = " ($owner)"
        return if (name.endsWith(suffix) && name.length > suffix.length) name.removeSuffix(suffix) else name
    }

    /**
     * True if a calendar stored as [localName] is the one the server calls [serverName] (for example in an Activity entry).
     * Exact match only: shared copies are stored without the owner suffix (see [stripOwnerSuffix]), and a prefix rule would
     * confuse an own calendar `Work (Other)` with `Work`.
     */
    fun sameCalendar(localName: String, serverName: String): Boolean = localName == serverName
}
