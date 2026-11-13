package com.cloudora.data.remote

import com.google.gson.annotations.SerializedName

data class DriveUser(
    @SerializedName("displayName") val displayName: String = "",
    @SerializedName("emailAddress") val emailAddress: String = "",
    @SerializedName("photoLink") val photoLink: String? = null
)

data class DriveStorageQuota(
    @SerializedName("limit") val limit: String? = null,
    @SerializedName("usage") val usage: String? = null,
    @SerializedName("usageInDrive") val usageInDrive: String? = null,
    @SerializedName("usageInDriveTrash") val usageInDriveTrash: String? = null
) {
    val limitBytes: Long get() = limit?.toLongOrNull() ?: (15L * 1024L * 1024L * 1024L)
    val usageBytes: Long get() = usage?.toLongOrNull() ?: 0L
    val availableBytes: Long get() = (limitBytes - usageBytes).coerceAtLeast(0L)
}

data class DriveAboutResponse(
    @SerializedName("user") val user: DriveUser = DriveUser(),
    @SerializedName("storageQuota") val storageQuota: DriveStorageQuota = DriveStorageQuota()
)

data class DriveFile(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("mimeType") val mimeType: String,
    @SerializedName("size") val size: String? = null,
    @SerializedName("sha256Checksum") val sha256Checksum: String? = null,
    @SerializedName("md5Checksum") val md5Checksum: String? = null,
    @SerializedName("thumbnailLink") val thumbnailLink: String? = null,
    @SerializedName("webViewLink") val webViewLink: String? = null,
    @SerializedName("createdTime") val createdTime: String? = null
) {
    val sizeBytes: Long get() = size?.toLongOrNull() ?: 0L
}

data class DriveFileListResponse(
    @SerializedName("files") val files: List<DriveFile> = emptyList(),
    @SerializedName("nextPageToken") val nextPageToken: String? = null
)

