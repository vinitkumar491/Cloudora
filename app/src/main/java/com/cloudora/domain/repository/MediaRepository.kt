package com.cloudora.domain.repository

import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.MediaItem
import kotlinx.coroutines.flow.Flow

interface MediaRepository {
    fun getAllMediaFlow(): Flow<List<MediaItem>>
    suspend fun getAllMedia(): List<MediaItem>
    fun getRecentMediaFlow(limit: Int = 10): Flow<List<MediaItem>>
    suspend fun getMediaById(mediaId: String): MediaItem?
    suspend fun getUnbackedMediaBatch(limit: Int): List<MediaItem>
    suspend fun getUnbackedMediaCount(): Int
    suspend fun scanDeviceCameraMedia(): List<MediaItem>
    fun getEligibleForCleanupFlow(): Flow<CleanupEligibility>
    suspend fun getEligibleForCleanup(): CleanupEligibility
    suspend fun getUnverifiedBackedUpBatch(limit: Int = 100): List<MediaItem>
    suspend fun getUnverifiedBackedUpCount(): Int
    suspend fun updateVerificationResult(mediaId: String, status: com.cloudora.domain.model.VerificationStatus, checksum: String? = null)
    suspend fun markLocalDeleted(mediaIds: List<String>)
    suspend fun updateMedia(item: MediaItem)
    suspend fun insertMedia(items: List<MediaItem>)
    suspend fun deleteMedia(mediaId: String)
    suspend fun clearCloudBackup(mediaId: String)
    suspend fun clearMultipleCloudBackup(mediaIds: List<String>)
    suspend fun getBackedUpMediaForYear(year: Int): List<MediaItem>
}

