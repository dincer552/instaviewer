package com.dincer552.instaviewer.media

import com.dincer552.instaviewer.util.LinkValidator
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class PlatformVideoMetadata(
    val title: String?,
    val author: String?,
    val provider: String?,
    val thumbnailUrl: String?,
    val width: Int?,
    val height: Int?
)

/**
 * Reads public platform metadata through documented oEmbed endpoints.
 * It deliberately does not extract media streams or treat embed HTML as a download URL.
 */
object PlatformMetadataResolver {
    private const val MAX_RESPONSE_BYTES = 1024 * 1024

    fun buildRequestUrl(contentUrl: String): String? {
        val normalized = LinkValidator.normalizeUrl(contentUrl) ?: return null
        val endpoint = when (LinkValidator.detectPlatform(normalized)) {
            "YouTube" -> "https://www.youtube.com/oembed"
            "TikTok" -> "https://www.tiktok.com/oembed"
            "Vimeo" -> "https://vimeo.com/api/oembed.json"
            "Reddit" -> "https://www.reddit.com/oembed"
            "Facebook" -> "https://graph.facebook.com/v27.0/oembed_video"
            "Threads" -> "https://graph.facebook.com/v27.0/threads_oembed"
            "X / Twitter" -> "https://publish.twitter.com/oembed"
            else -> return null
        }
        val encoded = URLEncoder.encode(normalized, StandardCharsets.UTF_8.name())
        val format = if (LinkValidator.detectPlatform(normalized) == "YouTube") "&format=json" else ""
        return "$endpoint?url=$encoded$format"
    }

    fun resolve(contentUrl: String): PlatformVideoMetadata? {
        val requestUrl = buildRequestUrl(contentUrl) ?: return null
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android")
            }
            val status = connection.responseCode
            if (status !in 200..299) return null
            val length = connection.contentLengthLong
            if (length > MAX_RESPONSE_BYTES) return null
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) return null
                    bytes.write(buffer, 0, count)
                }
            }
            parseResponse(bytes.toString(StandardCharsets.UTF_8.name()))
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun parseResponse(body: String): PlatformVideoMetadata? = runCatching {
        val json = JSONObject(body)
        fun optionalString(key: String): String? =
            json.optString(key).takeIf { it.isNotBlank() && it != "null" }

        val thumbnail = optionalString("thumbnail_url")?.takeIf {
            runCatching { URL(it).protocol.equals("https", ignoreCase = true) }.getOrDefault(false)
        }
        PlatformVideoMetadata(
            title = optionalString("title"),
            author = optionalString("author_name"),
            provider = optionalString("provider_name"),
            thumbnailUrl = thumbnail,
            width = json.optInt("width").takeIf { it > 0 },
            height = json.optInt("height").takeIf { it > 0 }
        )
    }.getOrNull()
}
