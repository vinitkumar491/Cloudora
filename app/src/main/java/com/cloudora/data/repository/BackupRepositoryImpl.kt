package com.cloudora.data.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cloudora.data.local.dao.AccountDao
import com.cloudora.data.local.dao.MediaDao
import com.cloudora.data.local.dao.UploadDao
import com.cloudora.data.local.entity.UploadEntity
import com.cloudora.domain.model.UploadQueueItem
import com.cloudora.domain.model.UploadStatus
import com.cloudora.domain.repository.BackupRepository
import com.cloudora.worker.BackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit

class BackupRepositoryImpl(
    private val context: Context,
    private val uploadDao: UploadDao,
    private val mediaDao: MediaDao,
    private val accountDao: AccountDao
) : BackupRepository {

    override fun getAllUploadsFlow(): Flow<List<UploadQueueItem>> {
        return uploadDao.getAllUploadsFlow().map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            entities.map { it.toDomain(it.accountId?.let { id -> accountMap[id] }) }
        }
    }

    override fun getActiveUploadsFlow(): Flow<List<UploadQueueItem>> {
        return uploadDao.getActiveUploadsFlow().map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            entities.map { it.toDomain(it.accountId?.let { id -> accountMap[id] }) }
        }
    }

    override suspend fun queueMediaForUpload(mediaId: String, fileName: String, fileSize: Long): String =
        withContext(Dispatchers.IO) {
            val uploadId = "up_" + UUID.randomUUID().toString().take(10)
            val entity = UploadEntity(
                uploadId = uploadId,
                mediaId = mediaId,
                fileName = fileName,
                fileSize = fileSize,
                uploadStatus = UploadStatus.QUEUED.name,
                progressPercent = 0,
                uploadStartedAt = System.currentTimeMillis()
            )
            uploadDao.insertOrUpdate(entity)
            BackupWorker.scheduleBatchedBackup(context)
            uploadId
        }

    override suspend fun queueBatchMediaForUpload(items: List<com.cloudora.domain.model.MediaItem>): Int =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext 0

            val entities = items.map { item ->
                UploadEntity(
                    uploadId = "up_" + UUID.randomUUID().toString().take(10),
                    mediaId = item.mediaId,
                    fileName = item.fileName,
                    fileSize = item.fileSize,
                    uploadStatus = UploadStatus.QUEUED.name,
                    progressPercent = 0,
                    uploadStartedAt = System.currentTimeMillis()
                )
            }

            // Chunk inserts into batches of 500 to keep database performance optimal
            entities.chunked(500).forEach { chunk ->
                uploadDao.insertAll(chunk)
            }

            BackupWorker.scheduleBatchedBackup(context)
            entities.size
        }

    override suspend fun updateUploadProgress(uploadId: String, progress: Int) {
        withContext(Dispatchers.IO) {
            uploadDao.updateProgress(uploadId, UploadStatus.IN_PROGRESS.name, progress)
        }
    }

    override suspend fun markUploadCompleted(uploadId: String) {
        withContext(Dispatchers.IO) {
            uploadDao.updateProgress(uploadId, UploadStatus.COMPLETED.name, 100)
        }
    }

    override suspend fun markUploadFailed(uploadId: String, error: String) {
        withContext(Dispatchers.IO) {
            uploadDao.updateError(uploadId, UploadStatus.FAILED.name, error)
        }
    }

    override suspend fun retryUpload(uploadId: String) {
        withContext(Dispatchers.IO) {
            uploadDao.retryUpload(uploadId)
            val workRequest = OneTimeWorkRequestBuilder<BackupWorker>()
                .setInputData(workDataOf(BackupWorker.KEY_UPLOAD_ID to uploadId))
                .build()
            WorkManager.getInstance(context).enqueue(workRequest)
        }
    }

    override suspend fun retryAllFailed() {
        withContext(Dispatchers.IO) {
            uploadDao.retryAllFailed()
            val workRequest = OneTimeWorkRequestBuilder<BackupWorker>().build()
            WorkManager.getInstance(context).enqueue(workRequest)
        }
    }

    override suspend fun pauseAllUploads() {
        withContext(Dispatchers.IO) {
            uploadDao.pauseAllActive()
            WorkManager.getInstance(context).cancelAllWorkByTag(BackupWorker.TAG_BACKUP)
        }
    }

    override suspend fun resumeAllUploads() {
        withContext(Dispatchers.IO) {
            uploadDao.resumeAllPaused()
            val workRequest = OneTimeWorkRequestBuilder<BackupWorker>().build()
            WorkManager.getInstance(context).enqueue(workRequest)
        }
    }

    override suspend fun clearCompletedUploads() {
        withContext(Dispatchers.IO) {
            uploadDao.clearCompleted()
        }
    }
}
