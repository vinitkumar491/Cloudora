package com.cloudora.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.cloudora.data.local.dao.AccountDao
import com.cloudora.data.local.dao.MediaDao
import com.cloudora.data.local.dao.UploadDao
import com.cloudora.data.local.entity.AccountEntity
import com.cloudora.data.local.entity.MediaEntity
import com.cloudora.data.local.entity.UploadEntity

@Database(
    entities = [
        AccountEntity::class,
        MediaEntity::class,
        UploadEntity::class
    ],
    version = 1,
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
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

