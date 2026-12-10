package com.branchphotovault.util

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.branchphotovault.data.model.BranchSortOption

object BranchQueryBuilder {

    fun build(
        searchText: String,
        accountFilter: String?,
        sortOption: BranchSortOption,
        onlyWithPhotos: Boolean = false
    ): SupportSQLiteQuery {
        val sql = StringBuilder(
            """
            SELECT 
                b.account AS account,
                b.branchCode AS branchCode,
                b.shopName AS shopName,
                b.currentRoute AS currentRoute,
                b.rowNumber AS rowNumber,
                b.updatedAt AS updatedAt,
                COUNT(p.id) AS photoCount,
                (SELECT q.localThumbPath FROM photos q WHERE q.account=b.account AND q.branchCode=b.branchCode ORDER BY q.createdAt DESC, q.id LIMIT 1) AS latestThumbPath,
                MAX(p.createdAt) AS latestPhotoAt,
                (SELECT group_concat(t.localThumbPath, char(10)) FROM (
                    SELECT q.localThumbPath FROM photos q
                    WHERE q.account=b.account AND q.branchCode=b.branchCode
                    ORDER BY q.createdAt DESC,q.id LIMIT 5
                ) t) AS previewThumbPaths,
                (SELECT q.id FROM photos q WHERE q.account=b.account AND q.branchCode=b.branchCode ORDER BY q.createdAt DESC,q.id LIMIT 1) AS latestPhotoId
            FROM branches b
            LEFT JOIN photos p
                ON p.account = b.account
                AND p.branchCode = b.branchCode
            WHERE 1 = 1
            """.trimIndent()
        )
        val args = mutableListOf<Any>()

        val terms = SearchTerms.parse(searchText)
        val ranking = mutableListOf<String>()
        val rankArgs = mutableListOf<Any>()
        // Bound the work for very long pasted input, without silently dropping terms.
        if (terms.size > 64) {
            sql.append("\nAND 0 = 1")
        } else for (term in terms) {
            if (term.account != null) {
                sql.append("\nAND b.account = ? COLLATE NOCASE")
                args += term.account
                continue
            }
            val word = term.text
            val numeric = word.all { it in '0'..'9' }
            val bare = word.trimStart('0')
            val sevenEquivalent = numeric && bare.isNotEmpty() && bare.length <= 5
            val exactCode = if (sevenEquivalent)
                "(lower(b.branchCode) = ? OR (b.account = '7-ELEVEN' AND length(b.branchCode) = 5 AND b.branchCode NOT GLOB '*[^0-9]*' AND ltrim(b.branchCode, '0') = ?))"
            else "lower(b.branchCode) = ?"
            val exactArgs = if (sevenEquivalent) listOf(word, bare) else listOf(word)
            val fields = mutableListOf(exactCode, "instr(lower(b.branchCode), ?) > 0", "instr(lower(b.shopName), ?) > 0")
            args.addAll(exactArgs)
            args += word
            args += word
            if (!numeric) {
                fields += "instr(lower(b.account), ?) > 0"
                args += word
            }
            sql.append("\nAND (").append(fields.joinToString(" OR ")).append(")")
            // Exact branch codes win over a partial code or a location number.
            // Use the chosen browse sort to break ties and unchanged for empty search.
            ranking += "(CASE WHEN $exactCode THEN 100 WHEN lower(b.shopName) = ? THEN 60 WHEN instr(lower(b.shopName), ?) = 1 THEN 30 WHEN instr(lower(b.branchCode), ?) > 0 THEN 20 WHEN instr(lower(b.shopName), ?) > 0 THEN 10 ELSE 1 END)"
            rankArgs.addAll(exactArgs)
            repeat(4) { rankArgs += word }
        }

        if (accountFilter != null) {
            sql.append("\nAND b.account = ?")
            args += accountFilter
        }

        sql.append(
            """
            
            GROUP BY b.account, b.branchCode, b.shopName, b.currentRoute, b.rowNumber, b.updatedAt
            """.trimIndent()
        )
        if (onlyWithPhotos) sql.append("\nHAVING COUNT(p.id) > 0")
        sql.append("\nORDER BY ")

        if (ranking.isNotEmpty()) {
            sql.append(ranking.joinToString(" + ")).append(" DESC, ")
            args.addAll(rankArgs)
        }

        when (sortOption) {
            BranchSortOption.ACCOUNT -> sql.append("b.account ASC, b.branchCode ASC")
            BranchSortOption.BRANCH_CODE -> sql.append("b.branchCode ASC, b.account ASC")
            BranchSortOption.SHOP_NAME -> sql.append("b.shopName COLLATE NOCASE ASC, b.account ASC")
            BranchSortOption.OLDEST_FIRST -> sql.append("MAX(p.createdAt) IS NULL, MAX(p.createdAt) ASC, b.account ASC, b.branchCode ASC")
            BranchSortOption.NEWEST_FIRST -> sql.append("MAX(p.createdAt) IS NULL, MAX(p.createdAt) DESC, b.account ASC, b.branchCode ASC")
        }

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }
}
