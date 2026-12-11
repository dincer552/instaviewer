package com.dincer552.instaviewer.downloader

import android.content.Context
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * YTDLnis-based YouTube download engine for InstaViewer.
 *
 * Mirrors the YTDLnis architecture (yt-dlp + Python + FFmpeg runtime,
 * format extraction, update mechanism) while using the same
 * youtubedl-android:0.18.1 / ffmpeg:0.18.1 dependency already declared
 * by InstaViewer's build.gradle.kts.
 */
object YtDlnisEngine {
    data class Choice(
        val label: String,
        val formatSelector: String,
        val audioOnly: Boolean = false,
        /** Approximate size in bytes; -1 when the source does not report one. */
        val approxSizeBytes: Long = -1L,
        /** True when approxSizeBytes is a bitrate-based estimate, not reported. */
        val sizeIsEstimate: Boolean = false,
        /** Short description like "1080p60 · mp4". */
        val details: String = ""
    )
    data class VideoOptions(val title: String, val uploader: String?, val durationSeconds: Long, val choices: List<Choice>)

    @Volatile private var initialized = false
    private val updateMutex = Mutex()
    private const val PREFS_NAME = "instaviewer_ytdlnis"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
    private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        YoutubeDL.getInstance().init(appContext)
        FFmpeg.getInstance().init(appContext)

        // FFmpeg 0.18.1 may load bundled libraries such as librubberband.so
        // that depend on libc++_shared.so. Make the NDK runtime available in
        // FFmpeg's extracted usr/lib directory, which the wrapper adds to
        // LD_LIBRARY_PATH for every yt-dlp process.
        val packagedLibcxx = File(appContext.applicationInfo.nativeLibraryDir, "libc++_shared.so")
        if (!packagedLibcxx.isFile) {
            throw IllegalStateException("ARM64 libc++_shared.so is missing from the APK")
        }
        val ffmpegRuntimeDir = File(appContext.noBackupFilesDir, "${YoutubeDL.baseName}/packages/ffmpeg/usr/lib")
        if (!ffmpegRuntimeDir.exists() && !ffmpegRuntimeDir.mkdirs()) {
            throw IllegalStateException("FFmpeg runtime directory could not be created")
        }
        val ffmpegLibcxx = File(ffmpegRuntimeDir, "libc++_shared.so")
        if (!ffmpegLibcxx.isFile || ffmpegLibcxx.length() != packagedLibcxx.length()) {
            packagedLibcxx.copyTo(ffmpegLibcxx, overwrite = true)
        }
        DiagnosticsLog.add(appContext, "YTDLNIS_FFMPEG_CXX_RUNTIME",
            "bundled=true; bytes=${ffmpegLibcxx.length()}")

        initialized = true
        DiagnosticsLog.add(appContext, "YTDLNIS_RUNTIME_INITIALIZED",
            "yt-dlp Android runtime and FFmpeg initialized; version=${YoutubeDL.getInstance().versionName(appContext)}")
    }

    /**
     * Check the stable yt-dlp channel once per day. A failed update is logged but
     * does not disable a still-usable bundled runtime or block a public download.
     */
    suspend fun ensureUpToDate(context: Context) {
        val appContext = context.applicationContext
        initialize(appContext)
        updateMutex.withLock {
            val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val lastCheck = preferences.getLong(KEY_LAST_UPDATE_CHECK, 0L)
            if (now - lastCheck < UPDATE_CHECK_INTERVAL_MS) return@withLock

            try {
                val status = withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
                }
                preferences.edit().putLong(KEY_LAST_UPDATE_CHECK, now).apply()
                DiagnosticsLog.add(appContext, "YTDLNIS_YTDLP_UPDATE_CHECK",
                    "status=$status; version=${YoutubeDL.getInstance().versionName(appContext)}")
            } catch (error: Exception) {
                preferences.edit().putLong(KEY_LAST_UPDATE_CHECK, now - UPDATE_CHECK_INTERVAL_MS + 60L * 60L * 1000L).apply()
                DiagnosticsLog.add(appContext, "YTDLNIS_YTDLP_UPDATE_FAILED",
                    "Keeping bundled yt-dlp; ${error.javaClass.simpleName}: ${error.message}", error)
            }
        }
    }

    suspend fun updateNow(context: Context): String = updateMutex.withLock {
        val appContext = context.applicationContext
        initialize(appContext)
        val status = withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
        }
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
        val version = YoutubeDL.getInstance().versionName(appContext) ?: "bilinmiyor"
        DiagnosticsLog.add(appContext, "YTDLNIS_YTDLP_MANUAL_UPDATE",
            "status=$status; version=$version")
        "yt-dlp $version · $status"
    }

    suspend fun inspect(context: Context, url: String): VideoOptions = withContext(Dispatchers.IO) {
        initialize(context)
        ensureUpToDate(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--no-call-home")
            addOption("--remote-components", "ejs:github")
        }
        val info = YoutubeDL.getInstance().getInfo(request)
        val durationSeconds = info.duration.takeIf { it > 0 }?.toLong() ?: 0L
        val rawFormats = info.formats.orEmpty().map { format ->
            FormatRepository.RawFormat(
                height = format.height,
                fps = format.fps,
                vcodec = format.vcodec.orEmpty(),
                acodec = format.acodec.orEmpty(),
                ext = format.ext.orEmpty(),
                filesizeBytes = format.fileSize.takeIf { it > 0 } ?: -1L,
                filesizeApproxBytes = format.fileSizeApproximate.takeIf { it > 0 } ?: -1L,
                totalBitrateKbps = format.tbr.takeIf { it > 0 } ?: -1,
                audioBitrateKbps = format.abr.takeIf { it > 0 } ?: -1
            )
        }
        val choices = FormatRepository.buildChoices(rawFormats, durationSeconds).map { option ->
            Choice(
                label = option.label,
                formatSelector = option.formatSelector,
                audioOnly = option.audioOnly,
                approxSizeBytes = option.approxSizeBytes,
                sizeIsEstimate = option.sizeIsEstimate,
                details = option.details
            )
        }.ifEmpty {
            // Defensive fallback: keep the legacy height-only list when the
            // normalized parse yields nothing (e.g. unexpected extractor data).
            val heights = info.formats.orEmpty()
                .filter { it.height > 0 && !it.vcodec.equals("none", ignoreCase = true) }
                .map { it.height }
                .distinct()
                .sortedDescending()
                .take(8)
            val fallback = mutableListOf(Choice("En iyi kalite", "bestvideo+bestaudio/best"))
            heights.forEach { height ->
                fallback.add(Choice("$height p", "bestvideo[height<=$height]+bestaudio/best[height<=$height]/best[height<=$height]/best"))
            }
            fallback.add(Choice("Sadece ses · MP3", "bestaudio/best", audioOnly = true))
            fallback
        }

        VideoOptions(
            title = info.title?.takeIf { it.isNotBlank() } ?: "YouTube video",
            uploader = info.uploader?.takeIf { it.isNotBlank() },
            durationSeconds = durationSeconds,
            choices = choices.distinctBy { it.label }
        )
    }

    fun buildRequest(url: String, choice: Choice, outputDirectory: String): YoutubeDLRequest =
        YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-warnings")
            addOption("--no-call-home")
            addOption("--remote-components", "ejs:github")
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
