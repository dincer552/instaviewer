package com.dincer552.instaviewer.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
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
            val outputDirectory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "InstaViewer")
            if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
                throw IllegalStateException("İndirilenler/InstaViewer klasörü oluşturulamadı")
            }

            YouTubeDownloadEngine.initialize(applicationContext)
            createNotificationChannel()
            setForeground(createForegroundInfo("YouTube indirmesi hazırlanıyor", 0))

            val choice = YouTubeDownloadEngine.Choice(if (audioOnly) "MP3" else "Video", selector, audioOnly)
            val request = YouTubeDownloadEngine.buildRequest(url, choice, outputDirectory.absolutePath)
            var lastPercent = -1
            val response = withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().execute(request, id.toString(), true) { progress, eta, line ->
                    val percent = progress.toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val detail = line?.take(160) ?: "İndiriliyor"
                        notificationManager.notify(notificationId, buildNotification("$detail · ETA ${eta}s", percent, true))
                        DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_PROGRESS",
                            "workId=$id; progress=$percent; etaSeconds=$eta; line=${detail.replace('\n', ' ')}")
                    }
                }
            }

            if (response.exitCode != 0) {
                throw IllegalStateException(response.err.takeLast(1200).ifBlank { "yt-dlp exit=${response.exitCode}" })
            }

            val outputPath = response.out.lineSequence().map { it.trim() }
                .lastOrNull { it.isNotBlank() && File(it).isFile }
            if (outputPath != null) {
                android.media.MediaScannerConnection.scanFile(applicationContext, arrayOf(outputPath), null, null)
            }
            notificationManager.notify(notificationId, buildNotification("İndirme tamamlandı · İndirilenler/InstaViewer", 100, false))
            DiagnosticsLog.add(applicationContext, "YOUTUBE_YTDLP_COMPLETED",
                "workId=$id; exit=${response.exitCode}; outputFound=${outputPath != null}; title=${title.take(120)}; elapsedMs=${response.elapsedTime}")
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
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }

    companion object {
        const val KEY_URL = "youtube_url"
        const val KEY_FORMAT = "youtube_format"
        const val KEY_AUDIO_ONLY = "youtube_audio_only"
        const val KEY_TITLE = "youtube_title"
        private const val CHANNEL_ID = "youtube_downloads"
    }
}