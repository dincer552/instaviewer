package com.dincer552.instaviewer.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.io.File

class YouTubeDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val notificationId = id.hashCode()

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val selector = inputData.getString(KEY_FORMAT) ?: "bestvideo+bestaudio/best"
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val preferences = applicationContext.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val wifiOnly = preferences.getBoolean("wifi_only", false)

        DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_WORKER_START",
            "workId=$id; audioOnly=$audioOnly; format=$selector; wifiOnly=$wifiOnly; url=${DiagnosticsLog.safeUrl(url)}")

        return try {
            // Scoped storage blocks direct writes into public Downloads on Android 10+.
            // yt-dlp writes to a private staging directory; the completed file is then
            // published to MediaStore so it appears in Downloads/InstaViewer and in the app.
            val stagingRoot = applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: applicationContext.cacheDir
            val outputDirectory = File(stagingRoot, "youtube-$id")
            if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
                throw IllegalStateException("Geçici indirme klasörü oluşturulamadı")
            }

            YouTubeDownloadEngine.initialize(applicationContext)
            YouTubeDownloadEngine.ensureUpToDate(applicationContext)
            createNotificationChannel()
            setForeground(createForegroundInfo("YouTube indirmesi hazırlanıyor", 0))

            val choice = YouTubeDownloadEngine.Choice(if (audioOnly) "MP3" else "Video", selector, audioOnly)
            val request = YouTubeDownloadEngine.buildRequest(url, choice, outputDirectory.absolutePath)
            var lastPercent = -1
            val response = runInterruptible(Dispatchers.IO) {
                YoutubeDL.getInstance().execute(request, id.toString(), false) { progress, eta, line ->
                    val percent = progress.toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val detail = line?.take(150) ?: "İndiriliyor"
                        notificationManager.notify(notificationId, buildNotification("$detail · ETA ${eta}s", percent, true))
                        DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_PROGRESS",
                            "workId=$id; progress=$percent; etaSeconds=$eta; line=${detail.replace('\n', ' ')}")
                    }
                }
            }

            if (response.exitCode != 0) {
                throw IllegalStateException((response.err.ifBlank { response.out }).takeLast(1200).ifBlank { "yt-dlp exit=${response.exitCode}" })
            }

            val outputFile = findOutputFile(response.out, outputDirectory)
                ?: throw IllegalStateException("yt-dlp indirmeyi tamamladı ancak çıktı dosyası bulunamadı. Loglarda yt-dlp çıktısını kontrol et.")
            val fileSize = outputFile.length()
            if (fileSize <= 0L) {
                throw IllegalStateException("İndirilen dosya boş; YouTube çıktısı geçersiz.")
            }

            val publishedUri = withContext(Dispatchers.IO) { publishToDownloads(outputFile) }
            outputDirectory.deleteRecursively()

            notificationManager.notify(notificationId, buildNotification("İndirme tamamlandı · İndirilenler/InstaViewer", 100, false))
            DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_COMPLETED",
                "workId=$id; exit=${response.exitCode}; outputFound=true; uri=$publishedUri; bytes=$fileSize; title=${title.take(120)}; elapsedMs=${response.elapsedTime}")
            Result.success()
        } catch (cancelled: CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id.toString()) }
            DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_CANCELLED",
                "workId=$id; yt-dlp process cancellation requested")
            throw cancelled
        } catch (error: Exception) {
            DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_FAILED",
                "workId=$id; ${error.javaClass.simpleName}: ${error.message}", error)
            notificationManager.notify(notificationId, buildNotification("İndirme başarısız: ${error.message?.take(100) ?: "bilinmeyen hata"}", 0, false))
            Result.failure()
        }
    }

    private fun findOutputFile(stdout: String, directory: File): File? {
        val printedPath = stdout.lineSequence()
            .map { it.trim().trim('"') }
            .map { File(it) }
            .lastOrNull { it.isFile && it.length() > 0L }
        return printedPath ?: directory.walkTopDown()
            .filter { it.isFile && it.length() > 0L }
            .maxByOrNull { it.lastModified() }
    }

    private fun publishToDownloads(source: File): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = applicationContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeFor(source))
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/InstaViewer/")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val destination = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirilenler klasörüne MediaStore kaydı açılamadı")
            try {
                val output = resolver.openOutputStream(destination, "w")
                    ?: throw IllegalStateException("İndirilenler dosyası yazmaya açılamadı")
                output.use { stream ->
                    source.inputStream().use { input -> input.copyTo(stream) }
                }
                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                if (resolver.update(destination, publishValues, null, null) <= 0) {
                    throw IllegalStateException("İndirilen dosya MediaStore'a yayımlanamadı")
                }
                source.delete()
                return destination
            } catch (error: Exception) {
                resolver.delete(destination, null, null)
                throw error
            }
        }

        val publicDirectory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "InstaViewer"
        )
        if (!publicDirectory.exists() && !publicDirectory.mkdirs()) {
            throw IllegalStateException("İndirilenler/InstaViewer klasörü oluşturulamadı")
        }
        var target = File(publicDirectory, source.name)
        var suffix = 1
        while (target.exists()) {
            val renamed = if (source.extension.isBlank()) {
                "${source.nameWithoutExtension} ($suffix)"
            } else {
                "${source.nameWithoutExtension} ($suffix).${source.extension}"
            }
            target = File(publicDirectory, renamed)
            suffix++
        }
        source.copyTo(target, overwrite = false)
        android.media.MediaScannerConnection.scanFile(applicationContext, arrayOf(target.absolutePath), null, null)
        source.delete()
        return Uri.fromFile(target)
    }

    private fun mimeTypeFor(file: File): String = when (file.extension.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "YouTube indirmeleri", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String, progress: Int, ongoing: Boolean): Notification {
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(if (ongoing) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_download_done)
            .setContentTitle("InstaViewer · YouTube")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setProgress(100, progress, false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (ongoing) {
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "İptal",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
            )
        }
        return builder.build()
    }

    private fun createForegroundInfo(text: String, progress: Int): ForegroundInfo {
        val notification = buildNotification(text, progress, true)
        // The merged manifest declares SystemForegroundService as dataSync.
        // Use WorkManager's two-argument info so lint does not mis-diagnose the
        // library-owned SystemForegroundService declaration.
        return ForegroundInfo(notificationId, notification)
    }

    companion object {
        const val KEY_URL = "youtube_url"
        const val KEY_FORMAT = "youtube_format"
        const val KEY_AUDIO_ONLY = "youtube_audio_only"
        const val KEY_TITLE = "youtube_title"
        private const val CHANNEL_ID = "youtube_downloads"
    }
}