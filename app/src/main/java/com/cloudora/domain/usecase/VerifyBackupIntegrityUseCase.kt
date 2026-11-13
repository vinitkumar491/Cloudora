package com.cloudora.domain.usecase

import android.content.Context
import android.net.Uri
import com.cloudora.core.security.TokenStorage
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
    private val tokenStorage: TokenStorage,
    private val context: Context? = null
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

        // Step 1: Query Google Drive API to confirm file exists and is accessible
        val remoteMetadata = try {
            driveService.getFileMetadata(authToken, driveFileId)
        } catch (e: Exception) {
            null
        } ?: return IntegrityResult.Failed("Drive file is not accessible or was deleted on cloud")

        // Step 2: Strict size check: local file size must match remote file size
        if (mediaItem.fileSize <= 0L || remoteMetadata.sizeBytes <= 0L || remoteMetadata.sizeBytes != mediaItem.fileSize) {
            return IntegrityResult.Failed("File size mismatch: local ${mediaItem.fileSize} vs remote ${remoteMetadata.sizeBytes}")
        }

        // Step 3: Checksum verification
        // Never mark VERIFIED if checksum is unknown or missing.
        val remoteSha256 = remoteMetadata.sha256Checksum?.ifBlank { null }
        val localSha256 = mediaItem.sha256Checksum?.ifBlank { null }
            ?: if (!mediaItem.localMediaUri.isNullOrBlank() && context != null) {
                ChecksumUtil.calculateSha256(context, Uri.parse(mediaItem.localMediaUri))
            } else null

        var isChecksumVerified = false

        if (!remoteSha256.isNullOrBlank() && !localSha256.isNullOrBlank()) {
            if (!ChecksumUtil.verifyChecksum(localSha256, remoteSha256)) {
                return IntegrityResult.Failed("Checksum verification failed: SHA-256 mismatch")
            }
            isChecksumVerified = true
        } else {
            // If remote has no SHA-256 (e.g. some video/audio types on Drive), fall back to MD5
            val remoteMd5 = remoteMetadata.md5Checksum?.ifBlank { null }
            if (!remoteMd5.isNullOrBlank() && !mediaItem.localMediaUri.isNullOrBlank() && context != null) {
                val localMd5 = ChecksumUtil.calculateMd5(context, Uri.parse(mediaItem.localMediaUri))
                if (!localMd5.isNullOrBlank()) {
                    if (!ChecksumUtil.verifyChecksum(localMd5, remoteMd5)) {
                        return IntegrityResult.Failed("Checksum verification failed: MD5 mismatch")
                    }
                    isChecksumVerified = true
                }
            }
        }

        // If neither SHA-256 nor MD5 could be proven identical, treat as unknown => NOT eligible
        if (!isChecksumVerified) {
            return IntegrityResult.Failed("Checksum unknown or unavailable: cannot prove backup identity")
        }

        val verifiedMedia = mediaItem.copy(
            verificationStatus = VerificationStatus.VERIFIED,
            sha256Checksum = localSha256 ?: mediaItem.sha256Checksum
        )
        return IntegrityResult.Success(verifiedMedia)
    }
}
