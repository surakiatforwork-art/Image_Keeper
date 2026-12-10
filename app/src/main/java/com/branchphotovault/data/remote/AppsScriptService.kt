package com.branchphotovault.data.remote

import com.branchphotovault.util.AppConfig
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

interface AppsScriptService {

    @GET
    suspend fun health(
        @Url url: String,
        @Query("action") action: String = AppConfig.ACTION_HEALTH
    ): HealthResponse

    @GET
    suspend fun branches(
        @Url url: String,
        @Query("action") action: String = AppConfig.ACTION_BRANCHES,
        @Query("identityVersion") identityVersion: Int = 2
    ): BranchesResponse

    @FormUrlEncoded
    @POST
    suspend fun addBranch(
        @Url url: String,
        @Field("action") action: String = AppConfig.ACTION_ADD_BRANCH,
        @Field("account") account: String,
        @Field("branchCode") branchCode: String,
        @Field("shopName") shopName: String,
        @Field("identityVersion") identityVersion: Int = 2
    ): MutationResponse

    @FormUrlEncoded
    @POST
    suspend fun renameBranch(
        @Url url: String,
        @Field("action") action: String = "renameBranch",
        @Field("account") account: String,
        @Field("branchCode") branchCode: String,
        @Field("shopName") shopName: String,
        @Field("identityVersion") identityVersion: Int = 2
    ): MutationResponse

}
