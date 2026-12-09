package de.lulurobb.nckalender.store

import java.io.File
import kotlin.test.Test
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class SchemaTest {

    @Test
    fun `the schema creates all tables of the plan`() = withDb { t ->
        val names = mutableSetOf<String>()
        t.driver.executeQuery(
            identifier = null,
            sql = "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'",
            mapper = { cursor ->
                while (cursor.next().value) names += cursor.getString(0)!!
                app.cash.sqldelight.db.QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        val expected = setOf(
            "account", "calendar", "calendar_object", "occurrence", "expansion_window", "pending_op",
            "conflict", "reminder", "fired_reminder", "sync_state", "notice", "reminder_planned", "available_update",
        )
        assertEquals(expected, names)
    }

    @Test
    fun `foreign keys are enforced on the test connection`() = withDb { t ->
        assertFails {
            t.db.calendarObjectQueries.insertObject(
                calendarId = 4711, href = "/x.ics", uid = "u", component = "VEVENT", etag = null, ics = "x", icsFile = null,
                state = "PENDING", localVersion = 1, suppressScheduling = false, summary = null, location = null,
                description = null, isRecurring = false, isInvitation = false, firstStartUtc = null, lastEndUtc = null,
                updatedAt = 1,
            )
        }
    }

    @Test
    fun `account and singleton tables accept only the row with id 1`() = withDb { t ->
        assertFails {
            t.execute(
                "INSERT INTO account(id, server_url, login_name, user_id, principal_href, calendar_home_href, created_at) " +
                    "VALUES (2, 'https://example.org', 'user', 'user', '/p/', '/h/', 1)",
            )
        }
        assertFails { t.execute("INSERT INTO sync_state(id) VALUES (2)") }
        assertFails { t.execute("INSERT INTO expansion_window(id, from_utc, to_utc, zone_id) VALUES (2, 0, 1, 'UTC')") }
    }

    @Test
    fun `the factory can wrap an already initialised driver`() = withDb { t ->
        val second = createDatabase(t.driver)
        assertEquals(0L, second.calendarQueries.selectAllCalendars().executeAsList().size.toLong())
    }

    /**
     * List queries must not read the raw text (M10, CursorWindow limit). Only the single reads may name it:
     * objectContent for ics and selectConflict for the server text of one conflict.
     */
    @Test
    fun `only the single object reads select raw ics text`() {
        val dir = File("src/main/sqldelight")
        assertTrue(dir.isDirectory, "SQLDelight sources not found at ${dir.absolutePath}")
        val rawText = Regex("""\b(ics|server_ics)\b""")
        val allowed = setOf("objectContent", "selectConflict")
        val label = Regex("""^(\w+):\s*$""")
        val offenders = mutableListOf<String>()
        dir.walkTopDown().filter { it.isFile && it.extension == "sq" }.forEach { file ->
            var current: String? = null
            val body = StringBuilder()
            fun flush() {
                val name = current
                if (name != null && name !in allowed && name.startsWith("select") &&
                    rawText.containsMatchIn(stripComments(body.toString()))
                ) {
                    offenders += "${file.name}: $name"
                }
                body.clear()
            }
            file.readLines().forEach { line ->
                val m = label.matchEntire(line)
                if (m != null) {
                    flush()
                    current = m.groupValues[1]
                } else {
                    body.appendLine(line)
                }
            }
            flush()
        }
        assertTrue(offenders.isEmpty(), "Queries that select raw ics text: $offenders")
    }

    private fun stripComments(sql: String): String = sql.lines().joinToString("\n") { it.substringBefore("--") }

    @Test
    fun `the schema file for migrations of version 1 exists`() {
        val file = File("src/main/sqldelight/databases/1.db")
        assertTrue(file.isFile && file.length() > 0, "Run :store:generateMainNcDatabaseSchema: ${file.absolutePath} is missing")
    }

    @Test
    fun `the factory fails fast when foreign keys are off`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            val error = assertFailsWith<IllegalStateException> { createDatabase(driver, initializeSchema = true) }
            assertTrue(error.message.orEmpty().contains("foreign_keys"), "message: ${error.message}")
        } finally {
            driver.close()
        }
    }

    @Test
    fun `missing required values and dangling references are rejected`() = withDb { t ->
        val cal = t.db.addCalendar(href = "/cal/a/")
        // NOT NULL
        assertFails { t.execute("INSERT INTO calendar(href, display_name, kind, can_create, can_modify, can_delete, components) VALUES (NULL, 'x', 'OWN', 1, 1, 1, '')") }
        assertFails { t.execute("INSERT INTO calendar_object(calendar_id, href, uid, component, updated_at) VALUES ($cal, '/x.ics', NULL, 'VEVENT', 1)") }
        // UNIQUE
        assertFails { t.execute("INSERT INTO calendar(href, display_name, kind, can_create, can_modify, can_delete, components) VALUES ('/cal/a/', 'dup', 'OWN', 1, 1, 1, '')") }
        // Foreign keys of the child tables
        assertFails { t.execute("INSERT INTO pending_op(object_id, op, enqueued_at) VALUES (4711, 'PUT', 1)") }
        assertFails { t.execute("INSERT INTO conflict(object_id, kind, local_op, detected_at) VALUES (4711, 'MODIFIED_ON_SERVER', 'PUT', 1)") }
        assertFails { t.execute("INSERT INTO reminder(object_id, recurrence_key, alarm_key, trigger_utc, occurrence_start_utc, occurrence_end_utc, planned_at) VALUES (4711, '', 'a', 1, 2, 3, 0)") }
        assertFails { t.execute("INSERT INTO occurrence(object_id, recurrence_key, calendar_id, start_utc, end_utc, all_day, start_day, end_day, zone_dependent) VALUES (4711, '', $cal, 1, 2, 0, 0, 0, 0)") }
        // Primary keys
        val obj = t.db.addObject(cal)
        t.db.addOccurrence(obj, cal, 1, 2)
        assertFails { t.execute("INSERT INTO occurrence(object_id, recurrence_key, calendar_id, start_utc, end_utc, all_day, start_day, end_day, zone_dependent) VALUES ($obj, '', $cal, 1, 2, 0, 0, 0, 0)") }
        t.db.addReminder(obj, triggerUtc = 5)
        assertFails { t.execute("INSERT INTO reminder(object_id, recurrence_key, alarm_key, trigger_utc, occurrence_start_utc, occurrence_end_utc, planned_at) VALUES ($obj, '', 'alarm-a', 1, 2, 3, 0)") }
        assertEquals(1L, t.count("calendar"))
        assertEquals(1L, t.count("calendar_object"))
    }
}
