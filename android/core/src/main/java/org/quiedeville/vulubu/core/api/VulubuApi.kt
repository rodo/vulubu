package org.quiedeville.vulubu.core.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** The vulubu REST API; paths are relative to `BuildConfig.API_BASE_URL`. */
interface VulubuApi {
    @POST("auth/register/")
    suspend fun register(@Body body: RegisterRequest): Me

    @POST("auth/token/")
    suspend fun login(@Body body: LoginRequest): TokenPair

    @POST("auth/logout/")
    suspend fun logout(@Body body: RefreshRequest): Response<Unit>

    @POST("auth/password/reset/")
    suspend fun resetPassword(@Body body: EmailRequest): Response<Unit>

    @POST("auth/verify-email/resend/")
    suspend fun resendVerification(@Body body: EmailRequest): Response<Unit>

    @GET("me/")
    suspend fun me(): Me

    @GET("works/lookup/")
    suspend fun lookup(
        @Query("type") type: String,
        @Query("q") query: String? = null,
        @Query("author") author: String? = null,
        @Query("isbn") isbn: String? = null
    ): LookupResult

    @POST("works/")
    suspend fun createExternalWork(@Body body: ExternalWorkRequest): WorkDto

    @POST("works/")
    suspend fun createManualWork(@Body body: ManualWorkRequest): WorkDto

    @GET("works/{id}/")
    suspend fun work(@Path("id") id: String): WorkDto

    @GET("entries/")
    suspend fun syncEntries(
        @Query("since") since: String? = null,
        @Query("after") after: String? = null
    ): SyncPage

    @PUT("entries/{id}/")
    suspend fun putEntry(@Path("id") id: String, @Body body: EntryWrite): EntryDto

    @DELETE("entries/{id}/")
    suspend fun deleteEntry(@Path("id") id: String): Response<Unit>

    @GET("app/version/")
    suspend fun appVersion(): AppVersion
}
