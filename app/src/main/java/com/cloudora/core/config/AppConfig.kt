package com.cloudora.core.config

/**
 * Global configuration settings for Cloudora.
 */
object AppConfig {
    /**
     * Set to true while testing/debugging auto-backup so only a controlled batch of
     * camera files are uploaded at once without overloading storage or network.
     * When ready for full production, change this to false or increase MAX_FILES_TO_UPLOAD.
     */
    const val IS_DEVELOPMENT_MODE: Boolean = true

    /**
     * Maximum number of camera files to automatically queue/upload during development mode (4-5 files).
     * Later, when IS_DEVELOPMENT_MODE = false, this limit is bypassed and ALL camera files are uploaded.
     */
    const val DEV_MAX_FILES_TO_UPLOAD: Int = 5
}

