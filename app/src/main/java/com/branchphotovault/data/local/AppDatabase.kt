package com.branchphotovault.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [BranchEntity::class, PhotoEntity::class, com.phantom.camera.core.CaptureJob::class, PendingPhoto::class, MergeLocalState::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun branchDao(): BranchDao
    abstract fun photoDao(): PhotoDao
    abstract fun pendingPhotos(): PendingPhotoDao
    abstract fun mergeLocal():MergeLocalDao
    abstract fun captureJobs(): com.phantom.camera.core.CaptureJobDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        internal val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) = com.phantom.camera.core.CaptureJobSchema.create(database)
        }

        internal val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) = BranchIdentityMigration.migrate(database)
        }

        internal val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) = BranchIdentityMigration.migrate(database)
        }

        internal val MIGRATION_4_5 = object : androidx.room.migration.Migration(4,5) {
            override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS pending_photos (id TEXT NOT NULL PRIMARY KEY, mainPath TEXT NOT NULL, thumbPath TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }
        internal val MIGRATION_5_6=object:androidx.room.migration.Migration(5,6){
            override fun migrate(database:androidx.sqlite.db.SupportSQLiteDatabase){
                database.execSQL("CREATE TABLE IF NOT EXISTS merge_local_state (operationId TEXT NOT NULL PRIMARY KEY, profilePending INTEGER NOT NULL)")
            }
        }
        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context,
                    AppDatabase::class.java,
                    "branch_photo_vault.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6).build().also { INSTANCE = it }
            }
        }
    }
}

