package com.dincer552.instaviewer.downloader

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.UUID
import com.dincer552.instaviewer.util.DiagnosticsLog

class DownloadManagerImpl(context: Context) {

    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(context)

    private fun contextForLog() = appContext

    fun enqueueDownload(url: String, fileName: String): UUID {
        DiagnosticsLog.add(contextForLog(), "DOWNLOAD_WORK_ENQUEUE_START",
            "url=${DiagnosticsLog.safeUrl(url)}; file=$fileName")
        val inputData = Data.Builder()
            .putString(DownloadWorker.KEY_URL, url)
            .putString(DownloadWorker.KEY_FILE_NAME, fileName)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .addTag("download_queue")
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()

        workManager.enqueue(request)
        DiagnosticsLog.add(contextForLog(), "DOWNLOAD_WORK_ENQUEUED", "workId=${request.id}; file=$fileName")
        return request.id
    }

    fun cancelAllDownloads() {
        DiagnosticsLog.add(appContext, "DOWNLOAD_WORK_CANCEL_ALL", "tag=download_queue")
        workManager.cancelAllWorkByTag("download_queue")
    }

    fun cancelDownload(workId: UUID) {
        DiagnosticsLog.add(appContext, "DOWNLOAD_WORK_CANCEL", "workId=$workId")
        workManager.cancelWorkById(workId)
    }

    fun getDownloadState(workId: UUID): androidx.work.WorkInfo.State? {
        return try {
            val state = workManager.getWorkInfoById(workId).get()?.state
            DiagnosticsLog.add(appContext, "DOWNLOAD_WORK_STATE_READ", "workId=$workId; state=$state")
            state
        } catch (error: Exception) {
            DiagnosticsLog.add(appContext, "DOWNLOAD_WORK_STATE_ERROR", "workId=$workId; durum okunamadı", error)
            null
        }
    }

    fun isWorkFinished(state: androidx.work.WorkInfo.State?): Boolean {
        return state == androidx.work.WorkInfo.State.SUCCEEDED || state == androidx.work.WorkInfo.State.FAILED
    }
}