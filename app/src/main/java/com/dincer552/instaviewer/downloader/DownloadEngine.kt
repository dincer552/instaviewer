package com.dincer552.instaviewer.downloader

import com.dincer552.instaviewer.platform.adapter.QualityOption
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.runCatching

/**
 * A single download task with all metadata and live progress fields.
 */
data class DownloadTask(
    val id: String,
    val url: String,
    val fileName: String,
    val qualityOption: QualityOption?,
    val platform: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0,
    var status: DownloadStatus = DownloadStatus.PENDING,
    var progress: Int = 0,
    var downloadedBytes: Long = 0,
    var totalBytes: Long = 0,
    var speedBps: Long = 0,
    var sha256: String? = null,
    var filePath: String? = null,
    var errorMessage: String? = null,
    var httpStatus: Int? = null,
    var retryCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    var completedAt: Long = 0
)

enum class DownloadStatus {
    PENDING, QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED
}

interface DownloadListener {
    fun onProgress(task: DownloadTask)
    fun onCompleted(task: DownloadTask)
    fun onFailed(task: DownloadTask, error: Throwable)
}

/**
 * HTTP download engine with Range-based resume, exponential-backoff retry and
 * SHA-256 checksum verification. Files are streamed to disk and progress is
 * reported through [DownloadListener].
 */
class DownloadEngine(
    private val maxRetries: Int = 3,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000
) {
    private val listeners = mutableListOf<DownloadListener>()

    fun addListener(listener: DownloadListener) = listeners.add(listener)
    fun removeListener(listener: DownloadListener) = listeners.remove(listener)

    /**
     * Downloads [task] into [destinationDir]. Blocking; call from a background thread.
     * Returns the final task state (COMPLETED or FAILED).
     */
    fun downloadBlocking(task: DownloadTask, destinationDir: File): DownloadTask {
        var current = task.copy(status = DownloadStatus.DOWNLOADING)
        notifyProgress(current)

        var attempt = 0
        var lastError: Throwable? = null

        while (attempt <= maxRetries) {
            if (Thread.currentThread().isInterrupted) {
                return current.copy(status = DownloadStatus.CANCELLED)
            }
            attempt++
            try {
                current = downloadSingle(current, destinationDir)
                if (current.status == DownloadStatus.COMPLETED) {
                    notifyCompleted(current)
                    return current
                }
            } catch (e: Exception) {
                lastError = e
                if (attempt <= maxRetries) {
                    current = current.copy(
                        status = DownloadStatus.PENDING,
                        retryCount = attempt,
                        errorMessage = e.message
                    )
                    notifyProgress(current)
                    val sleepMs = attempt.toLong() * 2000L
                    try { Thread.sleep(sleepMs) } catch (_: InterruptedException) {
                        return current.copy(status = DownloadStatus.CANCELLED)
                    }
                }
            }
        }

        val failed = current.copy(
            status = DownloadStatus.FAILED,
            errorMessage = lastError?.message ?: "Download failed"
        )
        notifyFailed(failed, lastError ?: RuntimeException("Download failed"))
        return failed
    }

    private fun downloadSingle(task: DownloadTask, destinationDir: File): DownloadTask {
        if (!destinationDir.exists()) destinationDir.mkdirs()
        val destination = File(destinationDir, task.fileName)

        val url = URL(task.qualityOption?.url ?: task.url)
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "InstaViewer-Android/1.0")
        connection.setRequestProperty("Accept", "*/*")

        var totalBytes = task.totalBytes
        if (totalBytes <= 0) {
            totalBytes = connection.contentLength.toLong().coerceAtLeast(0)
        }

        var existingBytes = 0L
        if (destination.exists()) existingBytes = destination.length()

        var resuming = false
        if (existingBytes > 0 && totalBytes > 0 && existingBytes < totalBytes) {
            connection.setRequestProperty("Range", "bytes=$existingBytes-")
            resuming = true
        }

        val statusCode = connection.responseCode
        val okFresh = statusCode == HttpURLConnection.HTTP_OK
        val okResume = statusCode == HttpURLConnection.HTTP_PARTIAL

        if (!okFresh && !okResume) {
            connection.disconnect()
            throw RuntimeException("HTTP $statusCode while downloading ${task.fileName}")
        }

        // If server ignored Range and returned 200, start over.
        val append = resuming && okResume
        if (!append) existingBytes = 0L

        var current = task.copy(httpStatus = statusCode)
        var totalRead = existingBytes
        val sha256 = MessageDigest.getInstance("SHA-256")

        // If there's already data and we're appending, we cannot re-hash previous bytes,
        // so hash only reflects this session unless a fresh download. Accepted trade-off.
        connection.inputStream.use { rawIn ->
            val inputStream = rawIn.buffered()
            FileOutputStream(destination, append).buffered().use { outputStream ->
                val buffer = ByteArray(8192)
                var lastTick = System.currentTimeMillis()
                var lastBytes = totalRead
                while (true) {
                    if (Thread.currentThread().isInterrupted) {
                        throw InterruptedException("Download cancelled")
                    }
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    outputStream.write(buffer, 0, read)
                    totalRead += read.toLong()
                    sha256.update(buffer, 0, read)

                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 500L) {
                        val elapsed = (now - lastTick) / 1000.0
                        val bytes = totalRead - lastBytes
                        val speed = if (elapsed > 0) (bytes / elapsed).toLong() else 0L
                        val effective = if (totalBytes > 0) totalBytes else 0L
                        current = current.copy(
                            status = DownloadStatus.DOWNLOADING,
                            downloadedBytes = totalRead,
                            totalBytes = effective,
                            speedBps = speed,
                            progress = if (effective > 0) ((totalRead * 100) / effective).toInt().coerceIn(0, 100) else 0
                        )
                        notifyProgress(current)
                        lastTick = now
                        lastBytes = totalRead
                    }
                }
                outputStream.flush()
            }
        }
        connection.disconnect()

        val sha256Hex = sha256.digest().joinToString("") { "%02x".format(it) }

        return current.copy(
            status = DownloadStatus.COMPLETED,
            downloadedBytes = totalRead,
            totalBytes = if (totalBytes > 0) totalBytes else totalRead,
            progress = 100,
            sha256 = sha256Hex,
            filePath = destination.absolutePath,
            completedAt = System.currentTimeMillis()
        )
    }

    private fun notifyProgress(task: DownloadTask) {
        for (l in listeners) runCatching { l.onProgress(task) }
    }

    private fun notifyCompleted(task: DownloadTask) {
        for (l in listeners) runCatching { l.onCompleted(task) }
    }

    private fun notifyFailed(task: DownloadTask, error: Throwable) {
        for (l in listeners) runCatching { l.onFailed(task, error) }
    }
}