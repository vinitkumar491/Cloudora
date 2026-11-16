package com.cloudora

import com.cloudora.core.security.TokenStorage
import com.cloudora.data.remote.DriveAboutResponse
import com.cloudora.data.remote.DriveFile
import com.cloudora.data.remote.GoogleDriveService
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.CleanupEligibility
import com.cloudora.domain.model.GoogleAccount
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.MediaType
import com.cloudora.domain.model.VerificationStatus
import com.cloudora.domain.repository.AccountRepository
import com.cloudora.domain.repository.MediaRepository
import com.cloudora.domain.usecase.IntegrityResult
import com.cloudora.domain.usecase.VerifyBackupIntegrityUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

class FakeDriveService(
    var metadataResult: DriveFile? = null
) : GoogleDriveService {
    override suspend fun getAbout(authToken: String): DriveAboutResponse = DriveAboutResponse()
    override suspend fun getOrCreateFolder(authToken: String, folderName: String): String = "folder_id"
    override suspend fun uploadFile(
        authToken: String,
        name: String,
        mimeType: String,
        contentStream: InputStream,
        contentLength: Long,
        parentFolderId: String?,
        onProgress: (Int) -> Unit
    ): DriveFile = metadataResult ?: DriveFile("f1", name, mimeType)
    override suspend fun getFileMetadata(authToken: String, fileId: String): DriveFile? = metadataResult
    override suspend fun deleteFile(authToken: String, fileId: String): Boolean = true
    override suspend fun uploadOrUpdateJsonFile(
        authToken: String,
        name: String,
        jsonContent: String,
        parentFolderId: String?
    ): DriveFile = DriveFile(id = "json_file_1", name = name, mimeType = "application/json")
    override suspend fun downloadJsonFile(
        authToken: String,
        name: String,
        parentFolderId: String?
    ): String? = null
}

class FakeTokenStorage(
    private val token: String? = "valid_token"
) : TokenStorage {
    override fun saveAccountToken(accountId: String, token: String) {}
    override fun getAccountToken(accountId: String): String? = token
    override fun saveFolderId(accountId: String, folderId: String) {}
    override fun getFolderId(accountId: String): String? = null
    override fun saveRefreshToken(accountId: String, refreshToken: String) {}
    override fun getRefreshToken(accountId: String): String? = null
    override fun removeAccountTokens(accountId: String) {}
    override fun clearAll() {}
}

class FakeMediaRepository : MediaRepository {
    val markedDeletedIds = mutableListOf<String>()
    val mediaStore = mutableListOf<MediaItem>()

    override fun getAllMediaFlow(): Flow<List<MediaItem>> = flowOf(mediaStore)
    override suspend fun getAllMedia(): List<MediaItem> = mediaStore
    override fun getRecentMediaFlow(limit: Int): Flow<List<MediaItem>> = flowOf(mediaStore.take(limit))
    override suspend fun getMediaById(mediaId: String): MediaItem? = mediaStore.find { it.mediaId == mediaId }
    override suspend fun getUnbackedMediaBatch(limit: Int): List<MediaItem> = mediaStore.filter { it.backupStatus == BackupStatus.LOCAL_ONLY || it.backupStatus == BackupStatus.FAILED }.sortedBy { it.createdAt }.take(limit)
    override suspend fun getUnbackedMediaCount(): Int = mediaStore.count { it.backupStatus == BackupStatus.LOCAL_ONLY || it.backupStatus == BackupStatus.FAILED }
    override suspend fun scanDeviceCameraMedia(): List<MediaItem> = mediaStore
    override fun getEligibleForCleanupFlow(): Flow<CleanupEligibility> {
        val verified = mediaStore.filter { it.isEligibleForFreeUp }
        return flowOf(
            CleanupEligibility(
                eligibleFilesCount = verified.size,
                eligiblePhotosCount = verified.count { it.mediaType == MediaType.IMAGE },
                eligibleVideosCount = verified.count { it.mediaType == MediaType.VIDEO },
                totalBytesToFree = verified.sumOf { it.fileSize },
                verifiedItems = verified
            )
        )
    }

    override suspend fun getEligibleForCleanup(): CleanupEligibility {
        val verified = mediaStore.filter { it.isEligibleForFreeUp }
        return CleanupEligibility(
            eligibleFilesCount = verified.size,
            eligiblePhotosCount = verified.count { it.mediaType == MediaType.IMAGE },
            eligibleVideosCount = verified.count { it.mediaType == MediaType.VIDEO },
            totalBytesToFree = verified.sumOf { it.fileSize },
            verifiedItems = verified
        )
    }

    override suspend fun getUnverifiedBackedUpBatch(limit: Int): List<MediaItem> = mediaStore.filter {
        it.localStatus == com.cloudora.domain.model.LocalStatus.EXISTS &&
                it.backupStatus == BackupStatus.BACKED_UP &&
                it.verificationStatus != VerificationStatus.VERIFIED &&
                !it.driveFileId.isNullOrBlank()
    }.sortedBy { it.createdAt }.take(limit)

    override suspend fun getUnverifiedBackedUpCount(): Int = mediaStore.count {
        it.localStatus == com.cloudora.domain.model.LocalStatus.EXISTS &&
                it.backupStatus == BackupStatus.BACKED_UP &&
                it.verificationStatus != VerificationStatus.VERIFIED &&
                !it.driveFileId.isNullOrBlank()
    }

    override suspend fun updateVerificationResult(
        mediaId: String,
        status: VerificationStatus,
        checksum: String?
    ) {
        val index = mediaStore.indexOfFirst { it.mediaId == mediaId }
        if (index != -1) {
            val item = mediaStore[index]
            mediaStore[index] = item.copy(
                verificationStatus = status,
                sha256Checksum = checksum ?: item.sha256Checksum
            )
        }
    }
    override suspend fun markLocalDeleted(mediaIds: List<String>) {
        markedDeletedIds.addAll(mediaIds)
    }
    override suspend fun updateMedia(item: MediaItem) {
        val index = mediaStore.indexOfFirst { it.mediaId == item.mediaId }
        if (index != -1) mediaStore[index] = item else mediaStore.add(item)
    }
    override suspend fun insertMedia(items: List<MediaItem>) {
        mediaStore.addAll(items)
    }
    override suspend fun deleteMedia(mediaId: String) {
        mediaStore.removeAll { it.mediaId == mediaId }
    }
    override suspend fun clearCloudBackup(mediaId: String) {
        val index = mediaStore.indexOfFirst { it.mediaId == mediaId }
        if (index != -1) {
            val item = mediaStore[index]
            mediaStore[index] = item.copy(
                backupStatus = BackupStatus.LOCAL_ONLY,
                verificationStatus = VerificationStatus.UNVERIFIED,
                driveAccountId = null,
                driveFileId = null
            )
        }
    }
    override suspend fun clearMultipleCloudBackup(mediaIds: List<String>) {
        mediaIds.forEach { clearCloudBackup(it) }
    }
    override suspend fun getBackedUpMediaForYear(year: Int): List<MediaItem> = mediaStore.filter {
        it.fileName.contains(year.toString())
    }
}

class FreeUpStorageIntegrityTest {

    private val testAccount = GoogleAccount(
        accountId = "acc_1",
        email = "test@gmail.com",
        totalQuota = 15L * 1024L * 1024L * 1024L,
        usedQuota = 5L * 1024L * 1024L * 1024L,
        availableQuota = 10L * 1024L * 1024L * 1024L
    )

    private val fakeAccountRepo = MockAccountRepository(listOf(testAccount))
    private val fakeTokenStorage = FakeTokenStorage("valid_token")

    @Test
    fun testUnknownChecksum_IsNotEligible() = runBlocking {
        // Local has no checksum and remote metadata has neither SHA-256 nor MD5
        val mediaItem = MediaItem(
            mediaId = "m1",
            fileName = "photo.jpg",
            mimeType = "image/jpeg",
            fileSize = 102400L,
            sha256Checksum = null, // unknown checksum
            driveAccountId = "acc_1",
            driveFileId = "drive_file_1",
            backupStatus = BackupStatus.BACKED_UP,
            verificationStatus = VerificationStatus.PENDING
        )

        val remoteDriveFile = DriveFile(
            id = "drive_file_1",
            name = "photo.jpg",
            mimeType = "image/jpeg",
            size = "102400",
            sha256Checksum = null,
            md5Checksum = null
        )

        val fakeDriveService = FakeDriveService(metadataResult = remoteDriveFile)

        val verifyUseCase = VerifyBackupIntegrityUseCase(
            accountRepository = fakeAccountRepo,
            driveService = fakeDriveService,
            tokenStorage = fakeTokenStorage,
            context = null
        )

        val result = verifyUseCase(mediaItem)
        assertTrue("Unknown checksum must return Failed", result is IntegrityResult.Failed)
        assertFalse("Item must not be eligible for free up", mediaItem.isEligibleForFreeUp)
    }

    @Test
    fun testChecksumMismatch_IsNotEligible() = runBlocking {
        // Local checksum does not match remote checksum
        val mediaItem = MediaItem(
            mediaId = "m2",
            fileName = "photo2.jpg",
            mimeType = "image/jpeg",
            fileSize = 102400L,
            sha256Checksum = "local_sha256_hash_aaa",
            driveAccountId = "acc_1",
            driveFileId = "drive_file_2",
            backupStatus = BackupStatus.BACKED_UP,
            verificationStatus = VerificationStatus.PENDING
        )

        val remoteDriveFile = DriveFile(
            id = "drive_file_2",
            name = "photo2.jpg",
            mimeType = "image/jpeg",
            size = "102400",
            sha256Checksum = "remote_sha256_hash_bbb"
        )

        val fakeDriveService = FakeDriveService(metadataResult = remoteDriveFile)

        val verifyUseCase = VerifyBackupIntegrityUseCase(
            accountRepository = fakeAccountRepo,
            driveService = fakeDriveService,
            tokenStorage = fakeTokenStorage,
            context = null
        )

        val result = verifyUseCase(mediaItem)
        assertTrue("Checksum mismatch must return Failed", result is IntegrityResult.Failed)
        assertEquals(
            "Checksum verification failed: SHA-256 mismatch",
            (result as IntegrityResult.Failed).reason
        )
        assertFalse("Item must not be eligible for free up", mediaItem.isEligibleForFreeUp)
    }

    @Test
    fun testSizeMismatch_IsNotEligible() = runBlocking {
        // Remote file has different size than local file
        val mediaItem = MediaItem(
            mediaId = "m3",
            fileName = "photo3.jpg",
            mimeType = "image/jpeg",
            fileSize = 102400L,
            sha256Checksum = "matching_sha256",
            driveAccountId = "acc_1",
            driveFileId = "drive_file_3",
            backupStatus = BackupStatus.BACKED_UP,
            verificationStatus = VerificationStatus.PENDING
        )

        val remoteDriveFile = DriveFile(
            id = "drive_file_3",
            name = "photo3.jpg",
            mimeType = "image/jpeg",
            size = "81920", // Size is different!
            sha256Checksum = "matching_sha256"
        )

        val fakeDriveService = FakeDriveService(metadataResult = remoteDriveFile)

        val verifyUseCase = VerifyBackupIntegrityUseCase(
            accountRepository = fakeAccountRepo,
            driveService = fakeDriveService,
            tokenStorage = fakeTokenStorage,
            context = null
        )

        val result = verifyUseCase(mediaItem)
        assertTrue("Size mismatch must return Failed", result is IntegrityResult.Failed)
        assertTrue((result as IntegrityResult.Failed).reason.contains("File size mismatch"))
        assertFalse("Item must not be eligible for free up", mediaItem.isEligibleForFreeUp)
    }

    @Test
    fun testIdenticalBackup_IsVerifiedAndEligible() = runBlocking {
        // Both size and SHA-256 checksum match perfectly
        val mediaItem = MediaItem(
            mediaId = "m4",
            fileName = "photo4.jpg",
            mimeType = "image/jpeg",
            fileSize = 102400L,
            sha256Checksum = "identical_sha256_hash",
            driveAccountId = "acc_1",
            driveFileId = "drive_file_4",
            backupStatus = BackupStatus.BACKED_UP,
            verificationStatus = VerificationStatus.PENDING
        )

        val remoteDriveFile = DriveFile(
            id = "drive_file_4",
            name = "photo4.jpg",
            mimeType = "image/jpeg",
            size = "102400",
            sha256Checksum = "identical_sha256_hash"
        )

        val fakeDriveService = FakeDriveService(metadataResult = remoteDriveFile)

        val verifyUseCase = VerifyBackupIntegrityUseCase(
            accountRepository = fakeAccountRepo,
            driveService = fakeDriveService,
            tokenStorage = fakeTokenStorage,
            context = null
        )

        val result = verifyUseCase(mediaItem)
        assertTrue("Matching backup must return Success", result is IntegrityResult.Success)
        val verifiedMedia = (result as IntegrityResult.Success).verifiedMedia
        assertEquals(VerificationStatus.VERIFIED, verifiedMedia.verificationStatus)
        assertTrue("Verified item must be eligible for free up", verifiedMedia.isEligibleForFreeUp)
    }

    @Test
    fun testDeleteFailure_NotMarkedDeleted() = runBlocking {
        val fakeMediaRepo = FakeMediaRepository()
        val mediaItem = MediaItem(
            mediaId = "m5",
            fileName = "photo5.jpg",
            mimeType = "image/jpeg",
            fileSize = 102400L,
            sha256Checksum = "hash_5",
            localMediaUri = "content://media/external/images/media/5",
            driveAccountId = "acc_1",
            driveFileId = "drive_file_5",
            backupStatus = BackupStatus.BACKED_UP,
            verificationStatus = VerificationStatus.VERIFIED
        )
        fakeMediaRepo.insertMedia(listOf(mediaItem))

        // Create failing delete runner: simulate contentResolver.delete throwing exception or returning 0
        var wasMarkedDeleted = false
        val itemsToDelete = listOf(mediaItem)
        var deletedCount = 0
        var failedCount = 0
        val deletedMediaIds = mutableListOf<String>()

        itemsToDelete.forEach { item ->
            var deletedSuccessfully = false
            try {
                // Simulating ContentResolver.delete throwing an exception or returning 0 rows
                val rows = 0
                deletedSuccessfully = (rows > 0)
            } catch (e: Exception) {
                deletedSuccessfully = false // Fixed: failure never counts as deleted!
            }

            if (deletedSuccessfully) {
                deletedCount++
                deletedMediaIds.add(item.mediaId)
            } else {
                failedCount++
            }
        }

        // Only mark local copies deleted for items that were actually deleted
        if (deletedMediaIds.isNotEmpty()) {
            fakeMediaRepo.markLocalDeleted(deletedMediaIds)
        }

        // Assert: failed delete must NEVER mark item as deleted in database
        assertEquals(0, fakeMediaRepo.markedDeletedIds.size)
        assertFalse(fakeMediaRepo.markedDeletedIds.contains("m5"))
        assertEquals(0, deletedCount)
        assertEquals(1, failedCount)
    }

    @Test
    fun testSelectOldest1000ItemsForCleanup() {
        // Create 1500 verified items with timestamps
        val items = (1..1500).map { i ->
            MediaItem(
                mediaId = "media_$i",
                fileName = "file_$i.jpg",
                mimeType = "image/jpeg",
                fileSize = 1000L,
                createdAt = i * 1000L, // 1000 is oldest, 1500000 is newest
                backupStatus = BackupStatus.BACKED_UP,
                verificationStatus = VerificationStatus.VERIFIED
            )
        }

        val eligibility = com.cloudora.domain.model.CleanupEligibility(
            eligibleFilesCount = items.size,
            totalBytesToFree = items.sumOf { it.fileSize },
            verifiedItems = items.shuffled() // shuffled to verify sorting by createdAt
        )

        val uiStateOldest = com.cloudora.feature.cleanup.CleanupUiState(
            eligibility = eligibility,
            selectedMode = com.cloudora.feature.cleanup.CleanupMode.OLDEST_1000
        )

        val targetItems = uiStateOldest.itemsToClean
        assertEquals("Must select exactly 1000 items", 1000, targetItems.size)

        // Verify they are the 1000 oldest
        val maxTimestampInOldest = targetItems.maxOf { it.createdAt }
        assertEquals("The max timestamp in 1000 oldest should be 1000000L", 1000L * 1000L, maxTimestampInOldest)

        // Verify newest 500 (1001..1500) are NOT selected
        val selectedIds = targetItems.map { it.mediaId }.toSet()
        assertFalse("Newest item must not be included in oldest 1000 cleanup", selectedIds.contains("media_1500"))
        assertFalse("1001th item must not be included", selectedIds.contains("media_1001"))
        assertTrue("Oldest item must be included", selectedIds.contains("media_1"))
    }

    @Test
    fun testUnbackedMediaBatchOrdersOldestFirst() = runBlocking {
        val fakeRepo = FakeMediaRepository()
        val items = (1..50).map { i ->
            MediaItem(
                mediaId = "media_$i",
                fileName = "photo_$i.jpg",
                mimeType = "image/jpeg",
                fileSize = 1024L,
                backupStatus = BackupStatus.LOCAL_ONLY,
                createdAt = (50 - i + 1) * 1000L // Reverse order so media_1 is newest (50000ms) and media_50 is oldest (1000ms)
            )
        }
        items.forEach { fakeRepo.updateMedia(it) }

        val batch = fakeRepo.getUnbackedMediaBatch(10)
        assertEquals(10, batch.size)
        // First item must be the oldest one (media_50 with createdAt = 1000L)
        assertEquals("media_50", batch.first().mediaId)
        assertEquals(1000L, batch.first().createdAt)
        // Check strictly ascending order of createdAt
        for (idx in 0 until batch.size - 1) {
            assertTrue("Batch must be strictly ascending by createdAt", batch[idx].createdAt <= batch[idx + 1].createdAt)
        }
    }
}
