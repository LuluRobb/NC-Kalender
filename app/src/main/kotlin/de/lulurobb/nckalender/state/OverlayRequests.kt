package de.lulurobb.nckalender.state

import androidx.compose.runtime.Composable
import de.lulurobb.nckalender.ui.components.SheetContent

/** The two ways to leave a dialog, handed to its content. */
class DialogActions(
    /** Tap outside or back: runs the cancel effect of the dialog (AN-18 rule 1), then closes it. */
    val cancel: () -> Unit,
    /** Closes the dialog without the cancel effect (after a button did its work). */
    val close: () -> Unit,
)

/**
 * A dialog above the screen (AN-18 rule 1). The controller holds at most one. The lambdas live as long as the
 * dialog and the controller outlives the activity: they must not capture an Activity or a Context. [onCancel] is the effect of cancelling:
 * back, tap outside or a "Abbrechen" button that calls [DialogActions.cancel]. For the series question
 * it resets the gesture, for "Änderungen verwerfen?" it keeps editing.
 */
class AppDialog(
    val onCancel: () -> Unit = {},
    val content: @Composable (DialogActions) -> Unit,
)

/**
 * A bottom sheet above the screen (AN-18 rule 2, DA-05). [onClose] runs when the sheet is closed by back, by tapping
 * the scrim or by dragging the handle down. Like dialogs, its lambdas must not capture an Activity or a Context.
 */
class AppSheet(
    val onClose: () -> Unit = {},
    val content: SheetContent,
) {
    /** The title screen readers announce when the sheet opens (also shown by the content as `NcSheetTitle`). */
    var title: String? = null

    /** Sets [title] and returns the sheet, for `showSheet(AppSheet { ... }.titled("..."))`. */
    fun titled(title: String): AppSheet = apply { this.title = title }
}

/**
 * The calendar view registers this while an event or draft is selected in the work week or week view (GE-02,
 * GE-03, 9.2). Back, tabs, drawer and screens end the selection through it; the lifecycle calls follow 9.2.
 */
interface SelectionHandler {
    /**
     * False when the selection is already over or its view is gone. The controller drops such a handler at the next
     * back press instead of letting it consume the press.
     */
    val isActive: Boolean get() = true

    /** Ends the selection: discards a draft, saves a changed single event, asks the series question (GE-03). */
    fun endSelection()

    /** The app goes to the background (`ON_STOP`): discard a draft, save a changed single event at once. */
    fun onAppStopped() {}

    /** The app comes back (`ON_START`): ask the series question for a changed series event that was not saved. */
    fun onAppStarted() {}
}
