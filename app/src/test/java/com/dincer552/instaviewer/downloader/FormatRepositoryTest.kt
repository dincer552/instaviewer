package com.dincer552.instaviewer.downloader

import com.dincer552.instaviewer.downloader.FormatRepository.RawFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatRepositoryTest {

    private fun video(
        height: Int,
        fps: Int = 30,
        ext: String = "mp4",
        filesize: Long = -1L,
        filesizeApprox: Long = -1L,
        tbr: Int = -1
    ) = RawFormat(
        height = height,
        fps = fps,
        vcodec = "avc1.640028",
        acodec = "none",
        ext = ext,
        filesizeBytes = filesize,
        filesizeApproxBytes = filesizeApprox,
        totalBitrateKbps = tbr
    )

    private fun audio(ext: String = "m4a", abr: Int = 128, filesize: Long = -1L) = RawFormat(
        vcodec = "none",
        acodec = "mp4a.40.2",
        ext = ext,
        filesizeBytes = filesize,
        audioBitrateKbps = abr
    )

    @Test
    fun `buildChoices returns best, per-height and mp3 options`() {
        val formats = listOf(video(1080, tbr = 4000), video(720, tbr = 2000), video(480), audio())
        val choices = FormatRepository.buildChoices(formats, durationSeconds = 600)

        assertEquals("En iyi kalite", choices.first().label)
        assertTrue(choices.any { it.label == "1080 p" })
        assertTrue(choices.any { it.label == "720 p" })
        assertTrue(choices.any { it.label == "480 p" })
        assertEquals("Sadece ses · MP3", choices.last().label)
    }

    @Test
    fun `resolutions offered only when present in source`() {
        val formats = listOf(video(720), audio())
        val choices = FormatRepository.buildChoices(formats, 100)

        assertTrue(choices.none { it.label == "1080 p" })
        assertTrue(choices.none { it.label == "4320 p" })
    }

    @Test
    fun `resolution list is sorted descending`() {
        val formats = listOf(video(480), video(1080), video(720), audio())
        val heights = FormatRepository.buildChoices(formats, 60)
            .filter { it.label.endsWith("p") }
            .map { it.label.removeSuffix(" p").toInt() }

        assertEquals(listOf(1080, 720, 480), heights)
    }

    @Test
    fun `exact filesize is used without estimate flag`() {
        val format = video(1080, filesize = 10L * 1024 * 1024)
        val (size, isEstimate) = FormatRepository.combinedSize(format, null, 600)

        assertEquals(10L * 1024 * 1024, size)
        assertFalse(isEstimate)
    }

    @Test
    fun `filesize_approx used as fallback with estimate flag`() {
        val format = video(1080, filesizeApprox = 8L * 1024 * 1024)
        val (size, isEstimate) = FormatRepository.combinedSize(format, null, 600)

        assertEquals(8L * 1024 * 1024, size)
        assertTrue(isEstimate)
    }

    @Test
    fun `bitrate estimate uses kbps times duration`() {
        val format = video(720, tbr = 2000)
        val (size, isEstimate) = FormatRepository.combinedSize(format, null, durationSeconds = 600)

        // 2000 kbps * 600 s / 8 = 150000000 bytes
        assertEquals(150_000_000L, size)
        assertTrue(isEstimate)
    }

    @Test
    fun `combined video plus audio sizes are summed`() {
        val v = video(720, filesize = 100L)
        val a = audio(filesize = 40L)
        val (size, isEstimate) = FormatRepository.combinedSize(v, a, 600)

        assertEquals(140L, size)
        assertFalse(isEstimate)
    }

    @Test
    fun `unknown size returns -1 and formats as unknown`() {
        val format = video(720, tbr = -1)
        val (size, _) = FormatRepository.combinedSize(format, null, durationSeconds = 0)

        assertEquals(-1L, size)
        assertEquals("boyut bilinmiyor", FormatRepository.formatSize(size))
    }

    @Test
    fun `formatSize renders human readable units`() {
        assertEquals("boyut bilinmiyor", FormatRepository.formatSize(0))
        assertEquals("820 KB", FormatRepository.formatSize(820L * 1024))
        assertEquals("45 MB", FormatRepository.formatSize(45L * 1024 * 1024))
        assertEquals("1.42 GB", FormatRepository.formatSize((1.42 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `mp3 option only offered when source has audio`() {
        val videoOnly = FormatRepository.buildChoices(listOf(video(720)), 100)
        assertTrue(videoOnly.none { it.audioOnly })

        val withAudio = FormatRepository.buildChoices(listOf(video(720), audio()), 100)
        assertTrue(withAudio.any { it.audioOnly })
    }

    @Test
    fun `empty or codec-less format lists yield no choices`() {
        assertTrue(FormatRepository.buildChoices(emptyList(), 100).isEmpty())
        assertTrue(FormatRepository.buildChoices(listOf(RawFormat(vcodec = "none", acodec = "none")), 100).isEmpty())
    }

    @Test
    fun `best selector is built only from real source formats`() {
        val formats = listOf(video(1080, tbr = 4000), audio(abr = 128))
        val best = FormatRepository.buildChoices(formats, 60).first()

        assertEquals("bestvideo+bestaudio/best", best.formatSelector)
        assertTrue(best.approxSizeBytes > 0 || best.approxSizeBytes == -1L)
    }

    @Test
    fun `audio only format is detected via codec`() {
        assertTrue(audio().hasAudio)
        assertFalse(audio().hasVideo)
        assertTrue(video(720).hasVideo)
        assertFalse(video(720).hasAudio)
    }

    @Test
    fun `best audio selection prefers highest bitrate`() {
        val choices = FormatRepository.buildChoices(
            listOf(video(720), audio(abr = 64), audio(abr = 256)),
            durationSeconds = 100
        )
        val mp3 = choices.first { it.audioOnly }
        // 256 kbps * 100 s / 8 = 3_200_000 bytes
        assertEquals(3_200_000L, mp3.approxSizeBytes)
    }

    @Test
    fun `progressive format with embedded audio handled`() {
        val progressive = RawFormat(
            height = 720, vcodec = "avc1", acodec = "mp4a", ext = "mp4",
            filesizeBytes = 5L * 1024 * 1024, totalBitrateKbps = 1500
        )
        val choices = FormatRepository.buildChoices(listOf(progressive), 60)
        val best = choices.first()

        assertEquals(5L * 1024 * 1024, best.approxSizeBytes)
        assertFalse(best.sizeIsEstimate)
    }

    @Test
    fun `hasExactSize requires reported filesize`() {
        assertTrue(FormatRepository.hasExactSize(video(720, filesize = 1L)))
        assertFalse(FormatRepository.hasExactSize(video(720)))
    }
}