package com.cloudora.domain.usecase

import com.cloudora.core.security.SecureTokenStorage
import com.cloudora.core.utils.ChecksumUtil
import com.cloudora.data.remote.GoogleDriveService
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.VerificationStatus
import com.cloudora.domain.repository.AccountRepository

sealed class IntegrityResult {
    data class Success(val verifiedMedia: MediaItem) : IntegrityResult()
    data class Failed(val reason: String) : IntegrityResult()
}

class VerifyBackupIntegrityUseCase(
    private val accountRepository: AccountRepository,
    private val driveService: GoogleDriveService,
    private val tokenStorage: SecureTokenStorage
) {
    suspend operator fun invoke(mediaItem: MediaItem): IntegrityResult {
        val driveFileId = mediaItem.driveFileId
        if (driveFileId.isNullOrBlank()) {
            return IntegrityResult.Failed("Drive file ID is missing")
        }

        val accountId = mediaItem.driveAccountId
        if (accountId.isNullOrBlank()) {
            return IntegrityResult.Failed("Backup record has no associated Google account")
        }

        val account = accountRepository.getAccountById(accountId)
        if (account == null) {
            return IntegrityResult.Failed("Associated account not found in connected accounts")
        }

        val authToken = tokenStorage.getAccountToken(accountId)
        if (authToken.isNullOrBlank()) {
            return IntegrityResult.Failed("No valid authorization token found for account ${account.email}")
        }

        // Step 3a: Query Google Drive API to confirm file exists and is accessible
        val remoteMetadata = try {
            driveService.getFileMetadata(authToken, driveFileId)
        } catch (e: Exception) {
            null
        } ?: return IntegrityResult.Failed("Drive file is not accessible or was deleted on cloud")

        // Step 3b: Verify file size
        if (remoteMetadata.sizeBytes > 0 && mediaItem.fileSize > 0) {
            if (remoteMetadata.sizeBytes != mediaItem.fileSize) {
                return IntegrityResult.Failed("File size mismatch: local ${mediaItem.fileSize} vs remote ${remoteMetadata.sizeBytes}")
            }
        }

        // Step 3c: Compare SHA-256 checksum if available remotely
        val remoteChecksum = remoteMetadata.sha256Checksum
        if (!remoteChecksum.isNullOrBlank() && mediaItem.sha256Checksum.isNotBlank()) {
            if (!ChecksumUtil.verifyChecksum(mediaItem.sha256Checksum, remoteChecksum)) {
                return IntegrityResult.Failed("Checksum verification failed: SHA-256 mismatch")
            }
        }

        val verifiedMedia = mediaItem.copy(
            verificationStatus = VerificationStatus.VERIFIED
        )
        return IntegrityResult.Success(verifiedMedia)
    }
}

