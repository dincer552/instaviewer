package com.dincer552.instaviewer.platform.adapter

/**
 * Factory that creates a set of all available platform adapters.
 * New platforms can be added by adding an adapter implementation and registering it here.
 */
class PlatformDetector(private val adapters: List<PlatformAdapter>) {
    fun detect(url: String): PlatformAdapter {
        return adapters.firstOrNull { it.canHandle(url) }
            ?: adapters.firstOrNull { it.platform == Platform.DIRECT_MEDIA }
            ?: throw IllegalStateException("No adapter registered for URL: $url")
    }
}

object PlatformRegistry {
    fun getAllAdapters(): List<PlatformAdapter> {
        return listOf(
            YouTubeAdapter(),
            InstagramAdapter(),
            TikTokAdapter(),
            FacebookAdapter(),
            XTwitterAdapter(),
            VimeoAdapter(),
            DailymotionAdapter(),
            RedditAdapter(),
            TwitchAdapter(),
            PinterestAdapter(),
            DirectMediaAdapter()
        )
    }
}
