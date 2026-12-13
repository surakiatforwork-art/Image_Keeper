package com.branchphotovault.data.model

import org.junit.Assert.*
import org.junit.Test

class BranchMergePlannerTest {
    private fun branch(a:String,c:String,n:String)=BranchListItem(a,c,n,null,null,null,0)
    @Test fun mixedFieldsAndLeadingZeros() {
        val a=branch("7-ELEVEN","00497","Old")
        val b=branch("CJ MORE","497","New")
        val plan=BranchMergePlanner.plan(a,b,0,1,1,2)
        assertEquals("7-ELEVEN",plan.account)
        assertEquals("00497",plan.branchCode)
        assertEquals("New",plan.shopName)
        assertEquals(2,plan.profileSource)
        assertTrue(plan.valid)
    }
    @Test fun detectsThirdBranchWithoutMergingTopsAccounts() {
        val a=branch("TOPS","100","Same")
        val b=branch("TOPS DAILY","200","Same")
        val third=branch("TOPS","200","Other")
        val plan=BranchMergePlanner.plan(a,b,0,1,0,0)
        assertFalse(plan.conflicts(a,b,listOf(a,b)))
        assertTrue(plan.conflicts(a,b,listOf(a,b,third)))
        assertFalse(BranchMergePlanner.plan(a,b,1,1,1,1).conflicts(a,b,listOf(a,b,third)))
    }
    @Test fun rejectsInvalidMixedIdentityAndRanksSimilarBranches() {
        val a=branch("7-ELEVEN","00497","กฤษดานคร")
        val b=branch("LAWSON","P0497","กฤษดานคร")
        assertFalse(BranchMergePlanner.plan(a,b,0,1,0,0).valid)
        assertTrue(BranchMergePlanner.similarity(a,b)>BranchMergePlanner.similarity(a,branch("TOPS","888","Other")))
    }
}
