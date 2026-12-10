package com.branchphotovault.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.branchphotovault.data.model.CanonicalBranchKey

internal object BranchIdentityMigration {
    fun migrate(db: SupportSQLiteDatabase) {
        val branches = mutableListOf<BranchEntity>()
        db.query("SELECT account, branchCode, shopName, currentRoute, rowNumber, updatedAt FROM branches").use { c ->
            while (c.moveToNext()) branches += BranchEntity(c.getString(0), c.getString(1), c.getString(2),
                if (c.isNull(3)) null else c.getInt(3), if (c.isNull(4)) null else c.getInt(4), c.getString(5))
        }
        val photoKeys = mutableListOf<Triple<String,String,String>>()
        db.query("SELECT account, branchCode, shopName FROM photos GROUP BY account, branchCode, shopName ORDER BY MAX(createdAt) DESC, shopName").use { c ->
            while (c.moveToNext()) photoKeys += Triple(c.getString(0),c.getString(1),c.getString(2))
        }
        val oldKeys = branches.map { it.account to it.branchCode }.toSet()
        val candidates = branches + photoKeys.filter { (a,b,_) -> (a to b) !in oldKeys }
            .distinctBy { it.first to it.second }.map { (a,b,n) -> BranchEntity(a,b,n,null,null,null) }
        val canonical = KeeperBranchIdentity.mergeBranches(candidates)
        val byKey = canonical.associateBy { CanonicalBranchKey(it.account,it.branchCode) }
        val photoCount = count(db,"photos")
        val jobsCount = count(db,"capture_jobs")
        // Room wraps the migration in a transaction. All validations run before writes.
        for ((a,b,_) in photoKeys.distinctBy { it.first to it.second }) {
            val key = KeeperBranchIdentity.canonical(a,b)
            val target = requireNotNull(byKey[key])
            db.execSQL("""UPDATE photos SET
                tag = CASE WHEN tag IS NULL OR tag = TRIM(branchCode || ' ' || shopName)
                    OR tag = TRIM(? || ' ' || shopName) THEN ? ELSE tag END,
                account = ?, branchCode = ?, shopName = ?
                WHERE account = ? AND branchCode = ?""",
                arrayOf(key.branchCode,KeeperBranchIdentity.photoTag(key.account,key.branchCode,target.shopName),
                    key.account,key.branchCode,target.shopName,a,b))
        }
        // Never move or delete files. All photo IDs, paths, notes and dates remain untouched.
        db.execSQL("DELETE FROM branches")
        canonical.forEach { b ->
            db.execSQL("INSERT INTO branches(account,branchCode,shopName,currentRoute,rowNumber,updatedAt) VALUES(?,?,?,?,?,?)",
                arrayOf(b.account,b.branchCode,b.shopName,b.currentRoute,b.rowNumber,b.updatedAt))
        }
        // Leave durable job payloads and journals byte-for-byte intact. They contain
        // the original key needed to validate the existing capture source path.
        // KeeperCaptureController canonicalizes the destination when draining.
        check(count(db,"photos") == photoCount && count(db,"capture_jobs") == jobsCount)
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Long =
        db.query("SELECT COUNT(*) FROM " + table).use { c -> check(c.moveToFirst()); c.getLong(0) }
}
