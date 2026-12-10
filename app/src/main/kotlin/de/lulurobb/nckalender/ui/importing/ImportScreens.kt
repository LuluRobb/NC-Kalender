package de.lulurobb.nckalender.ui.importing

import android.content.ContentResolver
import android.net.Uri
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.ImportSource
import de.lulurobb.nckalender.state.InAppScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The entry of the import screen for the app (9.1, IM-01, IM-05). The wiring creates one instance next to the `AppController` (same
 * lifetime, so an open import survives rotation), draws `ImportRoute(route, screens)` for the routes [handles] and connects
 * [openFile] to the file picker of the drawer ("Datei importieren", IM-05: `onImportPicked(uri)`).
 *
 * Every open import screen has one [ImportModel] under its [ImportSource]; the model leaves, and drops its session at the core, when
 * its screen leaves the stack (close cross, back, a finished import).
 */
class ImportScreens(
    val controller: AppController,
    private val scope: CoroutineScope,
) {

    private class Entry(val source: ImportSource, val model: ImportModel, val job: Job)

    private val entries = mutableListOf<Entry>()

    init {
        scope.launch {
            controller.state.collect { state ->
                val open = state.stack.filterIsInstance<InAppScreen.Import>().map { it.source }
                val gone = entries.filter { entry -> open.none { it === entry.source } }
                gone.forEach {
                    entries.remove(it)
                    it.model.discard()
                    it.job.cancel()
                }
            }
        }
    }

    /** True for the routes this object draws. */
    fun handles(route: AppRoute): Boolean = route is AppRoute.Import

    /** Opens the import screen for an already read file (IM-01). */
    fun open(source: ImportSource) = controller.openImport(source)

    /**
     * Reads the file at [uri] off the main thread and opens the import screen (IM-05 and IM-01): the entry for the file picker of the
     * drawer. A file that cannot be read opens the screen with its problem.
     */
    fun openFile(resolver: ContentResolver, uri: Uri) {
        scope.launch { open(readOrProblem(resolver, uri)) }
    }

    /** The file at [uri], or a source with the problem when anything unexpected goes wrong (never throws except for cancellation). */
    internal suspend fun readOrProblem(resolver: ContentResolver, uri: Uri): ImportSource = try {
        ImportFileReader(resolver).read(uri)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ImportSource("", null, ImportProblem.UNREADABLE)
    }

    /** The model of [source]; created with its first use. */
    fun modelFor(source: ImportSource): ImportModel {
        entries.firstOrNull { it.source === source }?.let { return it.model }
        val job = SupervisorJob(scope.coroutineContext[Job])
        val model = ImportModel(
            platform = controller.platform,
            scope = CoroutineScope(scope.coroutineContext + job),
            messages = controller.messages,
            source = source,
            cleanupScope = scope,
        )
        entries += Entry(source, model, job)
        return model
    }

    /** Closes the import screen of [source] after an import, but only while it is the top screen (a screen opened on top meanwhile stays). */
    fun closeIfOnTop(source: ImportSource) {
        val top = controller.state.value.stack.lastOrNull()
        if (top is InAppScreen.Import && top.source === source) close()
    }

    /** Closes the import screen without importing, or after it (the model drops the session when the screen leaves the stack). */
    fun close() = controller.popScreen()
}
