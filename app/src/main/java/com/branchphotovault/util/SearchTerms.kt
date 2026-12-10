package com.branchphotovault.util

import java.util.Locale

/** Query-only aliases: never change stored identities or merge distinct accounts. */
internal object SearchTerms {
    data class Term(val text: String, val account: String? = null)

    private val aliases = mapOf(
        "7-eleven" to "7-ELEVEN", "7 eleven" to "7-ELEVEN",
        "7-11" to "7-ELEVEN", "7/11" to "7-ELEVEN", "7 11" to "7-ELEVEN",
        "เซเว่น" to "7-ELEVEN", "เซเว่นอีเลฟเว่น" to "7-ELEVEN",
        "เซเว่น อีเลฟเว่น" to "7-ELEVEN",
        "cj more" to "CJ MORE", "cj" to "CJ MORE",
        "lotus's go fresh" to "LOTUS'S GO FRESH", "lotus go fresh" to "LOTUS'S GO FRESH",
        "mini big c" to "MINI BIG C", "big c mini" to "MINI BIG C", "bigcmini" to "MINI BIG C",
        "tops daily" to "TOPS DAILY", "daily tops" to "TOPS DAILY",
        "tops market" to "TOPS", "tops" to "TOPS",
        "lawson" to "LAWSON", "jiffy" to "JIFFY"
    )
    private val maxAliasWords = aliases.keys.maxOf { it.count { c -> c == ' ' } + 1 }
    private val separator = Regex("[\\s,·|]+")
    fun parse(query: String): List<Term> {
        val words = query.lowercase(Locale.ROOT)
            .replace('’', '\'').replace('‘', '\'')
            .replace('–', '-').replace('—', '-').replace('‑', '-').replace('−', '-')
            .split(separator).filter { it.isNotBlank() }
        val terms = mutableListOf<Term>()
        var i = 0
        while (i < words.size) {
            var matched = false
            for (count in minOf(maxAliasWords, words.size-i) downTo 1) {
                val phrase = words.subList(i,i+count).joinToString(" ")
                val account = aliases[phrase] ?: continue
                terms += Term(phrase, account)
                i += count
                matched = true
                break
            }
            if (!matched) terms += Term(words[i++])
        }
        return terms.distinctBy { it.account ?: it.text }
    }
}
