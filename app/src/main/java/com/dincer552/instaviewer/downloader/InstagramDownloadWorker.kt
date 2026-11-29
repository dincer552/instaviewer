package com.dincer552.instaviewer.downloader

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dincer552.instaviewer.BuildConfig
import com.dincer552.instaviewer.util.DiagnosticsLog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class InstagramDownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val permalink = inputData.getString(KEY_URL) ?: return Result.failure()
        val quality = inputData.getString(KEY_QUALITY) ?: "auto"
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "Instagram_video.mp4"
        val wifiOnly = inputData.getBoolean(KEY_WIFI_ONLY, false)
        val allowRoaming = inputData.getBoolean(KEY_ALLOW_ROAMING, false)
        val notifications = inputData.getBoolean(KEY_NOTIFICATIONS, true)

        var connection: HttpURLConnection? = null
        return try {
            val baseUrl = BuildConfig.MEDIA_RESOLVER_BASE_URL.trimEnd('/')
            val endpoint = URL("$baseUrl/v1/instagram/resolve")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "LinkViewer-Android")
            }
            val payload = JSONObject().put("url", permalink).put("quality", quality)
                .toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_WORKER_HTTP", "Resolver HTTP $status")
                return if (status in 500..599) Result.retry() else Result.failure()
            }
            val streamPath = JSONObject(response).optString("stream_url")
            if (!streamPath.startsWith("/v1/instagram/stream/")) {
                DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_WORKER_INVALID", "Resolver stream_url geçersiz")
                return Result.failure()
            }
            val streamUrl = "$baseUrl$streamPath"
            val request = DownloadManager.Request(Uri.parse(streamUrl))
                .setTitle(fileName)
                .setDescription("LinkViewer|url=" + Uri.encode(permalink))
                .setMimeType("video/mp4")
                .setNotificationVisibility(
                    if (notifications) DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    else DownloadManager.Request.VISIBILITY_HIDDEN
                )
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(!wifiOnly)
                .setAllowedOverRoaming(allowRoaming)
            val manager = applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = manager.enqueue(request)
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_ENQUEUED",
                "DownloadManager id=$id; file=$fileName; WorkManager worker completed enqueue")
            Result.success()
        } catch (e: Exception) {
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_WORKER_ERROR", "İndirme kuyruğa alınamadı", e)
            Result.retry()
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val KEY_URL = "instagram_url"
        const val KEY_QUALITY = "quality"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_ALLOW_ROAMING = "allow_roaming"
        const val KEY_NOTIFICATIONS = "notifications"
    }
}
