package com.cloudora.worker

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cloudora.core.config.AppConfig
import com.cloudora.core.security.AuthAuthorizeOutcome
import com.cloudora.core.security.GoogleAuthManager
import com.cloudora.core.security.SecureTokenStorage
import com.cloudora.core.storage.UploadRecord
import com.cloudora.core.storage.UploadRecordManager
import com.cloudora.data.local.CloudoraDatabase
import com.cloudora.data.local.entity.UploadEntity
import com.cloudora.data.remote.GoogleDriveServiceImpl
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.UploadStatus
import com.cloudora.domain.model.VerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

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
        const val CONCURRENCY_LIMIT = 4 // Upload 4-5 files concurrently to maximize high-speed Wi-Fi

        fun scheduleBatchedBackup(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(constraints)
                .addTag(TAG_BACKUP)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_BATCH_WORK,
                ExistingWorkPolicy.REPLACE,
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

        val tokenCache = ConcurrentHashMap<String, String>()
        val folderCache = ConcurrentHashMap<String, String>()
        val quotaMutex = Mutex()
        val uploadSemaphore = Semaphore(CONCURRENCY_LIMIT)

        var anyFailed = false

        // Continuous processing loop: process batches of up to 100 files with 4-5 parallel uploads
        while (!isStopped) {
            val targetUploadId = inputData.getString(KEY_UPLOAD_ID)
            val queuedUploads = if (targetUploadId != null) {
                uploadDao.getQueuedUploads(100).filter { it.uploadId == targetUploadId }
            } else {
                uploadDao.getQueuedUploads(BATCH_SIZE)
            }

            if (queuedUploads.isEmpty()) {
                // If queue is empty, attempt to replenish from unbacked media in production mode
                if (!AppConfig.IS_DEVELOPMENT_MODE) {
                    val unbackedBatch = mediaDao.getUnbackedMediaBatch(500)
                    if (unbackedBatch.isNotEmpty()) {
                        val newEntities = unbackedBatch.map { item ->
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
                        uploadDao.insertAll(newEntities)
                        Log.i(TAG, "Replenished queue with ${newEntities.size} items from unbacked media.")
                        continue // Re-run loop with newly queued items
                    }
                }
                // No more items to upload
                break
            }

            val uploadedBatchRecords = Collections.synchronizedList(mutableListOf<UploadRecord>())
            val lastAuthInfo = AtomicReference<Pair<String, String?>?>()

            // Upload 4-5 photos concurrently
            coroutineScope {
                queuedUploads.map { uploadItem ->
                    async(Dispatchers.IO) {
                        if (isStopped) return@async

                        uploadSemaphore.withPermit {
                            if (isStopped) return@withPermit

                            val mediaEntity = mediaDao.getMediaById(uploadItem.mediaId)
                            if (mediaEntity == null) {
                                Log.e(TAG, "Local media not found for upload ID ${uploadItem.uploadId}")
                                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, "Local media not found")
                                return@withPermit
                            }

                            // Thread-safe account selection keeping at least 100MB free buffer
                            val destinationAccount = quotaMutex.withLock {
                                val safetyBuffer = AppConfig.MIN_FREE_STORAGE_BUFFER_BYTES
                                val accounts = accountDao.getAllAccounts()
                                    .filter { it.connectionStatus == ConnectionStatus.CONNECTED.name && ((it.availableQuota - mediaEntity.fileSize) >= safetyBuffer) }
                                    .sortedByDescending { it.availableQuota }

                                if (accounts.isEmpty()) {
                                    null
                                } else {
                                    val acc = accounts.first()
                                    // Reserve quota immediately so parallel tasks do not double-book
                                    val newUsed = acc.usedQuota + mediaEntity.fileSize
                                    val newAvailable = (acc.totalQuota - newUsed).coerceAtLeast(0L)
                                    accountDao.updateQuota(acc.accountId, newUsed, newAvailable)
                                    acc
                                }
                            }

                            if (destinationAccount == null) {
                                val errorMsg = "No Google accounts with sufficient available storage (minimum 100MB buffer required)"
                                Log.e(TAG, errorMsg)
                                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, errorMsg)
                                mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                                anyFailed = true
                                return@withPermit
                            }

                            // Fetch/cache fresh token for this account
                            val freshToken = tokenCache[destinationAccount.accountId] ?: run {
                                when (val outcome = googleAuthManager.authorizeAccount(destinationAccount.email)) {
                                    is AuthAuthorizeOutcome.Success -> {
                                        tokenStorage.saveAccountToken(destinationAccount.accountId, outcome.accessToken)
                                        tokenCache[destinationAccount.accountId] = outcome.accessToken
                                        outcome.accessToken
                                    }
                                    else -> {
                                        val t = tokenStorage.getAccountToken(destinationAccount.accountId)
                                        if (t != null) tokenCache[destinationAccount.accountId] = t
                                        t
                                    }
                                }
                            }

                            if (freshToken.isNullOrBlank()) {
                                val tokenErr = "No valid Drive auth token available for ${destinationAccount.email}"
                                Log.e(TAG, tokenErr)
                                accountDao.updateConnectionStatus(destinationAccount.accountId, ConnectionStatus.EXPIRED.name)
                                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, tokenErr)
                                mediaDao.insertOrUpdate(mediaEntity.copy(backupStatus = BackupStatus.FAILED.name))
                                // Refund reserved quota
                                quotaMutex.withLock {
                                    val cur = accountDao.getAccountById(destinationAccount.accountId)
                                    if (cur != null) {
                                        val refundUsed = (cur.usedQuota - mediaEntity.fileSize).coerceAtLeast(0L)
                                        accountDao.updateQuota(cur.accountId, refundUsed, (cur.totalQuota - refundUsed).coerceAtLeast(0L))
                                    }
                                }
                                anyFailed = true
                                return@withPermit
                            }

                            try {
                                uploadDao.updateProgress(uploadItem.uploadId, UploadStatus.IN_PROGRESS.name, 10)

                                val uriString = mediaEntity.localMediaUri
                                if (uriString.isNullOrBlank()) {
                                    throw IllegalStateException("Local media URI is missing for ${mediaEntity.fileName}")
                                }

                                val inputStream: InputStream = applicationContext.contentResolver.openInputStream(Uri.parse(uriString))
                                    ?: throw IllegalStateException("Failed to open input stream for $uriString")

                                // Fetch/cache Cloudora folder ID
                                val cloudoraFolderId = folderCache[destinationAccount.accountId] ?: run {
                                    try {
                                        val persisted = tokenStorage.getFolderId(destinationAccount.accountId)
                                        val fid = if (!persisted.isNullOrBlank()) {
                                            persisted
                                        } else {
                                            val created = driveService.getOrCreateFolder(freshToken, "Cloudora")
                                            tokenStorage.saveFolderId(destinationAccount.accountId, created)
                                            created
                                        }
                                        folderCache[destinationAccount.accountId] = fid
                                        fid
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Could not get/create Cloudora folder, uploading to root: ${e.message}")
                                        null
                                    }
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
                                            // Progress reported
                                        }
                                    )
                                }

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

                                uploadDao.insertOrUpdate(
                                    uploadItem.copy(
                                        accountId = destinationAccount.accountId,
                                        uploadStatus = UploadStatus.COMPLETED.name,
                                        progressPercent = 100,
                                        uploadCompletedAt = System.currentTimeMillis()
                                    )
                                )

                                uploadedBatchRecords.add(
                                    UploadRecord(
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
                                lastAuthInfo.set(Pair(freshToken, cloudoraFolderId))
                            } catch (e: Exception) {
                                Log.e(TAG, "Upload failed for ${mediaEntity.fileName}: ${e.message}", e)
                                val isAuthError = e.message?.contains("401") == true || e.message?.contains("403") == true
                                if (isAuthError) {
                                    accountDao.updateConnectionStatus(destinationAccount.accountId, ConnectionStatus.EXPIRED.name)
                                    tokenCache.remove(destinationAccount.accountId)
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
                                // Refund reserved quota
                                quotaMutex.withLock {
                                    val cur = accountDao.getAccountById(destinationAccount.accountId)
                                    if (cur != null) {
                                        val refundUsed = (cur.usedQuota - mediaEntity.fileSize).coerceAtLeast(0L)
                                        accountDao.updateQuota(cur.accountId, refundUsed, (cur.totalQuota - refundUsed).coerceAtLeast(0L))
                                    }
                                }
                                anyFailed = true
                            }
                        }
                    }
                }.awaitAll()
            }

            // Persist upload records to both public external storage (Documents/Cloudora) and Google Drive
            if (uploadedBatchRecords.isNotEmpty()) {
                try {
                    val auth = lastAuthInfo.get()
                    UploadRecordManager.saveBatchRecords(
                        context = applicationContext,
                        newRecords = uploadedBatchRecords,
                        authToken = auth?.first,
                        parentFolderId = auth?.second,
                        driveService = driveService
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Error persisting batch upload records: ${e.message}", e)
                }
            }

            // Clean up completed upload entries to prevent uploads table from growing unbounded
            try {
                uploadDao.clearCompleted()
            } catch (e: Exception) {
                Log.w(TAG, "Error clearing completed uploads: ${e.message}")
            }

            // If a single specific upload ID was targeted, finish immediately
            if (targetUploadId != null) break
        }

        // Check if more work remains and ensure it continues
        val remainingInQueue = uploadDao.getQueuedUploadsCount()
        val unbackedCount = if (!AppConfig.IS_DEVELOPMENT_MODE) mediaDao.getUnbackedMediaCount() else 0
        if ((remainingInQueue > 0 || unbackedCount > 0) && !isStopped) {
            Log.i(TAG, "Remaining items: $remainingInQueue in queue, $unbackedCount unbacked. Scheduling continuation...")
            scheduleBatchedBackup(applicationContext)
        }

        if (isStopped) {
            Result.retry()
        } else if (anyFailed && runAttemptCount < 3) {
            Result.retry()
        } else {
            Result.success()
        }
    }
}
