package com.cloudora.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cloudora.core.config.AppConfig
import com.cloudora.core.di.AppContainer
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CameraScanWorker automatically detects newly captured photos and videos from the camera
 * roll and queues them into Cloudora's backup pipeline.
 *
 * In Development mode ([AppConfig.IS_DEVELOPMENT_MODE] = true), it queues a safe test batch
 * of at most [AppConfig.DEV_MAX_FILES_TO_UPLOAD] (4-5 files).
 * When switched to production mode, it queues all unbacked camera media files.
 */
class CameraScanWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "CameraScanWorker"
        const val TAG_CAMERA_SCAN = "cloudora_camera_scan_worker"

        fun scheduleImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<CameraScanWorker>()
                .setConstraints(constraints)
                .addTag(TAG_CAMERA_SCAN)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "cloudora_camera_scan_work",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val container = AppContainer(applicationContext)
            val settings = container.settingsRepository.getBackupPreferences()

            if (!settings.isAutoBackupEnabled) {
                Log.d(TAG, "Automatic backup is disabled by user settings; skipping scan.")
                return@withContext Result.success()
            }

            // Verify if there are connected Google accounts with at least 100MB free storage buffer before queueing
            val connectedAccounts = container.accountRepository.getAllAccounts()
                .filter { it.connectionStatus.name == "CONNECTED" && it.availableQuota > AppConfig.MIN_FREE_STORAGE_BUFFER_BYTES }

            if (connectedAccounts.isEmpty()) {
                Log.d(TAG, "No connected Google Drive accounts with > 100MB available quota found.")
                return@withContext Result.success()
            }

            // Step 1: Scan camera and device media into database
            container.mediaRepository.scanDeviceCameraMedia()

            // Step 2: Keep the active upload queue bounded (buffer at most 500 queued items at a time)
            // This prevents SQLite CursorWindow crashes and OutOfMemoryError when handling 100,000+ files.
            val database = com.cloudora.data.local.CloudoraDatabase.getInstance(applicationContext)
            val uploadDao = database.uploadDao()
            val currentQueued = uploadDao.getQueuedUploadsCount()
            val maxQueueTarget = 500
            val neededToQueue = (maxQueueTarget - currentQueued).coerceAtLeast(0)

            if (neededToQueue > 0) {
                val batchLimit = if (AppConfig.IS_DEVELOPMENT_MODE) {
                    AppConfig.DEV_MAX_FILES_TO_UPLOAD
                } else {
                    neededToQueue
                }

                val unbackedBatch = container.mediaRepository.getUnbackedMediaBatch(batchLimit)
                    .filter { item ->
                        when (item.mediaType) {
                            MediaType.IMAGE -> settings.backupPhotos
                            MediaType.VIDEO -> settings.backupVideos
                            else -> true
                        }
                    }

                if (unbackedBatch.isNotEmpty()) {
                    val queuedCount = container.backupRepository.queueBatchMediaForUpload(unbackedBatch)
                    Log.i(TAG, "Successfully queued $queuedCount media files for automatic backup (queue size: ${currentQueued + queuedCount}).")
                } else {
                    Log.d(TAG, "All media files are already backed up or queued.")
                }
            } else {
                Log.d(TAG, "Upload queue already has $currentQueued active items; skipping replenishment.")
            }

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Error during automatic camera scan and upload: ${e.message}", e)
            Result.retry()
        }
    }
}

