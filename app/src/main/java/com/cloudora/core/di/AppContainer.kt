package com.cloudora.core.di

import android.content.Context
import com.cloudora.core.security.GoogleAuthManager
import com.cloudora.core.security.SecureTokenStorage
import com.cloudora.core.security.TokenStorage
import com.cloudora.data.local.CloudoraDatabase
import com.cloudora.data.remote.GoogleDriveService
import com.cloudora.data.remote.GoogleDriveServiceImpl
import com.cloudora.data.repository.AccountRepositoryImpl
import com.cloudora.data.repository.BackupRepositoryImpl
import com.cloudora.data.repository.MediaRepositoryImpl
import com.cloudora.data.repository.SettingsRepositoryImpl
import com.cloudora.domain.repository.AccountRepository
import com.cloudora.domain.repository.BackupRepository
import com.cloudora.domain.repository.MediaRepository
import com.cloudora.domain.repository.SettingsRepository
import com.cloudora.domain.usecase.CalculateStorageSummaryUseCase
import com.cloudora.domain.usecase.ScanAndIdentifyCleanupUseCase
import com.cloudora.domain.usecase.SelectBestAccountForUploadUseCase
import com.cloudora.domain.usecase.VerifyBackupIntegrityUseCase

class AppContainer(val context: Context) {

    val database: CloudoraDatabase by lazy {
        CloudoraDatabase.getInstance(context)
    }

    val tokenStorage: TokenStorage by lazy {
        SecureTokenStorage(context)
    }

    val googleAuthManager: GoogleAuthManager by lazy {
        GoogleAuthManager(context)
    }

    val driveService: GoogleDriveService by lazy {
        GoogleDriveServiceImpl()
    }

    val accountRepository: AccountRepository by lazy {
        AccountRepositoryImpl(
            accountDao = database.accountDao(),
            driveService = driveService,
            tokenStorage = tokenStorage,
            googleAuthManager = googleAuthManager
        )
    }

    val mediaRepository: MediaRepository by lazy {
        MediaRepositoryImpl(
            context = context,
            mediaDao = database.mediaDao(),
            accountDao = database.accountDao()
        )
    }

    val backupRepository: BackupRepository by lazy {
        BackupRepositoryImpl(
            context = context,
            uploadDao = database.uploadDao(),
            mediaDao = database.mediaDao(),
            accountDao = database.accountDao()
        )
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(context = context)
    }

    // Use cases
    val calculateStorageSummaryUseCase: CalculateStorageSummaryUseCase by lazy {
        CalculateStorageSummaryUseCase(accountRepository)
    }

    val selectBestAccountForUploadUseCase: SelectBestAccountForUploadUseCase by lazy {
        SelectBestAccountForUploadUseCase(accountRepository)
    }

    val verifyBackupIntegrityUseCase: VerifyBackupIntegrityUseCase by lazy {
        VerifyBackupIntegrityUseCase(
            accountRepository = accountRepository,
            driveService = driveService,
            tokenStorage = tokenStorage,
            context = context
        )
    }

    val scanAndIdentifyCleanupUseCase: ScanAndIdentifyCleanupUseCase by lazy {
        ScanAndIdentifyCleanupUseCase(
            mediaRepository = mediaRepository,
            verifyIntegrity = verifyBackupIntegrityUseCase
        )
    }
}
