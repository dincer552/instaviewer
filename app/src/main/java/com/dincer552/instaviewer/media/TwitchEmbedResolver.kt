package com.dincer552.instaviewer.media

import com.dincer552.instaviewer.util.LinkValidator
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Builds official Twitch iframe URLs for channels, VODs and clips. */
object TwitchEmbedResolver {
    fun buildEmbedUrl(contentUrl: String, parentDomain: String = "localhost"): String? {
        val normalized = LinkValidator.normalizeUrl(contentUrl) ?: return null
        if (LinkValidator.detectPlatform(normalized) != "Twitch") return null
        if (!parentDomain.matches(Regex("[A-Za-z0-9.-]+"))) return null

        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host.orEmpty().lowercase()
        val segments = uri.path.split('/').filter { it.isNotBlank() }
        val parent = URLEncoder.encode(parentDomain, StandardCharsets.UTF_8.name())

        val clipSlug = when {
            host == "clips.twitch.tv" -> segments.firstOrNull()
            segments.size >= 3 && segments[1].equals("clip", ignoreCase = true) -> segments[2]
            else -> null
        }
        if (!clipSlug.isNullOrBlank()) {
            val clip = URLEncoder.encode(clipSlug, StandardCharsets.UTF_8.name())
            return "https://clips.twitch.tv/embed?clip=$clip&parent=$parent&autoplay=false&muted=true"
        }

        if (segments.size >= 2 && segments[0].equals("videos", ignoreCase = true)) {
            val id = segments[1].takeIf { it.matches(Regex("[0-9]+")) } ?: return null
            return "https://player.twitch.tv/?video=v$id&parent=$parent&autoplay=false&muted=true"
        }

        val reserved = setOf("directory", "downloads", "settings", "subscriptions", "search", "videos", "collections")
        val channel = segments.singleOrNull()?.takeIf {
            it !in reserved && it.matches(Regex("[A-Za-z0-9_]{1,25}"))
        } ?: return null
        val encodedChannel = URLEncoder.encode(channel, StandardCharsets.UTF_8.name())
        return "https://player.twitch.tv/?channel=$encodedChannel&parent=$parent&autoplay=false&muted=true"
    }
}
