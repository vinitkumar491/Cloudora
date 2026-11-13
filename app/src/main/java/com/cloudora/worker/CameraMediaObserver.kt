package com.cloudora.worker

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log

/**
 * CameraMediaObserver listens to real-time additions to MediaStore (camera photos and videos).
 * When a new photo/video is clicked or added, it immediately schedules [CameraScanWorker]
 * to automatically scan and upload it.
 */
class CameraMediaObserver(
    private val context: Context
) : ContentObserver(Handler(Looper.getMainLooper())) {

    companion object {
        private const val TAG = "CameraMediaObserver"
        private var lastTriggerTime: Long = 0L
        private const val DEBOUNCE_INTERVAL_MS = 3000L // prevent spamming worker while camera captures burst

        fun register(context: Context): CameraMediaObserver {
            val observer = CameraMediaObserver(context.applicationContext)
            val resolver = context.contentResolver
            try {
                resolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    observer
                )
                resolver.registerContentObserver(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    true,
                    observer
                )
                Log.d(TAG, "Registered CameraMediaObserver for real-time camera backup.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register CameraMediaObserver: ${e.message}", e)
            }
            return observer
        }
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        val now = System.currentTimeMillis()
        if (now - lastTriggerTime > DEBOUNCE_INTERVAL_MS) {
            lastTriggerTime = now
            Log.d(TAG, "Camera media changed ($uri), triggering auto-backup scan...")
            CameraScanWorker.scheduleImmediate(context)
        }
    }
}

