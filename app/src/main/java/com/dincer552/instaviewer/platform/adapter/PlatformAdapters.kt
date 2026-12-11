package com.dincer552.instaviewer.platform.adapter

import com.dincer552.instaviewer.util.DiagnosticsLog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.runCatching

/**
 * Instagram adapter - supports Reels, Posts, and Videos.
 * Uses the existing resolver service at BuildConfig.MEDIA_RESOLVER_BASE_URL.
 */
class InstagramAdapter : PlatformAdapter {
    override val platform: Platform = Platform.INSTAGRAM
    override val supportedHosts = listOf(
        "instagram.com", "www.instagram.com", "m.instagram.com"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) } &&
            (lower.contains("/reel/") || lower.contains("/reels/") ||
                lower.contains("/p/") || lower.contains("/tv/"))
    }

    override fun resolve(url: String): ResolveResult {
        var connection: HttpURLConnection? = null
        return try {
            val baseUrl = com.dincer552.instaviewer.BuildConfig.MEDIA_RESOLVER_BASE_URL.trimEnd('/')
            connection = (URL("$baseUrl/v1/instagram/resolve").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android")
            }
            val payload = JSONObject().put("url", url).put("quality", "auto")
                .toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("error") }
                    .getOrDefault("Resolver yanıt vermedi")
                return ResolveResult.Error("Instagram HTTP $status: $detail", httpStatus = status)
            }

            val json = JSONObject(response)
            val streamPath = json.optString("stream_url")
            if (!streamPath.startsWith("/v1/instagram/stream/")) {
                return ResolveResult.Error("Resolver geçersiz yanıt")
            }
            val streamUrl = "$baseUrl$streamPath"
            val duration = json.optDouble("duration", 0.0).toLong()
            val seekSupported = json.optBoolean("seek_supported", false)

            val metadata = VideoMetadata(
                title = "Instagram Reel",
                durationSeconds = duration,
                platform = Platform.INSTAGRAM,
                sourceUrl = url
            )
            val qualities = listOf(
                QualityOption(
                    id = "instagram_auto",
                    label = if (seekSupported) "Instagram Video (arama destekli)" else "Instagram Video",
                    url = streamUrl,
                    mimeType = "video/mp4"
                )
            )
            ResolveResult.Success(metadata, qualities)
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "INSTAGRAM_RESOLVE_ERROR", "Instagram resolution failed", e)
            ResolveResult.Error("Instagram çözümleme hatası: ${e.message}", cause = e)
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata {
        return when (val result = resolve(url)) {
            is ResolveResult.Success -> result.metadata
            else -> VideoMetadata(
                title = "Instagram Video",
                platform = Platform.INSTAGRAM,
                sourceUrl = url
            )
        }
    }
}

/**
 * TikTok adapter - supports TikTok video downloads through a public resolver.
 */
class TikTokAdapter : PlatformAdapter {
    override val platform: Platform = Platform.TIKTOK
    override val supportedHosts = listOf(
        "tiktok.com", "www.tiktok.com", "vm.tiktok.com", "vt.tiktok.com", "m.tiktok.com"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        return try {
            val resolvedUrl = resolveTikTokVideo(url)
                ?: return ResolveResult.Error("TikTok video çözümlenemedi")
            val metadata = VideoMetadata(
                title = "TikTok Video",
                platform = Platform.TIKTOK,
                sourceUrl = url
            )
            val qualities = listOf(
                QualityOption(
                    id = "tiktok_default",
                    label = "TikTok Video",
                    url = resolvedUrl,
                    mimeType = "video/mp4"
                )
            )
            ResolveResult.Success(metadata, qualities)
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "TIKTOK_RESOLVE_ERROR", "TikTok resolution failed", e)
            ResolveResult.Error("TikTok çözümleme hatası: ${e.message}", cause = e)
        }
    }

    private fun resolveTikTokVideo(url: String): String? {
        val apiUrl = "https://api.tikwm.com/api/?url=$url&hd=1"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val data = json.optJSONObject("data") ?: return null
            data.optString("hdplay", "").ifBlank { data.optString("play", "") }.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "TIKTOK_RESOLVE_API_ERROR", "TikTok API resolution failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "TikTok Video", platform = Platform.TIKTOK, sourceUrl = url)
}

/**
 * Facebook adapter - Facebook gates video streams behind login; only metadata
 * and an official-app handoff are offered.
 */
class FacebookAdapter : PlatformAdapter {
    override val platform: Platform = Platform.FACEBOOK
    override val supportedHosts = listOf(
        "facebook.com", "www.facebook.com", "m.facebook.com", "web.facebook.com"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) } &&
            (lower.contains("/video/") || lower.contains("/watch") || lower.contains("/reel/"))
    }

    override fun resolve(url: String): ResolveResult {
        val metadata = VideoMetadata(
            title = "Facebook Video",
            platform = Platform.FACEBOOK,
            sourceUrl = url
        )
        return ResolveResult.Success(
            metadata,
            listOf(QualityOption(
                id = "facebook_official",
                label = "Facebook uygulamasında izle",
                url = url,
                mimeType = "text/plain",
                hasAudio = false,
                hasVideo = false
            ))
        )
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Facebook Video", platform = Platform.FACEBOOK, sourceUrl = url)
}

/**
 * X/Twitter adapter - video download is handled by the shared yt-dlp pipeline
 * (YtDlnisEngine/YtDlnisDownloadWorker). No fake official-app option; the home
 * screen lists the real formats found by the extractor.
 */
class XTwitterAdapter : PlatformAdapter {
    override val platform: Platform = Platform.X_TWITTER
    override val supportedHosts = listOf(
        "x.com", "www.x.com", "twitter.com", "www.twitter.com",
        "mobile.twitter.com", "t.co"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        val metadata = VideoMetadata(
            title = "X Video",
            platform = Platform.X_TWITTER,
            sourceUrl = url
        )
        // Route X videos to the shared yt-dlp download pipeline (HomeFragment).
        return ResolveResult.Success(
            metadata,
            listOf(QualityOption(
                id = "x_ytdlp",
                label = "X Video · yt-dlp ile indir",
                url = url,
                mimeType = "application/x-youtube-dl",
                hasAudio = true,
                hasVideo = true,
                isExternalAction = false
            ))
        )
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "X Video", platform = Platform.X_TWITTER, sourceUrl = url)
}

/**
 * Vimeo adapter - resolves public Vimeo videos through the oEmbed player data.
 */
class VimeoAdapter : PlatformAdapter {
    override val platform: Platform = Platform.VIMEO
    override val supportedHosts = listOf("vimeo.com", "www.vimeo.com", "player.vimeo.com")

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        return try {
            val videoId = extractVimeoId(url)
                ?: return ResolveResult.Error("Geçersiz Vimeo bağlantısı")
            val downloadUrl = resolveVimeoVideo(videoId)
                ?: return ResolveResult.Error("Vimeo video çözümlenemedi")
            val metadata = VideoMetadata(
                title = "Vimeo Video",
                platform = Platform.VIMEO,
                sourceUrl = url
            )
            ResolveResult.Success(
                metadata,
                listOf(QualityOption(
                    id = "vimeo_default",
                    label = "Vimeo Video",
                    url = downloadUrl,
                    mimeType = "video/mp4"
                ))
            )
        } catch (e: Exception) {
            ResolveResult.Error("Vimeo çözümleme hatası: ${e.message}", cause = e)
        }
    }

    private fun extractVimeoId(url: String): String? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        return Regex("""(\d+)(?:\?.*)?$""").find(path)?.groupValues?.getOrNull(1)
    }

    private fun resolveVimeoVideo(videoId: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val apiUrl = "https://player.vimeo.com/video/$videoId/config"
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            json.optJSONObject("request")
                ?.optJSONObject("files")
                ?.optJSONArray("progressive")
                ?.optJSONObject(0)
                ?.optString("url", "")
                ?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "VIMEO_RESOLVE_ERROR", "Vimeo resolution failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Vimeo Video", platform = Platform.VIMEO, sourceUrl = url)
}

/**
 * Dailymotion adapter.
 */
class DailymotionAdapter : PlatformAdapter {
    override val platform: Platform = Platform.DAILYMOTION
    override val supportedHosts = listOf(
        "dailymotion.com", "www.dailymotion.com", "dai.ly"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        return try {
            val videoId = extractDailymotionId(url)
                ?: return ResolveResult.Error("Geçersiz Dailymotion bağlantısı")
            val downloadUrl = resolveDailymotionVideo(videoId)
                ?: return ResolveResult.Error("Dailymotion video çözümlenemedi")
            val metadata = VideoMetadata(
                title = "Dailymotion Video",
                platform = Platform.DAILYMOTION,
                sourceUrl = url
            )
            ResolveResult.Success(
                metadata,
                listOf(QualityOption(
                    id = "dailymotion_default",
                    label = "Dailymotion Video",
                    url = downloadUrl,
                    mimeType = "video/mp4"
                ))
            )
        } catch (e: Exception) {
            ResolveResult.Error("Dailymotion çözümleme hatası: ${e.message}", cause = e)
        }
    }

    private fun extractDailymotionId(url: String): String? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        return Regex("""/video/([a-zA-Z0-9]+)""").find(path)?.groupValues?.getOrNull(1)
            ?: Regex("""/([a-zA-Z0-9]{6,})""").find(path)?.groupValues?.getOrNull(1)
    }

    private fun resolveDailymotionVideo(videoId: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val apiUrl = "https://www.dailymotion.com/player/metadata/video/$videoId"
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val qualities = json.optJSONObject("qualities")
            if (qualities != null) {
                val keys = qualities.keys().asSequence().toList()
                val autoUrl = qualities.optJSONObject("auto")
                    ?.optJSONArray("url")?.optString(0)
                if (!autoUrl.isNullOrBlank()) return autoUrl
                for (key in keys) {
                    val url = qualities.optJSONObject(key)?.optJSONArray("url")?.optString(0)
                    if (!url.isNullOrBlank()) return url
                }
            }
            null
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "DAILYMOTION_RESOLVE_ERROR", "Dailymotion resolution failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Dailymotion Video", platform = Platform.DAILYMOTION, sourceUrl = url)
}

/**
 * Reddit adapter - resolves v.redd.it fallback URLs where available.
 */
class RedditAdapter : PlatformAdapter {
    override val platform: Platform = Platform.REDDIT
    override val supportedHosts = listOf(
        "reddit.com", "www.reddit.com", "old.reddit.com", "m.reddit.com"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) } && lower.contains("/comments/")
    }

    override fun resolve(url: String): ResolveResult {
        return try {
            val downloadUrl = resolveRedditVideo(url)
                ?: return ResolveResult.Error("Reddit video çözümlenemedi")
            val metadata = VideoMetadata(
                title = "Reddit Video",
                platform = Platform.REDDIT,
                sourceUrl = url
            )
            ResolveResult.Success(
                metadata,
                listOf(QualityOption(
                    id = "reddit_default",
                    label = "Reddit Video",
                    url = downloadUrl,
                    mimeType = "video/mp4"
                ))
            )
        } catch (e: Exception) {
            ResolveResult.Error("Reddit çözümleme hatası: ${e.message}", cause = e)
        }
    }

    private fun resolveRedditVideo(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val jsonUrl = url.trimEnd('/') + ".json"
            connection = (URL(jsonUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val array = org.json.JSONArray(response)
            val post = array.optJSONObject(0)
                ?.optJSONObject("data")
                ?.optJSONArray("children")
                ?.optJSONObject(0)
                ?.optJSONObject("data")
            val redditVideo = post?.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                ?: post?.optJSONObject("media")?.optJSONObject("reddit_video")
            redditVideo?.optString("fallback_url")?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            DiagnosticsLog.add(null, "REDDIT_RESOLVE_ERROR", "Reddit resolution failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Reddit Video", platform = Platform.REDDIT, sourceUrl = url)
}

/**
 * Twitch adapter - clips require OAuth; offers official handoff only.
 */
class TwitchAdapter : PlatformAdapter {
    override val platform: Platform = Platform.TWITCH
    override val supportedHosts = listOf(
        "twitch.tv", "www.twitch.tv", "go.twitch.tv", "m.twitch.tv", "clips.twitch.tv"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        val metadata = VideoMetadata(
            title = "Twitch Video",
            platform = Platform.TWITCH,
            sourceUrl = url
        )
        return ResolveResult.Success(
            metadata,
            listOf(QualityOption(
                id = "twitch_official",
                label = "Twitch uygulamasında izle",
                url = url,
                mimeType = "text/plain",
                hasAudio = false,
                hasVideo = false
            ))
        )
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Twitch Video", platform = Platform.TWITCH, sourceUrl = url)
}

/**
 * Pinterest adapter - resolves public pin videos.
 */
class PinterestAdapter : PlatformAdapter {
    override val platform: Platform = Platform.PINTEREST
    override val supportedHosts = listOf(
        "pinterest.com", "www.pinterest.com", "pinterest.ca", "pin.it"
    )

    override fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return supportedHosts.any { lower.contains(it) }
    }

    override fun resolve(url: String): ResolveResult {
        return try {
            val pinId = extractPinId(url)
                ?: return ResolveResult.Error("Geçersiz Pinterest bağlantısı")
            val downloadUrl = resolvePinterestVideo(pinId)
                ?: return ResolveResult.Error("Pinterest video çözümlenemedi")
            val metadata = VideoMetadata(
                title = "Pinterest Video",
                platform = Platform.PINTEREST,
                sourceUrl = url
            )
            ResolveResult.Success(
                metadata,
                listOf(QualityOption(
                    id = "pinterest_default",
                    label = "Pinterest Video",
                    url = downloadUrl,
                    mimeType = "video/mp4"
                ))
            )
        } catch (e: Exception) {
            ResolveResult.Error("Pinterest çözümleme hatası: ${e.message}", cause = e)
        }
    }

    private fun extractPinId(url: String): String? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        return Regex("""/pin/(\d+)""").find(path)?.groupValues?.getOrNull(1)
    }

    private fun resolvePinterestVideo(pinId: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val apiUrl = "https://www.pinterest.com/oembed?url=https://pinterest.com/pin/$pinId"
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val html = json.optString("html", "")
            Regex("""https?://[^"']+\.mp4[^"']*""").find(html)?.value
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    override fun extractMetadata(url: String): VideoMetadata =
        VideoMetadata(title = "Pinterest Video", platform = Platform.PINTEREST, sourceUrl = url)
}
