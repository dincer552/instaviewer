package com.dincer552.instaviewer.downloader

/**
 * Classifies raw download/yt-dlp error output into stable error codes with
 * human-readable Turkish messages. Pure Kotlin so classification can be unit
 * tested on the JVM (docs/IMPLEMENTATION_PLAN.md item 6).
 */
enum class DownloadErrorCategory(
    val code: String,
    val userMessage: String,
    val retryable: Boolean
) {
    NETWORK(
        "NETWORK_ERROR",
        "Ağ bağlantısı sorunu. İnternet bağlantını kontrol edip tekrar deneyebilirsin.",
        true
    ),
    HTTP_FORBIDDEN(
        "HTTP_403",
        "Video erişime kapalı veya bölgesel kısıtlamalı. VPN denemek gerekebilir.",
        false
    ),
    HTTP_NOT_FOUND(
        "HTTP_404",
        "Video bulunamadı. Bağlantı silinmiş veya geçersiz olabilir.",
        false
    ),
    RATE_LIMITED(
        "HTTP_429",
        "Kaynak çok fazla istek aldı. Bir süre bekleyip tekrar dene.",
        true
    ),
    HTTP_SERVER(
        "HTTP_5XX",
        "Kaynak sunucusunda geçici bir hata oluştu. Kısa süre sonra tekrar dene.",
        true
    ),
    FFMPEG(
        "FFMPEG_ERROR",
        "Video/ses dönüştürme sırasında hata oluştu. Farklı bir kalite deneyebilirsin.",
        true
    ),
    STORAGE(
        "STORAGE_ERROR",
        "Depolamaya yazılamadı. Cihazda yeterli alan olduğundan emin ol.",
        false
    ),
    YTDLP(
        "YTDLP_ERROR",
        "yt-dlp bu bağlantıyı işleyemedi. Bağlantının desteklenen bir kaynaktan olduğundan emin ol.",
        false
    ),
    UNKNOWN(
        "UNKNOWN",
        "İndirme tamamlanamadı. Tanılama kayıtlarında ayrıntı bulabilirsin.",
        true
    );

    companion object {
        /** Convenience lookup by stable code (e.g. "HTTP_403"). */
        fun byCode(code: String?): DownloadErrorCategory? =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

object DownloadErrors {

    /**
     * Classifies raw yt-dlp / worker error text. Order matters: specific HTTP
     * statuses are checked before generic network/yt-dlp keywords.
     */
    fun classify(rawError: String): DownloadErrorCategory {
        val text = rawError.lowercase()
        if (text.isBlank()) return DownloadErrorCategory.UNKNOWN

        if (containsAny(text, listOf("http error 403", "403 forbidden", "http 403", "sign in to confirm", "login required", "private video", "members-only"))) {
            return DownloadErrorCategory.HTTP_FORBIDDEN
        }
        if (containsAny(text, listOf("http error 404", "404 not found", "http 404", "video unavailable", "has been removed", "does not exist"))) {
            return DownloadErrorCategory.HTTP_NOT_FOUND
        }
        if (containsAny(text, listOf("http error 429", "429", "too many requests", "rate limit"))) {
            return DownloadErrorCategory.RATE_LIMITED
        }
        if (containsAny(text, listOf("http error 5", " 500 ", "internal server error", "bad gateway", "service unavailable", "http error 503"))) {
            return DownloadErrorCategory.HTTP_SERVER
        }
        if (containsAny(text, listOf("no space left", "permission denied", "read-only file system", "disk full", "enospc"))) {
            return DownloadErrorCategory.STORAGE
        }
        if (containsAny(text, listOf("ffmpeg", "postprocess", "post-process", "conversion failed", "invalid data found"))) {
            return DownloadErrorCategory.FFMPEG
        }
        if (containsAny(text, listOf("unable to download webpage", "connection reset", "connection refused", "timed out", "timeout", "temporary failure in name resolution", "network is unreachable", "no address associated", "econnreset", "ssl", "getaddrinfo"))) {
            return DownloadErrorCategory.NETWORK
        }
        if (containsAny(text, listOf("unsupported url", "no video formats", "unable to extract", "yt-dlp", "youtubedlexception", "not a valid url"))) {
            return DownloadErrorCategory.YTDLP
        }
        return DownloadErrorCategory.UNKNOWN
    }

    private fun containsAny(text: String, needles: List<String>): Boolean =
        needles.any { text.contains(it) }
}
