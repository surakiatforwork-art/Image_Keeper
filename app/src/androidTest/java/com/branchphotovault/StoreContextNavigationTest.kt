package com.branchphotovault

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.navigation.BranchWorkSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Use public accessibility snapshots instead of Espresso hidden input APIs on API 36.1. */
@RunWith(AndroidJUnit4::class)
class StoreContextNavigationTest {
    @Test fun coldWarmAndRepeatedLinksOpenExactExistingBranch() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val ui=inst.uiAutomation
        val db=AppDatabase.getInstance(ctx)
        val session=BranchWorkSession(ctx)
        val prior=session.lastBranch()
        val code="QA_"+java.util.UUID.randomUUID().toString().take(8)
        val rows=listOf(BranchEntity("TOPS",code,"CVS fixture A",null,null,null),
            BranchEntity("TOPS DAILY",code,"CVS fixture B",null,null,null))
        val before=runBlocking { db.branchDao().getAllForTransfer().toSet() }
        val photos=runBlocking { db.photoDao().getAllForTransfer().toSet() }
        check(rows.none { r -> before.any { it.account==r.account&&it.branchCode==r.branchCode } })
        fun send(account:String,source:String,id:String,branchCode:String=code,version:String="1",shopName:String?=null) {
            val raw="imagekeeper://branch?v="+version+"&source="+source+"&requestId="+id+"&account="+Uri.encode(account)+"&branchCode="+branchCode+
                (shopName?.let{"&shopName="+Uri.encode(it)}?:"")
            val intent=Intent(Intent.ACTION_VIEW,Uri.parse(raw))
                .setPackage(ctx.packageName).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            assertNotNull(intent.resolveActivity(ctx.packageManager))
            ctx.startActivity(intent)
        }
        fun nodes():List<AccessibilityNodeInfo> {
            val root=ui.rootInActiveWindow?:return emptyList()
            if(root.packageName?.toString()!=ctx.packageName)return emptyList()
            val result=mutableListOf<AccessibilityNodeInfo>()
            fun walk(n:AccessibilityNodeInfo){result.add(n);for(i in 0 until n.childCount)n.getChild(i)?.let(::walk)}
            walk(root);return result
        }
        fun texts()=nodes().mapNotNull{it.text?.toString()}
        fun waitFor(label:String,condition:()->Boolean){
            val end=SystemClock.elapsedRealtime()+20000
            while(SystemClock.elapsedRealtime()<end){if(condition())return;SystemClock.sleep(150)}
            fail("Timed out: "+label+" visible="+texts())
        }
        fun await(account:String){
            waitFor(account+" branch"){
                texts().contains(account+" · "+code)&&session.lastBranch()==(account to code)
            }
            assertFalse(texts().contains("คัดลอก Deep Link"))
            assertEquals(account to code,session.lastBranch())
        }
        fun assertUnchanged(){
            runBlocking {
                assertEquals(before+rows,db.branchDao().getAllForTransfer().toSet())
                assertEquals(photos,db.photoDao().getAllForTransfer().toSet())
            }
        }
        fun clickText(label:String) {
            var node=nodes().firstOrNull { it.text?.toString()==label }
            assertNotNull(label,node)
            while(node!=null&&!node.isClickable)node=node.parent
            assertTrue(node?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
        }
        val added=BranchEntity("TOPS",code+"_new","CVS new fixture",null,null,null)
        val settings=com.branchphotovault.data.repository.SettingsRepository(ctx)
        val priorUrl=runBlocking { settings.getBaseUrl() }
        try {
            // Guard QA against accidental production writes even if a fixture is absent.
            runBlocking { settings.setBaseUrl("YOUR_APPS_SCRIPT_WEB_APP_URL_HERE") }
            runBlocking { db.branchDao().insertAllForTransfer(rows) }
            session.clearBranch()
            send("TOPS","phantom-cvs","keeper-test-a")
            await("TOPS")
            SystemClock.sleep(800)
            send("TOPS DAILY","sme-cvs","keeper-test-b")
            await("TOPS DAILY")
            send("TOPS DAILY","sme-cvs","keeper-test-b")
            SystemClock.sleep(1000);await("TOPS DAILY")
            send("TOPS","sme-cvs","keeper-invalid",version="2")
            SystemClock.sleep(900);await("TOPS DAILY")
            send("TOPS","sme-cvs","keeper-unknown",branchCode=code+"_missing")
            SystemClock.sleep(900);await("TOPS DAILY")
            val edit=nodes().firstOrNull{it.contentDescription?.toString()=="แก้ไขชื่อร้านและรูปโปรไฟล์"}
            assertNotNull("Existing edit action",edit)
            var target=edit
            while(target!=null&&!target.isClickable)target=target.parent
            assertTrue(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
            waitFor("edit dialog"){texts().any{it=="แก้ไขข้อมูลสาขา"}}
            send("TOPS","phantom-cvs","keeper-busy")
            SystemClock.sleep(1300)
            assertTrue("Draft must not be interrupted",texts().contains("แก้ไขข้อมูลสาขา"))
            assertEquals("TOPS DAILY" to code,session.lastBranch())
            // The same request must open automatically after the protected draft ends.
            var cancel=nodes().firstOrNull { it.text?.toString()=="ยกเลิก" }
            assertNotNull("Cancel edit",cancel)
            while(cancel!=null&&!cancel.isClickable)cancel=cancel.parent
            assertTrue(cancel?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)
            await("TOPS")
            assertUnchanged()
            send("TOPS","sme-cvs","keeper-create-cancel",branchCode=added.branchCode,shopName=added.shopName)
            waitFor("creation popup"){texts().contains("ไม่พบสาขานี้")&&texts().contains(added.shopName)}
            clickText("ยังก่อน")
            waitFor("dismissed"){!texts().contains("ไม่พบสาขานี้")}
            assertUnchanged()
            send("TOPS","phantom-cvs","keeper-create-duplicate",branchCode=added.branchCode,shopName=added.shopName)
            waitFor("creation popup again"){texts().contains("ไม่พบสาขานี้")}
            // A rejected write must keep the prompt and offer retry.
            clickText("สร้างโฟลเดอร์")
            waitFor("retry after failed write"){texts().contains("ลองอีกครั้ง")}
            assertUnchanged()
            // Simulate a concurrent sync making this branch available. No live Sheet call.
            assertNotEquals(-1L,runBlocking { db.branchDao().insertForTransfer(added) })
            clickText("ลองอีกครั้ง")
            waitFor("existing branch opened"){
                texts().contains(added.account+" · "+added.branchCode)&&session.lastBranch()==(added.account to added.branchCode)
            }
            runBlocking {
                assertEquals(before+rows+added,db.branchDao().getAllForTransfer().toSet())
                assertEquals(photos,db.photoDao().getAllForTransfer().toSet())
            }
        }finally {
            // Only synthetic fixture identities; never clear a user's database.
            runBlocking {
                for(row in rows+added) db.openHelper.writableDatabase.execSQL(
                    "DELETE FROM branches WHERE account=? AND branchCode=? AND shopName=? AND NOT EXISTS (SELECT 1 FROM photos WHERE account=? AND branchCode=?)",
                    arrayOf(row.account,row.branchCode,row.shopName,row.account,row.branchCode))
            }
            runBlocking { settings.setBaseUrl(priorUrl) }
            if(prior==null)session.clearBranch() else session.rememberBranch(prior.first,prior.second)
        }
    }
}
