package com.branchphotovault.data.local
import androidx.room.*
import kotlinx.coroutines.flow.Flow
@Entity(tableName="pending_photos")
data class PendingPhoto(@PrimaryKey val id:String,val mainPath:String,val thumbPath:String,val createdAt:Long)
@Dao
interface PendingPhotoDao {
    @Query("SELECT * FROM pending_photos ORDER BY createdAt DESC,id")
    fun observe():Flow<List<PendingPhoto>>
    @Query("SELECT * FROM pending_photos WHERE id=:id")
    suspend fun get(id:String):PendingPhoto?
    @Query("SELECT COUNT(*) FROM pending_photos")
    suspend fun count():Int
    @Query("SELECT COUNT(*) FROM pending_photos")
    fun observeCount():Flow<Int>
    @Insert
    suspend fun insert(photo:PendingPhoto)
    @Query("DELETE FROM pending_photos WHERE id=:id")
    suspend fun remove(id:String):Int
}
