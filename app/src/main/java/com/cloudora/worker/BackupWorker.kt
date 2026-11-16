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
import com.cloudora.data.local.entity.AccountEntity
import com.cloudora.data.local.entity.UploadEntity
import com.cloudora.data.remote.DriveFile
import com.cloudora.data.remote.GoogleDriveServiceImpl
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.ConnectionStatus
import com.cloudora.domain.model.UploadStatus
import com.cloudora.domain.model.VerificationStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private class CachedToken(val token: String, val fetchedAt: Long)

private class AuthUnavailableException(message: String) : Exception(message)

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
        const val CONCURRENCY_LIMIT = 4

        /** Google access tokens live ~60 min; refresh well before that. */
        private const val TOKEN_MAX_AGE_MS = 45L * 60L * 1000L

        /** Retries per file for 403/429/5xx/network errors (exponential backoff). */
        private const val MAX_UPLOAD_RETRIES = 3

        /** uploadFile() reads the whole file into RAM, so big files go one at a time. */
        private const val LARGE_FILE_BYTES = 25L * 1024L * 1024L

        /** Only one backup run per process; a second worker (periodic, retry) just exits. */
        private val runLock = Mutex()

        /**
         * APPEND_OR_REPLACE (not REPLACE): queueing a new photo no longer cancels uploads that
         * are already running; a fresh run starts after the current one finishes.
         */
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
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                workRequest
            )
        }

        private fun httpCode(e: Exception): Int? =
            Regex("""\b(\d{3}) - """).find(e.message ?: "")?.groupValues?.get(1)?.toIntOrNull()

        private fun isRetryable(code: Int?, e: Exception): Boolean =
            code == 403 || code == 429 || (code != null && code in 500..599) ||
                (code == null && e is IOException)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!runLock.tryLock()) {
            // Another run is active and keeps pulling from the queue, so nothing is lost.
            Log.i(TAG, "Another backup run is active; exiting.")
            return@withContext Result.success()
        }
        try {
            runBackup()
        } finally {
            runLock.unlock()
        }
    }

    private suspend fun runBackup(): Result {
        val database = CloudoraDatabase.getInstance(applicationContext)
        val uploadDao = database.uploadDao()
        val mediaDao = database.mediaDao()
        val accountDao = database.accountDao()
        val driveService = GoogleDriveServiceImpl()
        val tokenStorage = SecureTokenStorage(applicationContext)
        val googleAuthManager = GoogleAuthManager(applicationContext)

        val targetUploadId = inputData.getString(KEY_UPLOAD_ID)

        // We hold runLock, so no other worker is uploading: anything still IN_PROGRESS is a
        // leftover from a cancelled/killed run and would otherwise be stuck forever.
        if (targetUploadId == null) {
            uploadDao.resetInProgressToQueued()
        }

        val tokenCache = ConcurrentHashMap<String, CachedToken>()
        val folderCache = ConcurrentHashMap<String, String>()
        val tokenLock = Mutex()
        val quotaMutex = Mutex()
        val largeFileLock = Mutex()
        val gate = Semaphore(CONCURRENCY_LIMIT)

        val anyFailed = AtomicBoolean(false)
        val successCount = AtomicInteger(0)
        val triedMediaIds = Collections.synchronizedSet(mutableSetOf<String>())

        // ---- helpers ----------------------------------------------------------------------
        suspend fun tokenFor(account: AccountEntity, forceRefresh: Boolean = false): String? =
            tokenLock.withLock {
                val now = System.currentTimeMillis()
                val cached = tokenCache[account.accountId]
                if (!forceRefresh && cached != null && now - cached.fetchedAt < TOKEN_MAX_AGE_MS) {
                    return@withLock cached.token
                }
                when (val outcome = googleAuthManager.authorizeAccount(account.email)) {
                    is AuthAuthorizeOutcome.Success -> {
                        tokenStorage.saveAccountToken(account.accountId, outcome.accessToken)
                        tokenCache[account.accountId] = CachedToken(outcome.accessToken, now)
                        outcome.accessToken
                    }
                    else -> {
                        val stored = tokenStorage.getAccountToken(account.accountId)
                        if (!forceRefresh && !stored.isNullOrBlank()) {
                            tokenCache[account.accountId] = CachedToken(stored, now)
                        }
                        stored
                    }
                }
            }

        suspend fun folderFor(account: AccountEntity, token: String): String? {
            folderCache[account.accountId]?.let { return it }
            return try {
                val persisted = tokenStorage.getFolderId(account.accountId)
                val id = if (!persisted.isNullOrBlank()) persisted else {
                    driveService.getOrCreateFolder(token, "Cloudora").also {
                        tokenStorage.saveFolderId(account.accountId, it)
                    }
                }
                folderCache[account.accountId] = id
                id
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not get/create Cloudora folder, uploading to root: ${e.message}")
                null
            }
        }

        // Pick the emptiest account and reserve the bytes immediately so parallel uploads
        // can't double-book it.
        suspend fun reserveAccount(size: Long): AccountEntity? = quotaMutex.withLock {
            val buffer = AppConfig.MIN_FREE_STORAGE_BUFFER_BYTES
            val acc = accountDao.getAllAccounts()
                .filter { it.connectionStatus == ConnectionStatus.CONNECTED.name && (it.availableQuota - size) >= buffer }
                .maxByOrNull { it.availableQuota }
                ?: return@withLock null
            val newUsed = acc.usedQuota + size
            accountDao.updateQuota(acc.accountId, newUsed, (acc.totalQuota - newUsed).coerceAtLeast(0L))
            acc
        }

        suspend fun refundQuota(accountId: String, size: Long) = quotaMutex.withLock {
            val cur = accountDao.getAccountById(accountId) ?: return@withLock
            val used = (cur.usedQuota - size).coerceAtLeast(0L)
            accountDao.updateQuota(cur.accountId, used, (cur.totalQuota - used).coerceAtLeast(0L))
        }

        // ---- one file ---------------------------------------------------------------------
        suspend fun uploadOne(
            uploadItem: UploadEntity,
            records: MutableList<UploadRecord>,
            lastAuthInfo: AtomicReference<Pair<String, String?>?>
        ) {
            val media = mediaDao.getMediaById(uploadItem.mediaId)
            if (media == null) {
                Log.e(TAG, "Local media not found for upload ID ${uploadItem.uploadId}")
                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, "Local media not found")
                return
            }

            val account = reserveAccount(media.fileSize)
            if (account == null) {
                val msg = "No Google accounts with sufficient available storage (minimum 100MB buffer required)"
                Log.e(TAG, msg)
                uploadDao.updateError(uploadItem.uploadId, UploadStatus.FAILED.name, msg)
                mediaDao.insertOrUpdate(media.copy(backupStatus = BackupStatus.FAILED.name))
                anyFailed.set(true)
                return
            }

            // From here on, the quota is reserved: every exit path must refund unless it succeeds.
            try {
                uploadDao.updateProgress(uploadItem.uploadId, UploadStatus.IN_PROGRESS.name, 10)

                var token: String = tokenFor(account)
                    ?: throw AuthUnavailableException("No valid Drive auth token available for ${account.email}")

                val uriString = media.localMediaUri
                if (uriString.isNullOrBlank()) {
                    throw IllegalStateException("Local media URI is missing for ${media.fileName}")
                }

                val folderId = folderFor(account, token)

                suspend fun attemptUpload(authToken: String): DriveFile {
                    val stream = applicationContext.contentResolver.openInputStream(Uri.parse(uriString))
                        ?: throw IllegalStateException("Failed to open input stream for $uriString")
                    return stream.use {
                        driveService.uploadFile(
                            authToken = authToken,
                            name = media.fileName,
                            mimeType = media.mimeType,
                            contentStream = it,
                            contentLength = media.fileSize,
                            parentFolderId = folderId
                        )
                    }
                }

                suspend fun uploadWithRetry(): DriveFile {
                    var attempt = 0
                    var refreshed = false
                    while (true) {
                        try {
                            return attemptUpload(token)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val code = httpCode(e)
                            when {
                                // Expired token: refresh once and retry this file.
                                code == 401 && !refreshed -> {
                                    refreshed = true
                                    token = tokenFor(account, forceRefresh = true) ?: throw e
                                }
                                // Rate limit / server hiccup / network blip: back off and retry.
                                isRetryable(code, e) && attempt < MAX_UPLOAD_RETRIES -> {
                                    attempt++
                                    delay((1000L shl attempt) + (0..500).random())
                                }
                                else -> throw e
                            }
                        }
                    }
                }

                val driveFile = if (media.fileSize > LARGE_FILE_BYTES) {
                    largeFileLock.withLock { uploadWithRetry() }
                } else {
                    uploadWithRetry()
                }

                val sha256 = media.sha256Checksum?.ifBlank { null }
                    ?: driveFile.sha256Checksum?.ifBlank { null }

                mediaDao.insertOrUpdate(
                    media.copy(
                        driveAccountId = account.accountId,
                        driveFileId = driveFile.id,
                        backupStatus = BackupStatus.BACKED_UP.name,
                        verificationStatus = VerificationStatus.VERIFIED.name,
                        sha256Checksum = sha256,
                        thumbnailUri = driveFile.thumbnailLink
                    )
                )

                uploadDao.insertOrUpdate(
                    uploadItem.copy(
                        accountId = account.accountId,
                        uploadStatus = UploadStatus.COMPLETED.name,
                        progressPercent = 100,
                        uploadCompletedAt = System.currentTimeMillis()
                    )
                )

                records.add(
                    UploadRecord(
                        mediaId = media.mediaId,
                        fileName = media.fileName,
                        fileSize = media.fileSize,
                        mimeType = media.mimeType,
                        driveFileId = driveFile.id,
                        driveAccountId = account.accountId,
                        driveAccountEmail = account.email,
                        sha256Checksum = sha256,
                        uploadedAt = System.currentTimeMillis()
                    )
                )
                lastAuthInfo.set(Pair(token, folderId))
                successCount.incrementAndGet()
            } catch (e: CancellationException) {
                // Worker stopped/replaced mid-upload: put the file back in the queue and give the
                // quota back. NonCancellable so the cleanup itself isn't cancelled.
                withContext(NonCancellable) {
                    uploadDao.updateProgress(uploadItem.uploadId, UploadStatus.QUEUED.name, 0)
                    refundQuota(account.accountId, media.fileSize)
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Upload failed for ${media.fileName}: ${e.message}", e)
                // Only a 401 that survived a token refresh (or no token at all) means the account
                // needs re-auth. A 403 is usually a rate limit, not an expired account.
                if (httpCode(e) == 401 || e is AuthUnavailableException) {
                    accountDao.updateConnectionStatus(account.accountId, ConnectionStatus.EXPIRED.name)
                    tokenCache.remove(account.accountId)
                }
                uploadDao.updateError(
                    uploadItem.uploadId,
                    UploadStatus.FAILED.name,
                    e.message ?: "Upload encountered an error"
                )
                mediaDao.insertOrUpdate(
                    media.copy(
                        backupStatus = BackupStatus.FAILED.name,
                        verificationStatus = VerificationStatus.FAILED.name
                    )
                )
                refundQuota(account.accountId, media.fileSize)
                anyFailed.set(true)
            }
        }

        // ---- main loop --------------------------------------------------------------------
        while (!isStopped) {
            val queuedUploads = if (targetUploadId != null) {
                uploadDao.getQueuedUploads(100).filter { it.uploadId == targetUploadId }
            } else {
                uploadDao.getQueuedUploads(BATCH_SIZE)
            }

            if (queuedUploads.isEmpty()) {
                if (!AppConfig.IS_DEVELOPMENT_MODE && targetUploadId == null) {
                    // Skip files this run already tried, otherwise FAILED media get re-queued
                    // forever (getUnbackedMediaBatch includes FAILED).
                    val unbacked = mediaDao.getUnbackedMediaBatch(500)
                        .filter { triedMediaIds.add(it.mediaId) }
                    if (unbacked.isNotEmpty()) {
                        uploadDao.insertAll(unbacked.map { item ->
                            UploadEntity(
                                uploadId = "up_" + UUID.randomUUID().toString().take(10),
                                mediaId = item.mediaId,
                                fileName = item.fileName,
                                fileSize = item.fileSize,
                                uploadStatus = UploadStatus.QUEUED.name,
                                progressPercent = 0,
                                uploadStartedAt = if (item.createdAt > 0) item.createdAt else System.currentTimeMillis()
                            )
                        })
                        Log.i(TAG, "Replenished queue with ${unbacked.size} items from unbacked media.")
                        continue
                    }
                }
                break
            }

            queuedUploads.forEach { triedMediaIds.add(it.mediaId) }

            val records = Collections.synchronizedList(mutableListOf<UploadRecord>())
            val lastAuthInfo = AtomicReference<Pair<String, String?>?>(null)

            coroutineScope {
                queuedUploads.map { item ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            if (!isStopped) uploadOne(item, records, lastAuthInfo)
                        }
                    }
                }.awaitAll()
            }

            if (records.isNotEmpty()) {
                try {
                    val auth = lastAuthInfo.get()
                    UploadRecordManager.saveBatchRecords(
                        context = applicationContext,
                        newRecords = records.toList(),
                        authToken = auth?.first,
                        parentFolderId = auth?.second,
                        driveService = driveService
                    )
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(TAG, "Error persisting batch upload records: ${e.message}", e)
                }
            }

            try {
                uploadDao.clearCompleted()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Error clearing completed uploads: ${e.message}")
            }

            if (targetUploadId != null) break
        }

        // ---- wrap up ----------------------------------------------------------------------
        val remainingInQueue = uploadDao.getQueuedUploadsCount()
        if (remainingInQueue > 0 && !isStopped) {
            Log.i(TAG, "$remainingInQueue items still queued. Scheduling continuation...")
            scheduleBatchedBackup(applicationContext)
        }

        return if (isStopped) {
            Result.retry()
        } else if (anyFailed.get() && successCount.get() == 0 && runAttemptCount < 3) {
            // Everything failed (offline, bad auth...): back off and try again later.
            Result.retry()
        } else {
            Result.success()
        }
    }
}
