package com.cloudora.core.config

/**
 * Global configuration settings for Cloudora.
 */
object AppConfig {
    /**
     * Set to true while testing/debugging auto-backup so only a controlled batch of
     * camera files are uploaded at once without overloading storage or network.
     * In production mode (false), all photos and videos on the device are backed up.
     */
    const val IS_DEVELOPMENT_MODE: Boolean = false

    /**
     * Minimum free storage safety buffer (100 MB).
     * Accounts will stop accepting uploads when remaining storage falls below this threshold,
     * ensuring at least 100 MB is kept free before cloud storage gets full.
     */
    const val MIN_FREE_STORAGE_BUFFER_BYTES: Long = 100L * 1024L * 1024L

    /**
     * Maximum number of camera files to automatically queue/upload during development mode (4-5 files).
     * In production mode (IS_DEVELOPMENT_MODE = false), this limit is bypassed and ALL files are uploaded.
     */
    const val DEV_MAX_FILES_TO_UPLOAD: Int = 5
}
