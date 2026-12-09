package de.lulurobb.nckalender.model

/** Local database id of a calendar collection. */
@JvmInline
value class CalendarId(val value: Long)

/** Local database id of a calendar object (one resource on the server, e.g. one .ics file). */
@JvmInline
value class ObjectId(val value: Long)
