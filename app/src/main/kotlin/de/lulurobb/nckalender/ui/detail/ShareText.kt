package de.lulurobb.nckalender.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.form.TextSource
import java.io.File

/**
 * The text of "Als Text teilen" (TE-10): the title, the date and time line as the detail shows it (date, then the clock times or
 * "Ganztägig", joined by a comma), the location and the description, each part on its own line, a blank line before the description.
 * Pure on top of [DetailTexts], so the content is tested without a device.
 */
object ShareText {

    fun build(view: DetailView, texts: DetailTexts, source: TextSource): String {
        val lines = texts.timeLines(view.time)
        val whenLine = lines.secondary?.let { source.string(R.string.share_text_when, lines.primary, it) } ?: lines.primary
        return buildList {
            add(view.title.ifBlank { source.string(R.string.event_untitled) })
            add(whenLine)
            view.location?.let { add(source.string(R.string.share_text_location, it)) }
            view.description?.let {
                add("")
                add(it)
            }
        }.joinToString("\n")
    }
}

/**
 * Hands an event to the Android share sheet (TE-10): as text, or as an .ics file through the `FileProvider` of the app
 * (`<applicationId>.share`, cache folder `share`; files older than 10 minutes are deleted with the next share and all at app start).
 */
object EventShare {
    private const val DIRECTORY = "share"

    /** Deletes every shared file (called at app start: the last share is gone with the process that made it). */
    fun clearAll(context: Context) {
        File(context.cacheDir, DIRECTORY).listFiles()?.forEach { it.delete() }
    }

    /** The file name for [title]: letters, digits, "-" and "_" kept, every run of other characters becomes one "_", at most 40 characters, `.ics` appended. */
    fun fileName(title: String): String {
        val base = title.trim().map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").replace(Regex("_+"), "_").trim('_').take(MAX_NAME)
        return (base.ifEmpty { "Termin" }) + ".ics"
    }

    /** Opens the share sheet with the event text. False if no app can take it. */
    fun shareText(context: Context, title: String, text: String, chooserTitle: String): Boolean =
        start(context, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text), chooserTitle)

    /** Writes [ics] (a small text) to the cache file and opens the share sheet with it; called on the main thread. False if the file cannot be written or no app takes it. */
    fun shareFile(context: Context, title: String, ics: String, chooserTitle: String): Boolean {
        val uri = try {
            val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - KEEP_MILLIS
            directory.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
            val file = File(directory, fileName(title))
            file.writeText(ics, Charsets.UTF_8)
            FileProvider.getUriForFile(context, context.packageName + ".share", file)
        } catch (_: Exception) {
            return false
        }
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/calendar")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(context, intent, chooserTitle)
    }

    private fun start(context: Context, intent: Intent, chooserTitle: String): Boolean {
        val chooser = Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private const val MAX_NAME = 40

    /** A share deletes only files older than this, so a receiving app still reads the one shared just before. */
    private const val KEEP_MILLIS = 10 * 60 * 1000L
}
