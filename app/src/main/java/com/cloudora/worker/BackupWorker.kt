package com.cloudora.worker

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudora.core.security.AuthAuthorizeOutcome
import com.cloudora.core.security.GoogleAuthManager
import com.cloudora.core.security.SecureTokenStorage
import com.cloudora.data.local.CloudoraDatabase
import com.cloudora.data.local.entity.MediaEntity
import com.cloudora.data.local.entity.UploadEntity
import com.cloudora.data.remote.GoogleDriveServiceImpl
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.UploadStatus
import com.cloudora.domain.model.VerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID

class BackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val TAG = "BackupWorker"
        const val KEY_UPLOAD_ID = "key_upload_id"
        const val KEY_MEDIA_ID = "key_media_id"
        const val TAG_BACKUP = "cloudora_backup_worker"
        const val UNIQUE_BATCH_WORK = "cloudora_batched_backup_work"
        const val BATCH_SIZE = 100

        fun scheduleBatchedBackup(context: Context) {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()

            val workRequest = androidx.work.OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(constraints)
                .addTag(TAG_BACKUP)
                .build()

            androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_BATCH_WORK,
                androidx.work.ExistingWorkPolicy.KEEP,
                workRequest
            )
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = CloudoraDatabase.getInstance(applicationContext)
        val uploadDao = database.uploadDao()
        val mediaDao = database.mediaDao()
        val accountDao = database.accountDao()
        val driveService = GoogleDriveServiceImpl()
        val tokenStorage = SecureTokenStorage(applicationContext)
        val googleAuthManager = GoogleAuthManager(applicationContext)

        val targetUploadId = inputData.getString(KEY_UPLOAD_ID)
        val queuedUploads = if (targetUploadId != null) {
            uploadDao.getQueuedUploads(100).filter { it.uploadId == targetUploadId }
        } else {
            uploadDao.getQueuedUploads(BATCH_SIZE)
        }

        if (queuedUploads.isEmpty()) {
            return@withContext Result.success()
        }

        var anyFailed = false
        val uploadedBatchRecords = mutableListOf<com.cloudora.core.storage.UploadRecord>()
        var lastAuthToken: String? = null
        var lastFolderId: String? = null

        for (uploadItem in queuedUploads) {
            val mediaEntity = mediaDao.getMediaById(uploadItem.mediaId)
            if (mediaEntity == null) {
                Log.e(TAG, "Local media not found for upload ID ${uploadItem.uploadId}")
                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, "Local media not found")
                continue
            }

            // Step 1 & 2 of distribution algorithm: Select account with max available storage (keeping at least 100MB free buffer)
            val safetyBuffer = com.cloudora.core.config.AppConfig.MIN_FREE_STORAGE_BUFFER_BYTES
            val accounts = accountDao.getAllAccounts()
                .filter { it.connectionStatus == ConnectionStatus.CONNECTED.name && ((it.availableQuota - mediaEntity.fileSize) >= safetyBuffer) }
                .sortedByDescending { it.availableQuota }

            if (accounts.isEmpty()) {
                val errorMsg = "No Google accounts with sufficient available storage"
                Log.e(TAG, errorMsg)
                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, errorMsg)
                mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                anyFailed = true
                continue
            }

            val destinationAccount = accounts.first()

            // Fetch a fresh token before each upload
            val freshToken = when (val outcome = googleAuthManager.authorizeAccount(destinationAccount.email)) {
                is AuthAuthorizeOutcome.Success -> {
                    tokenStorage.saveAccountToken(destinationAccount.accountId, outcome.accessToken)
                    outcome.accessToken
                }
                else -> tokenStorage.getAccountToken(destinationAccount.accountId)
            }

            if (freshToken.isNullOrBlank()) {
                val tokenErr = "No valid Drive auth token available for ${destinationAccount.email}"
                Log.e(TAG, tokenErr)
                accountDao.updateConnectionStatus(destinationAccount.accountId, ConnectionStatus.EXPIRED.name)
                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, tokenErr)
                mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                anyFailed = true
                continue
            }

            try {
                uploadDao.updateProgress(uploadItem.uploadId, UploadStatus.IN_PROGRESS.name, 10)

                val uriString = mediaEntity.localMediaUri
                if (uriString.isNullOrBlank()) {
                    val uriErr = "Local media URI is missing for ${mediaEntity.fileName}"
                    Log.e(TAG, uriErr)
                    uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, uriErr)
                    mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                    anyFailed = true
                    continue
                }

                val inputStream: InputStream? = try {
                    applicationContext.contentResolver.openInputStream(Uri.parse(uriString))
                } catch (e: Exception) {
                    Log.e(TAG, "Cannot open stream for $uriString", e)
                    null
                }

                if (inputStream == null) {
                    val streamErr = "Failed to open input stream for $uriString"
                    Log.e(TAG, streamErr)
                    uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, streamErr)
                    mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                    anyFailed = true
                    continue
                }

                // Retrieve persisted folder ID for this account or search/create once
                val cloudoraFolderId = try {
                    val persisted = tokenStorage.getFolderId(destinationAccount.accountId)
                    if (!persisted.isNullOrBlank()) {
                        persisted
                    } else {
                        val folderId = driveService.getOrCreateFolder(freshToken, "Cloudora")
                        tokenStorage.saveFolderId(destinationAccount.accountId, folderId)
                        folderId
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not get/create Cloudora folder, uploading to root: ${e.message}")
                    null
                }

                val driveFile = inputStream.use { stream ->
                    driveService.uploadFile(
                        authToken = freshToken,
                        name = mediaEntity.fileName,
                        mimeType = mediaEntity.mimeType,
                        contentStream = stream,
                        contentLength = mediaEntity.fileSize,
                        parentFolderId = cloudoraFolderId,
                        onProgress = { percent ->
                            // Live progress
                        }
                    )
                }

                // Step 5: Store Drive file ID, account reference, and real checksum
                // VerificationStatus is set to PENDING (never automatically VERIFIED)
                val sha256 = mediaEntity.sha256Checksum?.ifBlank { null }
                    ?: driveFile.sha256Checksum?.ifBlank { null }

                mediaDao.insertOrUpdate(
                    mediaEntity.copy(
                        driveAccountId = destinationAccount.accountId,
                        driveFileId = driveFile.id,
                        backupStatus = BackupStatus.BACKED_UP.name,
                        verificationStatus = VerificationStatus.PENDING.name,
                        sha256Checksum = sha256,
                        thumbnailUri = driveFile.thumbnailLink
                    )
                )

                // Step 7: Update storage information
                val newUsed = destinationAccount.usedQuota + mediaEntity.fileSize
                val newAvailable = (destinationAccount.totalQuota - newUsed).coerceAtLeast(0L)
                accountDao.updateQuota(destinationAccount.accountId, newUsed, newAvailable)

                uploadDao.insertOrUpdate(
                    uploadItem.copy(
                        accountId = destinationAccount.accountId,
                        uploadStatus = UploadStatus.COMPLETED.name,
                        progressPercent = 100,
                        uploadCompletedAt = System.currentTimeMillis()
                    )
                )

                // Track uploaded record for persistent storage (which survives app uninstallation)
                uploadedBatchRecords.add(
                    com.cloudora.core.storage.UploadRecord(
                        mediaId = mediaEntity.mediaId,
                        fileName = mediaEntity.fileName,
                        fileSize = mediaEntity.fileSize,
                        mimeType = mediaEntity.mimeType,
                        driveFileId = driveFile.id,
                        driveAccountId = destinationAccount.accountId,
                        driveAccountEmail = destinationAccount.email,
                        sha256Checksum = sha256,
                        uploadedAt = System.currentTimeMillis()
                    )
                )
                lastAuthToken = freshToken
                lastFolderId = cloudoraFolderId
            } catch (e: Exception) {
                Log.e(TAG, "Upload failed for ${mediaEntity.fileName}: ${e.message}", e)
                val isAuthError = e.message?.contains("401") == true || e.message?.contains("403") == true
                if (isAuthError) {
                    accountDao.updateConnectionStatus(destinationAccount.accountId, ConnectionStatus.EXPIRED.name)
                }
                uploadDao.updateError(
                    uploadItem.uploadId,
                    UploadStatus.FAILED.name,
                    e.message ?: "Upload encountered an error"
                )
                mediaDao.insertOrUpdate(
                    mediaEntity.copy(
                        backupStatus = BackupStatus.FAILED.name,
                        verificationStatus = VerificationStatus.FAILED.name
                    )
                )
                anyFailed = true
            }
        }

        // Persist upload records to both public external storage (Documents/Cloudora) and Google Drive
        if (uploadedBatchRecords.isNotEmpty()) {
            try {
                com.cloudora.core.storage.UploadRecordManager.saveBatchRecords(
                    context = applicationContext,
                    newRecords = uploadedBatchRecords,
                    authToken = lastAuthToken,
                    parentFolderId = lastFolderId,
                    driveService = driveService
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error persisting batch upload records: ${e.message}", e)
            }
        }

        // 1. Clean up completed upload entries to prevent uploads table from growing unbounded
        try {
            uploadDao.clearCompleted()
        } catch (e: Exception) {
            Log.w(TAG, "Error clearing completed uploads: ${e.message}")
        }

        // 2. Replenish queue from unbacked media when queue level is low (< 100 items)
        val remainingInQueue = uploadDao.getQueuedUploadsCount()
        if (remainingInQueue < 100 && !com.cloudora.core.config.AppConfig.IS_DEVELOPMENT_MODE) {
            val unbackedBatch = mediaDao.getUnbackedMediaBatch(500)
            if (unbackedBatch.isNotEmpty()) {
                val newEntities = unbackedBatch.map { item ->
                    com.cloudora.data.local.entity.UploadEntity(
                        uploadId = "up_" + java.util.UUID.randomUUID().toString().take(10),
                        mediaId = item.mediaId,
                        fileName = item.fileName,
                        fileSize = item.fileSize,
                        uploadStatus = com.cloudora.domain.model.UploadStatus.QUEUED.name,
                        progressPercent = 0,
                        uploadStartedAt = System.currentTimeMillis()
                    )
                }
                uploadDao.insertAll(newEntities)
                Log.i(TAG, "Replenished queue with ${newEntities.size} items from unbacked media.")
            }
        }

        // 3. If there are more queued items (e.g. 100,000+ files), chain the next batch of 100
        val totalPending = uploadDao.getQueuedUploadsCount()
        if (totalPending > 0) {
            Log.i(TAG, "Completed batch of ${queuedUploads.size} files. $totalPending files remaining. Chaining next batch...")
            scheduleBatchedBackup(applicationContext)
        }

        if (anyFailed && runAttemptCount < 3) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
