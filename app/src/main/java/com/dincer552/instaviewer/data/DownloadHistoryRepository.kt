package com.dincer552.instaviewer.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "download_history")
data class DownloadHistoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val filePath: String,
    val platform: String,
    val title: String,
    val durationSeconds: Long,
    val fileSize: Long,
    val sha256Hash: String?,
    val completedAt: Long = System.currentTimeMillis()
)

@Dao
interface DownloadHistoryDao {
    @Query("SELECT * FROM download_history ORDER BY completedAt DESC")
    fun getAllHistory(): Flow<List<DownloadHistoryItem>>

    @Query("SELECT * FROM download_history WHERE platform = :platform ORDER BY completedAt DESC")
    fun getHistoryByPlatform(platform: String): Flow<List<DownloadHistoryItem>>

    @Query("SELECT * FROM download_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadHistoryItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: DownloadHistoryItem): Long

    @Update
    suspend fun update(history: DownloadHistoryItem)

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM download_history")
    suspend fun clearAll()
}

class DownloadHistoryRepository(private val dao: DownloadHistoryDao) {
    fun getHistory(): Flow<List<DownloadHistoryItem>> = dao.getAllHistory()

    suspend fun addToHistory(item: DownloadHistoryItem) = dao.insert(item)

    suspend fun rename(id: Long, newName: String) {
        dao.getById(id)?.let { dao.update(it.copy(fileName = newName)) }
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clearAll()
}