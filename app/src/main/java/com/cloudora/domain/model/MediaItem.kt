package com.cloudora.domain.model

enum class MediaType {
    IMAGE,
    VIDEO
}

enum class BackupStatus {
    LOCAL_ONLY,
    PENDING,
    UPLOADING,
    BACKED_UP,
    FAILED
}

enum class VerificationStatus {
    UNVERIFIED,
    PENDING,
    VERIFIED,
    FAILED
}

enum class LocalStatus {
    EXISTS,
    DELETED
}

data class MediaItem(
    val mediaId: String,
    val fileName: String,
    val mimeType: String,
    val mediaType: MediaType = if (mimeType.startsWith("video/")) MediaType.VIDEO else MediaType.IMAGE,
    val fileSize: Long,
    val sha256Checksum: String? = null,
    val driveAccountId: String? = null,
    val driveFileId: String? = null,
    val backupStatus: BackupStatus = BackupStatus.LOCAL_ONLY,
    val verificationStatus: VerificationStatus = VerificationStatus.UNVERIFIED,
    val localMediaUri: String? = null,
    val localStatus: LocalStatus = LocalStatus.EXISTS,
    val createdAt: Long = System.currentTimeMillis(),
    val thumbnailUri: String? = null,
    val driveAccountEmail: String? = null
) {
    val isEligibleForFreeUp: Boolean
        get() = localStatus == LocalStatus.EXISTS &&
                backupStatus == BackupStatus.BACKED_UP &&
                verificationStatus == VerificationStatus.VERIFIED &&
                !driveFileId.isNullOrBlank()
}

