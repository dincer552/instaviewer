package com.dincer552.instaviewer.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock

/**
 * Central, opt-out diagnostic trail.
 *
 * Events describe operations and decisions rather than dumping source lines or secrets.
 * Logs are kept in app-private storage and rotated to keep disk use bounded.
 */
object DiagnosticsLog {
    private const val PREFS = "linkviewer_diagnostics"
    private const val KEY_ENABLED = "enabled"
    private const val LOG_FILE = "system.log"
    private const val ROTATED_FILE = "system.log.1"
    private const val MAX_FILE_BYTES = 512 * 1024L
    private const val MAX_READ_CHARS = 220_000
    @Volatile private var crashHandlerInstalled = false
    @Volatile private var sharedApplicationContext: Context? = null

    @Synchronized
    fun installCrashHandler(context: Context) {
        if (crashHandlerInstalled) return
        val app = context.applicationContext
        sharedApplicationContext = app
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            add(app, "FATAL_UNCAUGHT_EXCEPTION", "thread=${thread.name}; beklenmeyen uygulama hatası", error)
            if (previous != null) previous.uncaughtException(thread, error)
            else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
        crashHandlerInstalled = true
        add(app, "CRASH_HANDLER_READY", "Varsayılan yakalanmamış hata işleyicisi kuruldu")
    }

    fun networkSnapshot(context: Context): String = runCatching {
        val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork
        val capabilities = network?.let { manager.getNetworkCapabilities(it) }
        if (network == null || capabilities == null) return@runCatching "connected=false; activeNetwork=null"
        val transports = mutableListOf<String>()
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("WIFI")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("CELLULAR")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("ETHERNET")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN")
        "connected=true; transports=${transports.joinToString(",")}; internet=${capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)}; validated=${capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)}; metered=${manager.isActiveNetworkMetered}"
    }.getOrElse { "networkSnapshotError=${it.javaClass.simpleName}: ${redact(it.message ?: "")}" }

    fun permissionSnapshot(context: Context): String {
        val notifications = if (Build.VERSION.SDK_INT >= 33) {
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true
        return "postNotificationsGranted=$notifications; sdk=${Build.VERSION.SDK_INT}"
    }

    @Synchronized
    fun isEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getBoolean(KEY_ENABLED, true)
        if (old == enabled) return
        // Always record the user's explicit logging choice, including the transition to OFF.
        writeLine(app, "LOGGING_SETTING", "enabled=$enabled (previous=$old)", null)
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) writeLine(app, "LOGGING_ENABLED", "Tanılama kaydı etkinleştirildi", null)
    }

    @JvmOverloads
    @Synchronized
    fun add(context: Context?, stage: String, message: String, error: Throwable? = null) {
        val app = context?.applicationContext ?: sharedApplicationContext
        if (app == null) {
            // Early startup fallback: keep the event visible in Logcat until an app Context is registered.
            val detail = "$stage | ${redact(message).take(2500)}"
            if (error == null) Log.d("LinkViewerDiag", detail) else Log.e("LinkViewerDiag", detail, error)
            return
        }
        sharedApplicationContext = app
        if (!isEnabled(app)) return
        writeLine(app, stage, message, error)
    }

    // Required download lifecycle stages
    fun logUrlReceived(context: Context, url: String) {
        add(context, "URL_RECEIVED", "url=${safeUrl(url)}")
    }

    fun logPlatformDetected(context: Context, url: String, platform: String) {
        add(context, "PLATFORM_DETECTED", "platform=$platform; url=${safeUrl(url)}")
    }

    fun logSourceResolved(context: Context, url: String, sourceUrl: String?) {
        add(context, "SOURCE_RESOLVED", "sourceUrl=${safeUrl(sourceUrl ?: url)}; url=${safeUrl(url)}")
    }

    fun logMetadataExtracted(context: Context, title: String, durationSeconds: Long, thumbnailUrl: String?) {
        add(context, "METADATA_EXTRACTED", "title=$title; durationSeconds=$durationSeconds; thumbnail=${safeUrl(thumbnailUrl ?: "")}")
    }

    fun logQualityOptionsLoaded(context: Context, options: List<String>) {
        add(context, "QUALITY_OPTIONS_LOADED", "options=${options.joinToString(",")}")
    }

    fun logDownloadQueued(context: Context, taskId: String, url: String) {
        add(context, "DOWNLOAD_QUEUED", "taskId=$taskId; url=${safeUrl(url)}")
    }

    fun logDownloadStarted(context: Context, taskId: String, url: String) {
        add(context, "DOWNLOAD_STARTED", "taskId=$taskId; url=${safeUrl(url)}")
    }

    fun logDownloadProgress(context: Context, taskId: String, progress: Int, downloadedBytes: Long, totalBytes: Long) {
        add(context, "DOWNLOAD_PROGRESS", "taskId=$taskId; progress=$progress; downloaded=$downloadedBytes; total=$totalBytes")
    }

    fun logDownloadRetry(context: Context, taskId: String, attempt: Int, error: String) {
        add(context, "DOWNLOAD_RETRY", "taskId=$taskId; attempt=$attempt; error=$error")
    }

    fun logDownloadCompleted(context: Context, taskId: String, url: String, sha256: String? = null) {
        add(context, "DOWNLOAD_COMPLETED", "taskId=$taskId; url=${safeUrl(url)}; sha256=${sha256?.take(16) ?: "none"}")
    }

    fun logDownloadFailed(context: Context, taskId: String, url: String, error: String, httpStatus: Int? = null) {
        add(context, "DOWNLOAD_FAILED", "taskId=$taskId; url=${safeUrl(url)}; httpStatus=$httpStatus; error=$error")
    }

    // X / Twitter-specific lifecycle events
    fun logXExtractStart(context: Context, videoId: String?, url: String) {
        add(context, "X_EXTRACT_START", "videoId=${videoId ?: "-"} url=${safeUrl(url)}")
    }

    fun logXExtractSuccess(context: Context, videoId: String?, url: String, formatCount: Int, durationMs: Long) {
        add(context, "X_EXTRACT_SUCCESS", "videoId=${videoId ?: "-"} url=${safeUrl(url)} formats=$formatCount durationMs=$durationMs")
    }

    fun logXExtractFailed(context: Context, videoId: String?, url: String, error: String?,
        httpStatus: Int?, stage: String, durationMs: Long, throwable: Throwable?) {
        add(context, "X_EXTRACT_FAILED",
            "videoId=${videoId ?: "-"} url=${safeUrl(url)} stage=$stage httpStatus=$httpStatus durationMs=$durationMs error=${error ?: "unknown"}",
            throwable)
    }

    fun logXFormatsReady(context: Context, videoId: String?, url: String, formatCount: Int, labels: String) {
        add(context, "X_FORMATS_READY", "videoId=${videoId ?: "-"} url=${safeUrl(url)} formats=$formatCount labels=$labels")
    }

    fun logXDownloadQueued(context: Context, taskId: String, url: String, platform: String) {
        add(context, "X_DOWNLOAD_QUEUED", "taskId=$taskId platform=$platform url=${safeUrl(url)}")
    }

    fun logXDownloadStarted(context: Context, taskId: String, url: String, platform: String) {
        add(context, "X_DOWNLOAD_STARTED", "taskId=$taskId platform=$platform url=${safeUrl(url)}")
    }

    fun logXDownloadProgress(context: Context, taskId: String, progress: Int, downloadedBytes: Long, totalBytes: Long, platform: String) {
        add(context, "X_DOWNLOAD_PROGRESS", "taskId=$taskId platform=$platform progress=$progress downloaded=$downloadedBytes total=$totalBytes")
    }

    fun logXDownloadConverting(context: Context, taskId: String, platform: String) {
        add(context, "X_DOWNLOAD_CONVERTING", "taskId=$taskId platform=$platform stage=Dönüştürülüyor")
    }

    fun logXDownloadCompleted(context: Context, taskId: String, url: String, platform: String, sha256: String?) {
        add(context, "X_DOWNLOAD_COMPLETED", "taskId=$taskId platform=$platform url=${safeUrl(url)} sha256=${sha256?.take(16) ?: "none"}")
    }

    fun logXDownloadFailed(context: Context, taskId: String, url: String, platform: String, error: String?,
        httpStatus: Int?, stage: String, durationMs: Long, throwable: Throwable?) {
        add(context, "X_DOWNLOAD_FAILED",
            "taskId=$taskId platform=$platform stage=$stage httpStatus=$httpStatus durationMs=$durationMs error=${error ?: "unknown"} url=${safeUrl(url)}",
            throwable)
    }

    // YouTube-specific lifecycle events
    fun logYouTubeResolveStart(context: Context, videoId: String) {
        add(context, "YOUTUBE_RESOLVE_START", "videoId=$videoId")
    }

    fun logYouTubeResolveSuccess(context: Context, videoId: String, authorizedDownload: Boolean) {
        add(context, "YOUTUBE_RESOLVE_SUCCESS", "videoId=$videoId; authorizedDownload=$authorizedDownload")
    }

    fun logYouTubeResolveRejected(context: Context, videoId: String, reason: String) {
        add(context, "YOUTUBE_RESOLVE_REJECTED", "videoId=$videoId; reason=$reason")
    }

    fun logYouTubeDownloadQueued(context: Context, taskId: String, videoId: String) {
        add(context, "YOUTUBE_DOWNLOAD_QUEUED", "taskId=$taskId; videoId=$videoId")
    }

    fun logYouTubeDownloadError(context: Context, taskId: String, videoId: String, error: String) {
        add(context, "YOUTUBE_DOWNLOAD_ERROR", "taskId=$taskId; videoId=$videoId; error=$error")
    }

    private fun writeLine(context: Context, stage: String, message: String, error: Throwable?) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val safeStage = stage.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(60)
        val detail = buildString {
            append(timestamp).append(" | ")
            .append(Thread.currentThread().name).append(" | ")
            .append(safeStage).append(" | ")
            .append(redact(message).take(2500))
            if (error != null) {
                append(" | ").append(error.javaClass.simpleName).append(": ")
                .append(redact(error.message ?: "no message").take(1000))
                error.stackTrace.take(12).forEach { append("\n    at ").append(it.toString()) }
                error.cause?.let {
                    append("\n    caused by ").append(it.javaClass.simpleName).append(": ")
                    .append(redact(it.message ?: "").take(500))
                }
            }
        }
        if (error == null) Log.d("LinkViewerDiag", detail) else Log.e("LinkViewerDiag", detail, error)
        runCatching {
            val directory = File(context.filesDir, "diagnostics")
            if (!directory.exists() && !directory.mkdirs()) return@runCatching
            val current = File(directory, LOG_FILE)
            if (current.exists() && current.length() >= MAX_FILE_BYTES) {
                val rotated = File(directory, ROTATED_FILE)
                if (rotated.exists()) rotated.delete()
                current.renameTo(rotated)
            }
            FileOutputStream(current, true).bufferedWriter(Charsets.UTF_8).use {
                it.append(detail).append('\n')
            }
        }.onFailure { Log.e("LinkViewerDiag", "Log dosyasına yazılamadı", it) }
    }

    fun read(context: Context): String {
        val directory = File(context.applicationContext.filesDir, "diagnostics")
        val rotated = File(directory, ROTATED_FILE)
        val current = File(directory, LOG_FILE)
        val content = runCatching {
            buildString {
                if (rotated.exists()) append(rotated.readText(Charsets.UTF_8)).append('\n')
                if (current.exists()) append(current.readText(Charsets.UTF_8))
            }
        }.getOrElse { error ->
            return "Log dosyası okunamadı: ${error.javaClass.simpleName}: ${redact(error.message ?: "")}"
        }
        return content.takeLast(MAX_READ_CHARS).ifBlank {
            "Henüz tanılama kaydı yok. Log toplama: " +
                if (isEnabled(context)) "Açık" else "Kapalı"
        }
    }

    @Synchronized
    fun clear(context: Context) {
        val directory = File(context.applicationContext.filesDir, "diagnostics")
        File(directory, LOG_FILE).delete()
        File(directory, ROTATED_FILE).delete()
        add(context, "LOG_CLEARED", "Kullanıcı tanılama kayıtlarını temizledi")
    }

    fun safeUrl(url: String): String = runCatching {
        val uri = java.net.URI(url)
        val host = uri.host ?: return@runCatching "URL_HOST_UNAVAILABLE"
        "${uri.scheme}://$host${uri.rawPath.orEmpty()}"
    }.getOrDefault("URL çözümlenemedi")

    private fun redact(value: String): String {
        var safe = value
        val sensitive = Regex(
            "(?i)([\"']?(?:authorization|cookie|set-cookie|access[_-]?token|refresh[_-]?token|token|password|passwd|api[_-]?key|client[_-]?secret|signature|secret)[\"']?\\s*[:=]\\s*[\"']?)[^\"'\\s,;}]+"
        )
        safe = sensitive.replace(safe) { "${it.groupValues[1]}<redacted>" }
        safe = safe.replace(Regex("(?i)([?&](?:token|access_token|refresh_token|signature|sig|api_key|key)=)[^&#\\s]+")) { "${it.groupValues[1]}<redacted>" }
        safe = safe.replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer <redacted>")
        return safe
    }
}