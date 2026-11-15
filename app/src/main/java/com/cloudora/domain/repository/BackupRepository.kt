package com.cloudora.domain.repository

import com.cloudora.domain.model.UploadQueueItem
import kotlinx.coroutines.flow.Flow

interface BackupRepository {
    fun getAllUploadsFlow(): Flow<List<UploadQueueItem>>
    fun getActiveUploadsFlow(): Flow<List<UploadQueueItem>>
    suspend fun queueMediaForUpload(mediaId: String, fileName: String, fileSize: Long): String
    suspend fun queueBatchMediaForUpload(items: List<com.cloudora.domain.model.MediaItem>): Int
    suspend fun updateUploadProgress(uploadId: String, progress: Int)
    suspend fun markUploadCompleted(uploadId: String)
    suspend fun markUploadFailed(uploadId: String, error: String)
    suspend fun retryUpload(uploadId: String)
    suspend fun retryAllFailed()
    suspend fun pauseAllUploads()
    suspend fun resumeAllUploads()
    suspend fun clearCompletedUploads()
}

