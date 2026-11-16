package com.cloudora.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cloudora.data.local.dao.AccountDao
import com.cloudora.data.local.dao.MediaDao
import com.cloudora.data.local.dao.UploadDao
import com.cloudora.data.local.entity.AccountEntity
import com.cloudora.data.local.entity.MediaEntity
import com.cloudora.data.local.entity.UploadEntity

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Create new table allowing NULL for sha256Checksum
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `media_new` (
                `mediaId` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `mimeType` TEXT NOT NULL,
                `fileSize` INTEGER NOT NULL,
                `sha256Checksum` TEXT,
                `driveAccountId` TEXT,
                `driveFileId` TEXT,
                `backupStatus` TEXT NOT NULL,
                `verificationStatus` TEXT NOT NULL,
                `localMediaUri` TEXT,
                `localDeletionStatus` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `thumbnailUri` TEXT,
                PRIMARY KEY(`mediaId`)
            )
        """.trimIndent())

        // Copy existing data over
        db.execSQL("""
            INSERT INTO `media_new` (
                `mediaId`, `fileName`, `mimeType`, `fileSize`, `sha256Checksum`,
                `driveAccountId`, `driveFileId`, `backupStatus`, `verificationStatus`,
                `localMediaUri`, `localDeletionStatus`, `createdAt`, `thumbnailUri`
            )
            SELECT 
                `mediaId`, `fileName`, `mimeType`, `fileSize`, 
                CASE WHEN `sha256Checksum` = '' THEN NULL ELSE `sha256Checksum` END,
                `driveAccountId`, `driveFileId`, `backupStatus`, `verificationStatus`,
                `localMediaUri`, `localDeletionStatus`, `createdAt`, `thumbnailUri`
            FROM `media`
        """.trimIndent())

        db.execSQL("DROP TABLE `media`")
        db.execSQL("ALTER TABLE `media_new` RENAME TO `media`")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_fileName` ON `media` (`fileName`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_createdAt` ON `media` (`createdAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_backupStatus` ON `media` (`backupStatus`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_verificationStatus` ON `media` (`verificationStatus`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_localDeletionStatus` ON `media` (`localDeletionStatus`)")
    }
}

@Database(
    entities = [
        AccountEntity::class,
        MediaEntity::class,
        UploadEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class CloudoraDatabase : RoomDatabase() {

    abstract fun accountDao(): AccountDao
    abstract fun mediaDao(): MediaDao
    abstract fun uploadDao(): UploadDao

    companion object {
        @Volatile
        private var INSTANCE: CloudoraDatabase? = null

        fun getInstance(context: Context): CloudoraDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    CloudoraDatabase::class.java,
                    "cloudora_unified.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

