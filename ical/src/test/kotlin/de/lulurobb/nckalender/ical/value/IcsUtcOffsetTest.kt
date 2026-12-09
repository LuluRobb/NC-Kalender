package de.lulurobb.nckalender.ical.value

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class IcsUtcOffsetTest {

    @Test
    fun `offsets are read`() {
        assertEquals(ZoneOffset.ofHours(1), IcsUtcOffset.parse("+0100"))
        assertEquals(ZoneOffset.ofHoursMinutes(-5, -30), IcsUtcOffset.parse("-0530"))
        assertEquals(ZoneOffset.ofHoursMinutesSeconds(0, 0, 0), IcsUtcOffset.parse("+000000"))
        assertEquals(ZoneOffset.ofHoursMinutesSeconds(1, 0, 30), IcsUtcOffset.parse("+010030"))
        assertEquals(ZoneOffset.ofHours(2), IcsUtcOffset.parse("+02:00"))
    }

    @Test
    fun `offsets are written`() {
        assertEquals("+0100", IcsUtcOffset.format(ZoneOffset.ofHours(1)))
        assertEquals("-0530", IcsUtcOffset.format(ZoneOffset.ofHoursMinutes(-5, -30)))
        assertEquals("+0000", IcsUtcOffset.format(ZoneOffset.UTC))
        assertEquals("+010030", IcsUtcOffset.format(ZoneOffset.ofHoursMinutesSeconds(1, 0, 30)))
    }

    @Test
    fun `invalid offsets are rejected`() {
        for (bad in listOf("", "0100", "+1", "+0160", "+2500", "UTC")) {
            assertFailsWith<IcsValueException>(bad) { IcsUtcOffset.parse(bad) }
        }
    }
}
