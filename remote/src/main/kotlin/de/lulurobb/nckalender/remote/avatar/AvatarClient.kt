package de.lulurobb.nckalender.remote.avatar

import de.lulurobb.nckalender.remote.dav.AnswerTooLargeException
import de.lulurobb.nckalender.remote.dav.LimitedInputStream
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Answer of the avatar endpoint (KO-12). No variant shows picture bytes, ETag or user id in `toString` (SE-02).
 */
sealed interface AvatarAnswer {
    /**
     * A custom picture, already checked: [mime] is `image/png` or `image/jpeg` and the bytes start with the matching magic
     * bytes. [etag] is the ETag header exactly as received (quotes and `W/` kept), or null. [custom] is true for every
     * picture this client returns (a generated one is reported as [Generated] and its body is dropped).
     */
    class Image(val bytes: ByteArray, val mime: String, val etag: String?, val custom: Boolean) : AvatarAnswer {
        override fun equals(other: Any?): Boolean =
            other is Image && bytes.contentEquals(other.bytes) && mime == other.mime && etag == other.etag && custom == other.custom

        override fun hashCode(): Int =
            ((bytes.contentHashCode() * 31 + mime.hashCode()) * 31 + (etag?.hashCode() ?: 0)) * 31 + custom.hashCode()

        override fun toString(): String = "AvatarAnswer.Image(size=${bytes.size}, mime=$mime)"
    }

    /** The server generates the picture (initials); nothing of the body is kept. [etag] as received, or null. */
    class Generated(val etag: String?) : AvatarAnswer {
        override fun equals(other: Any?): Boolean = other is Generated && etag == other.etag

        override fun hashCode(): Int = etag?.hashCode() ?: 0

        override fun toString(): String = "AvatarAnswer.Generated"
    }

    /** 304: the stored picture is still current. */
    data object NotModified : AvatarAnswer

    /** 404: the server has no avatar for this user. */
    data object NotFound : AvatarAnswer
}

/** Reads the profile picture of an account from its Nextcloud server (KO-12). */
interface AvatarApi {
    /**
     * `GET {base}/index.php/avatar/{userId}/512` with Basic authentication and `Accept: image/png, image/jpeg`. [userId] is
     * one encoded path segment. [etag] is sent unchanged as `If-None-Match` when not null. 304 is [AvatarAnswer.NotModified],
     * 404 is [AvatarAnswer.NotFound]; 200 and 201 give [AvatarAnswer.Image] (header `X-NC-IsCustomAvatar` is 1 or missing) or
     * [AvatarAnswer.Generated] (header is 0). A body that is not PNG or JPEG (content type and magic bytes), or longer than
     * 2 MB, is a protocol failure; every other status maps to the usual failure class (401 is [RemoteFailure.AuthInvalid]).
     */
    suspend fun avatar(userId: String, etag: String?): DavResult<AvatarAnswer>
}

/** Largest picture body that is read. */
internal const val MAX_AVATAR_BYTES = 2L * 1024 * 1024

private const val PNG = "image/png"
private const val JPEG = "image/jpeg"
private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

/** OkHttp implementation of [AvatarApi]. [client] carries the Basic authentication for [base]. */
internal class AvatarClient(
    private val client: OkHttpClient,
    private val base: HttpUrl,
) : AvatarApi {

    override suspend fun avatar(userId: String, etag: String?): DavResult<AvatarAnswer> {
        // OkHttp resolves "." and ".." segments, which would leave the avatar path.
        if (userId.isEmpty() || userId == "." || userId == "..") {
            return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_REQUEST))
        }
        val url = base.newBuilder()
            .addPathSegment("index.php")
            .addPathSegment("avatar")
            .addPathSegment(userId)
            .addPathSegment("512")
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "image/png, image/jpeg")
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        return client.perform(request) { response -> handle(response) }
    }

    private fun handle(response: Response): DavResult<AvatarAnswer> {
        if (response.code == 304) return DavResult.Ok(AvatarAnswer.NotModified)
        if (response.code == 404) return DavResult.Ok(AvatarAnswer.NotFound)
        if (response.code != 200 && response.code != 201) return DavResult.Failed(failureOf(response))
        val mime = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        if (mime != PNG && mime != JPEG) return unreadable()
        val etag = response.header("ETag")
        if (response.header("X-NC-IsCustomAvatar")?.trim() == "0") return DavResult.Ok(AvatarAnswer.Generated(etag))
        val body = response.body
        val declared = body.contentLength()
        if (declared > MAX_AVATAR_BYTES) return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE))
        val bytes = try {
            LimitedInputStream(body.byteStream(), MAX_AVATAR_BYTES).use { it.readBytes() }
        } catch (_: AnswerTooLargeException) {
            return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE))
        }
        val magic = if (mime == PNG) PNG_MAGIC else JPEG_MAGIC
        if (!bytes.startsWith(magic)) return unreadable()
        return DavResult.Ok(AvatarAnswer.Image(bytes, mime, etag, custom = true))
    }

    private fun unreadable(): DavResult<Nothing> = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
