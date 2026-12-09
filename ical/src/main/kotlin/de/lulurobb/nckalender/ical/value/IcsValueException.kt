package de.lulurobb.nckalender.ical.value

/** A value text could not be read as the requested iCalendar value type. */
class IcsValueException(message: String) : IllegalArgumentException(message)
