package de.lulurobb.nckalender.model.event

/**
 * The answer of an attendee (TN-02, TN-03): the `PARTSTAT` of an `ATTENDEE` line. A missing value, `NEEDS-ACTION` and every value the
 * app does not show (`DELEGATED`, `COMPLETED`, `IN-PROCESS`, X- values) are [NEEDS_ACTION] ("Keine Antwort").
 */
enum class AttendeeStatus(val icsValue: String) {
    ACCEPTED("ACCEPTED"),
    TENTATIVE("TENTATIVE"),
    DECLINED("DECLINED"),
    NEEDS_ACTION("NEEDS-ACTION"),
    ;

    companion object {
        /** The status of a `PARTSTAT` value; missing or unknown is [NEEDS_ACTION]. */
        fun fromIcs(value: String?): AttendeeStatus =
            entries.firstOrNull { it.icsValue.equals(value?.trim(), ignoreCase = true) } ?: NEEDS_ACTION
    }
}

/** The three answers to an invitation (TN-03), in the order of the segmented button ("Zusagen | Vielleicht | Absagen"). */
enum class InvitationAnswer(val status: AttendeeStatus) {
    ACCEPT(AttendeeStatus.ACCEPTED),
    MAYBE(AttendeeStatus.TENTATIVE),
    DECLINE(AttendeeStatus.DECLINED),
}

/**
 * One person of an event (TN-01, TN-02): an `ATTENDEE` line, or the `ORGANIZER` in the detail.
 *
 * @param address the mail address without `mailto:` as written (compare with [key])
 * @param name the `CN`, null if missing or empty
 * @param status the answer (for the organizer the `PARTSTAT` of its own attendee line, else [AttendeeStatus.ACCEPTED])
 * @param isOrganizer true for the organizer row of the detail
 * @param isUser true if the address is one of the user's addresses
 */
data class Attendee(
    val address: String,
    val name: String? = null,
    val status: AttendeeStatus = AttendeeStatus.NEEDS_ACTION,
    val isOrganizer: Boolean = false,
    val isUser: Boolean = false,
) {
    /** The address as compared: lower case, trimmed, without `mailto:`. */
    val key: String get() = keyOf(address)

    /** What a row shows as its main line: the name, else the address. */
    val label: String get() = name?.takeIf { it.isNotBlank() } ?: address

    companion object {
        /** The comparison form of an address (lower case, without quotes, spaces and a leading `mailto:`). */
        fun keyOf(address: String): String {
            val text = address.trim().trim('"').trim()
            val plain = if (text.regionMatches(0, "mailto:", 0, 7, ignoreCase = true)) text.substring(7) else text
            return plain.trim().lowercase()
        }

        private val MAIL = Regex("^[^@\\s<>(),;:\"\\[\\]]+@[^@\\s<>(),;:\"\\[\\]]+\\.[^@\\s<>(),;:\"\\[\\]]{2,}$")

        /** TN-01: true if [text] looks like a mail address that can be invited (one `@`, a dot in the domain, no spaces or separators). */
        fun isMailAddress(text: String): Boolean = MAIL.matches(text.trim())
    }
}

/** Where a search hit comes from (TN-01). */
enum class AttendeeSource { USER, CONTACT }

/** One hit of the attendee search (TN-01): a Nextcloud user or a contact of one of the user's address books. */
data class AttendeeCandidate(val address: String, val name: String?, val source: AttendeeSource) {
    fun toAttendee(): Attendee = Attendee(address = address, name = name)
}

/**
 * The result of the attendee search (TN-01). [offline] true: no search was possible (no connection, no account, the server refused);
 * the form then offers the free mail entry only. [failed] true: the server was reached but the search failed.
 */
data class AttendeeSearchResult(
    val users: List<AttendeeCandidate> = emptyList(),
    val contacts: List<AttendeeCandidate> = emptyList(),
    val offline: Boolean = false,
    val failed: Boolean = false,
) {
    companion object {
        val EMPTY = AttendeeSearchResult()
        val OFFLINE = AttendeeSearchResult(offline = true)
    }
}
