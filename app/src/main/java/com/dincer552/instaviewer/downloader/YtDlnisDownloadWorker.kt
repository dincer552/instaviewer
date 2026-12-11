package com.dincer552.instaviewer.downloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.workDataOf
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import android.app.ForegroundServiceStartNotAllowedException
import com.dincer552.instaviewer.data.DatabaseProvider
import com.dincer552.instaviewer.data.DownloadHistoryItem
import com.dincer552.instaviewer.data.DownloadItem
import com.dincer552.instaviewer.downloader.DownloadErrors
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var dbRowId: Long = -1L

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val selector = inputData.getString(KEY_FORMAT) ?: "bestvideo+bestaudio/best"
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val choiceLabel = inputData.getString(KEY_CHOICE_LABEL).orEmpty()
        val preferences = applicationContext.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val wifiOnly = preferences.getBoolean("wifi_only", false)
        val platform = inputData.getString(KEY_PLATFORM).orEmpty()

        DiagnosticsLog.add(applicationContext, "YTDLNIS_WORKER_START",
            "workId=$id; platform=$platform; audioOnly=$audioOnly; format=$selector; wifiOnly=$wifiOnly; url=${DiagnosticsLog.safeUrl(url)}")

        return try {
            setProgress(workDataOf(
                KEY_STAGE to "Hazırlanıyor",
                KEY_DETAIL to "$choiceLabel için indirme bağlantısı hazırlanıyor…",
                KEY_PROGRESS to 0,
                KEY_CHOICE_LABEL to choiceLabel
            ))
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
            createNotificationChannel(platform)
            setForeground(createForegroundInfo(platform, "${platformDisplayName(platform)} indirmesi hazırlanıyor", 0))
            registerInRoom(platform, title, url)
            setProgress(workDataOf(
                KEY_STAGE to "İndiriliyor",
                KEY_DETAIL to "$choiceLabel indiriliyor…",
                KEY_PROGRESS to 0,
                KEY_CHOICE_LABEL to choiceLabel
            ))

            val choice = YtDlnisEngine.Choice(if (audioOnly) "MP3" else "Video", selector, audioOnly)
            val totalBytes = inputData.getLong(KEY_TOTAL_BYTES, -1L)
            val request = YtDlnisEngine.buildRequest(url, choice, outputDirectory.absolutePath)
            var lastPercent = -1
            val response = runInterruptible(Dispatchers.IO) {
                YoutubeDL.getInstance().execute(request, id.toString(), false) { progress, eta, line ->
                    val percent = progress.toInt().coerceIn(0, 100)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        val detail = line?.replace('\n', ' ')?.take(150) ?: "İndiriliyor"
                        val converting = detail.contains("merg", true) || detail.contains("ffmpeg", true) ||
                            detail.contains("post-process", true) || detail.contains("convert", true)
                        val stage = if (converting) "Dönüştürülüyor" else "İndiriliyor"
                        notificationManager.notify(notificationId, buildNotification("$detail · ETA ${eta}s", percent, true, platform))
                        setProgressAsync(workDataOf(
                            KEY_STAGE to stage,
                            KEY_DETAIL to detail,
                            KEY_PROGRESS to percent,
                            KEY_ETA_SECONDS to eta.toLong(),
                            KEY_CHOICE_LABEL to choiceLabel
                        ))
                        DiagnosticsLog.add(applicationContext, "YTDLNIS_PROGRESS",
                            "workId=$id; progress=$percent; etaSeconds=$eta; line=${detail}")
                        persistProgress(percent, totalBytes)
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

            setProgress(workDataOf(
                KEY_STAGE to "Kaydediliyor",
                KEY_DETAIL to "Video dosyası İndirilenler/InstaViewer klasörüne aktarılıyor…",
                KEY_PROGRESS to 98,
                KEY_CHOICE_LABEL to choiceLabel
            ))
            val publishedUri = withContext(Dispatchers.IO) { publishToDownloads(outputFile) }
            outputDirectory.deleteRecursively()
            completeInRoom(publishedUri, fileSize)
            setProgress(workDataOf(
                KEY_STAGE to "Tamamlandı",
                KEY_DETAIL to "Dosya İndirilenler/InstaViewer klasörüne kaydedildi.",
                KEY_PROGRESS to 100,
                KEY_CHOICE_LABEL to choiceLabel
            ))

            notificationManager.notify(notificationId, buildNotification("İndirme tamamlandı · İndirilenler/InstaViewer", 100, false, platform))
            DiagnosticsLog.add(applicationContext, "YTDLNIS_COMPLETED",
                "workId=$id; exit=${response.exitCode}; outputFound=true; uri=$publishedUri; bytes=$fileSize; title=${title.take(120)}; elapsedMs=${response.elapsedTime}")
            Result.success()
        } catch (e: CancellationException) {
            DiagnosticsLog.add(applicationContext, "YTDLNIS_CANCELLED", "workId=$id; url=${DiagnosticsLog.safeUrl(url)}")
            markCancelledInRoom()
            Result.failure()
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // A worker resumed after the app was backgrounded can no longer promote
            // itself to foreground on Android 12+. Surface the reason while WorkManager retries.
            val reason = "Android indirme servisini arka planda başlatmaya izin vermedi; işlem yeniden denenecek."
            setProgressAsync(workDataOf(
                KEY_STAGE to "Yeniden deneniyor",
                KEY_DETAIL to reason,
                KEY_PROGRESS to 0,
                KEY_CHOICE_LABEL to choiceLabel,
                KEY_ERROR to reason
            ))
            DiagnosticsLog.add(applicationContext, "YTDLNIS_FOREGROUND_START_BLOCKED",
                "workId=$id; $reason", e)
            Result.retry()
        } catch (e: Exception) {
            val reason = "${e.javaClass.simpleName}: ${e.message ?: "bilinmeyen hata"}".take(700)
            val category = DownloadErrors.classify(reason)
            DiagnosticsLog.add(applicationContext, "YTDLNIS_ERROR",
                "workId=$id; errorCode=${category.code}; retryable=${category.retryable}; $reason", e)
            markFailedInRoom()
            Result.failure(workDataOf(
                KEY_ERROR to reason,
                KEY_ERROR_CODE to category.code,
                KEY_ERROR_MESSAGE to category.userMessage
            ))
        }
    }

    /**
     * Writes the download into the Room queue. A database problem must never
     * break an otherwise working download, so every Room access is isolated.
     */
    private suspend fun registerInRoom(platform: String, title: String, url: String) {
        try {
            val dao = DatabaseProvider.getDatabase(applicationContext).downloadDao()
            val existing = dao.findDownloadingByUrl(url)
            dbRowId = existing?.id ?: dao.insert(
                DownloadItem(
                    url = url,
                    fileName = "yt-dlp-$id",
                    platform = platformDisplayName(platform).ifBlank { "YouTube" },
                    title = title,
                    status = "downloading"
                )
            )
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_QUEUE_REGISTERED",
                "workId=$id; rowId=$dbRowId; platform=${platformDisplayName(platform)}")
        } catch (error: Exception) {
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_DB_ERROR",
                "register; workId=$id; ${error.javaClass.simpleName}: ${error.message}", error)
        }
    }

    private fun persistProgress(percent: Int, totalBytes: Long) {
        val rowId = dbRowId
        if (rowId <= 0L) return
        val downloaded = if (totalBytes > 0) totalBytes * percent.coerceIn(0, 100) / 100L else 0L
        dbScope.launch {
            try {
                DatabaseProvider.getDatabase(applicationContext).downloadDao()
                    .updateProgress(rowId, percent, downloaded, 0L, "downloading")
            } catch (error: Exception) {
                DiagnosticsLog.add(applicationContext, "DOWNLOAD_DB_ERROR",
                    "progress; rowId=$rowId; ${error.javaClass.simpleName}: ${error.message}", error)
            }
        }
    }

    private suspend fun completeInRoom(publishedUri: Uri, fileSize: Long) {
        val rowId = dbRowId
        if (rowId <= 0L) return
        try {
            val database = DatabaseProvider.getDatabase(applicationContext)
            database.downloadDao().markCompleted(rowId, publishedUri.toString(), null, fileSize)
            database.downloadHistoryDao().insert(
                DownloadHistoryItem(
                    url = inputData.getString(KEY_URL).orEmpty(),
                    fileName = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "InstaViewer indirmesi" },
                    filePath = publishedUri.toString(),
                    platform = platformDisplayName(inputData.getString(KEY_PLATFORM).orEmpty()),
                    title = inputData.getString(KEY_TITLE).orEmpty(),
                    durationSeconds = 0L,
                    fileSize = fileSize,
                    sha256Hash = null
                )
            )
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_HISTORY_SAVED", "rowId=$rowId; bytes=$fileSize")
        } catch (error: Exception) {
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_DB_ERROR",
                "complete; rowId=$rowId; ${error.javaClass.simpleName}: ${error.message}", error)
        }
    }

    private fun markFailedInRoom() {
        val rowId = dbRowId
        if (rowId <= 0L) return
        dbScope.launch {
            try {
                DatabaseProvider.getDatabase(applicationContext).downloadDao().markFailed(rowId)
            } catch (error: Exception) {
                DiagnosticsLog.add(applicationContext, "DOWNLOAD_DB_ERROR",
                    "failed; rowId=$rowId; ${error.javaClass.simpleName}: ${error.message}", error)
            }
        }
    }

    private fun markCancelledInRoom() {
        val rowId = dbRowId
        if (rowId <= 0L) return
        dbScope.launch {
            try {
                DatabaseProvider.getDatabase(applicationContext).downloadDao().markCancelled(rowId)
            } catch (error: Exception) {
                DiagnosticsLog.add(applicationContext, "DOWNLOAD_DB_ERROR",
                    "cancelled; rowId=$rowId; ${error.javaClass.simpleName}: ${error.message}", error)
            }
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
        val mimeType = mimeTypeFor(outputFile)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, outputFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + File.separator + "InstaViewer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirilenler/InstaViewer için MediaStore kaydı oluşturulamadı")
            try {
                resolver.openOutputStream(uri, "w")?.use { destination ->
                    outputFile.inputStream().use { source -> source.copyTo(destination) }
                } ?: throw IllegalStateException("İndirilen dosya için yazma akışı açılamadı")
                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
                return uri
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        }

        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val targetDir = File(downloads, "InstaViewer")
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IllegalStateException("İndirilenler/InstaViewer klasörü oluşturulamadı")
        }
        val target = File(targetDir, outputFile.name)
        outputFile.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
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

    private fun createNotificationChannel(platform: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = when {
                platform.equals("X_TWITTER", ignoreCase = true) -> "X indirmeleri"
                else -> "YouTube indirmeleri"
            }
            notificationManager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String, progress: Int, ongoing: Boolean, platform: String): Notification {
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(if (ongoing) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_download_done)
            .setContentTitle("InstaViewer · ${platformDisplayName(platform)}")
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

    private fun createForegroundInfo(platform: String, text: String, progress: Int): ForegroundInfo {
        val notification = buildNotification(text, progress, true, platform)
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

    private fun platformDisplayName(platform: String): String = when {
        platform.equals("X_TWITTER", ignoreCase = true) -> "X"
        else -> "YouTube"
    }

    companion object {
        private const val CHANNEL_ID = "ytdlnis_downloads"
        const val KEY_URL = "ytdlnis_url"
        const val KEY_FORMAT = "ytdlnis_format"
        const val KEY_AUDIO_ONLY = "ytdlnis_audio_only"
        const val KEY_TITLE = "ytdlnis_title"
        const val KEY_CHOICE_LABEL = "ytdlnis_choice_label"
        const val KEY_STAGE = "ytdlnis_stage"
        const val KEY_DETAIL = "ytdlnis_detail"
        const val KEY_PROGRESS = "ytdlnis_progress"
        const val KEY_ETA_SECONDS = "ytdlnis_eta_seconds"
        const val KEY_ERROR = "ytdlnis_error"
        const val KEY_PLATFORM = "ytdlnis_platform"
        const val KEY_TOTAL_BYTES = "ytdlnis_total_bytes"
        const val KEY_ERROR_CODE = "ytdlnis_error_code"
        const val KEY_ERROR_MESSAGE = "ytdlnis_error_message"
    }
}
