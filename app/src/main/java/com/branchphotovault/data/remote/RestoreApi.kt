package com.branchphotovault.data.remote

import retrofit2.http.*

interface RestoreApi {
    @FormUrlEncoded @POST
    suspend fun restore(@Url url:String,@Field("action") action:String="restoreBranch",
        @Field("identityVersion") version:Int=3,@Field("operationId") operationId:String,
        @Field("retiredOperationId") retiredOperationId:String,@Field("account") account:String,
        @Field("branchCode") code:String,@Field("shopName") name:String,
        @Field("mergeToken") pin:String):MutationResponse
}
