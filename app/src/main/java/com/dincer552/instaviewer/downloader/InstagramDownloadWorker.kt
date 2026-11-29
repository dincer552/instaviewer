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
        DiagnosticsLog.add(applicationContext, "INSTAGRAM_WORKER_START",
            "workId=$id; url=${DiagnosticsLog.safeUrl(permalink)}; quality=$quality; file=$fileName; wifiOnly=$wifiOnly; roaming=$allowRoaming; notifications=$notifications; attempt=$runAttemptCount; ${DiagnosticsLog.networkSnapshot(applicationContext)}; ${DiagnosticsLog.permissionSnapshot(applicationContext)}")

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
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_WORKER_RESOLVER_REQUEST",
                "POST /v1/instagram/resolve; payloadBytes=${payload.size}; connectTimeoutMs=15000; readTimeoutMs=45000")
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_WORKER_HTTP", "Resolver HTTP $status")
                return if (status in 500..599) Result.retry() else Result.failure()
            }
            val json = JSONObject(response)
            val streamPath = json.optString("stream_url")
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_WORKER_RESOLVER_PARSED",
                "streamPathValid=${streamPath.startsWith("/v1/instagram/stream/")}; duration=${json.optDouble("duration", 0.0)}; responseBytes=${response.length}")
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
            val downloadId = manager.enqueue(request)
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_ENQUEUED",
                "DownloadManager id=$downloadId; workId=$id; file=$fileName; mime=video/mp4; meteredAllowed=${!wifiOnly}; roamingAllowed=$allowRoaming")
            Result.success()
        } catch (e: Exception) {
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_DOWNLOAD_WORKER_ERROR", "İndirme kuyruğa alınamadı", e)
            Result.retry()
        } finally {
            connection?.disconnect()
            DiagnosticsLog.add(applicationContext, "INSTAGRAM_WORKER_FINISH",
                "workId=$id; stopped=${isStopped}; runAttempt=$runAttemptCount")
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
