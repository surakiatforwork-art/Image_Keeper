package com.branchphotovault.data.model

import org.junit.Assert.*
import org.junit.Test

class KeeperBranchIdentityTest {
    @Test fun sevenElevenMatchesCvsWithoutTruncation() {
        val samples = mapOf("56" to "00056", "497" to "00497", "6549" to "06549",
            "05335" to "05335", "15899" to "15899", "123456" to "123456",
            "P056" to "P056", "0" to "0", "00000" to "00000")
        samples.forEach { (old, expected) ->
            val result = KeeperBranchIdentity.canonical("7-ELEVEN", old)
            assertEquals(expected, result.branchCode)
            assertEquals(result, KeeperBranchIdentity.canonical(result.account, result.branchCode))
        }
    }

    @Test fun onlyConfirmedAliasesMerge() {
        assertEquals(CanonicalBranchKey("CJ MORE", "730"), KeeperBranchIdentity.canonical(" CJ ", "730"))
        assertEquals(CanonicalBranchKey("CJ MORE", "0730"), KeeperBranchIdentity.canonical("CJ MORE", "0730"))
        assertEquals(CanonicalBranchKey("LAWSON", "P0439"), KeeperBranchIdentity.canonical("LAWSON", "P0439"))
        assertEquals(CanonicalBranchKey("TOPS", "56"), KeeperBranchIdentity.canonical("TOPS", "56"))
        assertEquals(CanonicalBranchKey("MINI BIG C", "56"), KeeperBranchIdentity.canonical("MINI BIG C", "56"))
        assertNotEquals(KeeperBranchIdentity.canonical("CJ", "730"), KeeperBranchIdentity.canonical("LAWSON", "730"))
    }

    @Test fun allConfirmedAccountAliasesAndDistinctTops() {
        assertEquals(CanonicalBranchKey("LOTUS'S GO FRESH","228"),KeeperBranchIdentity.canonical("LOTUS GO FRESH","228"))
        assertEquals(CanonicalBranchKey("MINI BIG C","21226"),KeeperBranchIdentity.canonical("BIGCMINI","21226"))
        assertEquals(CanonicalBranchKey("MINI BIG C","0056"),KeeperBranchIdentity.canonical("bigcmini","0056"))
        assertEquals(CanonicalBranchKey("LOTUS'S GO FRESH","056"),KeeperBranchIdentity.canonical("lotus go fresh","056"))
        assertNotEquals(KeeperBranchIdentity.canonical("TOPS","56"),KeeperBranchIdentity.canonical("TOPS DAILY","56"))
    }

    @Test fun planDetectsCollisionsInsteadOfDiscardingRecords() {
        val cj = CanonicalBranchKey("CJ", "730")
        val cjMore = CanonicalBranchKey("CJ MORE", "730")
        val seven = CanonicalBranchKey("7-ELEVEN", "56")
        val padded = CanonicalBranchKey("7-ELEVEN", "00056")
        val tops = CanonicalBranchKey("TOPS", "56")
        val plan = KeeperBranchIdentity.plan(listOf(cj,cjMore,seven,padded,tops))
        assertEquals(2, plan.changes.size)
        assertEquals(setOf(cj,cjMore), plan.collisions.getValue(cjMore).toSet())
        assertEquals(setOf(seven,padded), plan.collisions.getValue(padded).toSet())
        assertEquals(2, plan.collisions.size)
    }

    @Test fun unexpectedCollisionFailsBeforeAnyDatabaseWrite() {
        fun branch(account: String, code: String, name: String) =
            com.branchphotovault.data.local.BranchEntity(account,code,name,null,null,null)
        val error = runCatching {
            KeeperBranchIdentity.mergeBranches(listOf(
                branch("7-ELEVEN","56","One"),branch("7-ELEVEN","00056","Other")))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        val known = KeeperBranchIdentity.mergeBranches(listOf(
            branch("CJ","730","CJ ท่าอิฐ"),branch("CJ MORE","730","ท่าอิฐ")))
        assertEquals(listOf(branch("CJ MORE","730","ท่าอิฐ")),known)
    }

    @Test fun generatedTagsUseLatestShopNameAndCanonicalCode() {
        assertEquals("00056 นนทบุรี 3", KeeperBranchIdentity.photoTag("7-ELEVEN", "56", "นนทบุรี 3"))
        assertEquals("730 ท่าอิฐ", KeeperBranchIdentity.photoTag("CJ", "730", "ท่าอิฐ"))
        assertEquals("00056 New name", KeeperBranchIdentity.photoTag("7-ELEVEN", "56", "New name"))
    }
}
