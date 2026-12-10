package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.withCrlf
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** M5, 6.6: content equality of two versions of an object. */
class IcsEquivalenceTest {

    private fun event(vararg lines: String) = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "SUMMARY:Hello world", *lines))

    private fun same(a: String, b: String): Boolean = IcsEquivalence.sameContent(a, b)

    @Test
    fun `identical texts are the same`() {
        assertTrue(same(event(), event()))
        assertTrue(same(event("LOCATION:Here"), event("LOCATION:Here")))
    }

    @Test
    fun `M5 folding and line ends do not matter`() {
        val folded = event().replace("SUMMARY:Hello world", "SUMMARY:Hel\r\n lo wor\r\n ld")
        assertTrue(same(event(), folded))
        assertTrue(same(event(), event().replace("\r\n", "\n")))
        assertTrue(same(event().replace("\r\n", "\n"), folded))
        // A fold written at another place and with a tab.
        assertTrue(same(folded, event().replace("SUMMARY:Hello world", "SUMMARY:Hello\r\n\t world").replace("Hello\r\n\t world", "Hello world")))
    }

    @Test
    fun `M5 the order of properties and of sub-components does not matter`() {
        val a = event("LOCATION:Here", "DESCRIPTION:There", "BEGIN:VALARM", "TRIGGER:-PT15M", "ACTION:DISPLAY", "END:VALARM", "BEGIN:VALARM", "TRIGGER:-PT30M", "ACTION:DISPLAY", "END:VALARM")
        val b = Cal.calendar(
            Cal.vevent(
                "DESCRIPTION:There", "SUMMARY:Hello world", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT30M", "END:VALARM",
                "LOCATION:Here", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM", "DTSTART:20261209T100000Z",
            ),
        )
        assertTrue(same(a, b))
    }

    @Test
    fun `M5 the value of DTSTAMP does not matter, not even its absence`() {
        val a = Cal.calendar("BEGIN:VEVENT", "UID:x", "DTSTAMP:20261201T000000Z", "SUMMARY:S", "END:VEVENT")
        val b = Cal.calendar("BEGIN:VEVENT", "UID:x", "DTSTAMP:20261209T123456Z", "SUMMARY:S", "END:VEVENT")
        val c = Cal.calendar("BEGIN:VEVENT", "UID:x", "SUMMARY:S", "END:VEVENT")
        assertTrue(same(a, b))
        assertTrue(same(a, c))
    }

    @Test
    fun `a different value, parameter or property makes the versions different`() {
        assertFalse(same(event(), event().replace("Hello world", "Hello World")))
        assertFalse(same(event("LOCATION:Here"), event("LOCATION:There")))
        assertFalse(same(event("LOCATION:Here"), event()))
        assertFalse(same(event(), event("LOCATION:Here")))
        assertFalse(same(event("LOCATION;LANGUAGE=de:Here"), event("LOCATION:Here")))
        assertFalse(same(event("LOCATION;LANGUAGE=de:Here"), event("LOCATION;LANGUAGE=en:Here")))
        assertFalse(same(event("X-ANYTHING:1"), event("X-ANYTHING:2")))
        assertFalse(same(event("ATTENDEE:mailto:a@example.org"), event("ATTENDEE:mailto:a@example.org", "ATTENDEE:mailto:a@example.org")))
    }

    @Test
    fun `a touch-only save does not count - LAST-MODIFIED, SEQUENCE, PRODID and SCHEDULE-STATUS are ignored`() {
        assertTrue(same(event("LAST-MODIFIED:20261209T100000Z", "SEQUENCE:1"), event("LAST-MODIFIED:20261209T110000Z", "SEQUENCE:2")))
        assertTrue(same(event(), event().replace("PRODID:-//Test//Test//EN", "PRODID:-//Other//Other//EN")))
        assertTrue(same(event("ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:a@example.org"), event("ATTENDEE;PARTSTAT=NEEDS-ACTION;SCHEDULE-STATUS=1.2:mailto:a@example.org")))
        assertFalse(same(event("ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:a@example.org"), event("ATTENDEE;PARTSTAT=ACCEPTED:mailto:a@example.org")))
    }

    @Test
    fun `list properties compare by their items, enumerated values by their meaning`() {
        assertTrue(same(event("EXDATE:20261201T100000Z,20261202T100000Z"), event("EXDATE:20261202T100000Z", "EXDATE:20261201T100000Z")))
        assertTrue(same(event("CATEGORIES:Work,Home"), event("CATEGORIES:Home", "CATEGORIES:Work")))
        assertFalse(same(event("EXDATE:20261201T100000Z"), event("EXDATE:20261201T100000Z,20261202T100000Z")))
        assertFalse(same(event("EXDATE;TZID=Europe/Berlin:20261201T100000"), event("EXDATE:20261201T100000")))
        assertTrue(same(event("ATTENDEE;PARTSTAT=accepted;ROLE=chair:mailto:a@example.org"), event("ATTENDEE;PARTSTAT=ACCEPTED;ROLE=CHAIR:mailto:a@example.org")))
        assertTrue(same(event("STATUS:confirmed"), event("STATUS:CONFIRMED")))
        assertFalse(same(event("LOCATION:Here"), event("LOCATION:here")))
    }

    @Test
    fun `values with delimiter characters cannot be confused`() {
        assertFalse(same(event("X-P;X=\"1:2\":3"), event("X-P;X=1:2:3")))
        assertFalse(same(event("X-P;X=\"a,b\":v"), event("X-P;X=a;X=b:v")))
    }

    @Test
    fun `all calendars of a text and text around them are compared`() {
        val one = event()
        val two = one + one.replace("Hello world", "Second")
        assertTrue(same(two, two.replace("\r\n", "\n")))
        assertFalse(same(two, one))
        assertFalse(same(two, one + one.replace("Hello world", "Other")))
        assertFalse(same("leading text\r\n" + one, one))
        assertFalse(same(one + "trailing text\r\n", one))
        assertTrue(same("leading text\r\n" + one, "leading text\n" + one.replace("\r\n", "\n")))
    }

    @Test
    fun `a different sub-component makes the versions different`() {
        val alarm = arrayOf("BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM")
        assertFalse(same(event(*alarm), event()))
        assertFalse(same(event(*alarm), event(*alarm, *alarm)))
        assertFalse(same(event(*alarm), event(*alarm).replace("-PT15M", "-PT10M")))
        val other = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "SUMMARY:Hello world")).replace("VERSION:2.0", "VERSION:3.0")
        assertFalse(same(event(), other), "the calendar level counts too")
    }

    @Test
    fun `the order of parameters and unreadable lines do not matter`() {
        assertTrue(same(event("ATTENDEE;CN=A;ROLE=CHAIR:mailto:a@example.org"), event("ATTENDEE;ROLE=CHAIR;CN=A:mailto:a@example.org")))
        assertTrue(same(event(), event("this line has no colon", "")))
    }

    @Test
    fun `texts without a calendar are only the same if identical`() {
        assertTrue(same("junk", "junk"))
        assertFalse(same("junk", "other junk"))
        assertFalse(same("junk", event()))
        assertFalse(same(event(), "junk"))
    }

    @Test
    fun `bytes and documents are compared the same way`() {
        val a = event("LOCATION:Gr\u00fcn")
        val b = event("LOCATION:Gr\u00fcn").replace("\r\n", "\n")
        assertTrue(IcsEquivalence.sameContent(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8)))
        assertFalse(IcsEquivalence.sameContent(a.toByteArray(Charsets.UTF_8), event("LOCATION:Gruen").toByteArray(Charsets.UTF_8)))
        assertTrue(IcsEquivalence.sameContent(IcsParser.parse(a), IcsParser.parse(b)))
        assertTrue(IcsEquivalence.sameContent("junk".toByteArray(), "junk".toByteArray()))
        assertFalse(IcsEquivalence.sameContent("junk".toByteArray(), a.toByteArray()))
    }

    /** A copy in which every property is written anew (other folding), as another program would write it. */
    private fun rewritten(text: String): String {
        val document = IcsParser.parse(text)
        fun rewrite(component: IcsComponent) {
            for (i in component.children.indices) {
                when (val child = component.children[i]) {
                    is IcsProperty -> component.children[i] = child.replaced(child.params, child.value)
                    is IcsComponent -> rewrite(child)
                    is IcsUnparsed -> Unit
                }
            }
        }
        rewrite(document.root)
        return IcsWriter.write(document)
    }

    @Test
    fun `every fixture equals a rewritten, refolded copy of itself and its LF version`() {
        for (name in IcsFixtures.names()) {
            val text = IcsFixtures.read(name)
            val copy = rewritten(text)
            if (text.withCrlf() != copy) assertTrue(copy.isNotEmpty())
            assertTrue(same(text, copy), name)
            assertTrue(same(text, text.withCrlf()), name)
        }
    }

    @Test
    fun `an own upload that comes back with a new DTSTAMP and other folding is recognised`() {
        val local = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261209T140000", "SUMMARY:A rather long title that is folded by the server at another place than ours does",
            ),
        )
        val fromServer = rewritten(local).replace("DTSTAMP:20261201T000000Z", "DTSTAMP:20261209T101500Z")
        assertTrue(same(local, fromServer))
        assertFalse(same(local, fromServer.replace("20261209T140000", "20261209T150000")))
    }
}
