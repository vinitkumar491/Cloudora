package com.cloudora.data.remote

import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.util.concurrent.TimeUnit

interface GoogleDriveService {
    suspend fun getAbout(authToken: String): DriveAboutResponse
    suspend fun getOrCreateFolder(authToken: String, folderName: String): String
    suspend fun uploadFile(
        authToken: String,
        name: String,
        mimeType: String,
        contentStream: InputStream,
        contentLength: Long,
        parentFolderId: String? = null,
        onProgress: (Int) -> Unit = {}
    ): DriveFile
    suspend fun getFileMetadata(authToken: String, fileId: String): DriveFile?
    suspend fun deleteFile(authToken: String, fileId: String): Boolean
    suspend fun uploadOrUpdateJsonFile(
        authToken: String,
        name: String,
        jsonContent: String,
        parentFolderId: String? = null
    ): DriveFile
    suspend fun downloadJsonFile(
        authToken: String,
        name: String,
        parentFolderId: String? = null
    ): String?
}

class GoogleDriveServiceImpl(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build(),
    private val gson: Gson = Gson()
) : GoogleDriveService {

    companion object {
        private const val TAG = "GoogleDriveService"
        private val folderCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val folderMutex = Mutex()
    }

    override suspend fun getAbout(authToken: String): DriveAboutResponse = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            val err = "Auth token cannot be blank for Drive API"
            Log.e(TAG, err)
            throw IllegalArgumentException(err)
        }

        try {
            val request = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/about?fields=user,storageQuota")
                .header("Authorization", "Bearer $authToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorMsg = "Drive API error: ${response.code} - ${response.message}"
                    Log.e(TAG, errorMsg)
                    throw IllegalStateException(errorMsg)
                }
                val body = response.body?.string() ?: throw IllegalStateException("Empty response body from Drive API")
                gson.fromJson(body, DriveAboutResponse::class.java)
                    ?: throw IllegalStateException("Failed to parse DriveAboutResponse")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching Drive about quota: ${e.message}", e)
            throw e
        }
    }

    override suspend fun getOrCreateFolder(authToken: String, folderName: String): String = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            throw IllegalArgumentException("Auth token cannot be blank for folder operations")
        }

        // Isolate folder cache per token and folder name to prevent cross-account collisions
        val cacheKey = "${authToken.hashCode()}_$folderName"
        val cached = folderCache[cacheKey]
        if (!cached.isNullOrBlank()) {
            return@withContext cached
        }

        folderMutex.withLock {
            val doubleChecked = folderCache[cacheKey]
            if (!doubleChecked.isNullOrBlank()) {
                return@withContext doubleChecked
            }

            try {
                // Search if folder already exists (querying by name, mimeType, and not trashed)
                val queryParam = "name = '$folderName' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
                val url = okhttp3.HttpUrl.Builder()
                    .scheme("https")
                    .host("www.googleapis.com")
                    .addPathSegments("drive/v3/files")
                    .addQueryParameter("q", queryParam)
                    .addQueryParameter("fields", "files(id, name, mimeType)")
                    .addQueryParameter("spaces", "drive")
                    .addQueryParameter("pageSize", "10")
                    .build()

                val searchRequest = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $authToken")
                    .get()
                    .build()

                val existingFolderId = client.newCall(searchRequest).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        val listResponse = gson.fromJson(body, DriveFileListResponse::class.java)
                        val found = listResponse?.files?.firstOrNull()?.id
                        if (!found.isNullOrBlank()) {
                            Log.d(TAG, "Found existing Drive folder '$folderName' with ID: $found")
                        }
                        found
                    } else {
                        Log.w(TAG, "Failed to query folders: code=${response.code}, message=${response.message}")
                        null
                    }
                }

                if (!existingFolderId.isNullOrBlank()) {
                    folderCache[cacheKey] = existingFolderId
                    return@withContext existingFolderId
                }

                // Create new folder only if no existing folder is found
                val folderMetadata = mapOf(
                    "name" to folderName,
                    "mimeType" to "application/vnd.google-apps.folder"
                )
                val requestBody = gson.toJson(folderMetadata)
                    .toRequestBody("application/json; charset=UTF-8".toMediaTypeOrNull())

                val createRequest = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files?fields=id,name")
                    .header("Authorization", "Bearer $authToken")
                    .post(requestBody)
                    .build()

                val createdFolderId = client.newCall(createRequest).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorMsg = "Drive create folder failed: ${response.code} - ${response.message}"
                        Log.e(TAG, errorMsg)
                        throw IllegalStateException(errorMsg)
                    }
                    val body = response.body?.string() ?: throw IllegalStateException("Empty response from folder creation")
                    val createdFile = gson.fromJson(body, DriveFile::class.java)
                    createdFile?.id ?: throw IllegalStateException("Failed to parse created folder response")
                }

                Log.i(TAG, "Created single new Drive folder '$folderName' with ID: $createdFolderId")
                folderCache[cacheKey] = createdFolderId
                createdFolderId
            } catch (e: Exception) {
                Log.e(TAG, "Error getting or creating folder $folderName: ${e.message}", e)
                throw e
            }
        }
    }

    override suspend fun uploadFile(
        authToken: String,
        name: String,
        mimeType: String,
        contentStream: InputStream,
        contentLength: Long,
        parentFolderId: String?,
        onProgress: (Int) -> Unit
    ): DriveFile = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            val err = "Auth token cannot be blank for Drive upload"
            Log.e(TAG, err)
            throw IllegalArgumentException(err)
        }

        try {
            val metadataMap = mutableMapOf<String, Any>("name" to name, "mimeType" to mimeType)
            if (!parentFolderId.isNullOrBlank()) {
                metadataMap["parents"] = listOf(parentFolderId)
            }
            val metadataJson = gson.toJson(metadataMap)
            val bytes = contentStream.readBytes()

            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "metadata",
                    null,
                    metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaTypeOrNull())
                )
                .addFormDataPart(
                    "file",
                    name,
                    bytes.toRequestBody(mimeType.toMediaTypeOrNull())
                )
                .build()

            onProgress(50)

            val request = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,mimeType,size,sha256Checksum,md5Checksum,thumbnailLink,webViewLink")
                .header("Authorization", "Bearer $authToken")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                onProgress(100)
                if (!response.isSuccessful) {
                    val errorMsg = "Drive upload failed: ${response.code} - ${response.message}"
                    Log.e(TAG, errorMsg)
                    throw IllegalStateException(errorMsg)
                }
                val body = response.body?.string() ?: throw IllegalStateException("Empty response from Drive upload")
                gson.fromJson(body, DriveFile::class.java)
                    ?: throw IllegalStateException("Failed to parse uploaded DriveFile")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error uploading file $name: ${e.message}", e)
            throw e
        }
    }

    override suspend fun getFileMetadata(authToken: String, fileId: String): DriveFile? = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            val err = "Auth token cannot be blank for getFileMetadata"
            Log.e(TAG, err)
            throw IllegalArgumentException(err)
        }

        try {
            val request = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?fields=id,name,mimeType,size,sha256Checksum,md5Checksum,thumbnailLink,webViewLink")
                .header("Authorization", "Bearer $authToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorMsg = "Drive getFileMetadata failed: ${response.code} - ${response.message}"
                    Log.e(TAG, errorMsg)
                    throw IllegalStateException(errorMsg)
                }
                val body = response.body?.string() ?: throw IllegalStateException("Empty response body for metadata")
                gson.fromJson(body, DriveFile::class.java)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting metadata for file $fileId: ${e.message}", e)
            throw e
        }
    }

    override suspend fun deleteFile(authToken: String, fileId: String): Boolean = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            val err = "Auth token cannot be blank for deleteFile"
            Log.e(TAG, err)
            throw IllegalArgumentException(err)
        }

        try {
            val request = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId")
                .header("Authorization", "Bearer $authToken")
                .delete()
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    Log.d(TAG, "File $fileId already deleted or not found on Drive (404)")
                    return@use true
                }
                if (!response.isSuccessful) {
                    val errorMsg = "Drive delete failed: ${response.code} - ${response.message}"
                    Log.e(TAG, errorMsg)
                    throw IllegalStateException(errorMsg)
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting file $fileId: ${e.message}", e)
            throw e
        }
    }

    override suspend fun uploadOrUpdateJsonFile(
        authToken: String,
        name: String,
        jsonContent: String,
        parentFolderId: String?
    ): DriveFile = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) {
            throw IllegalArgumentException("Auth token cannot be blank for json upload")
        }

        try {
            val queryParam = if (!parentFolderId.isNullOrBlank()) {
                "name = '$name' and '$parentFolderId' in parents and trashed = false"
            } else {
                "name = '$name' and trashed = false"
            }

            val url = okhttp3.HttpUrl.Builder()
                .scheme("https")
                .host("www.googleapis.com")
                .addPathSegments("drive/v3/files")
                .addQueryParameter("q", queryParam)
                .addQueryParameter("fields", "files(id, name)")
                .addQueryParameter("spaces", "drive")
                .build()

            val searchRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $authToken")
                .get()
                .build()

            val existingFileId = client.newCall(searchRequest).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    val listResponse = gson.fromJson(body, DriveFileListResponse::class.java)
                    listResponse?.files?.firstOrNull()?.id
                } else {
                    null
                }
            }

            val requestBody = jsonContent.toRequestBody("application/json; charset=UTF-8".toMediaTypeOrNull())

            if (!existingFileId.isNullOrBlank()) {
                val updateUrl = "https://www.googleapis.com/upload/drive/v3/files/$existingFileId?uploadType=media&fields=id,name"
                val updateRequest = Request.Builder()
                    .url(updateUrl)
                    .header("Authorization", "Bearer $authToken")
                    .patch(requestBody)
                    .build()

                client.newCall(updateRequest).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Drive file update failed: ${response.code} - ${response.message}")
                    }
                    val body = response.body?.string() ?: throw IllegalStateException("Empty response body on update")
                    gson.fromJson(body, DriveFile::class.java) ?: DriveFile(id = existingFileId, name = name, mimeType = "application/json")
                }
            } else {
                val bytes = jsonContent.toByteArray(Charsets.UTF_8)
                uploadFile(
                    authToken = authToken,
                    name = name,
                    mimeType = "application/json",
                    contentStream = bytes.inputStream(),
                    contentLength = bytes.size.toLong(),
                    parentFolderId = parentFolderId
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error uploading/updating json file $name: ${e.message}", e)
            throw e
        }
    }

    override suspend fun downloadJsonFile(
        authToken: String,
        name: String,
        parentFolderId: String?
    ): String? = withContext(Dispatchers.IO) {
        if (authToken.isBlank()) return@withContext null

        try {
            val queryParam = if (!parentFolderId.isNullOrBlank()) {
                "name = '$name' and '$parentFolderId' in parents and trashed = false"
            } else {
                "name = '$name' and trashed = false"
            }

            val url = okhttp3.HttpUrl.Builder()
                .scheme("https")
                .host("www.googleapis.com")
                .addPathSegments("drive/v3/files")
                .addQueryParameter("q", queryParam)
                .addQueryParameter("fields", "files(id, name)")
                .addQueryParameter("spaces", "drive")
                .build()

            val searchRequest = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $authToken")
                .get()
                .build()

            val fileId = client.newCall(searchRequest).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    val listResponse = gson.fromJson(body, DriveFileListResponse::class.java)
                    listResponse?.files?.firstOrNull()?.id
                } else {
                    null
                }
            } ?: return@withContext null

            val downloadUrl = "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
            val downloadRequest = Request.Builder()
                .url(downloadUrl)
                .header("Authorization", "Bearer $authToken")
                .get()
                .build()

            client.newCall(downloadRequest).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.string()
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not download json file $name: ${e.message}")
            null
        }
    }
}
