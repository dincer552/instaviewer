package com.dincer552.instaviewer.platform.adapter

import java.net.URL
import java.nio.charset.Charsets

import com.dincer552.instaviewer.util.DiagnosticsLog
import org.json.JSONObject

/**
 * Represents the detected platform for a given URL.
 */
enum class Platform {
    YOUTUBE,
    INSTAGRAM,
    TIKTOK,
    FACEBOOK,
    X_TWITTER,
    VIMEO,
    DAILYMOTION,
    REDDIT,
    TWITCH,
    PINTEREST,
    DIRECT_MEDIA,
    UNKNOWN
}

/**
 * Metadata extracted from a video URL.
 */
data class VideoMetadata(
    val title: String = "",
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0,
    val author: String? = null,
    val platform: Platform,
    val sourceUrl: String
)

/**
 * A downloadable media source or an explicit external action (for example, opening an official page).
 */
data class QualityOption(
    val id: String,
    val label: String,
    val url: String,
    val mimeType: String = "video/mp4",
    val hasAudio: Boolean = true,
    val hasVideo: Boolean = true,
    val fileSize: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrate: Int? = null,
    val isExternalAction: Boolean = false
)

/**
 * Result of resolving a video URL.
 */
sealed class ResolveResult {
    data class Success(
        val metadata: VideoMetadata,
        val qualities: List<QualityOption>
    ) : ResolveResult()
    data class Error(
        val message: String,
        val httpStatus: Int? = null,
        val cause: Throwable? = null
    ) : ResolveResult()
}

/**
 * Base interface that every platform adapter implements.
 * Adapters are independent: a site change in one adapter never breaks another.
 */
interface PlatformAdapter {
    val platform: Platform
    val supportedHosts: List<String>

    fun canHandle(url: String): Boolean
    fun resolve(url: String): ResolveResult
    fun extractMetadata(url: String): VideoMetadata
}

/**
 * Direct media adapter handles MP4, WebM, M3U8 and other direct media file URLs.
 */
class DirectMediaAdapter : PlatformAdapter {
    override val platform: Platform = Platform.DIRECT_MEDIA
    override val supportedHosts: List<String> = emptyList()

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".mp4") || lower.endsWith(".webm") ||
            lower.endsWith(".m3u8") || lower.endsWith(".mov") || lower.endsWith(".m4v")
    }

    override fun resolve(url: String): ResolveResult {
        try {
            val uri = java.net.URI(url)
            val path = uri.rawPath.orEmpty()
            val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "media"
            val metadata = VideoMetadata(
                title = fileName,
                thumbnailUrl = null,
                durationSeconds = 0,
                author = null,
                platform = Platform.DIRECT_MEDIA,
                sourceUrl = url
            )
            val qualities = listOf(
                QualityOption(
                    id = "direct",
                    label = "Orijinal Kalite",
                    url = url,
                    mimeType = when {
                        path.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
                        path.endsWith(".webm", ignoreCase = true) -> "video/webm"
                        path.endsWith(".m3u8", ignoreCase = true) -> "application/vnd.apple.mpegurl"
                        path.endsWith(".mov", ignoreCase = true) -> "video/quicktime"
                        path.endsWith(".m4v", ignoreCase = true) -> "video/mp4"
                        else -> "video/mp4"
                    }
                )
            )
            return ResolveResult.Success(metadata, qualities)
        } catch (e: Exception) {
            return ResolveResult.Error("Geçersiz medya bağlantısı: ${e.message}", cause = e)
        }
    }

    override fun extractMetadata(url: String): VideoMetadata {
        val uri = java.net.URI(url)
        val path = uri.rawPath.orEmpty()
        val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "media"
        return VideoMetadata(
            title = fileName,
            thumbnailUrl = null,
            durationSeconds = 0,
            author = null,
            platform = Platform.DIRECT_MEDIA,
            sourceUrl = url
        )
    }
}