package com.branchphotovault.data.local

import androidx.room.*

@Entity(tableName="merge_local_state")
data class MergeLocalState(@PrimaryKey val operationId:String,val profilePending:Boolean)

@Dao
interface MergeLocalDao {
    @Query("SELECT * FROM merge_local_state WHERE operationId=:id")
    suspend fun get(id:String):MergeLocalState?
    @Query("SELECT COUNT(*) FROM merge_local_state WHERE operationId LIKE 'restore:%'")
    suspend fun restoreCount():Int
    @Query("SELECT operationId FROM merge_local_state WHERE operationId LIKE 'restore:%' ORDER BY operationId")
    suspend fun restoreMarkers():List<String>
    @Upsert suspend fun put(state:MergeLocalState)
}
