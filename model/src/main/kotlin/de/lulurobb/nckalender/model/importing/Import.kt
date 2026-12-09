package de.lulurobb.nckalender.model.importing

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId

/** Why an import file cannot be imported (IM-01, IM-02). */
enum class ImportProblem { NO_EVENTS, UNREADABLE, TOO_LARGE }

/** What importing one event does. */
sealed interface ImportTarget {
    data object New : ImportTarget

    /** An event with the same UID exists in the target calendar and is updated (IM-04). */
    data class Update(val objectId: ObjectId, val calendarId: CalendarId) : ImportTarget
}

/** One event of an import file. */
data class ImportItem(
    val index: Int,
    val title: String,
    val time: EventTime,
    val location: String?,
    val target: ImportTarget,
)

data class ImportPreview(
    /** Parsed file kept in :core until commit or cancel. */
    val sessionId: Long,
    val fileName: String?,
    /** Targets resolved for the calendar passed to the preview. */
    val items: List<ImportItem>,
    val skippedTasks: Int,
    val problem: ImportProblem?,
)

data class ImportResult(val created: Int, val updated: Int)
