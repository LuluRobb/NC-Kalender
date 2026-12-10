package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. */
class MutableClock(var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
    override fun instant(): Instant = now
}

/** 9 December 2026, 10:00 UTC (a Wednesday). */
val TEST_NOW: Instant = Instant.parse("2026-12-09T10:00:00Z")

fun testTime(): TimeSource = TimeSource(MutableClock(TEST_NOW)) { ZoneOffset.UTC }

val TEST_ACCOUNT = AccountView(
    server = "https://nextcloud.example.org",
    loginName = "anna",
    displayName = "Anna Muster",
    state = AccountState.ACTIVE,
)

val TEST_REF = OccurrenceRef(ObjectId(1), "")

val TEST_CALENDAR = CalendarId(1)
