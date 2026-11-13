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

            // Verify if there are connected Google accounts before queueing
            val connectedAccounts = container.accountRepository.getAllAccounts()
                .filter { it.connectionStatus.name == "CONNECTED" && it.availableQuota > 0 }

            if (connectedAccounts.isEmpty()) {
                Log.d(TAG, "No connected Google Drive accounts with available quota found.")
                return@withContext Result.success()
            }

            // Step 1: Scan camera media from device
            val scannedMedia = container.mediaRepository.scanDeviceCameraMedia()

            // Step 2: Filter media that is not yet backed up
            val unbackedMedia = scannedMedia.filter { item ->
                item.backupStatus == BackupStatus.LOCAL_ONLY || item.backupStatus == BackupStatus.FAILED
            }.filter { item ->
                when (item.mediaType) {
                    MediaType.IMAGE -> settings.backupPhotos
                    MediaType.VIDEO -> settings.backupVideos
                    else -> true
                }
            }.sortedByDescending { it.createdAt }

            // Step 3: Apply Dev Mode limit (4-5 files) or upload all in production mode
            val itemsToQueue = if (AppConfig.IS_DEVELOPMENT_MODE) {
                Log.i(TAG, "Development mode active: limiting auto-upload to ${AppConfig.DEV_MAX_FILES_TO_UPLOAD} camera files.")
                unbackedMedia.take(AppConfig.DEV_MAX_FILES_TO_UPLOAD)
            } else {
                Log.i(TAG, "Production mode active: uploading all ${unbackedMedia.size} camera files.")
                unbackedMedia
            }

            // Step 4: Queue items for upload
            var queuedCount = 0
            for (mediaItem in itemsToQueue) {
                container.backupRepository.queueMediaForUpload(
                    mediaId = mediaItem.mediaId,
                    fileName = mediaItem.fileName,
                    fileSize = mediaItem.fileSize
                )
                queuedCount++
            }

            Log.i(TAG, "Successfully queued $queuedCount camera media files for automatic backup.")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Error during automatic camera scan and upload: ${e.message}", e)
            Result.retry()
        }
    }
}

