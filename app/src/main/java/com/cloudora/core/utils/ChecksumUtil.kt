package com.cloudora.core.utils

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.InputStream
import java.security.MessageDigest

object ChecksumUtil {
    private const val TAG = "ChecksumUtil"

    fun calculateSha256(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                calculateSha256(inputStream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed calculating SHA-256 for URI $uri", e)
            null
        }
    }

    fun calculateSha256(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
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

    fun verifyChecksum(localSha256: String?, remoteSha256: String?): Boolean {
        if (localSha256.isNullOrBlank() || remoteSha256.isNullOrBlank()) return false
        return localSha256.equals(remoteSha256, ignoreCase = true)
    }
}
