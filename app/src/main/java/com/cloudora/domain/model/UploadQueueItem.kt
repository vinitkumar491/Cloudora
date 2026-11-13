package com.cloudora.domain.model

enum class UploadStatus {
    QUEUED,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    PAUSED
}

data class UploadQueueItem(
    val uploadId: String,
    val mediaId: String,
    val fileName: String,
    val fileSize: Long,
    val accountId: String? = null,
    val targetAccountEmail: String? = null,
    val uploadStatus: UploadStatus = UploadStatus.QUEUED,
    val progressPercent: Int = 0,
    val retryCount: Int = 0,
    val errorMessage: String? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null
)

