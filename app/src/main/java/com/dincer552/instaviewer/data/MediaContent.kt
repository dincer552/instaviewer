package com.dincer552.instaviewer.data

import android.net.Uri
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey

/**
 * Represents media content saved in the user's history.
 * Extended with platform-specific metadata, thumbnails, and download info.
 */
@Entity(tableName = "media_content")
data class MediaContent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val platform: String,
    val title: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val mediaType: String = "video",
    val duration: Long = 0,
    val viewCount: Long = 0,
    val author: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val localPath: String? = null,
    val fileSize: Long = 0,

    /** SHA-256 hash of the video file if downloaded locally. */
    val sha256Hash: String? = null,

    /** Width of the video in pixels. */
    val videoWidth: Int? = null,

    /** Height of the video in pixels. */
    val videoHeight: Int? = null,

    /** Frame rate if available. */
    val frameRate: Float? = null,

    /** Video format/codec hint. */
    val videoCodec: String? = null,

    /** Audio codec hint. */
    val audioCodec: String? = null,

    /** Aspect ratio. */
    val aspectRatio: String? = null
)