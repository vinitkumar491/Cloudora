package com.cloudora.core.utils

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.security.MessageDigest

object ChecksumUtil {
    private const val TAG = "ChecksumUtil"

    suspend fun calculateSha256(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                calculateSha256(inputStream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed calculating SHA-256 for URI $uri", e)
            null
        }
    }

    fun calculateSha256(inputStream: InputStream): String {
        return calculateHash(inputStream, "SHA-256")
    }

    suspend fun calculateMd5(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                calculateMd5(inputStream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed calculating MD5 for URI $uri", e)
            null
        }
    }

    fun calculateMd5(inputStream: InputStream): String {
        return calculateHash(inputStream, "MD5")
    }

    private fun calculateHash(inputStream: InputStream, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
        val buffer = ByteArray(8192)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            digest.update(buffer, 0, bytesRead)
        }
        val hashBytes = digest.digest()
        val hexString = StringBuilder()
        for (b in hashBytes) {
            val hex = Integer.toHexString(0xff and b.toInt())
            if (hex.length == 1) hexString.append('0')
            hexString.append(hex)
        }
        return hexString.toString()
    }

    fun verifyChecksum(localChecksum: String?, remoteChecksum: String?): Boolean {
        if (localChecksum.isNullOrBlank() || remoteChecksum.isNullOrBlank()) return false
        return localChecksum.equals(remoteChecksum, ignoreCase = true)
    }
}
