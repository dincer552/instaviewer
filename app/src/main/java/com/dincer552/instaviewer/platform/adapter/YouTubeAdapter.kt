package com.dincer552.instaviewer.platform.adapter

import com.dincer552.instaviewer.util.DiagnosticsLog
import java.net.URI
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import kotlin.runCatching

/**
 * Synchronous platform adapter for YouTube link recognition and public metadata.
 *
 * The interactive download flow is intentionally handled by the separate
 * YouTubeDownloadEngine/YouTubeDownloadWorker pipeline, which runs yt-dlp
 * asynchronously and does not block this adapter's synchronous contract.
 * Playback remains on the official YouTube IFrame player.
 */
class YouTubeAdapter : PlatformAdapter {
    override val platform: Platform = Platform.YOUTUBE
    override val supportedHosts = listOf(
        "youtube.com", "www.youtube.com", "m.youtube.com",
        "youtu.be", "music.youtube.com", "gaming.youtube.com",
        "youtube-nocookie.com", "www.youtube-nocookie.com"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        val videoId = extractVideoId(url) ?: return ResolveResult.Error("Geçersiz YouTube bağlantısı")
        
        // Log resolve start
        DiagnosticsLog.add(null, "YOUTUBE_RESOLVE_START", "videoId=$videoId")
        
        // Fetch rich metadata via oEmbed (synchronous for adapter interface)
        val metadata = extractMetadata(url)
        
        // Check for authorized download
        val authorizedDownloadUrl = checkAuthorizedDownloadSync(videoId)
        
        val qualities = mutableListOf<QualityOption>()
        
        if (authorizedDownloadUrl != null) {
            // Authorized direct download available (user's own video via YouTube Studio)
            qualities.add(QualityOption(
                id = "youtube_authorized_download",
                label = "Yetkili indirme (Kendi videonuz)",
                url = authorizedDownloadUrl,
                mimeType = "video/mp4",
                hasAudio = true,
                hasVideo = true
            ))
            DiagnosticsLog.add(null, "YOUTUBE_RESOLVE_SUCCESS",
                "videoId=$videoId; authorizedDownload=true")
        } else {
            // No authorized direct download - offer official routes only
            DiagnosticsLog.add(null, "YOUTUBE_RESOLVE_REJECTED",
                "videoId=$videoId; authorizedDownload=false; reason=no_oauth_or_direct_url")
            
            qualities.add(QualityOption(
                id = "youtube_official_watch",
                label = "YouTube'da izle",
                url = "https://www.youtube.com/watch?v=$videoId",
                mimeType = "text/plain",
                hasAudio = false,
                hasVideo = false,
                isExternalAction = true
            ))
            qualities.add(QualityOption(
                id = "youtube_studio",
                label = "YouTube Studio (Kendi videolarınızı indir)",
                url = "https://studio.youtube.com/video/$videoId/edit",
                mimeType = "text/plain",
                hasAudio = false,
                hasVideo = false,
                isExternalAction = true
            ))
        }

        return ResolveResult.Success(metadata, qualities)
    }

    internal fun extractVideoId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val id = when {
            host == "youtu.be" -> uri.path.substringAfter('/').substringBefore('/')
            host.contains("youtube") -> {
                val path = uri.path.orEmpty()
                when {
                    path == "/watch" -> uri.query?.split('&')
                        ?.firstOrNull { it.startsWith("v=") }?.substringAfter('=')
                    path.startsWith("/shorts/") -> path.substringAfter("/shorts/").substringBefore('/')
                    path.startsWith("/embed/") -> path.substringAfter("/embed/").substringBefore('/')
                    path.startsWith("/live/") -> path.substringAfter("/live/").substringBefore('/')
                    path.startsWith("/v/") -> path.substringAfter("/v/").substringBefore('/')
                    else -> null
                }
            }
            else -> null
        }
        return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    }

    override fun extractMetadata(url: String): VideoMetadata {
        val videoId = extractVideoId(url)
        val title = "YouTube Video" + (videoId?.let { " ($it)" } ?: "")
        val thumbnailUrl = videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
        val sourceUrl = videoId?.let { "https://www.youtube.com/watch?v=$it" } ?: url
        
        // Try to get rich metadata via oEmbed (non-blocking, best effort)
        val richMetadata = try {
            runBlocking(Dispatchers.IO) { fetchOEmbedMetadata(videoId!!) }
        } catch (_: Exception) {
            null
        }
        
        return richMetadata ?: VideoMetadata(
            title = title,
            thumbnailUrl = thumbnailUrl,
            platform = Platform.YOUTUBE,
            sourceUrl = sourceUrl
        )
    }

    /**
     * Fetches video metadata from YouTube's public oEmbed endpoint.
     * Returns VideoMetadata with title, author, thumbnail if successful.
     */
    private fun fetchOEmbedMetadata(videoId: String): VideoMetadata? {
        val oembedUrl = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json"
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(oembedUrl).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "InstaViewer-Android/1.0")

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                DiagnosticsLog.add(null, "YOUTUBE_OEMBED_HTTP_ERROR",
                    "videoId=$videoId; status=$responseCode")
                return null
            }

            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val title = json.optString("title", "").takeIf { it.isNotBlank() } ?: "YouTube Video"
            val author = json.optString("author_name", "").takeIf { it.isNotBlank() }
            val thumbnailUrl = json.optString("thumbnail_url", "").takeIf { it.isNotBlank() }

            DiagnosticsLog.add(null, "YOUTUBE_OEMBED_SUCCESS",
                "videoId=$videoId; titleFound=${title.isNotBlank()}; authorFound=${author != null}; thumbnailFound=${thumbnailUrl != null}")

            VideoMetadata(
                title = title,
                author = author,
                thumbnailUrl = thumbnailUrl,
                durationSeconds = 0, // oEmbed doesn't provide duration
                platform = Platform.YOUTUBE,
                sourceUrl = "https://www.youtube.com/watch?v=$videoId"
            )
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "YOUTUBE_OEMBED_EXCEPTION", "videoId=$videoId", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Synchronously checks for authorized download URL.
     * Returns null since we don't have OAuth/API key integration.
     * This is a placeholder for future YouTube Data API integration.
     */
    private fun checkAuthorizedDownloadSync(videoId: String): String? {
        // YouTube authorized downloads require:
        // 1. User authentication (OAuth)
        // 2. YouTube Data API v3 with "fileDetails" part
        // 3. Video must be owned by authenticated user
        //
        // Since we don't embed API keys or implement OAuth in the adapter,
        // we return null. The UI will show official routes instead.
        return null
    }
}