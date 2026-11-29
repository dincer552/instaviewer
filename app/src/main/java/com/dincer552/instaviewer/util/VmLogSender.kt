package com.dincer552.instaviewer.util

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object VmLogSender {
    private const val ENDPOINT = "https://signer.dinceryuksek.com/v1/diagnostics/logs"
    private val mainHandler = Handler(Looper.getMainLooper())

    fun send(context: Context, appId: String, logText: String, callback: (Result<Int>) -> Unit) {
        val app = context.applicationContext
        Thread({
            val result = runCatching {
                val packageInfo = app.packageManager.getPackageInfo(app.packageName, 0)
                val versionName = packageInfo.versionName ?: "unknown"
                val versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
                val boundedText = logText.takeLast(480_000)
                val body = JSONObject()
                    .put("app_id", appId)
                    .put("package_name", app.packageName)
                    .put("version_name", versionName)
                    .put("version_code", versionCode)
                    .put("android_version", Build.VERSION.RELEASE)
                    .put("device", JSONObject()
                        .put("manufacturer", Build.MANUFACTURER)
                        .put("model", Build.MODEL))
                    .put("source", "manual_button")
                    .put("exported_at", System.currentTimeMillis())
                    .put("log_text", boundedText)
                    .toString()
                    .toByteArray(Charsets.UTF_8)

                val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("X-Diagnostics-App", appId)
                    setFixedLengthStreamingMode(body.size)
                }
                try {
                    connection.outputStream.use { it.write(body) }
                    val code = connection.responseCode
                    val responseText = (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        throw IllegalStateException("VM HTTP $code: " + responseText.take(300))
                    }
                    val accepted = JSONObject(responseText).optInt("accepted_events", 0)
                    accepted
                } finally {
                    connection.disconnect()
                }
            }
            mainHandler.post { callback(result) }
        }, "vm-diagnostics-upload").apply { isDaemon = true; start() }
    }
}
