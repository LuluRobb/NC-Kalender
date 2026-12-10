package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.ZoneConversion
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The frame a series lives in: the form of the master's DTSTART and the zone that turns its local times into
 * instants (docs/architektur.md 6.3, 6.5 step 7, 6.7).
 *
 * - DATE: all-day, local times are midnights
 * - FLOATING: no zone; the device zone shows it
 * - UTC: wall clock is UTC
 * - ZONED: wall clock of [zone], written with the TZID text [tzid]
 *
 * The recurrence key of an occurrence is its start in this frame (see [keyOf]); RECURRENCE-ID, EXDATE and
 * RDATE values in other forms are converted into it first, with the same rules as `LibRecurExpander` (a test
 * compares both). [exact] is false for a zone that could not be resolved exactly (6.3): the editor then writes
 * changed times in the device zone.
 */
internal class TimeFrame private constructor(
    val kind: Kind,
    private val conv: ZoneConversion,
    val tzid: String?,
    val exact: Boolean,
    private val deviceZone: ZoneId,
    private val document: IcsDocument?,
    private val resolver: TimeZoneResolver?,
    /** Time of day of the master's start: a RECURRENCE-ID that is only a date on a timed series names the instance at this time. */
    private val startTime: LocalTime? = null,
) {
    enum class Kind { DATE, FLOATING, UTC, ZONED }

    /** The zone that converts (for a zone built from its VTIMEZONE only the standard offset, for reporting). */
    val zone: ZoneId get() = conv.zone

    val isAllDay: Boolean get() = kind == Kind.DATE

    /** True if [other] describes the same wall clock: same kind, zone and TZID text. */
    fun sameFrameAs(other: TimeFrame): Boolean = kind == other.kind && conv.sameAs(other.conv) && tzid == other.tzid

    /** The wall clock of [value] in this frame (rules of 6.5 step 7). */
    fun localOf(value: IcsDateTime): LocalDateTime =
        when (kind) {
            Kind.DATE -> when (value) {
                is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, deviceZone).toLocalDate().atStartOfDay()
                else -> rawLocal(value).toLocalDate().atStartOfDay()
            }
            Kind.FLOATING -> when (value) {
                is IcsDateTime.Floating -> rawLocal(value)
                is IcsDateTime.Date -> startTime?.let { value.date.atTime(it) } ?: rawLocal(value)
                else -> LocalDateTime.ofInstant(instantOf(value), deviceZone)
            }
            Kind.UTC, Kind.ZONED -> when (value) {
                is IcsDateTime.Date -> startTime?.let { value.date.atTime(it) } ?: rawLocal(value)
                is IcsDateTime.Floating -> rawLocal(value)
                is IcsDateTime.Zoned ->
                    if (kind == Kind.ZONED && zonedConversion(value).sameAs(conv)) value.dateTime else conv.local(instantOf(value))
                else -> conv.local(instantOf(value))
            }
        }

    /** The instant a wall clock of this frame stands for (DST gap: moved forward, overlap: earlier offset). */
    fun instantOfLocal(local: LocalDateTime): Instant = conv.instant(local)

    /** The wall clock of an instant in this frame. */
    fun localOfInstant(instant: Instant): LocalDateTime = conv.local(instant)

    /** The recurrence key (6.5 step 7) of a wall clock of this frame. */
    fun keyOf(local: LocalDateTime): String =
        when (kind) {
            Kind.DATE -> IcsDateTime.formatDate(local.toLocalDate())
            Kind.UTC -> IcsDateTime.formatDateTime(local) + "Z"
            else -> IcsDateTime.formatDateTime(local)
        }

    /** The recurrence key of a RECURRENCE-ID (or any) value. */
    fun keyOf(value: IcsDateTime): String = keyOf(localOf(value))

    /** A value of this frame's own form for a wall clock of the frame (DTSTART, DTEND, RECURRENCE-ID, EXDATE of the master). */
    fun valueOf(local: LocalDateTime): IcsDateTime =
        when (kind) {
            Kind.DATE -> IcsDateTime.Date(local.toLocalDate())
            Kind.FLOATING -> IcsDateTime.Floating(local)
            Kind.UTC -> IcsDateTime.Utc(local.toInstant(ZoneOffset.UTC))
            Kind.ZONED -> IcsDateTime.Zoned(local, tzid!!)
        }

    /** A value in the form of [template] (another property that may use another form) for a wall clock of this frame. */
    fun valueLike(local: LocalDateTime, template: IcsDateTime): IcsDateTime =
        when (template) {
            is IcsDateTime.Date -> IcsDateTime.Date(local.toLocalDate())
            is IcsDateTime.Floating -> IcsDateTime.Floating(local)
            is IcsDateTime.Utc -> IcsDateTime.Utc(instantOfLocal(local))
            is IcsDateTime.Zoned ->
                if (kind == Kind.ZONED && template.tzid.trim() == tzid) {
                    IcsDateTime.Zoned(local, template.tzid)
                } else {
                    IcsDateTime.Zoned(zonedConversion(template).local(instantOfLocal(local)), template.tzid)
                }
        }

    private fun rawLocal(value: IcsDateTime): LocalDateTime =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay()
            is IcsDateTime.Floating -> value.dateTime
            is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, ZoneOffset.UTC)
            is IcsDateTime.Zoned -> value.dateTime
        }

    /** The instant of any value; floating and date values are read in the device zone. */
    fun instantOf(value: IcsDateTime): Instant =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay(deviceZone).toInstant()
            is IcsDateTime.Floating -> value.dateTime.atZone(deviceZone).toInstant()
            is IcsDateTime.Utc -> value.instant
            is IcsDateTime.Zoned -> zonedConversion(value).instant(value.dateTime)
        }

    private fun zonedConversion(value: IcsDateTime.Zoned): ZoneConversion =
        if (resolver != null) {
            ZoneConversion(resolver.resolve(value.tzid, document, value.dateTime.year, deviceZone))
        } else {
            ZoneConversion(deviceZone, null)
        }

    companion object {

        /**
         * The frame of a master with this DTSTART; null (unreadable) gives a floating frame in the device zone.
         * [document] is used for VTIMEZONE lookup.
         */
        fun of(masterStart: IcsDateTime?, document: IcsDocument, resolver: TimeZoneResolver, deviceZone: ZoneId): TimeFrame =
            when (masterStart) {
                null, is IcsDateTime.Floating -> TimeFrame(Kind.FLOATING, ZoneConversion(deviceZone, null), null, true, deviceZone, document, resolver, startTimeOf(masterStart))
                is IcsDateTime.Date -> TimeFrame(Kind.DATE, ZoneConversion(deviceZone, null), null, true, deviceZone, document, resolver)
                is IcsDateTime.Utc -> TimeFrame(Kind.UTC, ZoneConversion.UTC, null, true, deviceZone, document, resolver, startTimeOf(masterStart))
                is IcsDateTime.Zoned -> {
                    val resolved = resolver.resolve(masterStart.tzid, document, masterStart.dateTime.year, deviceZone)
                    TimeFrame(Kind.ZONED, ZoneConversion(resolved), masterStart.tzid.trim(), resolved.exact, deviceZone, document, resolver, masterStart.dateTime.toLocalTime())
                }
            }

        /** The all-day frame. */
        fun date(document: IcsDocument, resolver: TimeZoneResolver, deviceZone: ZoneId): TimeFrame =
            TimeFrame(Kind.DATE, ZoneConversion(deviceZone, null), null, true, deviceZone, document, resolver)

        /**
         * The frame for new times in the device zone: zoned with the zone id as TZID, or UTC if the device zone is
         * UTC (a zone id such as "UTC" is no real TZID, as in `NewEventBuilder`).
         */
        fun device(document: IcsDocument, resolver: TimeZoneResolver, deviceZone: ZoneId): TimeFrame =
            if (isUtcLike(deviceZone)) {
                TimeFrame(Kind.UTC, ZoneConversion.UTC, null, true, deviceZone, document, resolver)
            } else {
                TimeFrame(Kind.ZONED, ZoneConversion(deviceZone, null), deviceZone.id, true, deviceZone, document, resolver)
            }

        private fun startTimeOf(value: IcsDateTime?): LocalTime? =
            when (value) {
                is IcsDateTime.Floating -> value.dateTime.toLocalTime()
                is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, ZoneOffset.UTC).toLocalTime()
                else -> null
            }

        private val utcNames = setOf(
            "UTC", "UT", "GMT", "Z", "Etc/UTC", "Etc/UCT", "Etc/GMT", "Etc/GMT0", "Etc/GMT+0", "Etc/GMT-0", "Etc/Greenwich",
            "Etc/Universal", "Etc/Zulu", "UCT", "GMT0", "Greenwich", "Universal", "Zulu",
        )

        /**
         * True if times of this device zone are written as UTC (`Z`) without a VTIMEZONE: a bare offset, or a zone with
         * the offset zero and a UTC name. Every other zone, a fixed one such as `Etc/GMT-5` too, is written with its
         * name as TZID and a VTIMEZONE (AP-10a review M1).
         */
        fun isUtcLike(zone: ZoneId): Boolean = zone is ZoneOffset || zone.id in utcNames

        /** The date part of a wall clock (helper for callers that only compare days). */
        fun dayOf(local: LocalDateTime): LocalDate = local.toLocalDate()
    }
}
