package com.cloudora.domain.usecase

import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.LocalStatus
import com.cloudora.domain.model.MediaType
import com.cloudora.domain.model.VerificationStatus
import com.cloudora.domain.repository.MediaRepository

class ScanAndIdentifyCleanupUseCase(
    private val mediaRepository: MediaRepository,
    private val verifyIntegrity: VerifyBackupIntegrityUseCase
) {
    suspend operator fun invoke(): CleanupEligibility {
        // Step 1: Scan local device camera media
        mediaRepository.scanDeviceCameraMedia()

        // Step 2: Compare local media with Cloudora's backup records
        val allMedia = mediaRepository.getAllMedia()

        val verifiedList = mutableListOf<com.cloudora.domain.model.MediaItem>()
        var photosCount = 0
        var videosCount = 0
        var totalBytes = 0L

        for (item in allMedia) {
            // Only consider items that still exist locally and are marked as backed up
            if (item.localStatus == LocalStatus.EXISTS && item.backupStatus == BackupStatus.BACKED_UP) {
                // If already verified or perform on-the-fly verification
                if (item.verificationStatus == VerificationStatus.VERIFIED) {
                    verifiedList.add(item)
                    totalBytes += item.fileSize
                    if (item.mediaType == MediaType.VIDEO) videosCount++ else photosCount++
                } else {
                    val verificationResult = verifyIntegrity(item)
                    if (verificationResult is IntegrityResult.Success) {
                        mediaRepository.updateMedia(verificationResult.verifiedMedia)
                        verifiedList.add(verificationResult.verifiedMedia)
                        totalBytes += item.fileSize
                        if (item.mediaType == MediaType.VIDEO) videosCount++ else photosCount++
                    }
                }
            }
        }

        return CleanupEligibility(
            eligibleFilesCount = verifiedList.size,
            eligiblePhotosCount = photosCount,
            eligibleVideosCount = videosCount,
            totalBytesToFree = totalBytes,
            verifiedItems = verifiedList
        )
    }
}

