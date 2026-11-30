package com.dincer552.instaviewer.downloader

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dincer552.instaviewer.platform.adapter.PlatformDetector
import com.dincer552.instaviewer.platform.adapter.PlatformRegistry
import com.dincer552.instaviewer.platform.adapter.VideoSourceResolver
import com.dincer552.instaviewer.util.DiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val appContext = applicationContext
    private val resolver = VideoSourceResolver(PlatformDetector(PlatformRegistry.getAllAdapters()))
    private val engine = DownloadEngine()

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "download.mp4"
        val preferredQuality = inputData.getString(KEY_QUALITY) ?: "auto"

        // Resolve metadata & qualities
        val resolveResult = withContext(Dispatchers.IO) { resolver.resolve(url) }
        val success = when (resolveResult) {
            is com.dincer552.instaviewer.platform.adapter.ResolveResult.Success -> resolveResult
            is com.dincer552.instaviewer.platform.adapter.ResolveResult.Error -> {
                DiagnosticsLog.logDownloadFailed(appContext, id.toString(), url, "Resolution failed: ${resolveResult.message}", resolveResult.httpStatus)
                return Result.failure()
            }
        }
        val metadata = success.metadata
        val qualities = success.qualities

        // Pick quality (prefer exact match, else first)
        val qualityOption = qualities.firstOrNull { it.id == preferredQuality }
            ?: qualities.firstOrNull()
            ?: com.dincer552.instaviewer.platform.adapter.QualityOption(
                id = "default",
                label = "Auto",
                url = url
            )

        val task = DownloadTask(
            id = id.toString(),
            url = url,
            fileName = fileName,
            qualityOption = qualityOption,
            platform = metadata.platform.name,
            title = metadata.title,
            thumbnailUrl = metadata.thumbnailUrl,
            durationSeconds = metadata.durationSeconds
        )

        // Perform download in IO
        val destinationDir = appContext.getExternalFilesDir(null)
            ?: appContext.getFilesDir()
        val result = withContext(Dispatchers.IO) {
            engine.downloadBlocking(task, destinationDir)
        }

        return if (result.status == DownloadStatus.COMPLETED) {
            DiagnosticsLog.logDownloadCompleted(appContext, result.id.toString(), url, result.sha256)
            Result.success()
        } else if (result.retryCount < 3) {
            DiagnosticsLog.logDownloadRetry(appContext, result.id.toString(), result.retryCount, result.errorMessage ?: "unknown")
            Result.retry()
        } else {
            DiagnosticsLog.logDownloadFailed(appContext, result.id, url, result.errorMessage ?: "failed", result.httpStatus)
            Result.failure()
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_QUALITY = "quality"
    }
}