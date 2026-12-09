package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * The `recurrenceKey` of a RECURRENCE-ID value: the value in the form of the master's DTSTART (6.5 step 7).
 *
 * Same rules as `LibRecurExpander` (a test compares both): a RECURRENCE-ID in another form is first converted to
 * the form of the master (a UTC value for a master with TZID becomes the local time in the master's zone, and so on).
 */
internal class RecurrenceKeys(
    masterStart: IcsDateTime?,
    private val document: IcsDocument,
    private val resolver: TimeZoneResolver,
    private val deviceZone: ZoneId,
) {
    private enum class Kind { DATE, FLOATING, UTC, ZONED }

    private val kind: Kind
    private val conversionZone: ZoneId

    init {
        when (masterStart) {
            null, is IcsDateTime.Floating -> {
                kind = Kind.FLOATING
                conversionZone = deviceZone
            }
            is IcsDateTime.Date -> {
                kind = Kind.DATE
                conversionZone = deviceZone
            }
            is IcsDateTime.Utc -> {
                kind = Kind.UTC
                conversionZone = ZoneOffset.UTC
            }
            is IcsDateTime.Zoned -> {
                kind = Kind.ZONED
                conversionZone = resolver.resolve(masterStart.tzid, document, masterStart.dateTime.year, deviceZone).zoneId
            }
        }
    }

    /** The key for [recurrenceId]; for a master without readable DTSTART the value in its own form. */
    fun keyOf(recurrenceId: IcsDateTime): String {
        val local = normalize(recurrenceId)
        return when (kind) {
            Kind.DATE -> IcsDateTime.formatDate(local.toLocalDate())
            Kind.UTC -> IcsDateTime.formatDateTime(local) + "Z"
            else -> IcsDateTime.formatDateTime(local)
        }
    }

    /** The wall clock of the value in the form of the master (time zone arithmetic as in the expander). */
    private fun normalize(value: IcsDateTime): LocalDateTime =
        when (kind) {
            Kind.DATE -> when (value) {
                is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, deviceZone).toLocalDate().atStartOfDay()
                else -> localOf(value).toLocalDate().atStartOfDay()
            }
            Kind.FLOATING -> when (value) {
                is IcsDateTime.Floating, is IcsDateTime.Date -> localOf(value)
                else -> LocalDateTime.ofInstant(instantOf(value), deviceZone)
            }
            Kind.UTC, Kind.ZONED -> when (value) {
                is IcsDateTime.Floating, is IcsDateTime.Date -> localOf(value)
                else -> LocalDateTime.ofInstant(instantOf(value), conversionZone)
            }
        }

    private fun localOf(value: IcsDateTime): LocalDateTime =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay()
            is IcsDateTime.Floating -> value.dateTime
            is IcsDateTime.Utc -> LocalDateTime.ofInstant(value.instant, ZoneOffset.UTC)
            is IcsDateTime.Zoned -> value.dateTime
        }

    private fun instantOf(value: IcsDateTime): Instant =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay(deviceZone).toInstant()
            is IcsDateTime.Floating -> value.dateTime.atZone(deviceZone).toInstant()
            is IcsDateTime.Utc -> value.instant
            is IcsDateTime.Zoned ->
                ZonedDateTime.ofLocal(
                    value.dateTime,
                    resolver.resolve(value.tzid, document, value.dateTime.year, deviceZone).zoneId,
                    null,
                ).toInstant()
        }
}
