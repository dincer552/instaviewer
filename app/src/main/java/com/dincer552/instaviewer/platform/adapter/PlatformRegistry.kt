package com.dincer552.instaviewer.platform.adapter

/**
 * Factory that creates a set of all available platform adapters.
 * New platforms can be added by adding an adapter implementation and registering it here.
 */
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
