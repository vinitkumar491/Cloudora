package com.cloudora.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.LocalStatus
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.VerificationStatus

@Entity(
    tableName = "media",
    indices = [
        Index("fileName"),
        Index("createdAt"),
        Index("backupStatus"),
        Index("verificationStatus"),
        Index("localDeletionStatus")
    ]
)
data class MediaEntity(
    @PrimaryKey
    val mediaId: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val sha256Checksum: String? = null,
    val driveAccountId: String? = null,
    val driveFileId: String? = null,
    val backupStatus: String = BackupStatus.LOCAL_ONLY.name,
    val verificationStatus: String = VerificationStatus.UNVERIFIED.name,
    val localMediaUri: String? = null,
    val localDeletionStatus: String = LocalStatus.EXISTS.name,
    val createdAt: Long = System.currentTimeMillis(),
    val thumbnailUri: String? = null
) {
    fun toDomain(driveAccountEmail: String? = null): MediaItem = MediaItem(
        mediaId = mediaId,
        fileName = fileName,
        mimeType = mimeType,
        fileSize = fileSize,
        sha256Checksum = sha256Checksum,
        driveAccountId = driveAccountId,
        driveFileId = driveFileId,
        backupStatus = try { BackupStatus.valueOf(backupStatus) } catch (e: Exception) { BackupStatus.LOCAL_ONLY },
        verificationStatus = try { VerificationStatus.valueOf(verificationStatus) } catch (e: Exception) { VerificationStatus.UNVERIFIED },
        localMediaUri = localMediaUri,
        localStatus = try { LocalStatus.valueOf(localDeletionStatus) } catch (e: Exception) { LocalStatus.EXISTS },
        createdAt = createdAt,
        thumbnailUri = thumbnailUri,
        driveAccountEmail = driveAccountEmail
    )

    companion object {
        fun fromDomain(item: MediaItem): MediaEntity = MediaEntity(
            mediaId = item.mediaId,
            fileName = item.fileName,
            mimeType = item.mimeType,
            fileSize = item.fileSize,
            sha256Checksum = item.sha256Checksum,
            driveAccountId = item.driveAccountId,
            driveFileId = item.driveFileId,
            backupStatus = item.backupStatus.name,
            verificationStatus = item.verificationStatus.name,
            localMediaUri = item.localMediaUri,
            localDeletionStatus = item.localStatus.name,
            createdAt = item.createdAt,
            thumbnailUri = item.thumbnailUri
        )
    }
}

