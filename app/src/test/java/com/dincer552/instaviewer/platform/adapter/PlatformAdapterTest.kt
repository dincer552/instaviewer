package com.dincer552.instaviewer.platform.adapter

import org.junit.Assert.*
import org.junit.Test

class PlatformAdapterTest {

    @Test
    fun directMediaMp4Detected() {
        val adapter = DirectMediaAdapter()
        assertTrue(adapter.canHandle("https://example.com/video.mp4"))
        assertTrue(adapter.canHandle("https://cdn.example.com/clip.webm"))
        assertTrue(adapter.canHandle("https://stream.example.com/live.m3u8"))
        assertTrue(adapter.canHandle("https://example.com/video.mov"))
        assertTrue(adapter.canHandle("https://example.com/video.m4v"))
    }

    @Test
    fun directMediaNonVideoRejected() {
        val adapter = DirectMediaAdapter()
        assertFalse(adapter.canHandle("https://example.com/page.html"))
        assertFalse(adapter.canHandle("https://example.com/image.jpg"))
        assertFalse(adapter.canHandle("https://example.com/audio.mp3"))
    }

    @Test
    fun directMediaResolution() {
        val adapter = DirectMediaAdapter()
        val result = adapter.resolve("https://cdn.example.com/video.mp4")
        assertTrue(result is ResolveResult.Success)
        val success = result as ResolveResult.Success
        assertEquals(1, success.qualities.size)
        assertEquals("video/mp4", success.qualities[0].mimeType)
        assertEquals(Platform.DIRECT_MEDIA, success.metadata.platform)
    }

    @Test
    fun directMediaWithQueryString() {
        val adapter = DirectMediaAdapter()
        assertTrue(adapter.canHandle("https://cdn.example.com/video.mp4?token=abc"))
        val result = adapter.resolve("https://cdn.example.com/video.mp4?token=abc")
        assertTrue(result is ResolveResult.Success)
    }

    @Test
    fun invalidUrlReturnsError() {
        val adapter = DirectMediaAdapter()
        val result = adapter.resolve("not-a-valid-url")
        assertTrue(result is ResolveResult.Error)
    }

    @Test
    fun youtubeAdapterDetects() {
        val adapter = YouTubeAdapter()
        assertTrue(adapter.canHandle("https://www.youtube.com/watch?v=abc123"))
        assertTrue(adapter.canHandle("https://youtu.be/abc123"))
        assertTrue(adapter.canHandle("https://www.youtube.com/shorts/abc123"))
        assertFalse(adapter.canHandle("https://example.com/video.mp4"))
    }

    @Test
    fun youtubeAdapterRoutesDownloadsToYtDlpInsteadOfFakeOfficialLink() {
        val result = YouTubeAdapter().resolve("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(result is ResolveResult.Success)
        val quality = (result as ResolveResult.Success).qualities.single()
        assertEquals("youtube_ytdlp", quality.id)
        assertFalse(quality.isExternalAction)
        assertEquals("application/x-youtube-dl", quality.mimeType)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", quality.url)
    }

    @Test
    fun youtubeVideoIdExtraction() {
        val adapter = YouTubeAdapter()
        assertEquals("dQw4w9WgXcQ", adapter.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun youtubeShortsVideoId() {
        val adapter = YouTubeAdapter()
        assertEquals("dQw4w9WgXcQ", adapter.extractVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
    }

    @Test
    fun youtubeShortLink() {
        val adapter = YouTubeAdapter()
        assertEquals("dQw4w9WgXcQ", adapter.extractVideoId("https://youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun instagramAdapterDetects() {
        val adapter = InstagramAdapter()
        assertTrue(adapter.canHandle("https://www.instagram.com/reel/abc123/"))
        assertTrue(adapter.canHandle("https://www.instagram.com/p/abc123/"))
        assertTrue(adapter.canHandle("https://www.instagram.com/tv/abc123/"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun instagramMetadataFallbackIsAvailableOffline() {
        val adapter = InstagramAdapter()
        val metadata = adapter.extractMetadata("https://www.instagram.com/reel/abc123/")
        assertEquals(Platform.INSTAGRAM, metadata.platform)
        assertEquals("https://www.instagram.com/reel/abc123/", metadata.sourceUrl)
    }

    @Test
    fun tiktokAdapterDetects() {
        val adapter = TikTokAdapter()
        assertTrue(adapter.canHandle("https://www.tiktok.com/@user/video/123"))
        assertTrue(adapter.canHandle("https://vm.tiktok.com/xyz/"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun facebookAdapterDetects() {
        val adapter = FacebookAdapter()
        assertTrue(adapter.canHandle("https://www.facebook.com/watch/?v=123"))
        assertTrue(adapter.canHandle("https://www.facebook.com/video/123"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun xTwitterAdapterDetects() {
        val adapter = XTwitterAdapter()
        assertTrue(adapter.canHandle("https://x.com/user/status/123"))
        assertTrue(adapter.canHandle("https://twitter.com/user/status/123"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun vimeoAdapterDetects() {
        val adapter = VimeoAdapter()
        assertTrue(adapter.canHandle("https://vimeo.com/123456789"))
        assertTrue(adapter.canHandle("https://player.vimeo.com/video/123456789"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun dailymotionAdapterDetects() {
        val adapter = DailymotionAdapter()
        assertTrue(adapter.canHandle("https://www.dailymotion.com/video/x12345"))
        assertTrue(adapter.canHandle("https://dai.ly/x12345"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun redditAdapterDetects() {
        val adapter = RedditAdapter()
        assertTrue(adapter.canHandle("https://www.reddit.com/r/android/comments/abc/"))
        assertTrue(adapter.canHandle("https://old.reddit.com/r/videos/comments/abc/"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun twitchAdapterDetects() {
        val adapter = TwitchAdapter()
        assertTrue(adapter.canHandle("https://www.twitch.tv/channel/clip/abc"))
        assertTrue(adapter.canHandle("https://clips.twitch.tv/abc"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun pinterestAdapterDetects() {
        val adapter = PinterestAdapter()
        assertTrue(adapter.canHandle("https://www.pinterest.com/pin/123456789/"))
        assertTrue(adapter.canHandle("https://pin.it/abc"))
        assertFalse(adapter.canHandle("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun unsupportedUrlDetection() {
        val detector = PlatformDetector(PlatformRegistry.getAllAdapters())
        val adapter = detector.detect("https://example.com/random/page")
        // Should fall back to DirectMediaAdapter or UNKNOWN
        assertTrue(adapter is DirectMediaAdapter || adapter.platform == Platform.UNKNOWN)
    }

    @Test
    fun registryHasAllAdapters() {
        val adapters = PlatformRegistry.getAllAdapters()
        assertTrue(adapters.size >= 10)
        val platforms = adapters.map { it.platform }.toSet()
        assertTrue(platforms.contains(Platform.YOUTUBE))
        assertTrue(platforms.contains(Platform.INSTAGRAM))
        assertTrue(platforms.contains(Platform.TIKTOK))
        assertTrue(platforms.contains(Platform.DIRECT_MEDIA))
    }

    @Test
    fun adapterPlatformUniqueness() {
        val adapters = PlatformRegistry.getAllAdapters()
        val platforms = adapters.map { it.platform }
        // Note: YOUTUBE may have two adapters (YouTubeAdapter and InvidiousAdapter) but only YouTubeAdapter is registered
        val duplicates = platforms.groupingBy { it }.eachCount().filter { it.value > 1 }
        assertTrue(duplicates.isEmpty())
    }
}