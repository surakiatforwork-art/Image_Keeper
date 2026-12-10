package com.branchphotovault

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.model.BranchSortOption
import com.branchphotovault.util.BranchQueryBuilder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in read-only smoke test against a previously synced QA database.
 * Never targets production or writes to the server. */
@RunWith(AndroidJUnit4::class)
class LiveSmartSearchSmokeTest {
    @Test fun userExamplesFindRealKeeperBranch() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSearch") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".backupqa"))
        val db = AppDatabase.getInstance(context)
        suspend fun search(query: String) =
            db.branchDao().observeBranchListItems(BranchQueryBuilder.build(query,null,BranchSortOption.ACCOUNT)).first()
        val all = search("")
        val target = all.single { it.account=="7-ELEVEN" && it.branchCode=="00497" }
        assertTrue("Expected a synced store database",all.size >= 1000)
        assertTrue(target.shopName.contains("กฤษดานคร"))
        val queries = listOf("7-ELEVEN 00497 หมู่บ้านกฤษดานคร","497","0497","00497",
            "กฤษดานคร","กฤษดานคร 497","497 กฤษดานคร","7-eleven กฤษดา","กฤษดา 7-11 497",
            "เซเว่น 497 กฤษดานคร")
        for (query in queries) {
            val result = search(query)
            assertTrue("Missing real branch for $query",result.any { it.account==target.account && it.branchCode==target.branchCode })
            if (query.contains("497")) assertEquals("Exact branch must rank first for $query",target,result.first())
        }
        android.util.Log.i("KeeperSearchQA","rows="+all.size+" queries="+queries.size+" exactCode=00497")
    }
}
