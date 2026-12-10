package com.branchphotovault.data.model

import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoEntity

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
            a.equals("LOTUS GO FRESH", ignoreCase = true) || a.equals("LOTUS'S GO FRESH", ignoreCase = true) -> "LOTUS'S GO FRESH"
            a.equals("BIGCMINI", ignoreCase = true) || a.equals("MINI BIG C", ignoreCase = true) -> "MINI BIG C"
            a.equals("7-ELEVEN", ignoreCase = true) -> "7-ELEVEN"
            else -> a
        }
        val canonicalCode = if (canonicalAccount == "7-ELEVEN" &&
            code.matches(Regex("[0-9]{1,5}")) && code.any { it != '0' }) {
            code.padStart(5, '0')
        } else code
        return CanonicalBranchKey(canonicalAccount, canonicalCode)
    }

    /** Remove only a leading standalone 7-ELEVEN code matching the identity.
     * Preserve location numbers, all other accounts, and names with no suffix. */
    fun cleanShopName(account: String, branchCode: String, shopName: String): String {
        val key = canonical(account, branchCode)
        val name = shopName.trim()
        if (key.account != "7-ELEVEN" || !key.branchCode.matches(Regex("[0-9]{5}")) ||
            key.branchCode.all { it == '0' }) return name
        val bare = key.branchCode.trimStart('0')
        val prefix = Regex("^(?:0*" + bare + ")\\s+(.+)$")
        return prefix.matchEntire(name)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: name
    }

    /** The derived tag is regenerated from the current branch metadata, not the photo path. */
    fun photoTag(account: String, branchCode: String, shopName: String): String {
        val key = canonical(account, branchCode)
        return listOf(key.branchCode, cleanShopName(key.account,key.branchCode,shopName)).filter { it.isNotBlank() }.joinToString(" ")
    }

    fun normalizePhoto(photo: PhotoEntity, latestName: String = photo.shopName): PhotoEntity {
        val key = canonical(photo.account, photo.branchCode)
        val generated = photo.tag == null || photo.tag == listOf(photo.branchCode, photo.shopName.trim())
            .filter { it.isNotBlank() }.joinToString(" ") || photo.tag == photoTag(photo.account, photo.branchCode, photo.shopName) ||
            photo.tag == listOf(key.branchCode, photo.shopName.trim()).filter { it.isNotBlank() }.joinToString(" ")
        return photo.copy(account = key.account, branchCode = key.branchCode, shopName = cleanShopName(key.account,key.branchCode,latestName),
            tag = if (generated) photoTag(key.account, key.branchCode, latestName) else photo.tag)
    }

    // Never silently merge unexpected name conflicts; a failed migration rolls back.
    fun mergeBranches(branches: List<BranchEntity>): List<BranchEntity> =
        branches.groupBy { canonical(it.account,it.branchCode) }.map { (key, group) ->
            val knownCj730 = group.size > 1 && key == CanonicalBranchKey("CJ MORE","730") &&
                group.all { it.shopName.trim() in setOf("ท่าอิฐ","CJ ท่าอิฐ") }
            require(group.map { cleanShopName(key.account,key.branchCode,it.shopName) }.distinct().size == 1 || knownCj730) {
                "Conflicting branch identity: ${key.account} ${key.branchCode}"
            }
            val preferred = group.firstOrNull { it.account == key.account && it.branchCode == key.branchCode }
                ?: group.first()
            preferred.copy(account = key.account, branchCode = key.branchCode,
                shopName = if (knownCj730) "ท่าอิฐ" else cleanShopName(key.account,key.branchCode,preferred.shopName))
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
