package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.state.InAppScreen

/**
 * What the event screens need from the app around them: navigation and the overlays of the app controller. `EventScreens`
 * implements it on the `AppController`; the lambdas of dialogs and sheets must not capture an Activity or a Context
 * (they live as long as the controller).
 */
interface EventHost {
    /** Removes the top screen (the detail view). */
    fun back()

    /**
     * Removes the top screen only when it is [screen] (recurrence, map screen): a second tap while the screen is already leaving must
     * not remove the form below it. The default for hosts without a stack is [back].
     */
    fun backFrom(screen: InAppScreen) = back()

    /** The close cross of the form: leaves, or asks "Änderungen verwerfen?" when the form has changes (AN-18). */
    fun closeForm()

    /** The form saved its change: removes it from the stack. */
    fun formDone()

    /** The form reports whether it has unsaved changes (back then asks first). */
    fun setFormDirty(dirty: Boolean)

    fun openRecurrence()

    /** TE-03: opens the map screen "Ort wählen" for the location of the form on top. */
    fun openLocationPicker() {}

    fun showDialog(dialog: AppDialog)

    fun showSheet(sheet: AppSheet)

    fun closeSheet()

    /** Opens the form for [ref] in [scope] (the scope question is answered). */
    fun openForm(ref: OccurrenceRef, scope: SeriesScope)

    /** The sync details of the settings: where a rejected upload is explained (SY-10). */
    fun openSyncDetails()

    /** Starts resolving the conflict of the event (SY-08). */
    fun resolveConflict(ref: OccurrenceRef)

    /** Opens the form "Neuer Termin" with the copy [fields] (TE-09 "Duplizieren"). */
    fun openDuplicate(fields: EventFields) {}
}
