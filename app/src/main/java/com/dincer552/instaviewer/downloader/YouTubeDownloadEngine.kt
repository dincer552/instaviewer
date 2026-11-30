package com.dincer552.instaviewer.downloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App-facing yt-dlp bridge. The native Python/yt-dlp/QuickJS runtime and FFmpeg
 * are initialized once by the upstream GPL-3.0 Android wrapper.
 */
object YouTubeDownloadEngine {
    data class Choice(val label: String, val formatSelector: String, val audioOnly: Boolean = false)
    data class VideoOptions(val title: String, val uploader: String?, val durationSeconds: Long, val choices: List<Choice>)

    @Volatile private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        YoutubeDL.getInstance().init(appContext)
        FFmpeg.getInstance().init(appContext)
        initialized = true
    }

    suspend fun inspect(context: Context, url: String): VideoOptions = withContext(Dispatchers.IO) {
        initialize(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
        }
        val info = YoutubeDL.getInstance().getInfo(request)
        val heights = info.formats.orEmpty()
            .filter { it.height > 0 && !it.vcodec.equals("none", ignoreCase = true) }
            .map { it.height }
            .distinct()
            .sortedDescending()
            .take(8)

        val choices = mutableListOf(Choice("En iyi kalite", "bestvideo*+bestaudio/best"))
        heights.forEach { height ->
            choices.add(Choice("$height p", "bestvideo[height<=$height]+bestaudio/best[height<=$height]/best[height<=$height]/best"))
        }
        choices.add(Choice("Sadece ses · MP3", "bestaudio/best", audioOnly = true))

        VideoOptions(
            title = info.title?.takeIf { it.isNotBlank() } ?: "YouTube video",
            uploader = info.uploader?.takeIf { it.isNotBlank() },
            durationSeconds = info.duration.toLong(),
            choices = choices.distinctBy { it.label }
        )
    }

    fun buildRequest(url: String, choice: Choice, outputDirectory: String): YoutubeDLRequest =
        YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-warnings")
            addOption("--print", "after_move:filepath")
            addOption("-P", outputDirectory)
            addOption("-o", "%(title).180B [%(id)s].%(ext)s")
            addOption("-f", choice.formatSelector)
            if (choice.audioOnly) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "0")
            } else {
                addOption("--merge-output-format", "mp4")
            }
        }
}