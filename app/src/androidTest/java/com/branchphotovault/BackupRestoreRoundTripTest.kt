package com.branchphotovault

import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.repository.PhotoTransfer
import com.branchphotovault.data.repository.TransferFilter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BackupRestoreRoundTripTest {
    @Test fun legacyPrefixedNamesAndTagsRoundTripWithoutChangingFiles() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val root=File(ctx.cacheDir,"legacy-name-roundtrip-"+UUID.randomUUID()).apply{mkdirs()}
        val source=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val target=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        try {
            val main=File(root,"main.jpg")
            val thumb=File(root,"thumb.jpg")
            for (f in listOf(main,thumb)) {
                val b=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
                try { f.outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.JPEG,90,it)) } }
                finally { b.recycle() }
            }
            val name="02695 แจ้งวัฒนะ 38"
            val tags=listOf(null,"02695 02695 แจ้งวัฒนะ 38","custom")
            source.branchDao().upsert(BranchEntity("7-ELEVEN","2695",name,null,null,null))
            source.photoDao().insertAll(tags.mapIndexed { i,tag ->
                PhotoEntity("legacy-$i","7-ELEVEN","2695",name,null,main.absolutePath,thumb.absolutePath,
                    1796000000000L+i,"2026-12","note-$i",tag)
            })
            val archive=File(root,"legacy.zip")
            val uri=Uri.fromFile(archive)
            val exporter=PhotoTransfer(ctx,source,root)
            val importer=PhotoTransfer(ctx,target,File(root,"restored").apply{mkdirs()})
            assertEquals(3,exporter.export(uri,TransferFilter()))
            val bytes=archive.readBytes()
            val first=importer.import(uri,TransferFilter())
            assertEquals(3,first.imported)
            assertEquals("แจ้งวัฒนะ 38",target.branchDao().getBranch("7-ELEVEN","02695")?.shopName)
            val rows=target.photoDao().getAllForTransfer().sortedBy { it.id }
            assertEquals(3,rows.size)
            rows.forEachIndexed { i,p ->
                assertEquals("02695",p.branchCode)
                assertEquals("แจ้งวัฒนะ 38",p.shopName)
                assertEquals(if(i==2) "custom" else "02695 แจ้งวัฒนะ 38",p.tag)
                assertEquals("note-$i",p.note)
                assertArrayEquals(main.readBytes(),File(p.localMainPath).readBytes())
                assertArrayEquals(thumb.readBytes(),File(p.localThumbPath).readBytes())
            }
            val second=importer.import(uri,TransferFilter())
            assertEquals(3,second.skipped)
            assertEquals(0,second.conflicts)
            assertEquals(0,second.imported)
            assertArrayEquals(bytes,archive.readBytes())
            val marker=com.branchphotovault.data.local.MergeLocalState("restore:"+"c".repeat(64),false)
            source.mergeLocal().put(marker)
            val newer=Uri.fromFile(File(root,"new-generation.zip"))
            assertEquals(3,exporter.export(newer,TransferFilter()))
            assertTrue(runCatching{importer.import(newer,TransferFilter())}.isFailure)
            assertEquals(rows,target.photoDao().getAllForTransfer().sortedBy{it.id})
            target.mergeLocal().put(marker)
            assertTrue(runCatching{importer.import(uri,TransferFilter())}.isFailure)
            assertEquals(3,importer.import(newer,TransferFilter()).skipped)
            assertEquals(rows,target.photoDao().getAllForTransfer().sortedBy{it.id})
        } finally { source.close(); target.close(); root.deleteRecursively() }
    }

    @Test fun isolatedRoundTripDuplicatesConflictsCancelCorruptionAndRecovery() = runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        // Refuse to run on the installed user's real package. Only isolated QA build.
        check(ctx.packageName.endsWith(".backupqa"))
        val root=File(ctx.cacheDir,"backup-roundtrip-"+UUID.randomUUID()).apply{mkdirs()}
        val source=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val target=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val targetRoot=File(root,"target").apply{mkdirs()}
        try {
            val sourceRoot=File(root,"source").apply{mkdirs()}
            val main=File(sourceRoot,"main.jpg")
            val thumb=File(sourceRoot,"thumb.jpg")
            fun makeJpeg(f:File,w:Int,h:Int) {
                val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                try {
                    val random=java.util.Random(42)
                    val pixels=IntArray(w*h){random.nextInt() or (0xff shl 24)}
                    bitmap.setPixels(pixels,0,w,0,0,w,h)
                    f.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }
                } finally { bitmap.recycle() }
            }
            makeJpeg(main,1280,720);makeJpeg(thumb,160,90)
            val records=(0 until 8).map { i ->
                PhotoEntity("fixture-$i",if(i%2==0)"CJ" else "CJ MORE","730","ท่าอิฐ",2,
                    main.absolutePath,thumb.absolutePath,1796000000000L+i,"2026-12","note-$i","tag-$i")
            }
            source.photoDao().insertAll(records)
            source.branchDao().upsertAll(listOf(
                BranchEntity("CJ","730","ท่าอิฐ",2,null,null),
                BranchEntity("CJ MORE","730","ท่าอิฐ",2,null,null)))
            val exporter=PhotoTransfer(ctx,source,sourceRoot)
            val importer=PhotoTransfer(ctx,target,targetRoot)
            val archive=File(root,"backup.zip")
            val uri=Uri.fromFile(archive)
            assertEquals(8,exporter.export(uri,TransferFilter()))
            val before=archive.readBytes()
            val partial=importer.import(uri,TransferFilter(shop="CJ" to "730"))
            assertEquals(8,partial.imported);assertEquals(0,partial.filtered)
            val first=importer.import(uri,TransferFilter())
            assertEquals(0,first.imported);assertEquals(8,first.skipped);assertEquals(0,first.conflicts)
            val restored=target.photoDao().getAllForTransfer()
            assertEquals(8,restored.size)
            restored.forEach { p ->
                val orig=records.first{it.id==p.id}
                assertEquals(orig.copy(account="CJ MORE"),p.copy(localMainPath=orig.localMainPath,localThumbPath=orig.localThumbPath))
                assertArrayEquals(main.readBytes(),File(p.localMainPath).readBytes())
                assertArrayEquals(thumb.readBytes(),File(p.localThumbPath).readBytes())
            }
            assertEquals(1,target.branchDao().getAllForTransfer().size)
            val again=importer.import(uri,TransferFilter())
            assertEquals(0,again.imported);assertEquals(8,again.skipped);assertEquals(0,again.conflicts)
            val changed=restored.first().copy(tag="keep-local-tag")
            target.photoDao().insert(changed)
            val conflict=importer.import(uri,TransferFilter())
            assertEquals(7,conflict.skipped);assertEquals(1,conflict.conflicts)
            assertEquals(changed,target.photoDao().getPhotoById(changed.id))
            val damaged=restored[1]
            File(damaged.localMainPath).appendBytes(byteArrayOf(1))
            val byteConflict=importer.import(uri,TransferFilter())
            assertEquals(6,byteConflict.skipped);assertEquals(2,byteConflict.conflicts)
            // Simulate a killed restore: orphan stage is removable; referenced stage is not.
            val orphan=File(targetRoot,"transfers/restore-"+UUID.randomUUID()).apply{mkdirs()}
            File(orphan,".pending").writeText("keeper-restore-v1")
            File(orphan,"unused.jpg").writeBytes(byteArrayOf(1))
            val referenced=File(restored[0].localMainPath).parentFile!!
            File(referenced,".pending").writeText("keeper-restore-v1")
            assertEquals(1,importer.recoverInterruptedImports())
            assertFalse(orphan.exists());assertTrue(File(restored[0].localMainPath).exists())
            assertFalse(File(referenced,".pending").exists())
            // A second isolated DB starts empty for rollback scenarios.
            val empty=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
            try {
                val rollbackRoot=File(root,"rollback").apply{mkdirs()}
                val rollback=PhotoTransfer(ctx,empty,rollbackRoot)
                var cancel=false
                var failed=false
                try {
                    rollback.import(uri,TransferFilter(),checkCancelled={
                        if(cancel) throw kotlinx.coroutines.CancellationException("test cancel")
                    },onProgress={ if(it.staged>=1) cancel=true })
                } catch(_:kotlinx.coroutines.CancellationException) { failed=true }
                assertTrue(failed)
                assertTrue(empty.photoDao().getAllForTransfer().isEmpty())
                assertTrue(File(rollbackRoot,"transfers").listFiles().orEmpty().isEmpty())
                val truncated=File(root,"truncated.zip").apply{writeBytes(before.copyOf(before.size-22))}
                failed=false
                try { rollback.import(Uri.fromFile(truncated),TransferFilter()) } catch(_:Exception){failed=true}
                assertTrue(failed)
                assertTrue(empty.photoDao().getAllForTransfer().isEmpty())
                assertTrue(empty.branchDao().getAllForTransfer().isEmpty())
                assertTrue(File(rollbackRoot,"transfers").listFiles().orEmpty().isEmpty())
                val complete=rollback.import(uri,TransferFilter())
                assertEquals(8,complete.imported)
                assertEquals(8,empty.photoDao().getAllForTransfer().size)
            } finally { empty.close() }
            assertArrayEquals(before,archive.readBytes())
        } finally {
            source.close();target.close();root.deleteRecursively()
        }
    }
}
