package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.RepoFiles
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TimeSource
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * The [TextSource] of the tests: the real German texts of `strings_event.xml`, read from the repository and addressed by
 * the resource ids of the generated `R` class (looked up by name). So the text logic is tested with the shipped words and no
 * Android runtime.
 */
class XmlTextSource : TextSource {

    private val strings = HashMap<String, String>()
    private val plurals = HashMap<String, Map<String, String>>()
    private val arrays = HashMap<String, List<String>>()

    private val stringNames = namesOf(R.string::class.java)
    private val pluralNames = namesOf(R.plurals::class.java)
    private val arrayNames = namesOf(R.array::class.java)

    init {
        val file = File(RepoFiles.root, "app/src/main/res/values/strings_event.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val name = node.getAttribute("name")
            when (node.tagName) {
                "string" -> strings[name] = unescape(node.textContent)
                "plurals" -> plurals[name] = items(node).associate { it.getAttribute("quantity") to unescape(it.textContent) }
                "string-array" -> arrays[name] = items(node).map { unescape(it.textContent) }
            }
        }
    }

    override fun string(id: Int, vararg args: Any): String {
        val name = requireNotNull(stringNames[id]) { "no string with id $id" }
        return format(requireNotNull(strings[name]) { "string $name is not in strings_event.xml" }, args)
    }

    override fun plural(id: Int, count: Int, vararg args: Any): String {
        val name = requireNotNull(pluralNames[id]) { "no plurals with id $id" }
        val items = requireNotNull(plurals[name]) { "plurals $name is not in strings_event.xml" }
        // German: "one" for exactly 1, else "other".
        val template = if (count == 1) items.getValue("one") else items.getValue("other")
        return format(template, args)
    }

    override fun array(id: Int): List<String> {
        val name = requireNotNull(arrayNames[id]) { "no array with id $id" }
        return requireNotNull(arrays[name]) { "array $name is not in strings_event.xml" }
    }

    private fun format(template: String, args: Array<out Any>): String = String.format(Locale.GERMANY, template, *args)

    private fun items(parent: Element): List<Element> =
        (0 until parent.childNodes.length).mapNotNull { parent.childNodes.item(it) as? Element }

    private fun unescape(text: String): String = text.replace("\\\"", "\"").replace("\\'", "'").replace("\\n", "\n")

    private fun namesOf(type: Class<*>): Map<Int, String> =
        type.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }
}

/** 9 December 2026, 10:20 in Berlin (a Wednesday): the fixed time of the tests and the gallery. */
val EVENT_ZONE: ZoneId = ZoneId.of("Europe/Berlin")

val EVENT_NOW: Instant = LocalDateTime.of(2026, 12, 9, 10, 20).atZone(EVENT_ZONE).toInstant()

fun eventTime(): TimeSource = TimeSource(MutableClock(EVENT_NOW, EVENT_ZONE)) { EVENT_ZONE }

val OWN = CalendarId(1)
val SHARED = CalendarId(2)
val READ_ONLY = CalendarId(3)
val SUBSCRIPTION = CalendarId(4)
val HIDDEN = CalendarId(5)
val TASKS_ONLY = CalendarId(6)

private fun calendar(
    id: CalendarId,
    name: String,
    kind: CalendarKind,
    writable: Boolean,
    order: Int,
    hidden: Boolean = false,
    shareKind: ShareKind = ShareKind.NONE,
    components: Set<ComponentType> = setOf(ComponentType.VEVENT),
) = CalendarInfo(
    id = id,
    displayName = name,
    color = 0xFF2D6FD6.toInt() + id.value.toInt(),
    serverColor = null,
    colorOverride = null,
    kind = kind,
    shareKind = shareKind,
    ownerName = null,
    rights = CalendarRights(canCreate = writable, canModify = writable, canDelete = writable),
    components = components,
    hidden = hidden,
    order = order,
    isServerDefault = id == OWN,
)

val TEST_CALENDARS = listOf(
    calendar(OWN, "Persönlich", CalendarKind.OWN, writable = true, order = 0),
    calendar(SHARED, "Familie", CalendarKind.SHARED, writable = true, order = 1, shareKind = ShareKind.USER),
    calendar(READ_ONLY, "Verein", CalendarKind.SHARED, writable = false, order = 2, shareKind = ShareKind.USER),
    calendar(SUBSCRIPTION, "Schulferien", CalendarKind.SUBSCRIPTION, writable = false, order = 3),
    calendar(HIDDEN, "Archiv", CalendarKind.OWN, writable = true, order = 4, hidden = true),
    calendar(TASKS_ONLY, "Aufgaben", CalendarKind.OWN, writable = true, order = 5, components = setOf(ComponentType.VTODO)),
)

fun testPlatform(time: TimeSource = eventTime()): FakeAppPlatform = FakeAppPlatform(time).apply { calendars.value = TEST_CALENDARS }

val EVENT_REF = OccurrenceRef(ObjectId(7), "")

fun instantOf(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
    LocalDateTime.of(year, month, day, hour, minute).atZone(EVENT_ZONE).toInstant()

/** A timed event on 10 December 2026, 14:00 to 15:00 Berlin time. */
val TIMED_EVENT: EventTime.Timed = EventTime.Timed(instantOf(2026, 12, 10, 14, 0), instantOf(2026, 12, 10, 15, 0), "Europe/Berlin")

fun detailOf(
    ref: OccurrenceRef = EVENT_REF,
    calendar: CalendarId = OWN,
    title: String = "Teamrunde",
    time: EventTime = TIMED_EVENT,
    recurrence: RecurrenceInfo = RecurrenceInfo.None,
    reminders: List<ReminderSpec> = listOf(ReminderSpec.BeforeStart(15)),
    canEdit: Boolean = true,
    canDelete: Boolean = true,
    isInvitation: Boolean = false,
    hasConflict: Boolean = false,
    uploadRejected: Boolean = false,
    location: String? = "Beispielstraße 1",
    description: String? = "Wochenplanung",
) = EventDetail(
    ref = ref,
    calendarId = calendar,
    title = title,
    time = time,
    description = description,
    location = location,
    reminders = reminders,
    recurrence = recurrence,
    canEdit = canEdit,
    canDelete = canDelete,
    isInvitation = isInvitation,
    hasConflict = hasConflict,
    uploadRejected = uploadRejected,
)

fun fieldsOf(detail: EventDetail) = EventFields(
    title = detail.title,
    time = detail.time,
    calendarId = detail.calendarId,
    description = detail.description,
    location = detail.location,
    reminders = detail.reminders,
    recurrence = RecurrenceChoice.Unchanged,
)

fun date(year: Int, month: Int, day: Int): LocalDate = LocalDate.of(year, month, day)
