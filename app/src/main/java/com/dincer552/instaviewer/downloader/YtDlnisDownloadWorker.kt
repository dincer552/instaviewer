package com.dincer552.instaviewer.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.ForegroundServiceStartNotAllowedException
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.io.File

/**
 * YTDLnis-based background download worker for InstaViewer.
 *
 * Mirrors the YTDLnis DownloadWorker / YTDLPCoroutineWorker pattern:
 * foreground notification, progress reporting, cancellation via
 * runInterruptible, FFmpeg merge, MP3 extraction, MediaStore publishing
 * to Downloads/InstaViewer.
 */
class YtDlnisDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val notificationId = id.hashCode()

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val selector = inputData.getString(KEY_FORMAT) ?: "bestvideo+bestaudio/best"
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val preferences = applicationContext.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val wifiOnly = preferences.getBoolean("wifi_only", false)

        DiagnosticsLog.add(applicationContext, "YTDLNIS_WORKER_START",
            "workId=$id; audioOnly=$audioOnly; format=$selector; wifiOnly=$wifiOnly; url=${DiagnosticsLog.safeUrl(url)}")

        return try {
            // Scoped storage blocks direct writes into public Downloads on Android 10+.
            // yt-dlp writes to a private staging directory; the completed file is then
            // published to MediaStore so it appears in Downloads/InstaViewer and in the app.
            val stagingRoot = applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: applicationContext.cacheDir
            val outputDirectory = File(stagingRoot, "ytdlnis-$id")
            if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
                throw IllegalStateException("Geçici indirme klasörü oluşturulamadı")
            }

            YtDlnisEngine.initialize(applicationContext)
            YtDlnisEngine.ensureUpToDate(applicationContext)
            createNotificationChannel()
            setForeground(createForegroundInfo("YouTube indirmesi hazırlanıyor", 0))

            val choice = YtDlnisEngine.Choice(if (audioOnly) "MP3" else "Video", selector, audioOnly)
            val request = YtDlnisEngine.buildRequest(url, choice, outputDirectory.absolutePath)
            var lastPercent = -1
            val response = runInterruptible(Dispatchers.IO) {
                YoutubeDL.getInstance().execute(request, id.toString(), false) { progress, eta, line ->
                    val percent = progress.toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val detail = line?.take(150) ?: "İndiriliyor"
                        notificationManager.notify(notificationId, buildNotification("$detail · ETA ${eta}s", percent, true))
                        DiagnosticsLog.add(applicationContext, "YTDLNIS_PROGRESS",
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
            DiagnosticsLog.add(applicationContext, "YTDLNIS_COMPLETED",
                "workId=$id; exit=${response.exitCode}; outputFound=true; uri=$publishedUri; bytes=$fileSize; title=${title.take(120)}; elapsedMs=${response.elapsedTime}")
            Result.success()
        } catch (e: CancellationException) {
            DiagnosticsLog.add(applicationContext, "YTDLNIS_CANCELLED", "workId=$id; url=${DiagnosticsLog.safeUrl(url)}")
            Result.failure()
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // A worker resumed after the app was backgrounded can no longer promote
            // itself to foreground on Android 12+. Keep this failure explicit: it is
            // a scheduling/platform restriction, not a yt-dlp extraction failure.
            DiagnosticsLog.add(applicationContext, "YTDLNIS_FOREGROUND_START_BLOCKED",
                "workId=$id; Android rejected foreground-service promotion; retry by starting the download from the visible player screen", e)
            Result.retry()
        } catch (e: Exception) {
            DiagnosticsLog.add(applicationContext, "YTDLNIS_ERROR", "workId=$id; ${e.javaClass.simpleName}: ${e.message ?: "bilinmeyen hata"}", e)
            Result.failure()
        }
    }

    private fun findOutputFile(rawOutput: String, stagingDir: File): File? {
        // yt-dlp prints "after_move:filepath" → /path/to/file.ext
        val marker = "after_move:filepath"
        val idx = rawOutput.lastIndexOf(marker)
        if (idx >= 0) {
            val path = rawOutput.substring(idx + marker.length).trim()
            val f = File(path)
            if (f.isFile) return f
        }
        // Fallback: newest file in staging dir
        val files = stagingDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }
        return files?.firstOrNull()
    }

    @Suppress("DEPRECATION")
    private fun publishToDownloads(outputFile: File): Uri {
        val context = applicationContext
        val relative = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val targetDir = File(relative, "InstaViewer")
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IllegalStateException("İndirilenler/InstaViewer klasörü oluşturulamadı")
        }
        val target = File(targetDir, outputFile.name)
        outputFile.copyTo(target, overwrite = true)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, target.name)
            put(MediaStore.Downloads.MIME_TYPE, mimeTypeFor(target))
            put(MediaStore.Downloads.SIZE, target.length())
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + File.separator + "InstaViewer")
        }
        return context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: Uri.fromFile(target)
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
                androidx.work.WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
            )
        }
        return builder.build()
    }

    private fun createForegroundInfo(text: String, progress: Int): ForegroundInfo {
        val notification = buildNotification(text, progress, true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "ytdlnis_downloads"
        const val KEY_URL = "ytdlnis_url"
        const val KEY_FORMAT = "ytdlnis_format"
        const val KEY_AUDIO_ONLY = "ytdlnis_audio_only"
        const val KEY_TITLE = "ytdlnis_title"
    }
}
