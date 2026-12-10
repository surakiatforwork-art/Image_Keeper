package com.branchphotovault.util

import org.junit.Assert.*
import org.junit.Test

class SearchTermsTest {
    @Test fun accountAliasesUseLongestPhraseAndKeepTopsSeparate() {
        assertEquals(listOf(SearchTerms.Term("กฤษดานคร"), SearchTerms.Term("7-11","7-ELEVEN"), SearchTerms.Term("497")),
            SearchTerms.parse("กฤษดานคร 7-11 497"))
        assertEquals("TOPS DAILY", SearchTerms.parse("TOPS DAILY 497").first().account)
        assertEquals("TOPS", SearchTerms.parse("TOPS MARKET 497").first().account)
        assertEquals("CJ MORE", SearchTerms.parse("cJ MoRe 730").first().account)
        assertEquals("LOTUS'S GO FRESH", SearchTerms.parse("LOTUS’S GO FRESH 228").first().account)
        assertEquals("MINI BIG C", SearchTerms.parse("bigcmini 21226").first().account)
    }
    @Test fun whitespaceSeparatorsAndLiteralSpecialCharacters() {
        assertEquals(listOf("7-eleven","00497","หมู่บ้านกฤษดานคร"),
            SearchTerms.parse("  7-ELEVEN · 00497 | หมู่บ้านกฤษดานคร ").map { it.text })
        assertEquals(listOf("%","_","o'neil"),SearchTerms.parse("% _ O'Neil").map { it.text })
        assertTrue(SearchTerms.parse("  \n ").isEmpty())
    }
    @Test fun duplicateTermsAreHarmlessAndNumericCodeIsNotAccountAlias() {
        assertEquals(2,SearchTerms.parse("7-11 497 497 7-ELEVEN").size)
        assertNull(SearchTerms.parse("711").single().account)
    }
}
