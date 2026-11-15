package com.cloudora

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cloudora.core.di.AppContainer
import com.cloudora.worker.BackupWorker
import com.cloudora.worker.CameraMediaObserver
import com.cloudora.worker.CameraScanWorker
import com.cloudora.worker.CleanupWorker
import java.util.concurrent.TimeUnit

class CloudoraApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    private var cameraObserver: CameraMediaObserver? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        setupPeriodicWorkers()
        registerCameraMediaObserver()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    private fun registerCameraMediaObserver() {
        cameraObserver = CameraMediaObserver.register(this)
        // Also trigger an initial scan and auto-backup check on startup
        CameraScanWorker.scheduleImmediate(this)
    }

    private fun setupPeriodicWorkers() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodicCameraScan = PeriodicWorkRequestBuilder<CameraScanWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(CameraScanWorker.TAG_CAMERA_SCAN)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "cloudora_periodic_camera_scan",
            ExistingPeriodicWorkPolicy.KEEP,
            periodicCameraScan
        )

        val periodicBackup = PeriodicWorkRequestBuilder<BackupWorker>(2, TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(BackupWorker.TAG_BACKUP)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "cloudora_periodic_backup",
            ExistingPeriodicWorkPolicy.KEEP,
            periodicBackup
        )

        val periodicCleanup = PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
            .addTag(CleanupWorker.TAG_CLEANUP)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "cloudora_periodic_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            periodicCleanup
        )
    }
}
