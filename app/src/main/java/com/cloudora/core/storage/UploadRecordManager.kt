package com.cloudora.core.storage

import android.content.Context
import android.os.Environment
import android.util.Log
import com.cloudora.data.remote.GoogleDriveService
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class UploadRecord(
    val mediaId: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val driveFileId: String,
    val driveAccountId: String,
    val driveAccountEmail: String? = null,
    val sha256Checksum: String? = null,
    val uploadedAt: Long = System.currentTimeMillis()
)

data class UploadRecordManifest(
    val app: String = "Cloudora",
    val version: Int = 1,
    val lastUpdated: Long = System.currentTimeMillis(),
    val totalUploadedFiles: Int = 0,
    val totalBytesUploaded: Long = 0L,
    val records: List<UploadRecord> = emptyList()
)

object UploadRecordManager {
    private const val TAG = "UploadRecordManager"
    private const val RECORD_FILE_NAME = "cloudora_backup_records.json"
    private val gson = Gson()

    @Volatile
    private var cachedManifest: UploadRecordManifest? = null
    @Volatile
    private var cachedManifestTimestamp: Long = -1L
    @Volatile
    private var cachedManifestLength: Long = -1L
    @Volatile
    private var cachedRecordMap: Map<String, UploadRecord> = emptyMap()

    /**
     * Resolves the persistent local records file on public external storage (Documents/Cloudora).
     * On Android, files stored in public Documents are NOT deleted when the app is uninstalled.
     */
    private fun getPublicRecordsFile(context: Context): File {
        val documentsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val cloudoraDir = File(documentsDir, "Cloudora")
        if (!cloudoraDir.exists()) {
            cloudoraDir.mkdirs()
        }
        return File(cloudoraDir, RECORD_FILE_NAME)
    }

    /**
     * Reads existing records from the persistent public storage file using a buffered stream.
     * Caches the parsed manifest in-memory to avoid repeated disk reads and JSON parsing when
     * handling 50k+ records.
     */
    @Synchronized
    fun loadLocalRecords(context: Context): UploadRecordManifest {
        return try {
            val file = getPublicRecordsFile(context)
            if (file.exists() && file.length() > 0) {
                val lastMod = file.lastModified()
                val len = file.length()
                if (cachedManifest != null && lastMod == cachedManifestTimestamp && len == cachedManifestLength) {
                    return cachedManifest!!
                }
                val manifest = file.bufferedReader(Charsets.UTF_8).use { reader ->
                    gson.fromJson(reader, UploadRecordManifest::class.java) ?: UploadRecordManifest()
                }
                cachedManifest = manifest
                cachedManifestTimestamp = lastMod
                cachedManifestLength = len
                cachedRecordMap = manifest.records.associateBy { it.fileName }
                manifest
            } else {
                cachedManifest = UploadRecordManifest()
                cachedManifestTimestamp = -1L
                cachedManifestLength = -1L
                cachedRecordMap = emptyMap()
                cachedManifest!!
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not load public records file: ${e.message}")
            cachedManifest ?: UploadRecordManifest()
        }
    }

    /**
     * Fast in-memory lookup map of records by fileName.
     */
    @Synchronized
    fun getCachedRecordMap(context: Context): Map<String, UploadRecord> {
        if (cachedManifest == null) {
            loadLocalRecords(context)
        }
        return cachedRecordMap
    }

    /**
     * Appends a batch of newly uploaded file records, saves to public external storage
     * (which persists even if the app is uninstalled), and synchronizes with the user's Google Drive.
     */
    suspend fun saveBatchRecords(
        context: Context,
        newRecords: List<UploadRecord>,
        authToken: String? = null,
        parentFolderId: String? = null,
        driveService: GoogleDriveService? = null
    ): UploadRecordManifest = withContext(Dispatchers.IO) {
        if (newRecords.isEmpty()) {
            return@withContext loadLocalRecords(context)
        }

        // 1. Merge with existing local records (avoid duplicates by driveFileId)
        val currentManifest = loadLocalRecords(context)
        val existingMap = currentManifest.records.associateBy { it.driveFileId }.toMutableMap()
        
        for (record in newRecords) {
            existingMap[record.driveFileId] = record
        }

        val allRecords = existingMap.values.sortedByDescending { it.uploadedAt }
        val updatedManifest = UploadRecordManifest(
            app = "Cloudora",
            version = 1,
            lastUpdated = System.currentTimeMillis(),
            totalUploadedFiles = allRecords.size,
            totalBytesUploaded = allRecords.sumOf { it.fileSize },
            records = allRecords
        )

        // 2. Save to Public Documents (survives app uninstall) using a streaming writer
        try {
            val file = getPublicRecordsFile(context)
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                gson.toJson(updatedManifest, writer)
            }
            synchronized(UploadRecordManager) {
                cachedManifest = updatedManifest
                cachedManifestTimestamp = file.lastModified()
                cachedManifestLength = file.length()
                cachedRecordMap = updatedManifest.records.associateBy { it.fileName }
            }
            Log.i(TAG, "Saved ${allRecords.size} records to persistent public storage: ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write persistent local records file: ${e.message}", e)
        }

        // 3. Sync to Google Drive inside the user's Cloudora folder
        if (!authToken.isNullOrBlank() && !parentFolderId.isNullOrBlank() && driveService != null) {
            try {
                // To conserve memory and network when handling 100,000+ files,
                // sync to Google Drive every batch when < 2000 files, or periodically every 500 files for huge manifests
                val shouldSyncDrive = allRecords.size <= 2000 || (allRecords.size % 500 < newRecords.size)
                if (shouldSyncDrive) {
                    val jsonString = gson.toJson(updatedManifest)
                    driveService.uploadOrUpdateJsonFile(
                        authToken = authToken,
                        name = RECORD_FILE_NAME,
                        jsonContent = jsonString,
                        parentFolderId = parentFolderId
                    )
                    Log.i(TAG, "Successfully synced cloud backup manifest to Google Drive folder ($parentFolderId)")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not sync records file to Google Drive: ${e.message}")
            }
        }

        updatedManifest
    }

    /**
     * Attempts to restore records from Google Drive if the local persistent file is missing or empty
     * (e.g. after a factory reset or switching to a new phone).
     */
    suspend fun syncFromDriveIfMissing(
        context: Context,
        authToken: String,
        parentFolderId: String?,
        driveService: GoogleDriveService
    ): UploadRecordManifest = withContext(Dispatchers.IO) {
        val local = loadLocalRecords(context)
        if (local.records.isNotEmpty()) return@withContext local

        try {
            val json = driveService.downloadJsonFile(authToken, RECORD_FILE_NAME, parentFolderId)
            if (!json.isNullOrBlank()) {
                val cloudManifest = gson.fromJson(json, UploadRecordManifest::class.java)
                if (cloudManifest != null && cloudManifest.records.isNotEmpty()) {
                    val file = getPublicRecordsFile(context)
                    file.bufferedWriter(Charsets.UTF_8).use { writer ->
                        gson.toJson(cloudManifest, writer)
                    }
                    Log.i(TAG, "Successfully restored ${cloudManifest.records.size} upload records from Google Drive!")
                    return@withContext cloudManifest
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not restore records from Google Drive: ${e.message}")
        }
        local
    }
}

