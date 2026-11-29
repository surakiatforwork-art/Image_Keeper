package com.branchphotovault.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [BranchEntity::class, PhotoEntity::class, com.phantom.camera.core.CaptureJob::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun branchDao(): BranchDao
    abstract fun photoDao(): PhotoDao
    abstract fun captureJobs(): com.phantom.camera.core.CaptureJobDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        internal val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) = com.phantom.camera.core.CaptureJobSchema.create(database)
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context,
                    AppDatabase::class.java,
                    "branch_photo_vault.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}

