package com.dincer552.instaviewer.media

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformMetadataResolverTest {
    @Test fun youtubeUsesOfficialOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://youtu.be/aqz-KE-bpKQ?si=share")
        assertTrue(request!!.startsWith("https://www.youtube.com/oembed?url="))
        assertTrue(request.contains("format=json"))
    }

    @Test fun tiktokUsesOfficialOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://www.tiktok.com/@user/video/123")
        assertTrue(request!!.startsWith("https://www.tiktok.com/oembed?url="))
    }

    @Test fun vimeoUsesOfficialOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://vimeo.com/123456")
        assertTrue(request!!.startsWith("https://vimeo.com/api/oembed.json?url="))
    }

    @Test fun redditUsesOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://www.reddit.com/r/android/comments/abc/post/")
        assertTrue(request!!.startsWith("https://www.reddit.com/oembed?url="))
    }

    @Test fun facebookUsesMetaOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://www.facebook.com/watch/?v=123")
        assertTrue(request!!.startsWith("https://graph.facebook.com/v27.0/oembed_video?url="))
    }

    @Test fun threadsUsesMetaOEmbedEndpoint() {
        val request = PlatformMetadataResolver.buildRequestUrl("https://www.threads.net/@user/post/abc")
        assertTrue(request!!.startsWith("https://graph.facebook.com/v27.0/threads_oembed?url="))
    }

    @Test fun unsupportedEndpointIsNotGuessed() {
        assertNull(PlatformMetadataResolver.buildRequestUrl("https://www.twitch.tv/videos/123"))
        assertNull(PlatformMetadataResolver.buildRequestUrl("https://www.dailymotion.com/video/x123"))
        assertNull(PlatformMetadataResolver.buildRequestUrl("https://www.pinterest.com/pin/123/"))
    }

    @Test fun directMediaDoesNotUseOEmbed() {
        assertNull(PlatformMetadataResolver.buildRequestUrl("https://cdn.example.com/video.mp4"))
    }

    @Test fun invalidUrlDoesNotProduceRequest() {
        assertNull(PlatformMetadataResolver.buildRequestUrl("file:///tmp/video.mp4"))
    }


}
