package com.branchphotovault

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.model.KeeperBranchIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EcosystemMigrationTest {
    @Test fun migrationPreservesFilesAndMergesOnlyConfirmedKeys() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val name = "ecosystem-migration-" + UUID.randomUUID()
        val path = ctx.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        val root = File(ctx.cacheDir,name).apply { mkdirs() }
        val main = File(root,"original.jpg").apply { writeBytes(byteArrayOf(1,2,3)) }
        val thumb = File(root,"thumb.jpg").apply { writeBytes(byteArrayOf(4,5,6)) }
        val payload = """{"account":"7-ELEVEN","branch":"56","shop":"Old","id":"queued-id"}"""
        SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
            old.execSQL("CREATE TABLE branches (account TEXT NOT NULL, branchCode TEXT NOT NULL, shopName TEXT NOT NULL, currentRoute INTEGER, rowNumber INTEGER, updatedAt TEXT, PRIMARY KEY(account,branchCode))")
            for (column in listOf("account","branchCode","shopName","currentRoute"))
                old.execSQL("CREATE INDEX index_branches_$column ON branches ($column)")
            old.execSQL("CREATE TABLE photos (id TEXT NOT NULL, account TEXT NOT NULL, branchCode TEXT NOT NULL, shopName TEXT NOT NULL, routeAtCapture INTEGER, localMainPath TEXT NOT NULL, localThumbPath TEXT NOT NULL, createdAt INTEGER NOT NULL, monthKey TEXT NOT NULL, note TEXT, tag TEXT, PRIMARY KEY(id))")
            old.execSQL("CREATE INDEX index_photos_account_branchCode ON photos (account,branchCode)")
            old.execSQL("CREATE INDEX index_photos_createdAt ON photos (createdAt)")
            old.execSQL("CREATE INDEX index_photos_monthKey ON photos (monthKey)")
            old.execSQL("CREATE TABLE capture_jobs (sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sourcePath TEXT NOT NULL, payload TEXT NOT NULL, capturedAt INTEGER NOT NULL, failures INTEGER NOT NULL)")
            old.execSQL("CREATE UNIQUE INDEX index_capture_jobs_sourcePath ON capture_jobs (sourcePath)")
            val branches = listOf(Triple("7-ELEVEN","56","Old"),Triple("CJ","730","CJ ท่าอิฐ"),
                Triple("CJ MORE","730","ท่าอิฐ"),Triple("TOPS","56","Other"),Triple("7-ELEVEN","0","test"), Triple("LOTUS GO FRESH","228","Lotus"),
                Triple("BIGCMINI","21226","Mini"), Triple("TOPS DAILY","56","Different"))
            branches.forEachIndexed { i,(a,b,n) ->
                old.execSQL("INSERT INTO branches VALUES(?,?,?,?,?,?)", arrayOf(a,b,n,7,i+2,"old"))
                old.execSQL("INSERT INTO photos VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    arrayOf("id-$i",a,b,n,7,main.absolutePath,thumb.absolutePath,1234L+i,"2026-11","note-$i",if(i==1)"custom" else if(i==2)"730 ท่าอิฐ" else null))
            }
            old.execSQL("INSERT INTO capture_jobs VALUES(1,?,?,1234,0)",arrayOf(main.absolutePath,payload))
            old.version = 2
        }
        val db = Room.databaseBuilder(ctx,AppDatabase::class.java,name).addMigrations(AppDatabase.MIGRATION_2_3,AppDatabase.MIGRATION_3_4,AppDatabase.MIGRATION_4_5,AppDatabase.MIGRATION_5_6).build()
        try {
            val rows = db.photoDao().getAllForTransfer()
            assertEquals(8,rows.size)
            assertEquals((0..7).map { "id-$it" },rows.map { it.id })
            assertTrue(rows.all { it.localMainPath == main.absolutePath && it.localThumbPath == thumb.absolutePath })
            assertArrayEquals(byteArrayOf(1,2,3),main.readBytes())
            assertArrayEquals(byteArrayOf(4,5,6),thumb.readBytes())
            assertEquals("00056",rows[0].branchCode)
            assertEquals("00056 Old",rows[0].tag)
            assertEquals("CJ MORE",rows[1].account)
            assertEquals("ท่าอิฐ",rows[1].shopName)
            assertEquals("custom",rows[1].tag)
            assertEquals("730 ท่าอิฐ",rows[2].tag)
            assertEquals("56",rows[3].branchCode)
            assertEquals("0",rows[4].branchCode)
            assertEquals("LOTUS'S GO FRESH",rows[5].account)
            assertEquals("228",rows[5].branchCode)
            assertEquals("MINI BIG C",rows[6].account)
            assertEquals("21226",rows[6].branchCode)
            assertEquals("TOPS DAILY",rows[7].account)
            assertEquals(7,db.branchDao().getAllForTransfer().size)
            assertEquals(2,db.photoDao().getPhotosForBranch("CJ MORE","730").size)
            assertEquals(payload,db.captureJobs().all().single().payload)
            val branch = requireNotNull(db.branchDao().getBranch("7-ELEVEN","00056"))
            db.branchDao().upsertAndRefresh(branch.copy(shopName="New"))
            assertEquals("00056 New",db.photoDao().getPhotoById("id-0")?.tag)
            assertEquals("note-0",db.photoDao().getPhotoById("id-0")?.note)
        } finally { db.close(); ctx.deleteDatabase(name); root.deleteRecursively() }
    }
}
