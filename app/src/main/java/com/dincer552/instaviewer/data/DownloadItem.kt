package com.dincer552.instaviewer.data

import android.net.Uri
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey

/**
 * Represents a download item stored in the local database.
 * Extended with platform info, metadata, SHA-256 hash, and download progress.
 */
@Entity(tableName = "downloads")
data class DownloadItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val filePath: String? = null,
    val progress: Int = 0,
    val status: String = "pending",
    val fileSize: Long = 0,
    val downloadedBytes: Long = 0,
    val speed: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val mimeType: String? = null,

    /** Platform where the video was originally from. */
    val platform: String = "Direct Media",

    /** Video title from the source. */
    val title: String = "",

    /** Duration in seconds, if available. */
    val durationSeconds: Long = 0,

    /** SHA-256 hash of the downloaded file for integrity verification. */
    val sha256Hash: String? = null,

    /** Thumbnail/preview image URL, if available. */
    val thumbnailUrl: String? = null,

    /** Video duration from the source platform. */
    val videoDuration: Long = 0
)