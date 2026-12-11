package com.dincer552.instaviewer.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadErrorsTest {

    @Test
    fun `http 403 classified as forbidden and not retryable`() {
        val category = DownloadErrors.classify("ERROR: unable to download video data: HTTP Error 403: Forbidden")
        assertEquals(DownloadErrorCategory.HTTP_FORBIDDEN, category)
        assertFalse(category.retryable)
        assertTrue(category.userMessage.isNotBlank())
    }

    @Test
    fun `private video classified as forbidden`() {
        assertEquals(
            DownloadErrorCategory.HTTP_FORBIDDEN,
            DownloadErrors.classify("ERROR: This video is private. Sign in to confirm your age")
        )
    }

    @Test
    fun `http 404 classified as not found`() {
        assertEquals(
            DownloadErrorCategory.HTTP_NOT_FOUND,
            DownloadErrors.classify("ERROR: [youtube] abc: Video unavailable: HTTP Error 404: Not Found")
        )
    }

    @Test
    fun `rate limit classified as retryable`() {
        val category = DownloadErrors.classify("HTTP Error 429: Too Many Requests")
        assertEquals(DownloadErrorCategory.RATE_LIMITED, category)
        assertTrue(category.retryable)
    }

    @Test
    fun `server errors classified as retryable`() {
        assertEquals(
            DownloadErrorCategory.HTTP_SERVER,
            DownloadErrors.classify("ERROR: unable to download: HTTP Error 503: Service Unavailable")
        )
        assertTrue(DownloadErrorCategory.HTTP_SERVER.retryable)
    }

    @Test
    fun `network problems classified as retryable`() {
        val networkInputs = listOf(
            "ERROR: Unable to download webpage: Connection reset by peer",
            "urlopen error timed out",
            "Temporary failure in name resolution",
            "Network is unreachable"
        )
        networkInputs.forEach { input ->
            assertEquals("input=$input", DownloadErrorCategory.NETWORK, DownloadErrors.classify(input))
        }
        assertTrue(DownloadErrorCategory.NETWORK.retryable)
    }

    @Test
    fun `ffmpeg failures classified separately`() {
        val category = DownloadErrors.classify("ERROR: Postprocessing: ffmpeg conversion failed: Invalid data found")
        assertEquals(DownloadErrorCategory.FFMPEG, category)
        assertTrue(category.retryable)
    }

    @Test
    fun `storage problems classified`() {
        assertEquals(
            DownloadErrorCategory.STORAGE,
            DownloadErrors.classify("OSError: [Errno 28] No space left on device")
        )
        assertFalse(DownloadErrorCategory.STORAGE.retryable)
    }

    @Test
    fun `unsupported url classified as ytdlp error`() {
        assertEquals(
            DownloadErrorCategory.YTDLP,
            DownloadErrors.classify("ERROR: Unsupported URL: https://example.invalid/x")
        )
    }

    @Test
    fun `unknown errors fall back to unknown category`() {
        assertEquals(DownloadErrorCategory.UNKNOWN, DownloadErrors.classify("something totally unexpected"))
        assertEquals(DownloadErrorCategory.UNKNOWN, DownloadErrors.classify(""))
        assertTrue(DownloadErrorCategory.UNKNOWN.retryable)
    }

    @Test
    fun `classification is case insensitive`() {
        assertEquals(
            DownloadErrorCategory.HTTP_FORBIDDEN,
            DownloadErrors.classify("HTTP ERROR 403: FORBIDDEN")
        )
    }

    @Test
    fun `byCode lookup works`() {
        assertEquals(DownloadErrorCategory.HTTP_FORBIDDEN, DownloadErrorCategory.byCode("HTTP_403"))
        assertEquals(null, DownloadErrorCategory.byCode("NOT_A_CODE"))
        assertEquals(null, DownloadErrorCategory.byCode(null))
    }
}
