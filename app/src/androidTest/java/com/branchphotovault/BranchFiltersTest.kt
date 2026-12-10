package com.branchphotovault

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.model.BranchSortOption
import com.branchphotovault.util.BranchQueryBuilder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BranchFiltersTest {
    @Test fun smartSearchMatchesMixedOrderAliasesAndRanksExactBranchCodes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".backupqa"))
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val rows = listOf(
                Triple("7-ELEVEN","00497","หมู่บ้านกฤษดานคร"),
                Triple("7-ELEVEN","14970","กฤษดานคร จุด 2"),
                Triple("7-ELEVEN","00123","กฤษดานคร ซอย 497"),
                Triple("CJ MORE","497","กฤษดานคร"),
                Triple("TOPS","497","Market"),
                Triple("TOPS DAILY","497","Daily"),
                Triple("LOTUS'S GO FRESH","228","นวนคร"),
                Triple("MINI BIG C","21226","บางบัวทอง"),
                Triple("LAWSON","P0439","O'Neil 100%_shop")
            )
            db.branchDao().upsertAll(rows.map { (a,b,n) -> BranchEntity(a,b,n,null,null,null) })
            db.photoDao().insert(PhotoEntity("fixture","7-ELEVEN","00497","หมู่บ้านกฤษดานคร",null,"unused","unused",10L,"1970-01"))
            suspend fun search(query: String, account: String? = null, only: Boolean = false,
                sort: BranchSortOption = BranchSortOption.BRANCH_CODE) =
                db.branchDao().observeBranchListItems(BranchQueryBuilder.build(query,account,sort,only)).first()
            val key = "7-ELEVEN" to "00497"
            for (query in listOf("7-ELEVEN 00497 หมู่บ้านกฤษดานคร","497","0497","00497","กฤษดานคร",
                "กฤษดานคร 497","497 กฤษดานคร","7-eleven กฤษดา","กฤษดา 7-11 497",
                "หมู่บ้านกฤษดานคร 000497 7/11","7 eleven · 00497 | กฤษดานคร",
                "  เซเว่น   497   กฤษดานคร  ")) {
                val result = search(query)
                assertTrue("Missing expected result: $query",result.any { (it.account to it.branchCode)==key })
                if (query.contains("497") && query.contains("กฤษดา"))
                    assertFalse("Exact code must rank above partial matches: $query",
                        result.takeWhile { (it.account to it.branchCode)!=key }.any { it.branchCode=="14970" || it.branchCode=="00123" })
            }
            assertEquals(key,search("497","7-ELEVEN").first().let { it.account to it.branchCode })
            assertEquals(listOf("00497"),search("497","7-ELEVEN",true).map { it.branchCode })
            assertEquals(listOf("CJ MORE"),search("CJ 497").map { it.account })
            assertEquals(listOf("TOPS"),search("TOPS MARKET 497").map { it.account })
            assertEquals(listOf("TOPS DAILY"),search("TOPS DAILY 497").map { it.account })
            assertEquals(listOf("LOTUS'S GO FRESH"),search("LOTUS GO FRESH 228").map { it.account })
            assertEquals(listOf("MINI BIG C"),search("BIGCMINI 21226").map { it.account })
            assertEquals(listOf("P0439"),search("lawson p0439 o'neil").map { it.branchCode })
            assertEquals(listOf("P0439"),search("%_").map { it.branchCode })
            assertTrue(search("497 ไม่มีร้านนี้").isEmpty())
            assertTrue(search("497' OR 1=1 --").isEmpty())
            assertTrue(search("CJ 497","TOPS DAILY").isEmpty())
            assertEquals(rows.size,search("").size)
            for (sort in BranchSortOption.entries) assertEquals(key, search("497","7-ELEVEN",false,sort).first().let { it.account to it.branchCode })
        } finally { db.close() }
    }

    @Test fun timeSortingAndPhotoFilterCombineWithAccountAndSearch() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            for (code in listOf("old", "new", "empty", "tie"))
                db.branchDao().upsert(BranchEntity("CJ MORE", code, "Shop $code", 9, null, null))
            db.branchDao().upsert(BranchEntity("OTHER", "other", "Other shop", 1, null, null))
            for ((id, code, time) in listOf(Triple("1", "old", 10L), Triple("2", "new", 5L),
                    Triple("3", "new", 30L), Triple("4", "tie", 30L))) {
                db.photoDao().insert(PhotoEntity(id,"CJ MORE",code,"Shop $code",9,"unused","unused",time,"1970-01"))
            }
            suspend fun codes(sort: BranchSortOption, only: Boolean = false, search: String = "") =
                db.branchDao().observeBranchListItems(BranchQueryBuilder.build(search,"CJ MORE",sort,only)).first().map { it.branchCode }
            assertEquals(listOf("old","new","tie","empty"),codes(BranchSortOption.OLDEST_FIRST))
            assertEquals(listOf("new","tie","old","empty"),codes(BranchSortOption.NEWEST_FIRST))
            assertEquals(listOf("new","tie","old"),codes(BranchSortOption.NEWEST_FIRST,true))
            assertEquals(listOf("new"),codes(BranchSortOption.ACCOUNT,true,"new"))
            for (sort in BranchSortOption.entries) assertEquals(3,codes(sort,true).size)
            db.photoDao().deleteByIds(listOf("1"))
            assertEquals(listOf("new","tie"),codes(BranchSortOption.NEWEST_FIRST,true))
        } finally { db.close() }
    }
    @Test fun previewStackIsBoundedAndNeverMixesAccounts()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).build()
        try{
            db.branchDao().upsert(BranchEntity("7-ELEVEN","00497","Shop A",null,null,null))
            db.branchDao().upsert(BranchEntity("CJ MORE","00497","Shop B",null,null,null))
            for(n in 1..8) db.photoDao().insert(PhotoEntity("a"+n,"7-ELEVEN","00497","Shop A",null,"main"+n,"thumb"+n,n.toLong(),"1970-01"))
            db.photoDao().insert(PhotoEntity("b","CJ MORE","00497","Shop B",null,"otherMain","otherThumb",99L,"1970-01"))
            val rows=db.branchDao().observeBranchListItems(BranchQueryBuilder.build("",null,BranchSortOption.ACCOUNT)).first()
            val a=rows.first{it.account=="7-ELEVEN"}
            val b=rows.first{it.account=="CJ MORE"}
            assertEquals(listOf("thumb8","thumb7","thumb6","thumb5","thumb4"),a.previewThumbPaths?.lines())
            assertEquals("a8",a.latestPhotoId)
            assertEquals("otherThumb",b.previewThumbPaths)
            assertEquals("b",b.latestPhotoId)
            assertEquals(8,a.photoCount)
        }finally{db.close()}
    }

}
