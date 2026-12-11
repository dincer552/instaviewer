package com.dincer552.instaviewer.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY timestamp DESC")
    fun getAllDownloads(): Flow<List<DownloadItem>>

    @Query("SELECT * FROM downloads WHERE status = 'downloading' OR status = 'pending' ORDER BY timestamp DESC")
    fun getActiveDownloads(): Flow<List<DownloadItem>>

    @Query("SELECT * FROM downloads WHERE status = 'completed' ORDER BY timestamp DESC")
    fun getCompletedDownloads(): Flow<List<DownloadItem>>

    @Query("SELECT * FROM downloads WHERE platform = :platform ORDER BY timestamp DESC")
    fun getDownloadsByPlatform(platform: String): Flow<List<DownloadItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(download: DownloadItem): Long

    @Update
    suspend fun update(download: DownloadItem)

    @Delete
    suspend fun delete(download: DownloadItem)

    @Query("DELETE FROM downloads")
    suspend fun deleteAll()

    @Query("UPDATE downloads SET progress = :progress, downloadedBytes = :downloaded, speed = :speed, status = :status WHERE id = :id")
    suspend fun updateProgress(id: Long, progress: Int, downloaded: Long, speed: Long, status: String)

    @Query("UPDATE downloads SET status = 'completed', filePath = :path, sha256Hash = :sha256, fileSize = :fileSize WHERE id = :id")
    suspend fun markCompleted(id: Long, path: String?, sha256: String?, fileSize: Long)

    @Query("UPDATE downloads SET status = 'failed', filePath = NULL WHERE id = :id")
    suspend fun markFailed(id: Long)

    @Query("UPDATE downloads SET status = 'cancelled' WHERE id = :id")
    suspend fun markCancelled(id: Long)

    @Query("UPDATE downloads SET fileName = :fileName WHERE id = :id")
    suspend fun updateFileName(id: Long, fileName: String)

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadItem?

    @Query("SELECT * FROM downloads WHERE url = :url AND status = 'downloading' LIMIT 1")
    suspend fun findDownloadingByUrl(url: String): DownloadItem?

    @Query("SELECT COUNT(*) FROM downloads WHERE url = :url AND (status = 'pending' OR status = 'downloading')")
    suspend fun countActiveByUrl(url: String): Int
}