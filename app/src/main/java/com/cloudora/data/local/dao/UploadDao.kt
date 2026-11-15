package com.cloudora.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.cloudora.data.local.entity.UploadEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadDao {
    // Bounded on purpose: the queue can hold 100,000+ rows. Loading them all into one Cursor
    // overflows CursorWindow/heap and crashed the app. The UI only needs a page of each status;
    // totals come from getActiveUploadsCountFlow().
    @Query("""
        SELECT * FROM (
            SELECT u.* FROM uploads u
            LEFT JOIN media m ON u.mediaId = m.mediaId
            WHERE u.uploadStatus IN ('IN_PROGRESS', 'QUEUED')
            ORDER BY COALESCE(m.createdAt, u.uploadStartedAt) ASC
            LIMIT 100
        )
        UNION ALL
        SELECT * FROM (SELECT * FROM uploads WHERE uploadStatus = 'FAILED' ORDER BY uploadStartedAt DESC LIMIT 500)
        UNION ALL
        SELECT * FROM (SELECT * FROM uploads WHERE uploadStatus = 'COMPLETED' ORDER BY uploadStartedAt DESC LIMIT 100)
        UNION ALL
        SELECT * FROM (SELECT * FROM uploads WHERE uploadStatus = 'PAUSED' LIMIT 1)
    """)
    fun getAllUploadsFlow(): Flow<List<UploadEntity>>

    @Query("""
        SELECT u.* FROM uploads u
        LEFT JOIN media m ON u.mediaId = m.mediaId
        WHERE u.uploadStatus IN ('QUEUED', 'IN_PROGRESS')
        ORDER BY COALESCE(m.createdAt, u.uploadStartedAt) ASC
        LIMIT 100
    """)
    fun getActiveUploadsFlow(): Flow<List<UploadEntity>>

    @Query("SELECT COUNT(*) FROM uploads WHERE uploadStatus IN ('QUEUED', 'IN_PROGRESS')")
    fun getActiveUploadsCountFlow(): Flow<Int>

    @Query("""
        SELECT u.* FROM uploads u
        LEFT JOIN media m ON u.mediaId = m.mediaId
        WHERE u.uploadStatus = 'QUEUED'
        ORDER BY COALESCE(m.createdAt, u.uploadStartedAt) ASC
        LIMIT :limit
    """)
    suspend fun getQueuedUploads(limit: Int = 100): List<UploadEntity>

    @Query("SELECT COUNT(*) FROM uploads WHERE uploadStatus = 'QUEUED'")
    suspend fun getQueuedUploadsCount(): Int

    @Query("SELECT * FROM uploads WHERE uploadStatus = 'FAILED'")
    suspend fun getFailedUploads(): List<UploadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(upload: UploadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(uploads: List<UploadEntity>)

    @Update
    suspend fun update(upload: UploadEntity)

    @Query("UPDATE uploads SET uploadStatus = :status, progressPercent = :progress WHERE uploadId = :uploadId")
    suspend fun updateProgress(uploadId: String, status: String, progress: Int)

    @Query("UPDATE uploads SET uploadStatus = :status, errorMessage = :error WHERE uploadId = :uploadId")
    suspend fun updateError(uploadId: String, status: String, error: String)

    @Query("UPDATE uploads SET uploadStatus = 'QUEUED', progressPercent = 0 WHERE uploadStatus = 'IN_PROGRESS'")
    suspend fun resetInProgressToQueued()

    @Query("UPDATE uploads SET uploadStatus = 'QUEUED', retryCount = retryCount + 1, errorMessage = null WHERE uploadId = :uploadId")
    suspend fun retryUpload(uploadId: String)

    @Query("UPDATE uploads SET uploadStatus = 'QUEUED', retryCount = retryCount + 1, errorMessage = null WHERE uploadStatus = 'FAILED'")
    suspend fun retryAllFailed()

    @Query("UPDATE uploads SET uploadStatus = 'PAUSED' WHERE uploadStatus IN ('QUEUED', 'IN_PROGRESS')")
    suspend fun pauseAllActive()

    @Query("UPDATE uploads SET uploadStatus = 'QUEUED' WHERE uploadStatus = 'PAUSED'")
    suspend fun resumeAllPaused()

    @Query("DELETE FROM uploads WHERE uploadId = :uploadId")
    suspend fun deleteById(uploadId: String)

    @Query("DELETE FROM uploads WHERE uploadStatus = 'COMPLETED'")
    suspend fun clearCompleted()
}

