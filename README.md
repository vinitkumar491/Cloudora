# Cloudora — Your Memories. One Cloud.
**Version 1.0** · Native Android Cloud Storage Management

Cloudora is a native Android application built with **Kotlin** and **Jetpack Compose** that combines the storage capacity of multiple Google Drive accounts (up to 5 accounts, pooling up to 75 GB+) into one seamless personal cloud experience.

---

## 🌟 Key Features

1. **Multi-Account Storage Pooling (Up to 5 Google Accounts)**
   - Connect up to 5 Google Drive accounts with independent OAuth 2.0 authentication.
   - Aggregate actual quotas dynamically into a single unified storage pool.

2. **Unified Storage Dashboard**
   - Live visualizer showing total pooled capacity, consumed storage, and available headroom.
   - Segmented color-coded storage bar attributing usage to individual connected accounts.
   - Quick statistics for available cloud space and live backup queue status.

3. **Free Up Storage (Primary Differentiating Feature)**
   - **Step 1:** Scans local device media using Android `MediaStore`.
   - **Step 2:** Matches local media against Cloudora's backup database.
   - **Step 3:** Cloud Integrity Verification — checks Drive file ID existence, accessibility, file size, and SHA-256 checksums before any file is qualified.
   - **Step 4:** Calculates potential storage freed by category (Photos and Videos).
   - **Step 5:** Explicit User Confirmation modal with full safety breakdown.
   - **Step 6:** Safe deletion of local copies via Android MediaStore. Cloud originals remain untouched.
   - **Step 7:** Detailed Cleanup Report and preservation of local cached thumbnails so the unified gallery remains browsable.

4. **Intelligent Storage Distribution**
   - Automatically selects the Google Drive account with the highest available storage capacity for new uploads.
   - Auto-failover if an account nears its quota limit.
   - WorkManager background workers respect Wi-Fi and battery charging constraints.

5. **Unified Media Gallery**
   - Timeline-based browsing grouped by Month and Year.
   - Filter chips: All, Photos, Videos, Cloud Synced, Device Only.
   - Instant search by filename.
   - Drive Account badge showing which Google account hosts each memory.
   - Metadata preview dialog with SHA-256 checksum and Drive links.

6. **Dedicated Backup Center**
   - Real-time upload progress card.
   - Persistent WorkManager queue.
   - Failed upload recovery with individual and batch retry.
   - Pause / Resume controls.

7. **Hardware-Backed Privacy & Security**
   - Google OAuth 2.0 with minimal `drive.file` scope.
   - Tokens stored securely using Android Keystore and `EncryptedSharedPreferences` (AES-256-GCM / AES-256-SIV).

---

## 🏗️ Architecture & Technology Stack

| Layer | Technologies |
|---|---|
| **Architecture** | Clean Architecture + MVVM |
| **Language** | Kotlin 2.0.21 |
| **UI Framework** | Jetpack Compose + Material 3 |
| **Navigation** | Navigation Compose |
| **Database** | Room 2.6.1 (with KSP) |
| **Background Processing** | AndroidX WorkManager 2.10.0 |
| **Networking** | OkHttp 4.12.0 + Gson + Google Drive REST API v3 |
| **Security** | AndroidX Security Crypto (EncryptedSharedPreferences / Android Keystore) |
| **Preferences** | Jetpack DataStore Preferences |
| **Image Loading** | Coil Compose 2.7.0 |

---

## 📁 Project Structure

```text
e:/Cloudora/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/cloudora/
│       │   │   ├── CloudoraApp.kt
│       │   │   ├── MainActivity.kt
│       │   │   ├── core/
│       │   │   │   ├── di/AppContainer.kt
│       │   │   │   ├── navigation/Screen.kt
│       │   │   │   ├── security/SecureTokenStorage.kt
│       │   │   │   ├── theme/Color.kt, Theme.kt, Type.kt
│       │   │   │   └── utils/ChecksumUtil.kt, FileSizeFormatter.kt, DateTimeUtils.kt
│       │   │   ├── data/
│       │   │   │   ├── local/
│       │   │   │   │   ├── CloudoraDatabase.kt
│       │   │   │   │   ├── dao/AccountDao.kt, MediaDao.kt, UploadDao.kt
│       │   │   │   │   └── entity/AccountEntity.kt, MediaEntity.kt, UploadEntity.kt
│       │   │   │   ├── remote/
│       │   │   │   │   ├── GoogleDriveModels.kt
│       │   │   │   │   └── GoogleDriveService.kt
│       │   │   │   └── repository/
│       │   │   │       ├── AccountRepositoryImpl.kt
│       │   │   │       ├── BackupRepositoryImpl.kt
│       │   │   │       ├── MediaRepositoryImpl.kt
│       │   │   │       └── SettingsRepositoryImpl.kt
│       │   │   ├── domain/
│       │   │   │   ├── model/GoogleAccount.kt, MediaItem.kt, StorageSummary.kt, UploadQueueItem.kt
│       │   │   │   ├── repository/AccountRepository.kt, BackupRepository.kt, MediaRepository.kt, SettingsRepository.kt
│       │   │   │   └── usecase/
│       │   │   │       ├── CalculateStorageSummaryUseCase.kt
│       │   │   │       ├── ScanAndIdentifyCleanupUseCase.kt
│       │   │   │       ├── SelectBestAccountForUploadUseCase.kt
│       │   │   │       └── VerifyBackupIntegrityUseCase.kt
│       │   │   ├── feature/
│       │   │   │   ├── accounts/AccountsScreen.kt, AccountsViewModel.kt
│       │   │   │   ├── backup/BackupScreen.kt, BackupViewModel.kt
│       │   │   │   ├── cleanup/FreeUpStorageScreen.kt, CleanupViewModel.kt
│       │   │   │   ├── components/Components.kt
│       │   │   │   ├── dashboard/DashboardScreen.kt, DashboardViewModel.kt
│       │   │   │   ├── gallery/GalleryScreen.kt, GalleryViewModel.kt
│       │   │   │   └── settings/SettingsScreen.kt, SettingsViewModel.kt
│       │   │   └── worker/
│       │   │       ├── BackupWorker.kt
│       │   │       └── CleanupWorker.kt
│       │   └── res/
│       └── test/java/com/cloudora/
│           ├── AlgorithmAndDistributionTest.kt
│           └── FileSizeFormatterTest.kt
├── build.gradle.kts
├── gradle.properties
├── local.properties
└── settings.gradle.kts
```

---

## 🚀 Building & Testing

### Build Debug APK:
```powershell
.\gradlew.bat assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

### Run Unit Tests:
```powershell
.\gradlew.bat test
```
All unit tests verify:
- Multi-account intelligent storage distribution algorithm (PRD 4.4)
- Disconnected / expired account exclusion and failover logic
- Unified storage calculations and quotas (PRD 4.2)
- File size conversions and checksum utilities

