package com.branchphotovault

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CaptureMigrationTest {
    @Test fun upgradesExistingV1WithoutChangingBranchesOrPhotos() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-test-" + UUID.randomUUID()
        val path = ctx.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
            old.execSQL("CREATE TABLE branches (account TEXT NOT NULL, branchCode TEXT NOT NULL, shopName TEXT NOT NULL, currentRoute INTEGER, rowNumber INTEGER, updatedAt TEXT, PRIMARY KEY(account,branchCode))")
            for (column in listOf("account","branchCode","shopName","currentRoute"))
                old.execSQL("CREATE INDEX index_branches_$column ON branches ($column)")
            old.execSQL("CREATE TABLE photos (id TEXT NOT NULL, account TEXT NOT NULL, branchCode TEXT NOT NULL, shopName TEXT NOT NULL, routeAtCapture INTEGER, localMainPath TEXT NOT NULL, localThumbPath TEXT NOT NULL, createdAt INTEGER NOT NULL, monthKey TEXT NOT NULL, note TEXT, tag TEXT, PRIMARY KEY(id))")
            old.execSQL("CREATE INDEX index_photos_account_branchCode ON photos (account,branchCode)")
            old.execSQL("CREATE INDEX index_photos_createdAt ON photos (createdAt)")
            old.execSQL("CREATE INDEX index_photos_monthKey ON photos (monthKey)")
            old.execSQL("INSERT INTO branches VALUES('A','001','Shop',7,12,'old')")
            old.execSQL("INSERT INTO photos VALUES('old-id','A','001','Shop',7,'/main.jpg','/thumb.jpg',1234,'2026-11','keep','tag')")
            old.version = 1
        }
        val db = Room.databaseBuilder(ctx,AppDatabase::class.java,name)
            .addMigrations(AppDatabase.MIGRATION_1_2,AppDatabase.MIGRATION_2_3,AppDatabase.MIGRATION_3_4,AppDatabase.MIGRATION_4_5,AppDatabase.MIGRATION_5_6).build()
        try {
            val p = requireNotNull(db.photoDao().getPhotoById("old-id"))
            assertEquals("/main.jpg",p.localMainPath); assertEquals("/thumb.jpg",p.localThumbPath)
            assertEquals("keep",p.note); assertEquals("tag",p.tag)
            assertEquals("Shop",db.branchDao().getBranch("A","001")?.shopName)
            assertTrue(db.captureJobs().all().isEmpty())
        } finally { db.close(); ctx.deleteDatabase(name) }
    }
}
