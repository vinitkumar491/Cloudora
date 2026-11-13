package com.cloudora

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.cloudora.core.di.AppContainer
import com.cloudora.worker.BackupWorker
import com.cloudora.worker.CleanupWorker
import java.util.concurrent.TimeUnit

class CloudoraApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        setupPeriodicWorkers()
    }

    private fun setupPeriodicWorkers() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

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

