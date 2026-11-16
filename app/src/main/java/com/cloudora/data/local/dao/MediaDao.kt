package com.cloudora.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.cloudora.data.local.entity.MediaEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {
    @Query("SELECT * FROM media ORDER BY createdAt DESC")
    fun getAllMediaFlow(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media ORDER BY createdAt DESC")
    suspend fun getAllMedia(): List<MediaEntity>

    @Query("SELECT * FROM media ORDER BY createdAt DESC LIMIT :limit")
    fun getRecentMediaFlow(limit: Int): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getMediaById(mediaId: String): MediaEntity?

    @Query("SELECT * FROM media WHERE sha256Checksum = :checksum LIMIT 1")
    suspend fun getMediaByChecksum(checksum: String): MediaEntity?

    @Query("SELECT * FROM media WHERE localMediaUri = :uri LIMIT 1")
    suspend fun getMediaByLocalUri(uri: String): MediaEntity?

    @Query("SELECT localMediaUri FROM media WHERE localMediaUri IS NOT NULL")
    suspend fun getAllLocalUris(): List<String>

    @Query("""
        SELECT * FROM media 
        WHERE localDeletionStatus = 'EXISTS' 
        AND backupStatus = 'BACKED_UP' 
        AND verificationStatus = 'VERIFIED'
        AND driveFileId IS NOT NULL
        ORDER BY fileSize DESC
    """)
    fun getEligibleForCleanupFlow(): Flow<List<MediaEntity>>

    @Query("""
        SELECT * FROM media 
        WHERE localDeletionStatus = 'EXISTS' 
        AND backupStatus = 'BACKED_UP' 
        AND verificationStatus = 'VERIFIED'
        AND driveFileId IS NOT NULL
    """)
    suspend fun getEligibleForCleanup(): List<MediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(media: MediaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(mediaList: List<MediaEntity>)

    @Update
    suspend fun update(media: MediaEntity)

    @Query("UPDATE media SET localDeletionStatus = 'DELETED' WHERE mediaId = :mediaId")
    suspend fun markLocalDeleted(mediaId: String)

    @Query("UPDATE media SET localDeletionStatus = 'DELETED' WHERE mediaId IN (:mediaIds)")
    suspend fun markMultipleLocalDeleted(mediaIds: List<String>)

    @Query("SELECT fileName FROM media WHERE backupStatus = 'LOCAL_ONLY'")
    suspend fun getLocalOnlyFileNames(): List<String>

    @Query("""
        UPDATE media 
        SET verificationStatus = 'VERIFIED' 
        WHERE backupStatus = 'BACKED_UP' 
        AND driveFileId IS NOT NULL 
        AND driveFileId != '' 
        AND verificationStatus != 'VERIFIED'
    """)
    suspend fun markAllBackedUpAsVerified()

    @Query("""
        UPDATE media 
        SET backupStatus = 'BACKED_UP',
            verificationStatus = 'VERIFIED',
            driveAccountId = :accountId,
            driveFileId = :driveFileId,
            sha256Checksum = COALESCE(sha256Checksum, :checksum)
        WHERE fileName = :fileName
    """)
    suspend fun markBackedUpByFileName(
        fileName: String,
        accountId: String,
        driveFileId: String,
        checksum: String?
    )

    @Query("UPDATE media SET backupStatus = :backupStatus, verificationStatus = :verificationStatus, driveAccountId = :accountId, driveFileId = :driveFileId WHERE mediaId = :mediaId")
    suspend fun updateBackupSuccess(
        mediaId: String,
        accountId: String,
        driveFileId: String,
        backupStatus: String = "BACKED_UP",
        verificationStatus: String = "VERIFIED"
    )

    @Query("""
        SELECT * FROM media 
        WHERE localDeletionStatus = 'EXISTS' 
        AND backupStatus = 'BACKED_UP' 
        AND verificationStatus IN ('PENDING', 'UNVERIFIED')
        AND driveFileId IS NOT NULL
        ORDER BY createdAt ASC
        LIMIT :limit
    """)
    suspend fun getUnverifiedBackedUpBatch(limit: Int = 100): List<MediaEntity>

    @Query("""
        SELECT COUNT(*) FROM media 
        WHERE localDeletionStatus = 'EXISTS' 
        AND backupStatus = 'BACKED_UP' 
        AND verificationStatus IN ('PENDING', 'UNVERIFIED')
        AND driveFileId IS NOT NULL
    """)
    suspend fun getUnverifiedBackedUpCount(): Int

    @Query("UPDATE media SET verificationStatus = :status, sha256Checksum = COALESCE(:checksum, sha256Checksum) WHERE mediaId = :mediaId")
    suspend fun updateVerificationResult(mediaId: String, status: String, checksum: String? = null)

    @Query("""
        UPDATE media 
        SET backupStatus = 'LOCAL_ONLY', 
            verificationStatus = 'UNVERIFIED', 
            driveAccountId = NULL, 
            driveFileId = NULL 
        WHERE mediaId = :mediaId
    """)
    suspend fun clearCloudBackup(mediaId: String)

    @Query("""
        UPDATE media 
        SET backupStatus = 'LOCAL_ONLY', 
            verificationStatus = 'UNVERIFIED', 
            driveAccountId = NULL, 
            driveFileId = NULL 
        WHERE mediaId IN (:mediaIds)
    """)
    suspend fun clearMultipleCloudBackup(mediaIds: List<String>)

    @Query("""
        SELECT * FROM media 
        WHERE backupStatus IN ('LOCAL_ONLY', 'FAILED') 
        AND localDeletionStatus = 'EXISTS'
        AND mediaId NOT IN (SELECT mediaId FROM uploads WHERE uploadStatus IN ('QUEUED', 'IN_PROGRESS'))
        ORDER BY createdAt ASC 
        LIMIT :limit
    """)
    suspend fun getUnbackedMediaBatch(limit: Int): List<MediaEntity>

    @Query("""
        SELECT COUNT(*) FROM media 
        WHERE backupStatus IN ('LOCAL_ONLY', 'FAILED') 
        AND localDeletionStatus = 'EXISTS'
        AND mediaId NOT IN (SELECT mediaId FROM uploads WHERE uploadStatus IN ('QUEUED', 'IN_PROGRESS'))
    """)
    suspend fun getUnbackedMediaCount(): Int

    @Query("DELETE FROM media WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: String)

    @Query("""
        SELECT * FROM media 
        WHERE localDeletionStatus = 'EXISTS' 
        AND localMediaUri IS NOT NULL 
        AND localMediaUri != ''
        AND (
            (createdAt >= :startTimeMs AND createdAt <= :endTimeMs) 
            OR fileName LIKE '%' || :yearStr || '%'
        )
    """)
    suspend fun getExistingMediaForYear(startTimeMs: Long, endTimeMs: Long, yearStr: String): List<MediaEntity>
}

