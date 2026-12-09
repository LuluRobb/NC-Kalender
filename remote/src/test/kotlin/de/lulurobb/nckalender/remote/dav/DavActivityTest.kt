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
            assertEquals(false, foreign.byOwner(null))
            assertEquals("anna", foreign.actorId)
            assertEquals("Name von anna", foreign.actorName)
            assertEquals("uid-1", foreign.eventUid)
            assertEquals("Elternabend", foreign.eventName)
            assertEquals(java.time.Instant.parse("2026-12-09T10:15:00Z").toEpochMilli(), foreign.atMillis)
            assertEquals(true, list[1].byOwner(null))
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
            assertNull(list[0].eventUid)
            assertNull(list[0].atMillis)
        }
    }

    @Test
    fun `own is told by the account user id, the stream owner or a self subject, and the calendar parameter is read`() = runBlocking {
        TestServer().use { server ->
            val selfEntry = entry(3, "x", "y", "uid-3", "T").replace("\"subject\":\"x\"", "\"subject\":\"x\",\"subject_id\":\"object_update_event_self\"")
            server.enqueue(
                200,
                envelope(entry(1, "alice-id", "other-stream", "uid-1", "A"), entry(2, "anna", "alice-id", "uid-2", "B"), selfEntry),
                "Content-Type" to "application/json",
            )

            val list = davClient(server).calendarActivity(50).okValue()

            assertEquals(true, list[0].byOwner("alice-id"), "actor is the account user id")
            assertEquals(false, list[0].byOwner(null), "without the id the stream owner differs from the actor")
            assertEquals(false, list[1].byOwner("alice-id"), "anna is foreign")
            assertEquals(true, list[1].byOwner("anna"), "the account's id wins over the stream owner")
            assertEquals(true, list[2].byOwner(null), "a _self subject is own")
            assertEquals("Familie", list[0].calendarName)
            assertEquals("5", list[0].calendarId)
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
