package com.dincer552.instaviewer.downloader

import android.content.Context
import androidx.work.*
import com.dincer552.instaviewer.util.DiagnosticsLog
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Enhanced download queue manager with duplicate detection,
 * retry support, and improved WorkManager integration.
 */
class DownloadQueueManager(
    private val context: Context
) {
    private val workManager = WorkManager.getInstance(context)
    private val appContext = context.applicationContext

    /**
     * Enqueues a download with duplicate checking and proper constraints.
     */
    fun enqueueDownload(
        url: String,
        formatSelector: String? = null,
        isAudioOnly: Boolean = false,
        title: String? = null,
        choiceLabel: String? = null,
        wifiOnly: Boolean = false
    ): UUID {
        DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_ENQUEUE", "url=${DiagnosticsLog.safeUrl(url)}; format=$formatSelector; wifiOnly=$wifiOnly")

        val workId = UUID.randomUUID()
        val duplicateKey = "download_${url.hashCode()}_${formatSelector?.hashCode()}"

        val inputData = Data.Builder()
            .putString(YtDlnisDownloadWorker.KEY_URL, url)
            .putString(YtDlnisDownloadWorker.KEY_FORMAT, formatSelector ?: "bestvideo+bestaudio/best")
            .putBoolean(YtDlnisDownloadWorker.KEY_AUDIO_ONLY, isAudioOnly)
            .putString(YtDlnisDownloadWorker.KEY_TITLE, title ?: "")
            .putString(YtDlnisDownloadWorker.KEY_CHOICE_LABEL, choiceLabel ?: "")
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<YtDlnisDownloadWorker>()
            .setId(workId)
            .setInputData(inputData)
            .setConstraints(constraints)
            .addTag("download_queue")
            .addTag("ytdlnis")
            .build()

        // Use unique work to prevent duplicates
        workManager.enqueueUniqueWork(duplicateKey, ExistingWorkPolicy.KEEP, request)

        DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_ENQUEUED", "workId=$workId; uniqueKey=$duplicateKey")
        return workId
    }

    /**
     * Cancels a specific download by work ID.
     */
    fun cancelDownload(workId: UUID) {
        DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_CANCEL", "workId=$workId")
        workManager.cancelWorkById(workId)
        DiagnosticsLog.add(appContext, "DOWNLOAD_CANCELLED", "workId=$workId")
    }

    /**
     * Cancels all downloads.
     */
    fun cancelAllDownloads() {
        DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_CANCEL_ALL", "action=cancelAll")
        workManager.cancelAllWorkByTag("download_queue")
        DiagnosticsLog.add(appContext, "ALL_DOWNLOADS_CANCELLED", "tag=download_queue")
    }

    /**
     * Retries a failed download.
     */
    fun retryDownload(workId: UUID) {
        DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_RETRY", "workId=$workId")
        val request = OneTimeWorkRequestBuilder<YtDlnisDownloadWorker>()
            .setId(workId)
            .build()
        workManager.enqueueUniqueWork("retry_${workId}", ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Gets work info by ID.
     */
    suspend fun getWorkInfo(workId: UUID): WorkInfo? {
        return try {
            workManager.getWorkInfoById(workId).get()
        } catch (e: Exception) {
            DiagnosticsLog.add(appContext, "DOWNLOAD_QUEUE_ERROR", "workId=$workId; error=${e.message}", e)
            null
        }
    }

    /**
     * Gets all downloads in queue.
     */
    fun getAllDownloads(): Flow<List<WorkInfo>> {
        return workManager.getWorkInfosByTagFlow("download_queue")
    }

    /**
     * Checks if a URL+format combination is already queued.
     */
    fun isUrlQueued(url: String, formatSelector: String?): Boolean {
        val duplicateKey = "download_${url.hashCode()}_${formatSelector?.hashCode()}"
        val workInfo = workManager.getWorkInfosForUniqueWork(duplicateKey).get()
        return workInfo.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    }
}
