package com.dincer552.instaviewer.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwitchEmbedResolverTest {
    @Test fun resolvesVodToOfficialPlayer() {
        val result = TwitchEmbedResolver.buildEmbedUrl("https://www.twitch.tv/videos/123456")
        assertTrue(result!!.startsWith("https://player.twitch.tv/?video=v123456"))
        assertTrue(result.contains("parent=localhost"))
    }

    @Test fun resolvesChannelToOfficialPlayer() {
        val result = TwitchEmbedResolver.buildEmbedUrl("https://www.twitch.tv/twitchdev")
        assertTrue(result!!.contains("channel=twitchdev"))
    }

    @Test fun resolvesClipHostToOfficialClipsEmbed() {
        val result = TwitchEmbedResolver.buildEmbedUrl("https://clips.twitch.tv/ExampleClip")
        assertTrue(result!!.startsWith("https://clips.twitch.tv/embed?clip=ExampleClip"))
    }

    @Test fun resolvesChannelClipUrl() {
        val result = TwitchEmbedResolver.buildEmbedUrl("https://www.twitch.tv/channelname/clip/ExampleClip")
        assertTrue(result!!.contains("clip=ExampleClip"))
    }

    @Test fun rejectsUnsupportedTwitchRoute() {
        assertNull(TwitchEmbedResolver.buildEmbedUrl("https://www.twitch.tv/directory"))
    }

    @Test fun rejectsNonTwitchUrl() {
        assertNull(TwitchEmbedResolver.buildEmbedUrl("https://www.youtube.com/watch?v=aqz-KE-bpKQ"))
    }

    @Test fun rejectsUnsafeParentDomain() {
        assertNull(TwitchEmbedResolver.buildEmbedUrl("https://www.twitch.tv/twitchdev", "localhost&x=1"))
    }
}
