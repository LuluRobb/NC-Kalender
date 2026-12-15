package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import de.lulurobb.nckalender.remote.http.DavResult

/**
 * Check a2c (KO-12): turns the two results of the app's avatar client into one result line. The line names the kind of
 * the answer (own picture, generated, none), the image type and whether the second request with the ETag gave 304.
 * Never picture bytes, ETag value or user id.
 */
object AvatarSummary {
    const val OWN = "eigenes Bild"
    const val GENERATED = "erzeugt"
    const val NONE = "keins"

    /** Kind of the first answer; a failure is named by class only. */
    fun kind(first: DavResult<AvatarAnswer>): String = when (first) {
        is DavResult.Ok -> when (first.value) {
            is AvatarAnswer.Image -> OWN
            is AvatarAnswer.Generated -> GENERATED
            AvatarAnswer.NotFound -> NONE
            AvatarAnswer.NotModified -> "unerwartet 304"
        }
        is DavResult.Failed -> "Abruf fehlgeschlagen: ${first.failure}"
    }

    /** Image type of the first answer: image/png or image/jpeg for an own picture, "-" otherwise. */
    fun type(first: DavResult<AvatarAnswer>): String =
        ((first as? DavResult.Ok)?.value as? AvatarAnswer.Image)?.mime ?: "-"

    /** True when the first answer carries an ETag, so a conditional second request is possible. */
    fun hasEtag(first: DavResult<AvatarAnswer>): Boolean = when (val value = (first as? DavResult.Ok)?.value) {
        is AvatarAnswer.Image -> value.etag != null
        is AvatarAnswer.Generated -> value.etag != null
        else -> false
    }

    /** The ETag of the first answer, for the second request only; null when there is none. */
    fun etagOf(first: DavResult<AvatarAnswer>): String? = when (val value = (first as? DavResult.Ok)?.value) {
        is AvatarAnswer.Image -> value.etag
        is AvatarAnswer.Generated -> value.etag
        else -> null
    }

    /** True when the second request (sent with the ETag) was answered with 304. */
    fun notModified(second: DavResult<AvatarAnswer>?): Boolean = (second as? DavResult.Ok)?.value == AvatarAnswer.NotModified

    /** True for an answer the app can use (picture, generated or none); false for a failed request. */
    fun reachable(first: DavResult<AvatarAnswer>): Boolean = first is DavResult.Ok && first.value != AvatarAnswer.NotModified

    /** The result sentence: "eigenes Bild/erzeugt/keins, Typ <type>, 304 mit ETag ja/nein". */
    fun describe(first: DavResult<AvatarAnswer>, second: DavResult<AvatarAnswer>?): String =
        "${kind(first)}, Typ ${type(first)}, 304 mit ETag ${if (notModified(second)) "ja" else "nein"}"
}
