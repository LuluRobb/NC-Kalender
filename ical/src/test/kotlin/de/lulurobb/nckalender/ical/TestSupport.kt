package de.lulurobb.nckalender.ical

import de.lulurobb.nckalender.ical.recur.Expansion
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.recur.RecurringEvent
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.EventTime
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** Test data under src/test/resources/ics (synthetic files only). */
object IcsFixtures {

    private val directory: File =
        File(requireNotNull(IcsFixtures::class.java.getResource("/ics")) { "ics resources missing" }.toURI())

    /** File names of all fixtures, sorted. */
    fun names(): List<String> =
        directory.listFiles { file -> file.isFile && file.extension == "ics" }!!.map { it.name }.sorted()

    /** Fixture text with the line ends as stored in the working tree (LF). */
    fun read(name: String): String = File(directory, name).readBytes().toString(Charsets.UTF_8)
}

/** Unifies all line end forms (CRLF, LF, CR) to CRLF. */
fun String.withCrlf(): String = replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\r\n")

/** Splits written text into its physical lines (the text must use CRLF). */
fun String.physicalLines(): List<String> = removeSuffix("\r\n").split("\r\n")

/** The Windows zone mapping on the JVM: the same ICU call as `android.icu` on the device (TE-12). */
object IcuWindowsZoneMapper : WindowsZoneMapper {
    override fun ianaId(windowsName: String): String? = com.ibm.icu.util.TimeZone.getIDForWindowsID(windowsName, "001")
}

/** Helpers for expansion tests. Zones and times are always explicit, nothing depends on the machine's zone. */
object Cal {
    val berlin: ZoneId = ZoneId.of("Europe/Berlin")
    val newYork: ZoneId = ZoneId.of("America/New_York")

    val resolver = TimeZoneResolver(IcuWindowsZoneMapper)
    val expander = LibRecurExpander(resolver)

    /** 1990 to 2100. */
    val wide = TimeWindow(Instant.parse("1990-01-01T00:00:00Z"), Instant.parse("2100-01-01T00:00:00Z"))

    /** A calendar text from lines; VEVENT blocks are written by the caller or with [vevent]. */
    fun calendar(vararg lines: String): String =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//Test//EN") + lines + "END:VCALENDAR").joinToString("\r\n", postfix = "\r\n")

    fun vevent(vararg lines: String): String =
        (listOf("BEGIN:VEVENT", "UID:test-uid", "DTSTAMP:20261201T000000Z") + lines + "END:VEVENT").joinToString("\r\n")

    /** The master (VEVENT without RECURRENCE-ID) and the overrides of a calendar text. */
    fun source(text: String): RecurringEvent {
        val document = IcsParser.parse(text)
        val (overrides, masters) = document.events.partition { it.property("RECURRENCE-ID") != null }
        return RecurringEvent(document, masters.first(), overrides)
    }

    fun expand(
        text: String,
        window: TimeWindow = wide,
        deviceZone: ZoneId = berlin,
        expander: RecurrenceExpander = this.expander,
    ): Expansion = expander.expand(source(text), window, deviceZone)

    /** Expansion of one master event given by its lines. */
    fun expandEvent(vararg lines: String, window: TimeWindow = wide, deviceZone: ZoneId = berlin): Expansion =
        expand(calendar(vevent(*lines)), window, deviceZone)

    fun window(from: String, to: String) = TimeWindow(Instant.parse(from), Instant.parse(to))

    fun Expansion.keys(): List<String> = occurrences.map { it.recurrenceKey }

    /** Start instants as ISO text; all-day events as dates. */
    fun Expansion.starts(): List<String> =
        occurrences.map {
            when (val time = it.time) {
                is EventTime.Timed -> time.start.toString()
                is EventTime.AllDay -> time.start.toString()
            }
        }
}
