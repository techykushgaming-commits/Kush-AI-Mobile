package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

@Entity(tableName = "download_queue")
data class DownloadQueueEntity(
    @PrimaryKey val id: String,
    val modelName: String,
    val modelTag: String,
    val url: String,
    val fileName: String,
    val archHint: String = "unknown",
    val quantHint: String = "",
    val paramHint: String = "",
    val templateName: String = ChatTemplateType.AUTO.name,
    val status: String = DownloadStatus.QUEUED.name,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val queueOrder: Int = 0,
    val errorMessage: String? = null,
    val resultModelId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val progress: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Dao
interface DownloadQueueDao {
    @Query("SELECT * FROM download_queue ORDER BY queueOrder ASC, createdAt ASC")
    fun observeQueue(): Flow<List<DownloadQueueEntity>>

    @Query("SELECT * FROM download_queue ORDER BY queueOrder ASC, createdAt ASC")
    suspend fun getAll(): List<DownloadQueueEntity>

    @Query("SELECT * FROM download_queue WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadQueueEntity?

    @Query("SELECT * FROM download_queue WHERE fileName = :fileName LIMIT 1")
    suspend fun getByFileName(fileName: String): DownloadQueueEntity?

    @Query(
        "SELECT * FROM download_queue WHERE status = 'DOWNLOADING' OR status = 'QUEUED' " +
            "ORDER BY CASE WHEN status = 'DOWNLOADING' THEN 0 ELSE 1 END, queueOrder ASC, createdAt ASC LIMIT 1"
    )
    suspend fun getNextActiveOrQueued(): DownloadQueueEntity?

    @Query("SELECT COALESCE(MAX(queueOrder), 0) FROM download_queue")
    suspend fun getMaxOrder(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadQueueEntity)

    @Query(
        "UPDATE download_queue SET bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateProgress(
        id: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE download_queue SET status = :status, errorMessage = :errorMessage, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateStatus(
        id: String,
        status: String,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE download_queue SET status = 'COMPLETED', bytesDownloaded = :finalBytes, totalBytes = :finalBytes, " +
            "resultModelId = :resultModelId, errorMessage = NULL, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun markCompleted(
        id: String,
        finalBytes: Long,
        resultModelId: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE download_queue SET queueOrder = :queueOrder, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateOrder(
        id: String,
        queueOrder: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM download_queue WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_queue WHERE status = 'COMPLETED'")
    suspend fun clearCompleted()
}
