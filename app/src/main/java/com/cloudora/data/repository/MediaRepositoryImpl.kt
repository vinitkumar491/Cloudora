package com.cloudora.data.repository

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.cloudora.core.utils.ChecksumUtil
import com.cloudora.data.local.dao.AccountDao
import com.cloudora.data.local.dao.MediaDao
import com.cloudora.data.local.entity.MediaEntity
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.LocalStatus
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.MediaType
import com.cloudora.domain.model.VerificationStatus
import com.cloudora.domain.repository.MediaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class MediaRepositoryImpl(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val accountDao: AccountDao
) : MediaRepository {

    override fun getAllMediaFlow(): Flow<List<MediaItem>> {
        return mediaDao.getAllMediaFlow().map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            entities.map { it.toDomain(driveAccountEmail = it.driveAccountId?.let { id -> accountMap[id] }) }
        }
    }

    override suspend fun getAllMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val entities = mediaDao.getAllMedia()
        val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
        entities.map { it.toDomain(driveAccountEmail = it.driveAccountId?.let { id -> accountMap[id] }) }
    }

    override fun getRecentMediaFlow(limit: Int): Flow<List<MediaItem>> {
        return mediaDao.getRecentMediaFlow(limit).map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            entities.map { it.toDomain(driveAccountEmail = it.driveAccountId?.let { id -> accountMap[id] }) }
        }
    }

    override suspend fun getMediaById(mediaId: String): MediaItem? = withContext(Dispatchers.IO) {
        val entity = mediaDao.getMediaById(mediaId) ?: return@withContext null
        val account = entity.driveAccountId?.let { accountDao.getAccountById(it) }
        entity.toDomain(driveAccountEmail = account?.email)
    }

    override suspend fun scanDeviceCameraMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val scannedItems = mutableListOf<MediaItem>()

        // 1. Scan Images
        val imageProjection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED
        )
        val imageUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val imageCursor = context.contentResolver.query(
            imageUri,
            imageProjection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )

        imageCursor?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)

            var count = 0
            while (cursor.moveToNext() && count < 100) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "IMG_$id.jpg"
                val mime = cursor.getString(mimeCol) ?: "image/jpeg"
                val size = cursor.getLong(sizeCol)
                val dateSec = cursor.getLong(dateCol)
                val contentUri = ContentUris.withAppendedId(imageUri, id)

                // Skip corrupted or 0-byte files
                if (size <= 0) {
                    continue
                }

                val existing = mediaDao.getMediaByLocalUri(contentUri.toString())
                if (existing == null) {
                    val checksum = ChecksumUtil.calculateSha256(context, contentUri)
                    val newItem = MediaItem(
                        mediaId = "local_img_$id",
                        fileName = name,
                        mimeType = mime,
                        fileSize = size,
                        sha256Checksum = checksum,
                        localMediaUri = contentUri.toString(),
                        createdAt = if (dateSec > 0) dateSec * 1000L else System.currentTimeMillis()
                    )
                    scannedItems.add(newItem)
                    mediaDao.insertOrUpdate(MediaEntity.fromDomain(newItem))
                }
                count++
            }
        }

        // 2. Scan Videos
        val videoProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED
        )
        val videoUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val videoCursor = context.contentResolver.query(
            videoUri,
            videoProjection,
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )

        videoCursor?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

            var count = 0
            while (cursor.moveToNext() && count < 50) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "VID_$id.mp4"
                val mime = cursor.getString(mimeCol) ?: "video/mp4"
                val size = cursor.getLong(sizeCol)
                val dateSec = cursor.getLong(dateCol)
                val contentUri = ContentUris.withAppendedId(videoUri, id)

                // Skip corrupted or 0-byte files
                if (size <= 0) {
                    continue
                }

                val existing = mediaDao.getMediaByLocalUri(contentUri.toString())
                if (existing == null) {
                    val checksum = ChecksumUtil.calculateSha256(context, contentUri)
                    val newItem = MediaItem(
                        mediaId = "local_vid_$id",
                        fileName = name,
                        mimeType = mime,
                        fileSize = size,
                        sha256Checksum = checksum,
                        localMediaUri = contentUri.toString(),
                        createdAt = if (dateSec > 0) dateSec * 1000L else System.currentTimeMillis()
                    )
                    scannedItems.add(newItem)
                    mediaDao.insertOrUpdate(MediaEntity.fromDomain(newItem))
                }
                count++
            }
        }

        getAllMedia()
    }

    override fun getEligibleForCleanupFlow(): Flow<CleanupEligibility> {
        return mediaDao.getEligibleForCleanupFlow().map { entities ->
            var photos = 0
            var videos = 0
            var totalBytes = 0L
            val domainList = entities.map {
                val domain = it.toDomain()
                totalBytes += domain.fileSize
                if (domain.mediaType == MediaType.VIDEO) videos++ else photos++
                domain
            }
            CleanupEligibility(
                eligibleFilesCount = domainList.size,
                eligiblePhotosCount = photos,
                eligibleVideosCount = videos,
                totalBytesToFree = totalBytes,
                verifiedItems = domainList
            )
        }
    }

    override suspend fun getEligibleForCleanup(): CleanupEligibility = withContext(Dispatchers.IO) {
        val entities = mediaDao.getEligibleForCleanup()
        var photos = 0
        var videos = 0
        var totalBytes = 0L
        val domainList = entities.map {
            val domain = it.toDomain()
            totalBytes += domain.fileSize
            if (domain.mediaType == MediaType.VIDEO) videos++ else photos++
            domain
        }
        CleanupEligibility(
            eligibleFilesCount = domainList.size,
            eligiblePhotosCount = photos,
            eligibleVideosCount = videos,
            totalBytesToFree = totalBytes,
            verifiedItems = domainList
        )
    }

    override suspend fun markLocalDeleted(mediaIds: List<String>) = withContext(Dispatchers.IO) {
        mediaDao.markMultipleLocalDeleted(mediaIds)
    }

    override suspend fun updateMedia(item: MediaItem) = withContext(Dispatchers.IO) {
        mediaDao.update(MediaEntity.fromDomain(item))
    }

    override suspend fun insertMedia(items: List<MediaItem>) = withContext(Dispatchers.IO) {
        mediaDao.insertAll(items.map { MediaEntity.fromDomain(it) })
    }

    override suspend fun deleteMedia(mediaId: String) = withContext(Dispatchers.IO) {
        mediaDao.deleteById(mediaId)
    }

    override suspend fun clearCloudBackup(mediaId: String) = withContext(Dispatchers.IO) {
        mediaDao.clearCloudBackup(mediaId)
    }

    override suspend fun clearMultipleCloudBackup(mediaIds: List<String>) = withContext(Dispatchers.IO) {
        mediaDao.clearMultipleCloudBackup(mediaIds)
    }
}

