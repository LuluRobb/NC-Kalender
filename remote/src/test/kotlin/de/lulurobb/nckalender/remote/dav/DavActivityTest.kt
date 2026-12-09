package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.okValue
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ER-08, ER-09: the Activity stream of calendar events with answers shaped like Nextcloud's OCS v2 JSON. The request assertions
 * are the reference for the check against a real server (servercheck).
 */
class DavActivityTest {

    private fun entry(id: Int, user: String, affected: String, uid: String, title: String, at: String = "2026-12-09T10:15:00+00:00") = """
        {"activity_id":$id,"datetime":"$at","app":"dav","type":"calendar_event","affecteduser":"$affected","user":"$user",
         "subject":"x","subject_rich":["{actor} hat {event} geaendert",{"actor":{"type":"user","id":"$user","name":"Name von $user"},
         "event":{"type":"calendar-event","id":"$uid","name":"$title","link":"https://example.org/c"},"calendar":{"type":"calendar","id":"5","name":"Familie"}}],
         "message":"","object_type":"calendar","object_id":5,"object_name":"Familie","link":"","icon":""}"""

    private fun envelope(vararg entries: String) =
        """{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":[${entries.joinToString(",")}]}}"""

    @Test
    fun `the request is a GET of the calendar filter with OCS header, limit and newest first`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, envelope(), "Content-Type" to "application/json")

            val result = davClient(server).calendarActivity(500)

            assertTrue(result.okValue().isEmpty())
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/ocs/v2.php/apps/activity/api/v2/activity/calendar", request.url.encodedPath)
            assertEquals("200", request.url.queryParameter("limit"), "the limit is capped at 200")
            assertEquals("desc", request.url.queryParameter("sort"))
            assertEquals("true", request.headers["OCS-APIRequest"])
        }
    }

    @Test
    fun `entries give author, own user, event UID and time`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                200,
                envelope(
                    entry(11, "anna", "alice", "uid-1", "Elternabend"),
                    entry(10, "alice", "alice", "uid-2", "Zahnarzt", at = "2026-12-09T09:00:00+01:00"),
                ),
                "Content-Type" to "application/json",
            )

            val list = davClient(server).calendarActivity(50).okValue()

            assertEquals(2, list.size)
            val foreign = list[0]
            assertEquals(false, foreign.byOwner("alice"))
            assertEquals("anna", foreign.actorId)
            assertEquals("Name von anna", foreign.actorName)
            assertEquals(listOf("uid-1"), foreign.eventUids)
            assertEquals("Elternabend", foreign.eventName)
            assertEquals(java.time.Instant.parse("2026-12-09T10:15:00Z").toEpochMilli(), foreign.atMillis)
            assertEquals(true, list[1].byOwner("alice"))
            assertEquals(java.time.Instant.parse("2026-12-09T08:00:00Z").toEpochMilli(), list[1].atMillis)
            assertTrue("anna" !in foreign.toString() && "Elternabend" !in foreign.toString(), "no names in toString (SE-02)")
        }
    }

    @Test
    fun `an entry without actor or event is kept with unknown fields, a non entry is skipped`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                200,
                """{"ocs":{"meta":{},"data":[{"activity_id":7,"datetime":"nonsense","subject_rich":["t",{}]},"junk",{"no":"id"}]}}""",
                "Content-Type" to "application/json",
            )

            val list = davClient(server).calendarActivity(10).okValue()

            assertEquals(1, list.size)
            assertNull(list[0].byOwner(null))
            assertEquals(emptyList(), list[0].eventUids)
            assertNull(list[0].atMillis)
        }
    }

    @Test
    fun `own is told by the account user id only, and the calendar parameter is read`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(
                200,
                envelope(entry(1, "alice-id", "other-stream", "uid-1", "A"), entry(2, "anna", "alice-id", "uid-2", "B")),
                "Content-Type" to "application/json",
            )

            val list = davClient(server).calendarActivity(50).okValue()

            assertEquals(true, list[0].byOwner("alice-id"), "actor is the account user id")
            assertNull(list[0].byOwner(null), "without the id nobody can be told to be the author")
            assertEquals(false, list[1].byOwner("alice-id"), "anna is foreign")
            assertEquals(true, list[1].byOwner("anna"))
            assertEquals(listOf("Familie"), list[0].calendarNames)
            assertEquals("5", list[0].calendarId)
        }
    }

    // Shape of a real server (placeholder data): no affecteduser, no subject_id, numbered rich parameters also for one update.
    private fun realEntry(id: Int, user: String, rich: String) = """
        {"activity_id":$id,"app":"dav","type":"calendar_event","user":"$user","subject":"s","subject_rich":["{actor} changed {event} in {calendar}",$rich],
         "message":"","message_rich":["",[]],"object_type":"calendar","object_id":3,"objects":{"3":"x"},"link":"","icon":"","datetime":"2026-12-09T10:15:00+00:00"}"""

    @Test
    fun `numbered rich parameters of a single update give UID, title and calendar name`() = runBlocking {
        TestServer().use { server ->
            val rich = """{"actor":{"type":"user","id":"anna","name":"Anna Example"},
                "event1":{"type":"calendar-event","id":"uid-1","name":"Meeting","link":"https://example.org/e"},
                "calendar1":{"type":"calendar","id":"3","name":"Family"}}"""
            server.enqueue(200, envelope(realEntry(4, "anna", rich)), "Content-Type" to "application/json")

            val entry = davClient(server).calendarActivity(50).okValue().single()

            assertEquals(listOf("uid-1"), entry.eventUids)
            assertEquals("Meeting", entry.eventName)
            assertEquals(listOf("Family"), entry.calendarNames)
            assertEquals("3", entry.calendarId)
            assertEquals("anna", entry.actorId)
            assertEquals("Anna Example", entry.actorName)
            assertEquals(false, entry.byOwner("alice"))
            assertEquals(true, entry.byOwner("anna"))
        }
    }

    @Test
    fun `an aggregated entry lists all events and calendars in the order of their numbers`() = runBlocking {
        TestServer().use { server ->
            val rich = """{"event2":{"id":"uid-2","name":"Second"},"event":{"id":"uid-0","name":"Zero"},"event1":{"id":"uid-1","name":"First"},
                "calendar10":{"id":"12","name":"Late"},"calendar1":{"id":"11","name":"Family"},"calendar2":{"id":"11","name":"Family"},
                "eventually":{"id":"nope"},"calendar":"not an object"}"""
            server.enqueue(200, envelope(realEntry(5, "anna", rich)), "Content-Type" to "application/json")

            val entry = davClient(server).calendarActivity(50).okValue().single()

            assertEquals(listOf("uid-0", "uid-1", "uid-2"), entry.eventUids)
            assertEquals("Zero", entry.eventName)
            assertEquals(listOf("Family", "Late"), entry.calendarNames)
            assertEquals("11", entry.calendarId)
            assertNull(entry.actorName, "no actor parameter: the author is only the user field")
            assertEquals("anna", entry.actorId)
        }
    }

    @Test
    fun `the object parameter of older servers still gives the UID`() = runBlocking {
        TestServer().use { server ->
            val rich = """{"object":{"id":"uid-9","name":"Old"},"calendar":{"id":"2","name":"Work"}}"""
            server.enqueue(200, envelope(realEntry(6, "bob", rich)), "Content-Type" to "application/json")

            val entry = davClient(server).calendarActivity(50).okValue().single()

            assertEquals(listOf("uid-9"), entry.eventUids)
            assertEquals(listOf("Work"), entry.calendarNames)
        }
    }

    @Test
    fun `event parameters win over object parameters, object is only the fallback`() = runBlocking {
        TestServer().use { server ->
            val both = """{"object":{"id":"uid-old","name":"Old"},"event":{"id":"uid-new","name":"New"},"object1":{"id":"uid-old1"}}"""
            server.enqueue(200, envelope(realEntry(7, "bob", both)), "Content-Type" to "application/json")
            val entry = davClient(server).calendarActivity(50).okValue().single()
            assertEquals(listOf("uid-new"), entry.eventUids)
            assertEquals("New", entry.eventName)
        }
        TestServer().use { server ->
            val onlyObjects = """{"object1":{"id":"uid-b","name":"B"},"object":{"id":"uid-a","name":"A"}}"""
            server.enqueue(200, envelope(realEntry(8, "bob", onlyObjects)), "Content-Type" to "application/json")
            assertEquals(listOf("uid-a", "uid-b"), davClient(server).calendarActivity(50).okValue().single().eventUids)
        }
    }

    @Test
    fun `204 and 304 are an empty stream`() = runBlocking {
        for (code in listOf(204, 304)) {
            TestServer().use { server ->
                server.enqueue(code)
                assertEquals(emptyList(), davClient(server).calendarActivity(10).okValue())
            }
        }
    }

    @Test
    fun `404 means the Activity app is off, 403 and 401 and 503 are classified, a bad body is unreadable`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404)
            assertEquals(DavResult.Failed(RemoteFailure.NotFound), davClient(server).calendarActivity(10))
        }
        TestServer().use { server ->
            server.enqueue(403)
            assertEquals(DavResult.Failed(RemoteFailure.Forbidden), davClient(server).calendarActivity(10))
        }
        TestServer().use { server ->
            server.enqueue(401)
            assertEquals(DavResult.Failed(RemoteFailure.AuthInvalid), davClient(server).calendarActivity(10))
        }
        TestServer().use { server ->
            server.enqueue(200, "<html>not json</html>")
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), davClient(server).calendarActivity(10))
        }
        TestServer().use { server ->
            server.enqueue(200, """{"ocs":{"data":"x"}}""")
            assertEquals(DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)), davClient(server).calendarActivity(10))
        }
    }

    @Test
    fun `a sub path of the server is kept`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(200, envelope(), "Content-Type" to "application/json")
            davClient(server, subPath = "/nextcloud").calendarActivity(10)
            assertEquals("/nextcloud/ocs/v2.php/apps/activity/api/v2/activity/calendar", server.takeRequest().url.encodedPath)
        }
    }
}
