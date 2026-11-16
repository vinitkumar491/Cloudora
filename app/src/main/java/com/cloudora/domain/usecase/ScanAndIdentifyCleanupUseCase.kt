package com.cloudora.domain.usecase

import android.util.Log
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.VerificationStatus
import com.cloudora.domain.repository.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * High-performance, streaming verification for cleanup eligibility.
 *
 * - Does NOT load the entire media table into memory.
 * - Streams unverified files in batches of [BATCH_SIZE] from SQLite.
 * - Verifies files concurrently ([CONCURRENCY] parallel Drive requests) on [Dispatchers.IO].
 * - Immediately persists verification status to SQLite so progress is never lost.
 * - Emits live progress callbacks so UI stays responsive.
 */
class ScanAndIdentifyCleanupUseCase(
    private val mediaRepository: MediaRepository,
    private val verifyIntegrity: VerifyBackupIntegrityUseCase
) {
    companion object {
        private const val TAG = "ScanCleanupUseCase"
        private const val BATCH_SIZE = 50
        private const val CONCURRENCY = 8
        private const val MAX_VERIFY_PER_RUN = 500
    }

    suspend operator fun invoke(
        onProgress: (verifiedSoFar: Int, totalUnverified: Int) -> Unit = { _, _ -> }
    ): CleanupEligibility = withContext(Dispatchers.IO) {
        val totalToVerify = mediaRepository.getUnverifiedBackedUpCount()
        var checkedCount = 0
        val semaphore = Semaphore(CONCURRENCY)

        // Stream and verify unverified items in batches up to MAX_VERIFY_PER_RUN
        // to prevent API rate limiting and avoid keeping the screen waiting for hours on 50k+ files
        while (checkedCount < MAX_VERIFY_PER_RUN) {
            val batchLimit = minOf(BATCH_SIZE, MAX_VERIFY_PER_RUN - checkedCount)
            val batch = mediaRepository.getUnverifiedBackedUpBatch(batchLimit)
            if (batch.isEmpty()) break

            coroutineScope {
                batch.map { item ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val result = verifyIntegrity(item)
                            when (result) {
                                is IntegrityResult.Success -> {
                                    mediaRepository.updateVerificationResult(
                                        mediaId = item.mediaId,
                                        status = VerificationStatus.VERIFIED,
                                        checksum = result.verifiedMedia.sha256Checksum
                                    )
                                }
                                is IntegrityResult.Failed -> {
                                    Log.d(TAG, "File ${item.fileName} failed verification: ${result.reason}")
                                    mediaRepository.updateVerificationResult(
                                        mediaId = item.mediaId,
                                        status = VerificationStatus.FAILED,
                                        checksum = null
                                    )
                                }
                            }
                            checkedCount++
                            onProgress(checkedCount, totalToVerify)
                        }
                    }
                }.awaitAll()
            }
        }

        // Return verified items directly from DB
        mediaRepository.getEligibleForCleanup()
    }
}

