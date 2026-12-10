package com.branchphotovault.data.model

/**
 * Shared Keeper/CVS identity policy, derived from the CVS master sheet.
 * Deliberately do not guess aliases for other accounts or truncate branch codes.
 * Zero-only 7-ELEVEN codes are legacy test/sentinel records, not real branches.
 */
data class CanonicalBranchKey(val account: String, val branchCode: String)

object KeeperBranchIdentity {
    fun canonical(account: String, branchCode: String): CanonicalBranchKey {
        val a = account.trim()
        val code = branchCode.trim()
        val canonicalAccount = when {
            a.equals("CJ", ignoreCase = true) || a.equals("CJ MORE", ignoreCase = true) -> "CJ MORE"
            a.equals("7-ELEVEN", ignoreCase = true) -> "7-ELEVEN"
            else -> a
        }
        val canonicalCode = if (canonicalAccount == "7-ELEVEN" &&
            code.matches(Regex("[0-9]{1,5}")) && code.any { it != '0' }) {
            code.padStart(5, '0')
        } else code
        return CanonicalBranchKey(canonicalAccount, canonicalCode)
    }

    /** The derived tag is regenerated from the current branch metadata, not the photo path. */
    fun photoTag(account: String, branchCode: String, shopName: String): String {
        val key = canonical(account, branchCode)
        return listOf(key.branchCode, shopName.trim()).filter { it.isNotBlank() }.joinToString(" ")
    }

    data class Change(val original: CanonicalBranchKey, val target: CanonicalBranchKey)
    data class Plan(
        val changes: List<Change>,
        val collisions: Map<CanonicalBranchKey, List<CanonicalBranchKey>>
    )

    /** Dry run only. Never deletes rows, chooses a collision winner, or touches photo files. */
    fun plan(keys: Collection<CanonicalBranchKey>): Plan {
        val distinct = keys.distinct()
        val changes = distinct.map { Change(it, canonical(it.account, it.branchCode)) }
        return Plan(
            changes.filter { it.original != it.target },
            changes.groupBy { it.target }.filterValues { it.size > 1 }
                .mapValues { (_, values) -> values.map { it.original } }
        )
    }
}
