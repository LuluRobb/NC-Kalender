package de.lulurobb.nckalender.ical.recur

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pins the behaviour of lib-recur that the expander relies on (month numbering, UNTIL handling, fast forward). */
class LibRecurBehaviourTest {

    private fun take(rule: String, start: LocalDateTime, count: Int, from: LocalDateTime? = null, allDay: Boolean = false): List<LocalDateTime> {
        val parsed = assertNotNull(RuleIteration.parse(rule))
        val iterator = RuleIteration.iterate(parsed, start, allDay, from)
        val result = ArrayList<LocalDateTime>()
        while (iterator.hasNext() && result.size < count) result.add(iterator.next())
        return result
    }

    @Test
    fun `months are mapped correctly in both directions`() {
        val start = LocalDateTime.of(2026, 12, 31, 23, 59, 58)
        assertEquals(
            listOf(start, LocalDateTime.of(2027, 1, 31, 23, 59, 58), LocalDateTime.of(2027, 3, 31, 23, 59, 58)),
            take("FREQ=MONTHLY", start, 3),
        )
    }

    @Test
    fun `UNTIL is removed from the rule and read separately`() {
        val parsed = assertNotNull(RuleIteration.parse("FREQ=DAILY;UNTIL=20261231T080000Z;WKST=MO"))
        assertNotNull(parsed.until)
        assertNull(parsed.rule.until)
    }

    @Test
    fun `fast forward gives the same instances as plain iteration for counted and endless rules`() {
        val start = LocalDateTime.of(2026, 1, 5, 9, 0)
        val from = LocalDateTime.of(2026, 6, 1, 0, 0)
        for (rule in listOf(
            "FREQ=DAILY;COUNT=400", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=100", "FREQ=MONTHLY;BYDAY=-1FR", "FREQ=YEARLY;BYMONTH=2,3;BYMONTHDAY=29",
            "FREQ=WEEKLY;INTERVAL=3", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1;COUNT=40",
        )) {
            val all = take(rule, start, 100_000)
            val expected = all.filter { !it.isBefore(from) }.take(20)
            val fast = take(rule, start, 100_000, from).filter { !it.isBefore(from) }.take(20)
            assertEquals(expected, fast, rule)
        }
    }

    @Test
    fun `all-day iteration gives midnight values`() {
        val result = take("FREQ=DAILY;COUNT=2", LocalDateTime.of(2026, 12, 9, 0, 0), 5, allDay = true)
        assertEquals(listOf(LocalDateTime.of(2026, 12, 9, 0, 0), LocalDateTime.of(2026, 12, 10, 0, 0)), result)
    }

    @Test
    fun `rules lib-recur cannot read give null`() {
        assertNull(RuleIteration.parse("FREQ=BOGUS"))
        assertNull(RuleIteration.parse("COUNT=3"))
        assertNull(RuleIteration.parse("FREQ=DAILY;UNTIL=garbage"))
    }

    @Test
    fun `a rule that never matches ends instead of running forever`() {
        val parsed = assertNotNull(RuleIteration.parse("FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30"))
        val iterator = RuleIteration.iterate(parsed, LocalDateTime.of(2026, 1, 1, 9, 0), false, null)
        // Either no instance at all, or the iterator ends before the cap of 3: it does not run forever and does not throw.
        val result = ArrayList<LocalDateTime>()
        var steps = 0
        while (iterator.hasNext() && steps++ < 10) result.add(iterator.next())
        assertTrue(steps < 10, "the iteration ended on its own")
        assertTrue(result.none { it.monthValue == 2 && it.dayOfMonth == 30 })
    }
}
