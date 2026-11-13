package com.cloudora.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudora.data.local.CloudoraDatabase
import com.cloudora.domain.model.VerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = CloudoraDatabase.getInstance(applicationContext)
        val mediaDao = database.mediaDao()

        // Background integrity check for backed-up files
        val eligible = mediaDao.getEligibleForCleanup()
        for (item in eligible) {
            if (item.driveFileId.isNullOrBlank()) {
                mediaDao.insertOrUpdate(
                    item.copy(verificationStatus = VerificationStatus.FAILED.name)
                )
            }
        }

        Result.success()
    }

    companion object {
        const val TAG_CLEANUP = "cloudora_cleanup_worker"
    }
}

