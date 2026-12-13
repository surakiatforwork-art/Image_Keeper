package com.branchphotovault

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.Color
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.navigation.BranchWorkSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BranchMergeNavigationTest {
    @Test fun previewMergeDoesNotMutateRowsOrImages() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val ui=inst.uiAutomation
        val db=AppDatabase.getInstance(ctx)
        val session=BranchWorkSession(ctx)
        val prior=session.lastBranch()
        val token=UUID.randomUUID().toString().take(8)
        val a=BranchEntity("TOPS","QA_"+token+"A","Merge fixture "+token,null,null,null)
        val b=BranchEntity("TOPS DAILY","QA_"+token+"B",a.shopName,null,null,null)
        val rows=listOf(a,b)
        val before=runBlocking{db.branchDao().getAllForTransfer().toSet()}
        val beforePhotos=runBlocking{db.photoDao().getAllForTransfer().toSet()}
        val file=File(ctx.cacheDir,"merge-"+token+".jpg")
        val bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,100,it)}
        bitmap.recycle()
        val bytes=file.readBytes()
        val photo=PhotoEntity("merge-"+token,b.account,b.branchCode,b.shopName,null,file.absolutePath,file.absolutePath,System.currentTimeMillis(),"2026-12",null,b.branchCode+" "+b.shopName)
        fun nodes():List<AccessibilityNodeInfo>{
            val root=ui.rootInActiveWindow?:return emptyList()
            if(root.packageName?.toString()!=ctx.packageName)return emptyList()
            val result=mutableListOf<AccessibilityNodeInfo>()
            fun walk(n:AccessibilityNodeInfo){result.add(n);for(i in 0 until n.childCount)n.getChild(i)?.let(::walk)}
            walk(root);return result
        }
        fun waitNode(label:String):AccessibilityNodeInfo{
            val end=SystemClock.elapsedRealtime()+20000
            while(SystemClock.elapsedRealtime()<end){
                nodes().firstOrNull{it.text?.toString()==label||it.contentDescription?.toString()==label}?.let{return it}
                SystemClock.sleep(150)
            }
            throw AssertionError("Missing "+label+"; visible="+nodes().mapNotNull{it.text?.toString()?:it.contentDescription?.toString()})
        }
        fun click(label:String){
            val end=SystemClock.elapsedRealtime()+20000
            while(SystemClock.elapsedRealtime()<end){
                val hits=nodes().filter{it.text?.toString()==label||it.contentDescription?.toString()==label}
                for(hit in hits){
                    var n:AccessibilityNodeInfo?=hit
                    while(n!=null&&!n.isClickable)n=n.parent
                    if(n!=null&&n.isEnabled&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK)){
                        SystemClock.sleep(300)
                        return
                    }
                    // Some Material3 labels expose a visible enabled semantic node but
                    // the emulator accessibility action returns false. Tap its real bounds.
                    if(hit.isEnabled&&hit.isVisibleToUser){
                        val rect=android.graphics.Rect()
                        hit.getBoundsInScreen(rect)
                        if(!rect.isEmpty){
                            val now=SystemClock.uptimeMillis()
                            val down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,rect.exactCenterX(),rect.exactCenterY(),0)
                            val up=android.view.MotionEvent.obtain(now,now+70,android.view.MotionEvent.ACTION_UP,rect.exactCenterX(),rect.exactCenterY(),0)
                            down.source=android.view.InputDevice.SOURCE_TOUCHSCREEN;up.source=down.source
                            val ok=ui.injectInputEvent(down,true)&&ui.injectInputEvent(up,true)
                            down.recycle();up.recycle()
                            if(ok){SystemClock.sleep(400);return}
                        }
                    }
                }
                SystemClock.sleep(150)
            }
            throw AssertionError("Cannot click "+label+"; visible="+nodes().mapNotNull{it.text?.toString()?:it.contentDescription?.toString()})
        }
        fun send(row:BranchEntity){
            ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("imagekeeper://branch?v=1&source=sme-cvs&requestId=merge-"+token+"&account="+Uri.encode(row.account)+"&branchCode="+row.branchCode))
                .setPackage(ctx.packageName).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        try{
            runBlocking{db.branchDao().insertAllForTransfer(rows);assertNotEquals(-1L,db.photoDao().insertForTransfer(photo))}
            session.clearBranch()
            send(a)
            waitNode(a.account+" · "+a.branchCode)
            SystemClock.sleep(600)
            assertFalse(nodes().any { it.contentDescription?.toString() == "เพิ่มเติมสาขา" })
            click("เพิ่มเติม: มุมมองภาพและจัดการสาขา")
            waitNode("รูปแบบการแสดงผล")
            waitNode("จำนวนคอลัมน์ (มุมมองตาราง)")
            click("รวมสาขา")
            waitNode("เลือกสาขาที่ต้องการรวม")
            click("เลือกสาขา "+b.branchCode)
            waitNode("เลือกแล้ว: "+b.account+" · "+b.branchCode)
            click("ตรวจสอบสาขา")
            waitNode("ตรวจสอบว่าทั้งสองรายการคือร้านเดียวกัน")
            // B has one synthetic image. Open its gallery from the compare screen.
            click("ดูทั้งหมด สาขา B")
            click("เปิดภาพ 1")
            waitNode("1 / 1 • ปัดเพื่อดูภาพถัดไป")
            click("กลับไปยังภาพทั้งหมด")
            click("ย้อนกลับ")
            click("เลือกข้อมูลหลัก")
            click("สาขา B")
            click("ตรวจสอบและยืนยัน")
            waitNode("2 สาขา → 1 สาขา • 1 ภาพ")
            click("ผสานสาขา")
            waitNode("ยืนยันสิทธิ์ผสานสาขา")
            click("ยกเลิก")
            click("กลับไปยังสาขา")
            waitNode(a.account+" · "+a.branchCode)
            runBlocking{
                assertEquals(before+rows,db.branchDao().getAllForTransfer().toSet())
                assertEquals(beforePhotos+photo,db.photoDao().getAllForTransfer().toSet())
            }
            assertArrayEquals(bytes,file.readBytes())
        }finally{
            runBlocking{
                db.photoDao().deleteByIds(listOf(photo.id))
                for(row in rows) db.openHelper.writableDatabase.execSQL(
                    "DELETE FROM branches WHERE account=? AND branchCode=? AND shopName=? AND NOT EXISTS (SELECT 1 FROM photos WHERE account=? AND branchCode=?)",
                    arrayOf(row.account,row.branchCode,row.shopName,row.account,row.branchCode))
            }
            file.delete()
            if(prior==null)session.clearBranch() else session.rememberBranch(prior.first,prior.second)
        }
    }
}
