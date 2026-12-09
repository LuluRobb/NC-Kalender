package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.GestureResult
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.time.Instant
import java.time.ZoneOffset

/**
 * A calendar model on the fake platform with a fixed geometry of the work week of 7 December 2026 (UTC), at density 1:
 * 400 px wide, 600 px of time axis, 60 px per hour, scrolled by 400 px (10:00 stands at y = 256). Columns are 70 px
 * wide from x = 50: Monday 50, Tuesday 120, Wednesday 190, Thursday 260, Friday 330. The gestures run on the real
 * machine of `:viewlogic`; the tests check what the model does with its effects.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class GestureEnv(scope: TestScope, occurrences: List<Occurrence>, backgroundScope: CoroutineScope) {
    val clock = MutableClock(TEST_NOW)
    val time = TimeSource(clock) { ZoneOffset.UTC }
    val platform = FakeAppPlatform(time)
    val messages = AppMessages()
    val model: CalendarModel

    init {
        platform.calendars.value = listOf(writableCalendar(1))
        platform.occurrenceList.value = occurrences
        model = CalendarModel(platform, backgroundScope, time, messages, computeDispatcher = UnconfinedTestDispatcher(scope.testScheduler))
    }

    /** The geometry of this moment from the latest layout of the visible week (with pending overrides). */
    fun geometry(): GridGeometry =
        GridGeometry(model.state.value.page!!.grid!!, GridMetrics.fromDensity(1f), 400f, 600f, 60f, 400f)

    fun send(input: GestureInput): GestureResult = model.onGestureInput(input, geometry(), 1f)

    fun down(pos: Offset2, t: Long) = send(GestureInput.Down(pos, t))
    fun move(pos: Offset2, t: Long) = send(GestureInput.Move(pos, t))
    fun up(pos: Offset2, t: Long) = send(GestureInput.Up(pos, t))

    /** Press and hold at [pos] until the long press fires. */
    fun longPress(pos: Offset2, t0: Long = 0): GestureResult {
        down(pos, t0)
        return send(GestureInput.LongPressTimeout(t0 + 400))
    }

    /** Long press on the event, drag it by [dy] pixels (minutes = pixels at 60 px per hour) and release. */
    fun dragEvent(from: Offset2, dy: Float, t0: Long = 0) {
        longPress(from, t0)
        move(Offset2(from.x, from.y + dy), t0 + 500)
        up(Offset2(from.x, from.y + dy), t0 + 600)
    }

    companion object {
        /** Center of the 10:00 to 11:00 block of Wednesday, Thursday, Friday and Monday. */
        val WED = Offset2(225f, 286f)
        val THU = Offset2(295f, 286f)
        val FRI = Offset2(365f, 286f)
        val MON = Offset2(85f, 286f)

        /** Free time on Tuesday at 12:00. */
        val FREE = Offset2(155f, 376f)

        fun writableCalendar(id: Long) = CalendarInfo(
            id = CalendarId(id),
            displayName = "Calendar $id",
            color = 0xFF2D6FD6.toInt(),
            serverColor = null,
            colorOverride = null,
            kind = CalendarKind.OWN,
            shareKind = ShareKind.NONE,
            ownerName = null,
            rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
            components = setOf(ComponentType.VEVENT),
            hidden = false,
            order = id.toInt(),
            isServerDefault = true,
        )

        /** An event on [day] (the day of December 2026) from 10:00 to 11:00 UTC. */
        fun block(id: Long, day: Int, recurring: Boolean = false, readOnly: Boolean = false, title: String = "Event $id") = Occurrence(
            ref = OccurrenceRef(ObjectId(id), if (recurring) "2026-12-$day" else ""),
            calendarId = CalendarId(1),
            title = title,
            location = null,
            time = EventTime.Timed(Instant.parse("2026-12-%02dT10:00:00Z".format(day)), Instant.parse("2026-12-%02dT11:00:00Z".format(day)), "UTC"),
            color = 0xFF2D6FD6.toInt(),
            isRecurring = recurring,
            readOnly = readOnly,
            hasConflict = false,
        )
    }
}
