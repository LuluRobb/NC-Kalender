package de.lulurobb.nckalender.ui.importing

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.RepoFiles
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.TextSource
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals

/** The [TextSource] on the real German files `strings_event.xml` and `strings_import.xml`, found by the resource names of `R`. */
private class TwoFileTextSource : TextSource {
    private val strings = HashMap<String, String>()
    private val plurals = HashMap<String, Map<String, String>>()
    private val arrays = HashMap<String, List<String>>()
    private val stringNames = namesOf(R.string::class.java)
    private val pluralNames = namesOf(R.plurals::class.java)
    private val arrayNames = namesOf(R.array::class.java)

    init {
        for (name in listOf("strings_event.xml", "strings_import.xml")) {
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(RepoFiles.root, "app/src/main/res/values/$name"))
            val nodes = document.documentElement.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                val key = node.getAttribute("name")
                when (node.tagName) {
                    "string" -> strings[key] = unescape(node.textContent)
                    "plurals" -> plurals[key] = items(node).associate { it.getAttribute("quantity") to unescape(it.textContent) }
                    "string-array" -> arrays[key] = items(node).map { unescape(it.textContent) }
                }
            }
        }
    }

    override fun string(id: Int, vararg args: Any): String = String.format(Locale.GERMANY, strings.getValue(stringNames.getValue(id)), *args)

    override fun plural(id: Int, count: Int, vararg args: Any): String {
        val items = plurals.getValue(pluralNames.getValue(id))
        return String.format(Locale.GERMANY, if (count == 1) items.getValue("one") else items.getValue("other"), *args)
    }

    override fun array(id: Int): List<String> = arrays.getValue(arrayNames.getValue(id))

    private fun items(parent: Element): List<Element> = (0 until parent.childNodes.length).mapNotNull { parent.childNodes.item(it) as? Element }

    private fun unescape(text: String): String = text.replace("\\\"", "\"").replace("\\'", "'").replace("\\n", "\n")

    private fun namesOf(type: Class<*>): Map<Int, String> = type.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }
}

class ImportTextsTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 9)
    private val source = TwoFileTextSource()
    private val texts = ImportTexts(source, DateTexts(source), { zone })

    private fun at(day: Int, hour: Int, minute: Int): Instant = java.time.LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant()

    @Test
    fun `a timed event on one day shows the date and both times in the device zone`() {
        assertEquals("Do., 10. Dez., 08:12 - 10:47", texts.whenText(EventTime.Timed(at(10, 8, 12), at(10, 10, 47), "Europe/Berlin"), today))
        // a floating or foreign zone is shown in the zone of the device
        assertEquals("Do., 10. Dez., 08:12 - 10:47", texts.whenText(EventTime.Timed(at(10, 8, 12), at(10, 10, 47), null), today))
    }

    @Test
    fun `a timed event over midnight shows both days`() {
        assertEquals("Do., 10. Dez., 22:00 - Fr., 11. Dez., 01:30", texts.whenText(EventTime.Timed(at(10, 22, 0), at(11, 1, 30), null), today))
    }

    @Test
    fun `all-day events show the day or the range, and the year only for another year`() {
        assertEquals("Fr., 25. Dez., ganztägig", texts.whenText(EventTime.AllDay(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25)), today))
        assertEquals(
            "Mo., 28. Dez. - Sa., 2. Jan. 2027, ganztägig",
            texts.whenText(EventTime.AllDay(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)), today),
        )
    }

    @Test
    fun `the plurals of the counts read well`() {
        assertEquals("1 Termin in der Datei", source.plural(R.plurals.import_events_in_file, 1, 1))
        assertEquals("3 neue Termine", source.plural(R.plurals.import_count_new, 3, 3))
        assertEquals("2 Termine werden aktualisiert", source.plural(R.plurals.import_count_updated, 2, 2))
        assertEquals("1 Aufgabe in der Datei wird übersprungen", source.plural(R.plurals.import_count_tasks, 1, 1))
    }
}
