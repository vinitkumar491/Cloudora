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
import java.util.Calendar
import java.util.UUID

class MediaRepositoryImpl(
    private val context: Context,
    private val mediaDao: MediaDao,
    private val accountDao: AccountDao
) : MediaRepository {

    private fun mapEntityWithRecords(
        entity: MediaEntity,
        accountMap: Map<String, String>,
        recordMap: Map<String, com.cloudora.core.storage.UploadRecord>
    ): MediaItem {
        val record = recordMap[entity.fileName]
        val email = (entity.driveAccountId?.let { id -> accountMap[id] })
            ?: record?.driveAccountEmail
            ?: record?.driveAccountId?.let { id -> accountMap[id] }

        val isRecorded = record != null && !record.driveFileId.isNullOrBlank()
        val status = if (isRecorded) BackupStatus.BACKED_UP else {
            try { BackupStatus.valueOf(entity.backupStatus) } catch (e: Exception) { BackupStatus.LOCAL_ONLY }
        }
        val driveFileId = entity.driveFileId ?: record?.driveFileId
        val driveAccountId = entity.driveAccountId ?: record?.driveAccountId
        val checksum = entity.sha256Checksum ?: record?.sha256Checksum

        return entity.toDomain(driveAccountEmail = email).copy(
            backupStatus = status,
            driveFileId = driveFileId,
            driveAccountId = driveAccountId,
            sha256Checksum = checksum
        )
    }

    override fun getAllMediaFlow(): Flow<List<MediaItem>> {
        return mediaDao.getAllMediaFlow().map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            val recordMap = com.cloudora.core.storage.UploadRecordManager.getCachedRecordMap(context)
            entities.map { mapEntityWithRecords(it, accountMap, recordMap) }
        }
    }

    override suspend fun getAllMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val entities = mediaDao.getAllMedia()
        val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
        val recordMap = com.cloudora.core.storage.UploadRecordManager.getCachedRecordMap(context)
        entities.map { mapEntityWithRecords(it, accountMap, recordMap) }
    }

    override fun getRecentMediaFlow(limit: Int): Flow<List<MediaItem>> {
        return mediaDao.getRecentMediaFlow(limit).map { entities ->
            val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
            val recordMap = com.cloudora.core.storage.UploadRecordManager.getCachedRecordMap(context)
            entities.map { mapEntityWithRecords(it, accountMap, recordMap) }
        }
    }

    override suspend fun getMediaById(mediaId: String): MediaItem? = withContext(Dispatchers.IO) {
        val entity = mediaDao.getMediaById(mediaId) ?: return@withContext null
        val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
        val recordMap = com.cloudora.core.storage.UploadRecordManager.getCachedRecordMap(context)
        mapEntityWithRecords(entity, accountMap, recordMap)
    }

    override suspend fun scanDeviceCameraMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val existingUris = mediaDao.getAllLocalUris().toHashSet()
        val persistentManifest = com.cloudora.core.storage.UploadRecordManager.loadLocalRecords(context).let { manifest ->
            if (manifest.records.isEmpty()) {
                // If local records file is missing (e.g. fresh install or wiped device), try restoring from connected Google Drive
                try {
                    val connected = accountDao.getAllAccounts().firstOrNull { it.connectionStatus == com.cloudora.domain.model.ConnectionStatus.CONNECTED.name }
                    if (connected != null) {
                        val tokenStorage = com.cloudora.core.security.SecureTokenStorage(context)
                        val token = tokenStorage.getAccountToken(connected.accountId)
                        val folderId = tokenStorage.getFolderId(connected.accountId)
                        if (!token.isNullOrBlank()) {
                            com.cloudora.core.storage.UploadRecordManager.syncFromDriveIfMissing(
                                context = context,
                                authToken = token,
                                parentFolderId = folderId,
                                driveService = com.cloudora.data.remote.GoogleDriveServiceImpl()
                            )
                        } else manifest
                    } else manifest
                } catch (e: Exception) {
                    manifest
                }
            } else manifest
        }
        val persistentUploadedMap = persistentManifest.records.associateBy { it.fileName }

        // Fast reconciliation: only check file names that are still LOCAL_ONLY in DB to avoid running 50k queries
        val unbackedNames = mediaDao.getLocalOnlyFileNames().toHashSet()
        if (unbackedNames.isNotEmpty()) {
            for (record in persistentManifest.records) {
                if (unbackedNames.contains(record.fileName)) {
                    mediaDao.markBackedUpByFileName(
                        fileName = record.fileName,
                        accountId = record.driveAccountId,
                        driveFileId = record.driveFileId,
                        checksum = record.sha256Checksum
                    )
                }
            }
        }
        // Ensure any previously backed-up files have verificationStatus = VERIFIED
        mediaDao.markAllBackedUpAsVerified()

        val buffer = ArrayList<MediaEntity>(2500)

        // 1. Scan Images (ALL images on device)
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

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val size = cursor.getLong(sizeCol)
                if (size <= 0) continue

                val contentUri = ContentUris.withAppendedId(imageUri, id)
                val uriString = contentUri.toString()
                if (existingUris.contains(uriString)) continue

                val name = cursor.getString(nameCol) ?: "IMG_$id.jpg"
                val mime = cursor.getString(mimeCol) ?: "image/jpeg"
                val dateSec = cursor.getLong(dateCol)

                val prev = persistentUploadedMap[name]
                val newEntity = MediaEntity(
                    mediaId = "local_img_$id",
                    fileName = name,
                    mimeType = mime,
                    fileSize = size,
                    sha256Checksum = prev?.sha256Checksum,
                    driveAccountId = prev?.driveAccountId,
                    driveFileId = prev?.driveFileId,
                    backupStatus = if (prev != null) BackupStatus.BACKED_UP.name else BackupStatus.LOCAL_ONLY.name,
                    verificationStatus = if (prev != null) VerificationStatus.VERIFIED.name else VerificationStatus.UNVERIFIED.name,
                    localMediaUri = uriString,
                    createdAt = if (dateSec > 0) dateSec * 1000L else System.currentTimeMillis()
                )
                existingUris.add(uriString)
                buffer.add(newEntity)

                if (buffer.size >= 2500) {
                    mediaDao.insertAll(buffer)
                    buffer.clear()
                }
            }
        }

        // Flush remaining images
        if (buffer.isNotEmpty()) {
            mediaDao.insertAll(buffer)
            buffer.clear()
        }

        // 2. Scan Videos (ALL videos on device)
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

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val size = cursor.getLong(sizeCol)
                if (size <= 0) continue

                val contentUri = ContentUris.withAppendedId(videoUri, id)
                val uriString = contentUri.toString()
                if (existingUris.contains(uriString)) continue

                val name = cursor.getString(nameCol) ?: "VID_$id.mp4"
                val mime = cursor.getString(mimeCol) ?: "video/mp4"
                val dateSec = cursor.getLong(dateCol)

                val prev = persistentUploadedMap[name]
                val newEntity = MediaEntity(
                    mediaId = "local_vid_$id",
                    fileName = name,
                    mimeType = mime,
                    fileSize = size,
                    sha256Checksum = prev?.sha256Checksum,
                    driveAccountId = prev?.driveAccountId,
                    driveFileId = prev?.driveFileId,
                    backupStatus = if (prev != null) BackupStatus.BACKED_UP.name else BackupStatus.LOCAL_ONLY.name,
                    verificationStatus = if (prev != null) VerificationStatus.VERIFIED.name else VerificationStatus.UNVERIFIED.name,
                    localMediaUri = uriString,
                    createdAt = if (dateSec > 0) dateSec * 1000L else System.currentTimeMillis()
                )
                existingUris.add(uriString)
                buffer.add(newEntity)

                if (buffer.size >= 2500) {
                    mediaDao.insertAll(buffer)
                    buffer.clear()
                }
            }
        }

        // Flush remaining videos
        if (buffer.isNotEmpty()) {
            mediaDao.insertAll(buffer)
            buffer.clear()
        }

        // Return a lightweight slice instead of querying all 100,000+ items into memory
        mediaDao.getUnbackedMediaBatch(100).map { it.toDomain() }
    }

    override suspend fun getUnbackedMediaBatch(limit: Int): List<MediaItem> = withContext(Dispatchers.IO) {
        mediaDao.getUnbackedMediaBatch(limit).map { it.toDomain() }
    }

    override suspend fun getUnbackedMediaCount(): Int = withContext(Dispatchers.IO) {
        mediaDao.getUnbackedMediaCount()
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

    override suspend fun getUnverifiedBackedUpBatch(limit: Int): List<MediaItem> = withContext(Dispatchers.IO) {
        val entities = mediaDao.getUnverifiedBackedUpBatch(limit)
        val accountMap = accountDao.getAllAccounts().associate { it.accountId to it.email }
        val recordMap = com.cloudora.core.storage.UploadRecordManager.loadLocalRecords(context).records.associateBy { it.fileName }
        entities.map { mapEntityWithRecords(it, accountMap, recordMap) }
    }

    override suspend fun getUnverifiedBackedUpCount(): Int = withContext(Dispatchers.IO) {
        mediaDao.getUnverifiedBackedUpCount()
    }

    override suspend fun updateVerificationResult(
        mediaId: String,
        status: com.cloudora.domain.model.VerificationStatus,
        checksum: String?
    ) = withContext(Dispatchers.IO) {
        mediaDao.updateVerificationResult(mediaId, status.name, checksum)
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

    override suspend fun getBackedUpMediaForYear(year: Int): List<MediaItem> = withContext(Dispatchers.IO) {
        val cal = Calendar.getInstance()
        cal.set(year, Calendar.JANUARY, 1, 0, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startTime = cal.timeInMillis

        cal.set(year, Calendar.DECEMBER, 31, 23, 59, 59)
        cal.set(Calendar.MILLISECOND, 999)
        val endTime = cal.timeInMillis

        val entities = mediaDao.getExistingMediaForYear(startTime, endTime, year.toString())
        val jsonRecords = com.cloudora.core.storage.UploadRecordManager.getCachedRecordMap(context)

        // Filter only those verified in cloudora_backup_records.json or marked BACKED_UP
        entities.filter { entity ->
            jsonRecords.containsKey(entity.fileName) ||
            (entity.backupStatus == BackupStatus.BACKED_UP.name && !entity.driveFileId.isNullOrBlank())
        }.map { it.toDomain() }
    }
}

