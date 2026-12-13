package com.branchphotovault.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import com.branchphotovault.data.model.BranchListItem
import kotlinx.coroutines.flow.Flow

@Dao
abstract class BranchDao {
    @Query("SELECT COUNT(*) FROM branches")
    abstract fun observeBranchCount(): Flow<Int>

    @Query("SELECT * FROM branches")
    abstract suspend fun getAllForTransfer(): List<BranchEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertForTransfer(branch: BranchEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertAllForTransfer(branches: List<BranchEntity>): List<Long>

    @RawQuery(observedEntities = [BranchEntity::class, PhotoEntity::class])
    abstract fun observeBranchListItems(query: SupportSQLiteQuery): Flow<List<BranchListItem>>

    @Query(
        """
        SELECT * FROM branches
        WHERE account = :account AND branchCode = :branchCode
        LIMIT 1
        """
    )
    abstract fun observeBranch(account: String, branchCode: String): Flow<BranchEntity?>

    @Query(
        """
        SELECT * FROM branches
        WHERE account = :account AND branchCode = :branchCode
        LIMIT 1
        """
    )
    abstract suspend fun getBranch(account: String, branchCode: String): BranchEntity?

    @Query("SELECT * FROM branches WHERE UPPER(TRIM(account)) = UPPER(TRIM(:account)) AND UPPER(TRIM(branchCode)) = UPPER(TRIM(:branchCode)) LIMIT 1")
    abstract suspend fun findIdentity(account: String, branchCode: String): BranchEntity?

    @Query("SELECT * FROM branches WHERE EXISTS (SELECT 1 FROM photos WHERE photos.account = branches.account AND photos.branchCode = branches.branchCode)")
    abstract suspend fun branchesWithPhotos(): List<BranchEntity>

    @Query("""UPDATE photos SET
        tag = CASE WHEN tag IS NULL OR tag = TRIM(branchCode || ' ' || shopName)
          THEN TRIM(branchCode || ' ' || (SELECT b.shopName FROM branches b WHERE b.account = photos.account AND b.branchCode = photos.branchCode))
          ELSE tag END,
        shopName = (SELECT b.shopName FROM branches b WHERE b.account = photos.account AND b.branchCode = photos.branchCode)
        WHERE EXISTS (SELECT 1 FROM branches b WHERE b.account = photos.account AND b.branchCode = photos.branchCode AND b.shopName != photos.shopName)""")
    abstract suspend fun refreshPhotoNames()

    @Transaction
    open suspend fun upsertAndRefresh(branch: BranchEntity) {
        upsert(branch)
        refreshPhotoNames()
    }

    @Upsert
    abstract suspend fun upsert(branch: BranchEntity)

    @Upsert
    abstract suspend fun upsertAll(branches: List<BranchEntity>)

    @Query("DELETE FROM branches WHERE account=:account AND branchCode=:branchCode")
    abstract suspend fun deleteIdentity(account:String,branchCode:String):Int

    @Query("DELETE FROM branches")
    abstract suspend fun deleteAll()

    @Transaction
    open suspend fun replaceAll(branches: List<BranchEntity>) {
        val keys = branches.map { it.account to it.branchCode }.toSet()
        val retained = branchesWithPhotos().filter { (it.account to it.branchCode) !in keys }
        deleteAll()
        upsertAll(retained + branches)
        refreshPhotoNames()
    }
}

