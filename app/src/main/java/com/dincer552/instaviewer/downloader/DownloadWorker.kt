package com.dincer552.instaviewer.downloader

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dincer552.instaviewer.util.DiagnosticsLog

class DownloadWorker(
    context: Context,
    workerParameters: WorkerParameters
) : CoroutineWorker(context, workerParameters) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL)
        if (url.isNullOrBlank()) {
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_WORKER_INVALID_INPUT", "URL parametresi yok")
            return Result.failure()
        }
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "download.mp4"
        DiagnosticsLog.add(applicationContext, "DOWNLOAD_WORKER_START",
            "workId=$id; url=${DiagnosticsLog.safeUrl(url)}; file=$fileName; attempt=$runAttemptCount; ${DiagnosticsLog.networkSnapshot(applicationContext)}")

        return try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(fileName)
                .setDescription("LinkViewer|url=" + Uri.encode(url))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)

            val manager = applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_WORKER_ENQUEUED",
                "workId=$id; downloadId=$downloadId; file=$fileName")
            Result.success()
        } catch (error: Exception) {
            DiagnosticsLog.add(applicationContext, "DOWNLOAD_WORKER_ERROR",
                "WorkManager indirmesi DownloadManager kuyruğuna eklenemedi", error)
            Result.retry()
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
    }
}