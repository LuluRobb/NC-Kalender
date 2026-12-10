package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.event.EventDetail

/**
 * One event whose upload the server rejected (7.7). [knownToServer] is false for an event the server never had (no
 * ETag): "take the server version" can then only remove it from this device, and the dialog says so.
 */
data class RejectedEvent(val detail: EventDetail, val knownToServer: Boolean)
