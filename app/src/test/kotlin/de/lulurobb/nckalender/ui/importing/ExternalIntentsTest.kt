package de.lulurobb.nckalender.ui.importing

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ExternalIntentsTest {

    private fun parse(
        action: String?,
        type: String? = null,
        data: String? = null,
        stream: String? = null,
        extras: Map<String, Any?> = emptyMap(),
    ) = ExternalIntents.parse(ExternalIntentData(action, type, data, stream, extras))

    private val file = "content://com.example.mail.files/attachments/einladung.ics"

    @Test
    fun `open with for a calendar type leads to the import (IM-01)`() {
        assertEquals(ExternalRequest.ImportFile(file), parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = file))
        assertEquals(ExternalRequest.ImportFile(file), parse(ExternalIntents.ACTION_VIEW, "text/x-vcalendar", data = file))
        assertEquals(ExternalRequest.ImportFile(file), parse(ExternalIntents.ACTION_VIEW, "application/ics", data = file))
    }

    @Test
    fun `the type is compared without case and without parameters`() {
        assertEquals(ExternalRequest.ImportFile(file), parse(ExternalIntents.ACTION_VIEW, "Text/Calendar; charset=UTF-8", data = file))
    }

    @Test
    fun `an ics name with a generic or missing type is a file, with another type it is not`() {
        val named = "content://com.example.files/Download/Termin.ICS"
        assertEquals(ExternalRequest.ImportFile(named), parse(ExternalIntents.ACTION_VIEW, null, data = named))
        assertEquals(ExternalRequest.ImportFile(named), parse(ExternalIntents.ACTION_VIEW, "application/octet-stream", data = named))
        assertEquals(ExternalRequest.ImportFile("$named?x=1#y"), parse(ExternalIntents.ACTION_VIEW, null, data = "$named?x=1#y"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "application/pdf", data = named))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, null, data = "content://x/dokument.pdf"))
    }

    @Test
    fun `a file address is refused, even with a calendar type`() {
        val local = "file:///storage/emulated/0/Download/Termin.ics"
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = local))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, null, data = local))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_SEND, "text/calendar", stream = local))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = "FILE:///data/data/x/databases/a.ics"))
    }

    @Test
    fun `the manifest has no file scheme and no octet-stream filter without a host`() {
        val manifest = java.io.File(de.lulurobb.nckalender.RepoFiles.root, "app/src/main/AndroidManifest.xml").readText()
        assertEquals(false, manifest.contains("android:scheme=\"file\""))
        assertEquals(true, manifest.contains("android:taskAffinity=\"\""))
        val filter = manifest.split("<intent-filter>").single { "application/octet-stream" in it }.substringBefore("</intent-filter>")
        assertEquals(true, filter.contains("android:host=\"*\""))
    }

    @Test
    fun `a missing type with a name that is not ics is refused, a given generic type with ics is taken`() {
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, null, data = "content://x/document/42"))
        assertEquals(ExternalRequest.ImportFile("content://x/a.ics"), parse(ExternalIntents.ACTION_VIEW, "*/*", data = "content://x/a.ics"))
        // the activity fills a missing type from the provider: text/calendar is then enough without a name
        assertEquals(ExternalRequest.ImportFile("content://x/document/42"), parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = "content://x/document/42"))
    }

    @Test
    fun `only content addresses are read as files`() {
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = "https://example.org/a.ics"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = "http://example.org/a.ics"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = "data:text/calendar;base64,AAAA"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = null))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_VIEW, "text/calendar", data = " "))
    }

    @Test
    fun `share takes the stream, not the data (IM-01)`() {
        assertEquals(ExternalRequest.ImportFile(file), parse(ExternalIntents.ACTION_SEND, "text/calendar", stream = file))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_SEND, "text/calendar", data = file))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_SEND, "text/calendar"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_SEND, "image/png", stream = "content://x/bild.png"))
    }

    @Test
    fun `add to calendar carries the extras to the form (IM-03)`() {
        val extras = mapOf<String, Any?>("title" to "Zahnarzt", "beginTime" to 1_800_000_000_000L, "allDay" to false)
        assertEquals(ExternalRequest.InsertEvent(extras), parse(ExternalIntents.ACTION_INSERT, ExternalIntents.TYPE_EVENT_DIR, extras = extras))
        assertEquals(ExternalRequest.InsertEvent(extras), parse(ExternalIntents.ACTION_EDIT, ExternalIntents.TYPE_EVENT_ITEM, extras = extras))
        assertEquals(ExternalRequest.InsertEvent(emptyMap()), parse(ExternalIntents.ACTION_INSERT, ExternalIntents.TYPE_EVENT_DIR))
    }

    @Test
    fun `insert with another type, and unknown actions, are not supported`() {
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_INSERT, "vnd.android.cursor.dir/contact"))
        assertEquals(ExternalRequest.Unsupported, parse(ExternalIntents.ACTION_INSERT, null))
        assertEquals(ExternalRequest.Unsupported, parse("android.intent.action.DELETE", ExternalIntents.TYPE_EVENT_DIR))
        assertEquals(ExternalRequest.Unsupported, parse(null, "text/calendar", data = file))
    }

    @Test
    fun `the keys of the insert extras are the ones of the core mapper`() {
        assertEquals(
            setOf("title", "description", "eventLocation", "beginTime", "endTime", "allDay", "rrule"),
            ExternalIntents.INSERT_EXTRA_KEYS.toSet(),
        )
    }
}
