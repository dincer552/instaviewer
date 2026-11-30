package com.dincer552.instaviewer.media

import android.content.Context
import com.dincer552.instaviewer.util.DiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * YouTube metadata resolver using public oEmbed and authorized download detection.
 * Does not attempt to bypass DRM, signatures, or access controls.
 * Only provides direct download URLs when explicitly authorized by the platform
 * (e.g., user's own videos via YouTube Studio download endpoints).
 */
class YouTubeResolver(private val context: Context) {

    /**
     * Resolves YouTube video metadata using public oEmbed endpoint.
     * Returns VideoMetadata with title, author, thumbnail, and duration if available.
     */
    suspend fun resolveMetadata(videoId: String): VideoMetadata? = withContext(Dispatchers.IO) {
        val oembedUrl = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json"
        var connection: HttpURLConnection? = null
        try {
            connection = URL(oembedUrl).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "InstaViewer-Android/1.0")

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                DiagnosticsLog.add(context, "YOUTUBE_OEMBED_HTTP_ERROR",
                    "videoId=$videoId; status=$responseCode; ${DiagnosticsLog.networkSnapshot(context)}")
                return@withContext null
            }

            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val title = json.optString("title", "").takeIf { it.isNotBlank() } ?: "YouTube Video"
            val author = json.optString("author_name", "").takeIf { it.isNotBlank() }
            val thumbnailUrl = json.optString("thumbnail_url", "").takeIf { it.isNotBlank() }

            DiagnosticsLog.add(context, "YOUTUBE_OEMBED_SUCCESS",
                "videoId=$videoId; titleFound=${title.isNotBlank()}; authorFound=${author != null}; thumbnailFound=${thumbnailUrl != null}")

            VideoMetadata(
                title = title,
                author = author,
                thumbnailUrl = thumbnailUrl,
                durationSeconds = 0, // oEmbed doesn't provide duration
                platform = com.dincer552.instaviewer.platform.adapter.Platform.YOUTUBE,
                sourceUrl = "https://www.youtube.com/watch?v=$videoId"
            )
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "YOUTUBE_OEMBED_EXCEPTION", "videoId=$videoId", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Checks if a YouTube video has an authorized direct download URL.
     * Currently only supports detecting YouTube Studio "download" endpoint for user's own videos.
     * Returns the direct download URL if authorized, null otherwise.
     * 
     * Note: This requires the user to be authenticated and the video to be their own.
     * We don't embed API keys or attempt unauthorized access.
     */
    suspend fun checkAuthorizedDownload(videoId: String): String? = withContext(Dispatchers.IO) {
        // YouTube's official download for own videos is only available through:
        // 1. YouTube Studio (web) -> Content -> Video -> Menu -> Download
        // 2. YouTube Data API v3 videos.list with "fileDetails" part (requires OAuth)
        // 3. YouTube Premium offline (app-only, not accessible via URL)
        //
        // Since we cannot authenticate the user or embed API keys,
        // we cannot reliably detect authorized downloads.
        // We return null to indicate no authorized direct URL is available.
        //
        // If a future implementation adds OAuth/YouTube Data API integration,
        // this method would be updated to check for downloadable file details.

        DiagnosticsLog.add(context, "YOUTUBE_AUTH_DOWNLOAD_CHECK",
            "videoId=$videoId; result=not_available; reason=no_oauth_or_api_key")
        null
    }

    /**
     * Gets the official YouTube Studio URL for the video (for user's own videos).
     */
    fun getStudioUrl(videoId: String): String {
        return "https://studio.youtube.com/video/$videoId/edit"
    }

    /**
     * Gets the official YouTube watch URL.
     */
    fun getWatchUrl(videoId: String): String {
        return "https://www.youtube.com/watch?v=$videoId"
    }
}

/**
 * Video metadata container shared with platform adapters.
 */
data class VideoMetadata(
    val title: String = "",
    val author: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0,
    val platform: com.dincer552.instaviewer.platform.adapter.Platform,
    val sourceUrl: String
)