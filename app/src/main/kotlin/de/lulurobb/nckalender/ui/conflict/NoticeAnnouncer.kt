package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.toMessage
import kotlinx.coroutines.flow.first

/** The notices that still need their snackbar, oldest first: not shown yet and not acknowledged (7.10). */
fun pendingNotices(notices: List<Notice>): List<Notice> =
    notices.filter { !it.snackbarShown && !it.acknowledged }.sortedWith(compareBy({ it.createdAt }, { it.id }))

/**
 * Shows every note of the sync (SY-07, 7.10, `Notice`) once as a snackbar. [run] watches `AppPlatform.notices` and
 * posts each notice that has no snackbar yet, then calls `markNoticeShown`; the platform keeps the flag, so a notice
 * never comes up again after a restart. The note stays in the sync details until it is acknowledged.
 *
 * - One snackbar at a time: the next notice waits until the slot is empty, so a notice never replaces another
 *   message, above all not a "Rückgängig" snackbar that is still running (GE-03).
 * - Notices come out oldest first. The ones already announced by this object are remembered, so a platform that
 *   reports `snackbarShown` only after a moment cannot cause a second snackbar.
 *
 * [run] never returns; call it from a coroutine that lives as long as the main view (`AppRoot`).
 */
class NoticeAnnouncer(private val platform: AppPlatform, private val messages: AppMessages) {

    private val announced = mutableSetOf<Long>()

    suspend fun run() {
        while (true) {
            // Wait for a notice that was not announced yet, then for a free snackbar slot.
            platform.notices.first { list -> pendingNotices(list).any { it.id !in announced } }
            messages.slot.first { it == null }
            // Decide again after the wait: the notice may have been acknowledged or shown meanwhile. No suspension
            // between this check and the post, so nothing can fill the slot in between.
            val next = pendingNotices(platform.notices.value).firstOrNull { it.id !in announced } ?: continue
            announced += next.id
            messages.post(next.toMessage())
            platform.markNoticeShown(next.id)
        }
    }
}
