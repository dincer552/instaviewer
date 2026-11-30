package com.dincer552.instaviewer.platform.adapter

import java.net.URL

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

    private fun parseHttpUri(url: String): java.net.URI? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return uri
    }

    private fun isSupportedMediaPath(path: String): Boolean {
        val lower = path.lowercase()
        return listOf(".mp4", ".webm", ".m3u8", ".mov", ".m4v").any { lower.endsWith(it) }
    }

    override fun canHandle(url: String): Boolean {
        val uri = parseHttpUri(url) ?: return false
        return isSupportedMediaPath(uri.path.orEmpty())
    }

    override fun resolve(url: String): ResolveResult {
        val uri = parseHttpUri(url)
            ?: return ResolveResult.Error("Geçersiz medya bağlantısı: HTTP veya HTTPS URL gerekli")
        val path = uri.path.orEmpty()
        if (!isSupportedMediaPath(path)) {
            return ResolveResult.Error("Desteklenmeyen medya dosyası")
        }

        val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "media"
        val mimeType = when {
            path.endsWith(".mp4", ignoreCase = true) -> "video/mp4"
            path.endsWith(".webm", ignoreCase = true) -> "video/webm"
            path.endsWith(".m3u8", ignoreCase = true) -> "application/vnd.apple.mpegurl"
            path.endsWith(".mov", ignoreCase = true) -> "video/quicktime"
            path.endsWith(".m4v", ignoreCase = true) -> "video/mp4"
            else -> "application/octet-stream"
        }
        val metadata = VideoMetadata(
            title = fileName,
            thumbnailUrl = null,
            durationSeconds = 0,
            author = null,
            platform = Platform.DIRECT_MEDIA,
            sourceUrl = url
        )
        return ResolveResult.Success(
            metadata,
            listOf(QualityOption(
                id = "direct",
                label = "Orijinal Kalite",
                url = url,
                mimeType = mimeType
            ))
        )
    }

    override fun extractMetadata(url: String): VideoMetadata {
        val uri = parseHttpUri(url)
        val path = uri?.path.orEmpty()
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