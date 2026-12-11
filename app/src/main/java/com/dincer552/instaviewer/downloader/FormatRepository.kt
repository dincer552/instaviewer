package com.dincer552.instaviewer.downloader

import java.util.Locale

/**
 * Normalizes raw yt-dlp format data into user-facing download choices.
 *
 * Pure Kotlin (no Android dependencies) so format parsing, size estimation and
 * labelling can be unit tested on the JVM. The Android-side mapping from
 * youtubedl-android's VideoFormat lives in [YtDlnisEngine.inspect].
 *
 * Design rules (docs/IMPLEMENTATION_PLAN.md):
 *  - Only resolutions that actually exist in the source are offered.
 *  - Sizes come from yt-dlp `filesize` / `filesize_approx`; when neither is
 *    present the size is estimated from bitrate x duration and clearly marked
 *    as an estimate. When nothing is available the size is unknown.
 *  - "Best" is built only from real source formats.
 *  - MP3 is offered only when the source actually has audio streams.
 */
object FormatRepository {

    /** Maximum number of per-resolution choices offered besides "best" and MP3. */
    private const val MAX_RESOLUTION_CHOICES = 8

    /** Neutral representation of one yt-dlp format entry. */
    data class RawFormat(
        val height: Int = 0,
        val fps: Int = 0,
        val vcodec: String = "",
        val acodec: String = "",
        val ext: String = "",
        val filesizeBytes: Long = -1L,
        val filesizeApproxBytes: Long = -1L,
        val totalBitrateKbps: Int = -1,
        val audioBitrateKbps: Int = -1
    ) {
        val hasVideo: Boolean get() = vcodec.isNotBlank() && !vcodec.equals("none", ignoreCase = true)
        val hasAudio: Boolean get() = acodec.isNotBlank() && !acodec.equals("none", ignoreCase = true)
    }

    /** One normalized, user-facing quality choice. */
    data class FormatChoice(
        val label: String,
        val formatSelector: String,
        val audioOnly: Boolean,
        /** Approximate (or exact) size in bytes; -1 when unknown. */
        val approxSizeBytes: Long,
        /** True when the size is estimated (bitrate x duration), not reported. */
        val sizeIsEstimate: Boolean,
        /** Short human-readable description, e.g. "1080p60 · mp4". */
        val details: String
    )

    /**
     * Builds the ordered choice list: Best, one per available resolution
     * (highest first), then MP3 when the source has audio.
     */
    fun buildChoices(formats: List<RawFormat>, durationSeconds: Long): List<FormatChoice> {
        if (formats.isEmpty()) return emptyList()
        val videoFormats = formats.filter { it.hasVideo }
        val audioFormats = formats.filter { it.hasAudio }
        if (videoFormats.isEmpty() && audioFormats.isEmpty()) return emptyList()

        val choices = mutableListOf<FormatChoice>()

        if (videoFormats.isNotEmpty()) {
            val bestVideo = videoFormats.maxByOrNull { rank(it) }
            val bestAudio = audioFormats.maxByOrNull { effectiveBitrate(it) }
            if (bestVideo != null) {
                val pairAudio = if (bestVideo.hasAudio) null else bestAudio
                val (size, isEstimate) = combinedSize(bestVideo, pairAudio, durationSeconds)
                choices += FormatChoice(
                    label = "En iyi kalite",
                    formatSelector = "bestvideo+bestaudio/best",
                    audioOnly = false,
                    approxSizeBytes = size,
                    sizeIsEstimate = isEstimate,
                    details = describe(bestVideo)
                )
            }
            videoFormats.map { it.height }
                .filter { it > 0 }
                .distinct()
                .sortedDescending()
                .take(MAX_RESOLUTION_CHOICES)
                .forEach { height ->
                    val candidate = videoFormats.filter { it.height == height }.maxByOrNull { rank(it) }
                        ?: return@forEach
                    // A progressive format already embeds audio; pairing it with
                    // an audio stream again would double-count its size.
                    val pairAudio = if (candidate.hasAudio) null else bestAudio
                    val (size, isEstimate) = combinedSize(candidate, pairAudio, durationSeconds)
                    choices += FormatChoice(
                        label = "$height p",
                        formatSelector = "bestvideo[height<=$height]+bestaudio/best[height<=$height]/best",
                        audioOnly = false,
                        approxSizeBytes = size,
                        sizeIsEstimate = isEstimate,
                        details = describe(candidate)
                    )
                }
        }

        if (audioFormats.isNotEmpty()) {
            val bestAudio = audioFormats.maxByOrNull { effectiveBitrate(it) }
            val (size, isEstimate) = bestAudio?.let { sizeOf(it, durationSeconds) } ?: (-1L to true)
            choices += FormatChoice(
                label = "Sadece ses · MP3",
                formatSelector = "bestaudio/best",
                audioOnly = true,
                approxSizeBytes = size,
                sizeIsEstimate = isEstimate,
                details = bestAudio?.let { "Ses · ${it.ext.ifBlank { "mp3" }}" } ?: "Ses"
            )
        }

        return choices.distinctBy { it.label }
    }

    /**
     * Size in bytes for a single format. Exact when yt-dlp reported `filesize`,
     * approximate when only `filesize_approx` exists, otherwise estimated from
     * bitrate x duration; -1 when nothing is known.
     */
    fun estimateSizeBytes(format: RawFormat, durationSeconds: Long): Long {
        format.filesizeBytes.takeIf { it > 0 }?.let { return it }
        format.filesizeApproxBytes.takeIf { it > 0 }?.let { return it }
        val kbps = effectiveBitrate(format)
        if (kbps > 0 && durationSeconds > 0) {
            return kbps.toLong() * 1000L / 8L * durationSeconds
        }
        return -1L
    }

    /** True when the size comes from yt-dlp's exact `filesize` field. */
    fun hasExactSize(format: RawFormat): Boolean = format.filesizeBytes > 0

    /**
     * Combined size of a video+audio pair. Returns the size and whether it is
     * an estimate rather than a yt-dlp reported size.
     */
    fun combinedSize(video: RawFormat?, audio: RawFormat?, durationSeconds: Long): Pair<Long, Boolean> {
        if (video == null && audio == null) return -1L to true
        val videoBytes = video?.let { estimateSizeBytes(it, durationSeconds) } ?: -1L
        val audioBytes = audio?.let { estimateSizeBytes(it, durationSeconds) } ?: -1L
        val total = when {
            videoBytes > 0 && audioBytes > 0 -> videoBytes + audioBytes
            videoBytes > 0 -> videoBytes
            else -> audioBytes
        }
        val videoExact = video != null && hasExactSize(video)
        val audioExact = audio == null || hasExactSize(audio)
        return total to !(videoExact && audioExact)
    }

    private fun sizeOf(format: RawFormat, durationSeconds: Long): Pair<Long, Boolean> =
        estimateSizeBytes(format, durationSeconds) to !hasExactSize(format)

    /** Human readable byte size: "1.42 GB", "45 MB", "820 KB" or "boyut bilinmiyor". */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "boyut bilinmiyor"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1024.0 -> String.format(Locale.US, "%.2f GB", mb / 1024.0)
            mb >= 10.0 -> String.format(Locale.US, "%.0f MB", mb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb)
        }
    }

    private fun describe(video: RawFormat): String = buildString {
        if (video.height > 0) append("${video.height}p")
        if (video.fps > 0 && video.fps != 30) append(video.fps)
        if (video.ext.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(video.ext)
        }
    }.ifBlank { "Video" }

    private fun effectiveBitrate(format: RawFormat): Int =
        if (format.totalBitrateKbps > 0) format.totalBitrateKbps
        else if (format.audioBitrateKbps > 0) format.audioBitrateKbps
        else -1

    private fun rank(format: RawFormat): Long =
        format.height.toLong() * 100_000L + format.fps * 100L + effectiveBitrate(format).coerceAtLeast(0)
}
