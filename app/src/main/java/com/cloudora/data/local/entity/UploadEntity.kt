package com.cloudora.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cloudora.domain.model.UploadQueueItem
import com.cloudora.domain.model.UploadStatus

@Entity(tableName = "uploads")
data class UploadEntity(
    @PrimaryKey
    val uploadId: String,
    val mediaId: String,
    val fileName: String,
    val fileSize: Long,
    val accountId: String? = null,
    val uploadStatus: String = UploadStatus.QUEUED.name,
    val progressPercent: Int = 0,
    val retryCount: Int = 0,
    val errorMessage: String? = null,
    val uploadStartedAt: Long? = null,
    val uploadCompletedAt: Long? = null
) {
    fun toDomain(targetEmail: String? = null): UploadQueueItem = UploadQueueItem(
        uploadId = uploadId,
        mediaId = mediaId,
        fileName = fileName,
        fileSize = fileSize,
        accountId = accountId,
        targetAccountEmail = targetEmail,
        uploadStatus = try { UploadStatus.valueOf(uploadStatus) } catch (e: Exception) { UploadStatus.QUEUED },
        progressPercent = progressPercent,
        retryCount = retryCount,
        errorMessage = errorMessage,
        startedAt = uploadStartedAt,
        completedAt = uploadCompletedAt
    )

    companion object {
        fun fromDomain(item: UploadQueueItem): UploadEntity = UploadEntity(
            uploadId = item.uploadId,
            mediaId = item.mediaId,
            fileName = item.fileName,
            fileSize = item.fileSize,
            accountId = item.accountId,
            uploadStatus = item.uploadStatus.name,
            progressPercent = item.progressPercent,
            retryCount = item.retryCount,
            errorMessage = item.errorMessage,
            uploadStartedAt = item.startedAt,
            uploadCompletedAt = item.completedAt
        )
    }
}

