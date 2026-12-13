package com.branchphotovault.data.remote

import com.squareup.moshi.JsonClass
import retrofit2.http.*

@JsonClass(generateAdapter = true)
data class MergeReceipt(
    val operationId:String,
    val sourceA:BranchDto,
    val sourceB:BranchDto,
    val target:BranchDto,
    val profileSource:Int
)
@JsonClass(generateAdapter = true)
data class MergeResponse(val ok:Boolean,val error:String?=null,val message:String?=null,val receipt:MergeReceipt?=null)

interface MergeApi {
    @FormUrlEncoded @POST
    suspend fun merge(@Url url:String,@Field("action") action:String="mergeBranch",
        @Field("operationId") operationId:String,@Field("mergeToken") token:String,
        @Field("aAccount") aAccount:String,@Field("aCode") aCode:String,@Field("aName") aName:String,
        @Field("bAccount") bAccount:String,@Field("bCode") bCode:String,@Field("bName") bName:String,
        @Field("account") account:String,@Field("branchCode") code:String,@Field("shopName") name:String,
        @Field("profileSource") profileSource:Int,@Field("identityVersion") identityVersion:Int=3,
        @Field("restoreRevision") restoreRevision:Int=0):MergeResponse
}
