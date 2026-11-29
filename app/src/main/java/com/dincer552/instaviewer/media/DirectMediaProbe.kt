package com.dincer552.instaviewer.media

import com.dincer552.instaviewer.util.LinkValidator
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class DirectMediaInfo(
    val mimeType: String,
    val contentLength: Long,
    val fileName: String
)

/** Checks generic HTTPS URLs for directly served video content without parsing page internals. */
object DirectMediaProbe {
    private const val MAX_REDIRECTS = 5

    fun resolve(rawUrl: String): DirectMediaInfo? {
        var current = LinkValidator.normalizeUrl(rawUrl)?.let { runCatching { URI(it) }.getOrNull() } ?: return null
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            if (!current.scheme.equals("https", true) || current.host.isNullOrBlank() || current.rawUserInfo != null) return null
            var connection: HttpURLConnection? = null
            try {
                connection = (current.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "InstaViewer-Android")
                    setRequestProperty("Accept", "video/*")
                }
                var status = connection.responseCode
                if (status == HttpURLConnection.HTTP_BAD_METHOD || status == 501) {
                    connection.disconnect()
                    connection = (current.toURL().openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", "InstaViewer-Android")
                        setRequestProperty("Accept", "video/*")
                        setRequestProperty("Range", "bytes=0-0")
                    }
                    status = connection.responseCode
                }

                if (status in 300..399) {
                    if (redirectCount >= MAX_REDIRECTS) return null
                    val location = connection.getHeaderField("Location") ?: return null
                    val next = runCatching { current.resolve(location) }.getOrNull() ?: return null
                    if (!next.scheme.equals("https", true) || next.host.isNullOrBlank() || next.rawUserInfo != null) return null
                    current = next
                    return@repeat
                }
                if (status !in 200..299) return null

                val mime = connection.contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
                if (!isVideoMimeType(mime)) return null
                var length = connection.contentLengthLong
                if (length <= 1L) {
                    val range = connection.getHeaderField("Content-Range")
                    length = Regex("/([0-9]+)$").find(range.orEmpty())?.groupValues?.getOrNull(1)?.toLongOrNull() ?: length
                }
                val disposition = connection.getHeaderField("Content-Disposition")
                val fileName = buildFileName(current, disposition, mime)
                return DirectMediaInfo(mime, length, fileName)
            } catch (_: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    fun isVideoMimeType(mimeType: String?): Boolean =
        mimeType?.substringBefore(';')?.trim()?.startsWith("video/", ignoreCase = true) == true

    fun extensionForMimeType(mimeType: String): String = when (mimeType.substringBefore(';').lowercase()) {
        "video/mp4", "video/mpeg4" -> ".mp4"
        "video/webm" -> ".webm"
        "video/quicktime" -> ".mov"
        "video/x-matroska" -> ".mkv"
        "video/x-msvideo" -> ".avi"
        "video/3gpp" -> ".3gp"
        "video/mpeg" -> ".mpeg"
        else -> ".video"
    }

    private fun buildFileName(uri: URI, disposition: String?, mimeType: String): String {
        val headerName = disposition?.let {
            Regex("(?i)filename\\*?=(?:UTF-8'')?\\\"?([^\\\";]+)").find(it)?.groupValues?.getOrNull(1)
        }
        val candidate = headerName?.let {
            runCatching { URLDecoder.decode(it.trim().trim('"'), StandardCharsets.UTF_8.name()) }.getOrNull()
        } ?: uri.path.substringAfterLast('/').takeIf { it.isNotBlank() }
        val cleaned = candidate.orEmpty().substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(120)
        val base = cleaned.ifBlank { "InstaViewer_video" }
        return if (base.contains('.')) base else base + extensionForMimeType(mimeType)
    }
}
